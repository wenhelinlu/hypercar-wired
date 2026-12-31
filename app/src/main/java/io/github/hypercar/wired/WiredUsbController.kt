package io.github.hypercar.wired

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import io.github.hypercar.carui.CarHomePresentation
import io.github.hypercar.carui.CarHomeWindow
import io.github.hypercar.carui.CarMessageCenter
import io.github.hypercar.carui.CarReceiverUi
import io.github.hypercar.carui.CarTouchFrame
import io.github.hypercar.carui.CarUiCaster
import io.github.hypercar.carui.CarUiSettings
import io.github.hypercar.carui.MapController
import io.github.hypercar.carui.MapPreview
import io.github.hypercar.carui.MusicBridge
import io.github.hypercar.core.RustCoreBridge
import io.github.hypercar.headunit.HeadUnitProfiles
import io.github.hypercar.iap2.CarPlayEndpoint
import io.github.hypercar.iap2.Iap2SenderSession
import io.github.hypercar.iap2.UsbIap2LinkChannel
import io.github.hypercar.net.UsbBridgeClient
import io.github.hypercar.net.UsbSocketProvider
import io.github.hypercar.settings.VideoCodec
import io.github.hypercar.settings.VideoEncodingPlan
import io.github.hypercar.shizuku.ShizukuTools
import io.github.hypercar.spike.SpikeCaster
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Minimal M4 wired USB CarPlay bring-up controller.
 *
 * Flow:
 *   1. Connect to `carplay-usbd` Unix socket (`/dev/socket/carplay_usb.sock`).
 *   2. Wait for `iap2Ready == true` (car enumerated as `iap2=true` after 0x51 role switch).
 *   3. Run [Iap2SenderSession] over [UsbIap2LinkChannel] with `wiredUsb = true`.
 *   4. On `0x4301` [CarPlayEndpoint], open TCP control FD bound to `ncmIfname` via
 *      `carplay-usbd` (`SCM_RIGHTS`) and hand it to [RustCoreBridge.nativeStart] with
 *      [UsbSocketProvider].
 */
object WiredUsbController {
    private const val TAG = "HyperCarWired"
    private const val VIDEO_WIDTH = 800
    private const val VIDEO_HEIGHT = 456
    private const val VIDEO_FPS = 60
    private const val VIDEO_BITRATE = 8_000_000
    private const val UI_DPI = 160
    private const val CARWITH_COMPONENT = "com.miui.carlink/.castfwk.usb.CarlifeAdbActivity"

    private val carWithOwnerSeq = java.util.concurrent.atomic.AtomicLong(10_000L)
    @Volatile private var activeCarWithOwnerId: Long = 0L

    data class WiredState(
        val running: Boolean = false,
        val busy: Boolean = false,
        val phase: String = "待机",
        val lastLog: String = "",
        val profileId: String = "peugeot_rcc",
        val mode: String = "ui",
        val audioEnabled: Boolean = true,
        val toneEnabled: Boolean = false,
    )

    private val _state = MutableStateFlow(WiredState())
    val state: StateFlow<WiredState> = _state.asStateFlow()

    private val running = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var worker: Thread? = null
    @Volatile private var bridge: UsbBridgeClient? = null
    @Volatile private var channel: UsbIap2LinkChannel? = null
    @Volatile private var coreStarted = false
    @Volatile private var carWithPrepared = false
    @Volatile private var carWithLaunched = false
    @Volatile private var activeVideoMode: String = "test"
    @Volatile private var activeEnableAudio: Boolean = false
    @Volatile private var activeEnableTone: Boolean = false
    @Volatile private var testEncoder: WiredTestPatternEncoder? = null
    @Volatile private var testTone: WiredTestTone? = null
    @Volatile private var sysAudio: WiredSystemAudioClient? = null
    @Volatile private var uiCaster: SpikeCaster? = null
    @Volatile private var privateHome: CarHomePresentation? = null
    @Volatile private var codecRecoveryAttempts = 0
    private val mapLifecycleExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "wired-map-lifecycle").apply { isDaemon = true }
    }
    @Volatile private var touchRouteLogs = 0
    private val wiredSessionSeq = java.util.concurrent.atomic.AtomicLong(1L)
    @Volatile private var sessionEverConnected = false
    @Volatile private var lastAppContext: Context? = null

    internal fun computeAdaptiveBitrateBps(expandedApp: Boolean, navActive: Boolean, thermalStatus: Int): Int {
        val base = when {
            expandedApp && navActive -> 8_000_000
            expandedApp || navActive -> 6_500_000
            else -> 3_500_000
        }
        val cap = when {
            thermalStatus >= 3 -> 2_500_000
            thermalStatus == 2 -> 4_000_000
            thermalStatus == 1 -> 5_500_000
            else -> Int.MAX_VALUE
        }
        return minOf(base, cap)
    }

    /** Update wired UI encoder bitrate based on active scene & thermal status. */
    fun updateAdaptiveBitrate(context: Context, expandedApp: Boolean, navActive: Boolean) {
        val caster = uiCaster ?: return
        val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        val thermal = pm?.currentThermalStatus ?: 0
        val target = computeAdaptiveBitrateBps(expandedApp, navActive, thermal)
        if (caster.setBitrate(target)) {
            log("BITRATE: adjusted to ${target / 1000}kbps (expanded=$expandedApp nav=$navActive thermal=$thermal)")
        }
    }

    fun start(
        context: Context,
        socketPath: String = UsbBridgeClient.DEFAULT_SOCKET_PATH,
        observeOnly: Boolean = false,
        profileId: String = "generic",
        videoMode: String = "test",
        enableAudio: Boolean = false,
        enableTone: Boolean = false,
    ) {
        val appCtx = context.applicationContext
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "wired session already running; ignoring duplicate start")
            return
        }
        activeVideoMode = when (videoMode) {
            "ui" -> "ui"
            "carwith" -> "carwith"
            else -> "test"
        }
        activeEnableAudio = enableAudio
        activeEnableTone = enableTone && enableAudio
        codecRecoveryAttempts = 0
        touchRouteLogs = 0
        sessionEverConnected = false
        lastAppContext = appCtx
        CarReceiverUi.reset()
        WiredScreenKeepAlive.acquireCpuWakeLock(appCtx)
        _state.value = _state.value.copy(
            running = true,
            busy = false,
            phase = "正在连接 carplay-usbd",
            profileId = profileId,
            mode = activeVideoMode,
            audioEnabled = activeEnableAudio,
            toneEnabled = activeEnableTone,
        )
        worker = Thread({
            runSession(appCtx, socketPath, observeOnly, profileId)
        }, "hypercar-wired-usb").apply {
            isDaemon = true
            start()
        }
    }

    fun requestHostUi() {
        val ok = try {
            RustCoreBridge.nativeRequestHostUi()
        } catch (t: Throwable) {
            Log.w(TAG, "nativeRequestHostUi failed: ${t.message}")
            false
        }
        Log.i(TAG, "REQUEST_UI broadcast -> nativeRequestHostUi=$ok")
    }

    fun requestAudioOwnership() {
        val ok = try {
            RustCoreBridge.nativeRequestAudioOwnership()
        } catch (t: Throwable) {
            Log.w(TAG, "nativeRequestAudioOwnership failed: ${t.message}")
            false
        }
        Log.i(TAG, "REQUEST_AUDIO broadcast -> nativeRequestAudioOwnership=$ok")
    }

    fun forceKeyFrame() {
        testEncoder?.requestKeyFrame()
        if (MapController.mapActive) {
            MapController.requestKeyFrame()
        } else {
            uiCaster?.requestSyncFrame()
            main.post { CarHomeWindow.current?.refreshFrame() }
        }
        Log.i(TAG, "FORCE_KEY_FRAME broadcast dispatched (mode=$activeVideoMode)")
    }

    /**
     * Office/offline smoke test: verifies CarHomePresentation + SpikeCaster H.264 encoder
     * work with applicationContext on this device with zero Shizuku and no car attached.
     */
    fun testPrivateUiLocal(context: Context) {
        val appCtx = context.applicationContext
        Thread({
            var localCaster: SpikeCaster? = null
            var localHome: CarHomePresentation? = null
            try {
                val c = SpikeCaster(
                    width = VIDEO_WIDTH,
                    height = VIDEO_HEIGHT,
                    fps = VIDEO_FPS,
                    bitrate = VIDEO_BITRATE,
                    tag = "HyperCarWiredUI",
                    preferredCodec = VideoCodec.H264,
                    receiverRateLimited = true,
                    engineToken = 0L,
                    projectionTimestamps = true,
                )
                localCaster = c
                val encInfo = c.startEncoder()
                val surface = c.encoderSurface ?: error("encoder returned null InputSurface")
                log("TEST_UI_LOCAL encoder ok: $encInfo")
                val latch = java.util.concurrent.CountDownLatch(1)
                var openErr: Throwable? = null
                main.post {
                    try {
                        localHome = CarHomePresentation.open(appCtx, surface, VIDEO_WIDTH, VIDEO_HEIGHT, UI_DPI)
                    } catch (t: Throwable) {
                        openErr = t
                    } finally {
                        latch.countDown()
                    }
                }
                latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
                openErr?.let { throw it }
                val pres = localHome ?: error("CarHomePresentation.open timed out")
                c.setPushing(false) // no Rust engine attached
                Thread.sleep(2000L)
                val drawn = pres.hasDrawn
                val active = pres.active
                val encoded = c.encodedFrameCount
                log("TEST_UI_LOCAL PASS display=${pres.displayId} active=$active hasDrawn=$drawn encodedFrames=$encoded")
            } catch (t: Throwable) {
                Log.e(TAG, "TEST_UI_LOCAL FAIL: ${t.message}", t)
            } finally {
                val h = localHome
                if (h != null) {
                    val closeLatch = java.util.concurrent.CountDownLatch(1)
                    main.post {
                        runCatching { h.close() }
                        closeLatch.countDown()
                    }
                    closeLatch.await(3, java.util.concurrent.TimeUnit.SECONDS)
                }
                runCatching { localCaster?.stop() }
                log("TEST_UI_LOCAL cleaned up")
            }
        }, "hypercar-ui-selftest").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) {
            Log.i(TAG, "wired session not running")
            return
        }
        Log.i(TAG, "stopping wired session...")
        val hadConnected = sessionEverConnected
        sessionEverConnected = false
        WiredScreenKeepAlive.stopUiWatchdog()
        CarMessageCenter.clear()
        runCatching { MusicBridge.onCarDisconnected() }
        if (hadConnected) {
            lastAppContext?.let { ctx ->
                runCatching { ParkingSpotStore.recordOnDisconnect(ctx, "wired") }
            }
        }
        CarReceiverUi.reset()
        _state.value = _state.value.copy(running = false, busy = false, phase = "已停止", lastLog = "会话已停止")
        val home = privateHome
        privateHome = null
        CarUiCaster.wiredUiRunning = false
        home?.context?.applicationContext?.let {
            io.github.hypercar.carui.MusicNotificationListener.sync(it)
        }
        mapLifecycleExecutor.execute {
            runCatching {
                kotlinx.coroutines.runBlocking {
                    MapController.stop()
                    MapPreview.release()
                }
            }.onFailure { t ->
                Log.w(TAG, "wired map teardown failed: ${t.message}", t)
            }
        }
        if (home != null) {
            main.post {
                try {
                    home.close()
                } catch (_: Throwable) {
                }
            }
        }
        try {
            uiCaster?.stop()
        } catch (_: Throwable) {
        }
        uiCaster = null
        try {
            sysAudio?.stop()
        } catch (_: Throwable) {
        }
        sysAudio = null
        try {
            testTone?.stop()
        } catch (_: Throwable) {
        }
        testTone = null
        try {
            testEncoder?.stop()
        } catch (_: Throwable) {
        }
        testEncoder = null
        try {
            RustCoreBridge.setTouchListener(null)
        } catch (_: Throwable) {
        }
        try {
            if (carWithPrepared) {
                carWithPrepared = false
                carWithLaunched = false
                val owner = activeCarWithOwnerId
                activeCarWithOwnerId = 0L
                if (owner > 0L) RustCoreBridge.nativeStopCarWith(owner)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "nativeStopCarWith failed: ${t.message}")
        }
        try {
            if (coreStarted) {
                coreStarted = false
                RustCoreBridge.nativeStop()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "nativeStop failed: ${t.message}")
        }
        try {
            channel?.close()
        } catch (_: Throwable) {
        }
        channel = null
        try {
            bridge?.stopSession()
            bridge?.close()
        } catch (_: Throwable) {
        }
        bridge = null
        worker?.interrupt()
        worker = null
        WiredScreenKeepAlive.releaseCpuWakeLock()
    }

    private fun log(line: String) {
        Log.i(TAG, line)
        val phase = when {
            line.contains("UI mode started") -> "真实界面推流中"
            line.contains("CarWith launched") -> "CarWith 已拉起"
            line.contains("test card") -> "测试画面推流中"
            line.contains("CORE state=connected") -> "AirPlay 已连接"
            line.contains("iap2Ready") || line.contains("MFi") -> "iAP2 握手中"
            line.contains("waiting") -> "等待车机连接"
            line.contains("stopped") -> "已停止"
            else -> _state.value.phase
        }
        val noisy = line.startsWith("CORE stats ") ||
            line.startsWith("CORE: MEDIA-TIMELINE:") ||
            line.startsWith("CORE: AUDIO-UDP-RETRY:") ||
            line.startsWith("CORE: AUDIO-PACING:") ||
            line.startsWith("CORE: AUDIO-LEVEL:") ||
            line.startsWith("CORE: AUDIO-FEEDBACK:") ||
            line.startsWith("CORE: AUDIO-RTCP:") ||
            line.startsWith("CORE: AUDIO: ") ||
            line.startsWith("CORE: PIPELINE#") ||
            line.startsWith("CORE: VIDEO:") ||
            line.startsWith("CORE: VIDEO-FEEDBACK:") ||
            line.startsWith("pushed sysaudio ")
        if (noisy && phase == _state.value.phase) return
        _state.value = _state.value.copy(phase = phase, lastLog = line.take(80))
    }

    /**
     * One-tap start from phone UI via Root `m4-start.sh` (loads gadget safely, starts
     * carplay-usbd & WiredAudioHelper, then broadcasts START_WIRED_USB back to this app).
     */
    fun startFromUi(
        profileId: String = "peugeot_rcc",
        mode: String = "ui",
        audio: Boolean = true,
        tone: Boolean = false,
    ) {
        if (_state.value.busy) return
        _state.value = _state.value.copy(
            busy = true,
            phase = "正在启动有线桥接…",
            profileId = profileId,
            mode = mode,
            audioEnabled = audio,
            toneEnabled = tone,
            lastLog = "调用 m4-start.sh",
        )
        Thread({
            try {
                val cmd = "PROFILE='$profileId' MODE='$mode' AUDIO='$audio' TONE='$tone' sh /data/local/tmp/m4-start.sh"
                val proc = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
                val out = runCatching { proc.inputStream.bufferedReader().readText() }.getOrDefault("")
                val finished = proc.waitFor(25L, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    _state.value = _state.value.copy(busy = false, phase = "启动超时", lastLog = "m4-start.sh 超过 25s")
                    return@Thread
                }
                val code = runCatching { proc.exitValue() }.getOrDefault(-1)
                val summary = out.lineSequence().lastOrNull { it.isNotBlank() }?.take(80) ?: "exit=$code"
                val cur = _state.value
                _state.value = cur.copy(
                    busy = false,
                    phase = if (code == 0) (cur.phase.takeIf { cur.running } ?: "等待插线/车机确认") else "启动失败 ($code)",
                    lastLog = if (code == 0 && cur.running) cur.lastLog else summary,
                )
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    busy = false,
                    phase = "启动异常",
                    lastLog = t.message ?: t.javaClass.simpleName,
                )
            }
        }, "wired-ui-start").apply {
            isDaemon = true
            start()
        }
    }

    /**
     * One-tap safe stop from phone UI via Root `m4-stop.sh` (unloads carplay_gadget BEFORE
     * resetting USB role to avoid dwc3 kernel panic).
     */
    fun stopFromUi() {
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, phase = "正在安全停止…", lastLog = "调用 m4-stop.sh")
        Thread({
            try {
                // MUST run off the main thread (closes sockets, stops encoder & Tokio runtime).
                stop()
                val proc = ProcessBuilder("su", "-c", "sh /data/local/tmp/m4-stop.sh").redirectErrorStream(true).start()
                val out = runCatching { proc.inputStream.bufferedReader().readText() }.getOrDefault("")
                val finished = proc.waitFor(15L, TimeUnit.SECONDS)
                if (!finished) proc.destroyForcibly()
                val code = if (finished) runCatching { proc.exitValue() }.getOrDefault(-1) else -1
                val summary = out.lineSequence().lastOrNull { it.isNotBlank() }?.take(100) ?: "exit=$code"
                _state.value = _state.value.copy(
                    running = false,
                    busy = false,
                    phase = if (code == 0) "已安全停止" else "停止异常 ($code)",
                    lastLog = summary,
                )
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    running = false,
                    busy = false,
                    phase = "停止异常",
                    lastLog = t.message ?: t.javaClass.simpleName,
                )
            }
        }, "wired-ui-stop").apply {
            isDaemon = true
            start()
        }
    }

    private fun runSession(
        context: Context,
        socketPath: String,
        observeOnly: Boolean,
        profileId: String,
    ) {
        val client = UsbBridgeClient(socketPath = socketPath, log = ::log)
        bridge = client
        client.onState = { snap ->
            log("bridge state=${snap.state} iap2Ready=${snap.iap2Ready} ncm=${snap.ncmIfname} v6=${snap.carIpv6} detail=${snap.detail}")
        }
        client.onEp0VendorEvent = { ev ->
            log("ep0 event: $ev")
        }

        try {
            log("connecting to $socketPath (observeOnly=$observeOnly profile=$profileId)")
            client.connect(observeOnly = observeOnly)

            if (observeOnly) {
                while (running.get() && client.isConnected) {
                    Thread.sleep(500L)
                }
                return
            }

            // Wait up to 60s for the car to enumerate with iAP2 bulk endpoints.
            val deadline = System.currentTimeMillis() + 60_000L
            while (running.get() && client.isConnected && !client.state.iap2Ready && System.currentTimeMillis() < deadline) {
                Thread.sleep(200L)
            }
            if (!running.get() || !client.isConnected) {
                log("aborted before iAP2 became ready (reason=${client.closeReason})")
                return
            }
            if (!client.state.iap2Ready) {
                log("timed out waiting for iAP2 interface")
                return
            }

            val link = UsbIap2LinkChannel(bridge = client, log = ::log)
            channel = link

            val profile = when (profileId) {
                HeadUnitProfiles.CITROEN_VISTEON_ID -> HeadUnitProfiles.CITROEN_VISTEON
                "citroen_generic" -> HeadUnitProfiles.CITROEN
                else -> HeadUnitProfiles.GENERIC
            }

            log("starting Iap2SenderSession (wiredUsb=true profile=${profile.id})")
            val session = Iap2SenderSession(
                channel = link,
                log = ::log,
                deviceName = "HyperCar",
                context = context,
                profile = profile,
                onIdentification = { ident ->
                    log("iAP2 identification: name=${ident.name} model=${ident.model} mfr=${ident.manufacturer}")
                },
                onMfiResult = { ok ->
                    log("MFi verification result: ok=$ok")
                    if (ok && !coreStarted) {
                        // Peugeot 308 RCC never sends 0x4301; start probing NCM IPv6 shortly after MFi passes
                        // instead of stalling 60s on Iap2SenderSession.run().
                        Thread({
                            var tries = 0
                            while (running.get() && client.isConnected && !coreStarted && tries < 25) {
                                Thread.sleep(1500L)
                                if (coreStarted || !running.get()) break
                                val peerV6 = client.state.carIpv6
                                if (peerV6.isNotBlank()) {
                                    for (port in intArrayOf(5000, 7000)) {
                                        if (coreStarted || !running.get()) break
                                        log("probing wired AirPlay peer $peerV6:$port")
                                        maybeStartAirPlayAt(context, client, peerV6, port, profileId)
                                    }
                                } else if (tries % 2 == 0) {
                                    val ncm = client.state.ncmIfname
                                    log("waiting NCM IPv6 peer (ncm=$ncm)")
                                    if (ncm.isNotBlank() && ShizukuTools.isReady) {
                                        runCatching {
                                            kotlinx.coroutines.runBlocking {
                                                val cmd = "ip -6 rule del pref 10500 2>/dev/null || true; " +
                                                    "ping6 -c 1 -W 1 ff02::1%$ncm >/dev/null 2>&1 || true; " +
                                                    "TBL=\$((\$(cat /sys/class/net/$ncm/ifindex) + 1000)); " +
                                                    "ip -6 rule add oif $ncm lookup \$TBL pref 10500 2>/dev/null || true"
                                                ShizukuTools.exec(cmd, 3_000L)
                                            }
                                        }
                                    }
                                }
                                tries++
                            }
                        }, "wired-airplay-probe").apply {
                            isDaemon = true
                            start()
                        }
                    }
                },
                onEndpoint = { ep ->
                    log("received 0x4301 CarPlayEndpoint: port=${ep.airPlayPort} ips=${ep.ipAddresses} gw=${ep.gateway} id=${ep.deviceIdentifier}")
                    maybeStartAirPlay(context, client, ep, profileId)
                },
                wiredUsb = true,
            )

            val endpoint = session.run(timeoutMillis = 60_000L)
            log("Iap2SenderSession returned endpoint: port=${endpoint.airPlayPort} ips=${endpoint.ipAddresses}")
            maybeStartAirPlay(context, client, endpoint, profileId)

            // Keep wired session alive while link/bridge remain connected; if 0x4301 wasn't
            // offered (e.g. Peugeot 308 RCC wired AirTunes/210.81 on port 5000), probe the
            // discovered CDC NCM IPv6 neighbor directly.
            var nextProbeAt = 0L
            while (running.get() && client.isConnected && link.isAlive) {
                if (!coreStarted && System.currentTimeMillis() >= nextProbeAt) {
                    val peerV6 = client.state.carIpv6
                    if (peerV6.isNotBlank()) {
                        for (port in intArrayOf(5000, 7000)) {
                            if (coreStarted || !running.get()) break
                            log("probing wired AirPlay peer $peerV6:$port")
                            maybeStartAirPlayAt(context, client, peerV6, port, profileId)
                        }
                    } else {
                        log("waiting NCM IPv6 peer (ncm=${client.state.ncmIfname})")
                    }
                    nextProbeAt = System.currentTimeMillis() + 2000L
                }
                Thread.sleep(500L)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "wired session error: ${t.message}", t)
        } finally {
            stop()
        }
    }

    private fun maybeStartAirPlay(
        context: Context,
        client: UsbBridgeClient,
        ep: CarPlayEndpoint,
        profileId: String,
    ) {
        if (coreStarted || !running.get()) return
        val ncm = client.state.ncmIfname
        val rawHost = ep.ipAddresses.firstOrNull { it.startsWith("fe80", ignoreCase = true) }
            ?: ep.ipAddresses.firstOrNull()
            ?: ep.gateway
            ?: run {
                log("no target IP address in CarPlayEndpoint yet; waiting")
                return
            }
        val scopedHost = if (rawHost.startsWith("fe80", ignoreCase = true) && !rawHost.contains('%') && ncm.isNotEmpty()) {
            "$rawHost%$ncm"
        } else {
            rawHost
        }
        val port = if (ep.airPlayPort > 0) ep.airPlayPort else 5000
        maybeStartAirPlayAt(context, client, scopedHost, port, profileId)
    }

    private fun maybeStartAirPlayAt(
        context: Context,
        client: UsbBridgeClient,
        scopedHost: String,
        port: Int,
        profileId: String,
    ) {
        if (coreStarted || !running.get()) return
        log("opening AirPlay TCP control FD via carplay-usbd -> $scopedHost:$port")
        val fd = client.openTcpFd(scopedHost, port, 3000)
        if (fd < 0) {
            log("openTcpFd failed for $scopedHost:$port")
            return
        }

        RustCoreBridge.setListener(object : RustCoreBridge.EventListener {
            override fun onState(state: String, detail: String) {
                log("CORE state=$state detail=$detail")
                if (state == "connected" && running.get() && coreStarted) {
                    sessionEverConnected = true
                    startVideoOutput(context.applicationContext)
                }
            }

            override fun onLog(line: String) {
                log("CORE: $line")
            }

            override fun onStats(fps: Int, frames: Long, kbps: Long, audioPlaying: Boolean, ducking: Boolean) {
                log("CORE stats fps=$fps frames=$frames kbps=$kbps audio=$audioPlaying duck=$ducking")
            }

            override fun onNightMode(night: Boolean) {
                CarReceiverUi.setLegacyNight(night)
                log("CORE nightMode=$night (themeMode=${CarUiSettings.themeMode})")
                if (activeVideoMode == "ui") {
                    main.post { CarHomeWindow.current?.refreshFrame() }
                    if (MapController.mapActive) MapController.requestKeyFrame() else uiCaster?.requestSyncFrame()
                }
            }

            override fun onReceiverUi(kind: String, payload: String) {
                CarReceiverUi.handle(kind, payload, externalSource = activeVideoMode == "carwith")
                if (kind == "uiAppearanceUpdate" || kind == "mapAppearanceUpdate") {
                    val st = CarReceiverUi.state.value
                    log("CORE receiverUi=$kind uiNight=${st.effectiveUiNight} mapNight=${st.effectiveMapNight}")
                    if (activeVideoMode == "ui") {
                        main.post { CarHomeWindow.current?.refreshFrame() }
                        if (MapController.mapActive) MapController.requestKeyFrame() else uiCaster?.requestSyncFrame()
                    }
                }
            }

            override fun onDisplaySize(width: Int, height: Int, maxFps: Int) {
                log("CORE displaySize=${width}x${height}@${maxFps}")
            }

            override fun onForceKeyFrame() {
                testEncoder?.requestKeyFrame()
                if (MapController.mapActive) {
                    MapController.requestKeyFrame()
                } else {
                    uiCaster?.requestSyncFrame()
                    main.post { CarHomeWindow.current?.refreshFrame() }
                }
            }

            override fun onMediaKey(usage: Int) {
                val keyCode = when (usage) {
                    0xb0 -> KeyEvent.KEYCODE_MEDIA_PLAY
                    0xb1 -> KeyEvent.KEYCODE_MEDIA_PAUSE
                    0xb5 -> KeyEvent.KEYCODE_MEDIA_NEXT
                    0xb6 -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    0xb7 -> KeyEvent.KEYCODE_MEDIA_STOP
                    0xcd, 0xe2 -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    else -> {
                        log("MEDIA_KEY ignored usage=0x${usage.toString(16)}")
                        return
                    }
                }
                val am = context.getSystemService(AudioManager::class.java) ?: return
                val now = SystemClock.uptimeMillis()
                am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
                am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
                log("MEDIA_KEY dispatched usage=0x${usage.toString(16)} -> keyCode=$keyCode")
            }

            override fun onReceiverAudioTake(taken: Boolean) {
                log("CORE receiverAudioTake=$taken")
                if (activeVideoMode == "ui") {
                    MusicBridge.onWiredAudioTake(taken)
                }
            }

            override fun onVoiceAssistant() {
                if (!running.get() || activeVideoMode != "ui") return
                val appCtx = lastAppContext ?: context.applicationContext
                val mode = io.github.hypercar.settings.SettingsStore.selfVoiceAssistantMode
                log("VOICE_KEY: onVoiceAssistant mode=$mode")
                when (mode) {
                    "amap" -> MapController.wakeAmapVoice(appCtx)
                    "builtin" -> io.github.hypercar.voice.VoiceAssistantController.triggerFromUi(appCtx)
                    else -> io.github.hypercar.carui.CarVoiceAssistant.wake {
                        running.get() && activeVideoMode == "ui"
                    }
                }
            }

            override fun onMicrophonePcm(owner: Long, token: Long, pcm: ByteArray, rate: Int, end: Boolean) {
                if (!running.get() || activeVideoMode != "ui") return
                if (owner != 0L && RustCoreBridge.nativeVoiceKeyToken() != owner) return
                val appCtx = lastAppContext ?: context.applicationContext
                io.github.hypercar.voice.VoiceAssistantController.onCarMicrophonePcm(
                    context = appCtx,
                    owner = owner,
                    token = token,
                    pcmBytes = pcm,
                    rate = rate,
                    end = end,
                )
            }
        })

        RustCoreBridge.setTouchListener(object : RustCoreBridge.TouchListener {
            override fun onTouchFrame(
                engineGeneration: Long,
                screenGrant: Long,
                canvasWidth: Int,
                canvasHeight: Int,
                action: Int,
                pointers: IntArray,
            ) {
                if (privateHome != null) {
                    val frame = CarTouchFrame.fromNative(action, pointers) ?: return
                    if (MapController.mapActive) {
                        if (touchRouteLogs < 5) {
                            touchRouteLogs++
                            log("TOUCH-ROUTE: -> MapController (mapDisplay=${MapController.fullscreenDisplayId} fullscreenInput=${MapController.fullscreenInputActive})")
                        }
                        MapController.onWiredTouch(frame)
                        return
                    }
                    main.post {
                        val win = CarHomeWindow.current
                        if (win == null) {
                            if (touchRouteLogs < 5) {
                                touchRouteLogs++
                                log("TOUCH-ROUTE: dropped (CarHomeWindow.current == null)")
                            }
                            return@post
                        }
                        if (touchRouteLogs < 5) {
                            touchRouteLogs++
                            log("TOUCH-ROUTE: -> CarHomeWindow display=${win.displayId} attached=${win.root.isAttachedToWindow} action=${frame.action} (${frame.x},${frame.y})")
                        }
                        win.dispatchCarTouch(frame)
                    }
                    return
                }
                if (pointers.size >= 3) {
                    val x = pointers[1].toFloat()
                    val y = pointers[2].toFloat()
                    testEncoder?.updateTouch(x, y, action)
                    log("TOUCH action=$action x=$x y=$y canvas=${canvasWidth}x${canvasHeight}")
                }
            }
        })

        val identityFile = File(context.filesDir, "wired_ed25519_identity.bin")
        val isCarWith = activeVideoMode == "carwith"
        val carWithOwnerId = if (isCarWith) {
            carWithOwnerSeq.incrementAndGet().coerceAtLeast(SystemClock.uptimeMillis())
                .also { carWithOwnerSeq.set(it) }
        } else 0L
        val cfgJson = JSONObject()
            .put("device_id", "02:00:00:00:00:01")
            .put("device_name", "HyperCar")
            .put("car_ip", scopedHost)
            .put("airplay_port", port)
            .put("width", VIDEO_WIDTH)
            .put("height", VIDEO_HEIGHT)
            .put("fps", VIDEO_FPS)
            .put("video_codec", "h264")
            .put("screen_resource_lifecycle", false)
            .put("enable_audio", activeEnableAudio)
            .apply {
                if (activeEnableAudio) put("audio_codec", "pcm")
                if (isCarWith) {
                    put("carlife_source", true)
                    put("carwith_source_owner", carWithOwnerId)
                    put("carwith_cached_canvas", false)
                    put("carlife_receiver_theme", true)
                    put("carwith_recover_missing_first_frame", false)
                    put("carwith_navigation_enabled", false)
                }
            }
            .put("head_unit_profile", profileId)
            .put("skip_bluetooth_handoff", true)
            .put("identity_path", identityFile.absolutePath)
            .toString()

        if (isCarWith) {
            carWithLaunched = false
            activeCarWithOwnerId = carWithOwnerId
            val prepared = runCatching {
                RustCoreBridge.nativePrepareCarWith(cfgJson, carWithOwnerId, 0, 0, null)
            }.getOrDefault(false)
            carWithPrepared = prepared
            log("CARWITH: nativePrepareCarWith=$prepared owner=$carWithOwnerId (${VIDEO_WIDTH}x${VIDEO_HEIGHT}@${VIDEO_FPS})")
        }

        val started = RustCoreBridge.nativeStart(cfgJson, fd, UsbSocketProvider(client))
        coreStarted = started
        log("RustCoreBridge.nativeStart returned $started (profile=$profileId mode=$activeVideoMode audio=$activeEnableAudio tone=$activeEnableTone)")
    }

    @Synchronized
    private fun startVideoOutput(appCtx: Context) {
        if (activeEnableAudio) {
            if (activeEnableTone) {
                if (testTone == null) {
                    val tone = WiredTestTone(log = ::log)
                    testTone = tone
                    tone.start()
                }
            } else if (activeVideoMode != "carwith" && sysAudio == null) {
                // CarWith already streams its own CarLife audio into rust-core; running
                // REMOTE_SUBMIX simultaneously causes double/distorted audio on Douyin/Youku.
                val client = WiredSystemAudioClient(log = ::log)
                sysAudio = client
                client.start()
            }
        }
        if (activeVideoMode == "carwith") {
            launchCarWithSource(appCtx)
            return
        }
        if (testEncoder != null || uiCaster != null) return
        if (activeVideoMode == "ui") {
            try {
                val engineToken = RustCoreBridge.nativeVoiceKeyToken()
                if (engineToken == 0L) {
                    log("UI mode unavailable (engineToken=0); falling back to test card")
                } else {
                    RustCoreBridge.nativeSetVideoSize(VIDEO_WIDTH, VIDEO_HEIGHT, engineToken)
                    val caster = SpikeCaster(
                        width = VIDEO_WIDTH,
                        height = VIDEO_HEIGHT,
                        fps = VIDEO_FPS,
                        bitrate = 4_000_000,
                        tag = "HyperCarWiredUI",
                        preferredCodec = VideoCodec.H264,
                        receiverRateLimited = true,
                        engineToken = engineToken,
                        projectionTimestamps = true,
                        onCodecError = { err ->
                            val attempt = ++codecRecoveryAttempts
                            log("UI encoder error (attempt=$attempt recoverable=${err.isRecoverable}): ${err.diagnosticInfo}")
                            if (!err.isRecoverable && attempt <= 3 && running.get()) {
                                main.postDelayed({
                                    if (running.get() && activeVideoMode == "ui") {
                                        log("UI encoder self-heal: requesting sync frame / fallback check")
                                        uiCaster?.requestSyncFrame()
                                    }
                                }, (attempt * 1000L).coerceAtMost(3000L))
                            }
                        },
                    )
                    val encInfo = caster.startEncoder()
                    val surface = caster.encoderSurface
                    if (surface == null) {
                        caster.stop()
                        log("UI mode encoder has no InputSurface; falling back to test card")
                    } else {
                        uiCaster = caster
                        main.post {
                            if (!running.get() || uiCaster !== caster) {
                                runCatching { caster.stop() }
                                return@post
                            }
                            try {
                                CarUiCaster.setPlanForWired(VIDEO_WIDTH, VIDEO_HEIGHT)
                                val pres = CarHomePresentation.open(appCtx, surface, VIDEO_WIDTH, VIDEO_HEIGHT, UI_DPI)
                                privateHome = pres
                                CarUiCaster.wiredUiRunning = true
                                io.github.hypercar.carui.MusicNotificationListener.sync(appCtx, forceLog = true)
                                MusicBridge.onCarConnected(engineToken, wiredSessionSeq.incrementAndGet(), "wired_ui")
                                if (activeEnableAudio && !activeEnableTone) {
                                    main.postDelayed({
                                        if (running.get() && uiCaster === caster && CarUiCaster.wiredUiRunning) {
                                            MusicBridge.onCarAudioReady()
                                        }
                                    }, 1_200L)
                                }
                                caster.setPushing(true)
                                caster.requestSyncFrame()
                                mapLifecycleExecutor.execute {
                                    if (!running.get() || uiCaster !== caster) return@execute
                                    try {
                                        kotlinx.coroutines.runBlocking { MapController.init(appCtx, caster) }
                                        log("MapController.init ok for ${VIDEO_WIDTH}x${VIDEO_HEIGHT} (mapActive=${MapController.mapActive})")
                                    } catch (t: Throwable) {
                                        Log.w(TAG, "MapController.init failed: ${t.message}", t)
                                    }
                                }
                                WiredScreenKeepAlive.startUiWatchdog(
                                    context = appCtx,
                                    width = VIDEO_WIDTH,
                                    height = VIDEO_HEIGHT,
                                    mainHandler = main,
                                    homeCasterProvider = { uiCaster },
                                    privateHomeProvider = { privateHome },
                                    onUnlockMapCardRecover = {
                                        mapLifecycleExecutor.execute {
                                            if (!running.get() || uiCaster !== caster) return@execute
                                            runCatching { kotlinx.coroutines.runBlocking { MapPreview.resumePreview() } }
                                                .onFailure { t -> Log.w(TAG, "unlock map card recover failed: ${t.message}", t) }
                                        }
                                    },
                                    isSessionActive = { running.get() && uiCaster === caster && CarUiCaster.wiredUiRunning },
                                    log = ::log,
                                )
                                log("UI mode started via private CarHomePresentation display=${pres.displayId} ${VIDEO_WIDTH}x${VIDEO_HEIGHT}@${VIDEO_FPS} ($encInfo)")
                            } catch (t: Throwable) {
                                Log.e(TAG, "CarHomePresentation.open failed; falling back to test card", t)
                                runCatching { caster.stop() }
                                if (uiCaster === caster) uiCaster = null
                                startTestCard()
                            }
                        }
                        return
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "UI mode start failed; falling back to test card", t)
                runCatching { uiCaster?.stop() }
                uiCaster = null
            }
        }
        startTestCard()
    }

    private fun launchCarWithSource(context: Context) {
        if (!running.get() || carWithLaunched) return
        carWithLaunched = true
        val appCtx = context.applicationContext
        Thread({
            try {
                val res = if (ShizukuTools.isReady) {
                    runCatching {
                        kotlinx.coroutines.runBlocking {
                            ShizukuTools.exec("am start -n $CARWITH_COMPONENT", 8_000L)
                        }
                    }.getOrNull()
                } else null
                if (res?.ok == true) {
                    log("CarWith launched via root shell: exit=0")
                } else {
                    val intent = android.content.Intent()
                        .setComponent(android.content.ComponentName("com.miui.carlink", "com.miui.carlink.castfwk.usb.CarlifeAdbActivity"))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    appCtx.startActivity(intent)
                    log("CarWith launched via startActivity fallback (shell=${res?.code})")
                }
            } catch (t: Throwable) {
                Log.e(TAG, "CarWith launch failed: ${t.message}", t)
                log("CarWith launch failed: ${t.message}")
            }
        }, "wired-carwith-launch").apply {
            isDaemon = true
            start()
        }
    }

    private fun startTestCard() {
        if (!running.get() || testEncoder != null) return
        val enc = WiredTestPatternEncoder(width = VIDEO_WIDTH, height = VIDEO_HEIGHT, fps = VIDEO_FPS, log = ::log)
        testEncoder = enc
        enc.start()
    }
}
