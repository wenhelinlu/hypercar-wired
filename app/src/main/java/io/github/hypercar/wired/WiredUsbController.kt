package io.github.hypercar.wired

import android.content.Context
import android.util.Log
import io.github.hypercar.core.RustCoreBridge
import io.github.hypercar.headunit.HeadUnitProfiles
import io.github.hypercar.iap2.CarPlayEndpoint
import io.github.hypercar.iap2.Iap2SenderSession
import io.github.hypercar.iap2.UsbIap2LinkChannel
import io.github.hypercar.net.UsbBridgeClient
import io.github.hypercar.net.UsbSocketProvider
import org.json.JSONObject
import java.io.File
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

    private val running = AtomicBoolean(false)

    @Volatile private var worker: Thread? = null
    @Volatile private var bridge: UsbBridgeClient? = null
    @Volatile private var channel: UsbIap2LinkChannel? = null
    @Volatile private var coreStarted = false
    @Volatile private var testEncoder: WiredTestPatternEncoder? = null

    fun start(
        context: Context,
        socketPath: String = UsbBridgeClient.DEFAULT_SOCKET_PATH,
        observeOnly: Boolean = false,
        profileId: String = "generic",
    ) {
        val appCtx = context.applicationContext
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "wired session already running; ignoring duplicate start")
            return
        }
        worker = Thread({
            runSession(appCtx, socketPath, observeOnly, profileId)
        }, "hypercar-wired-usb").apply {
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
    }

    private fun log(line: String) {
        Log.i(TAG, line)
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
                },
                onEndpoint = { ep ->
                    log("received 0x4301 CarPlayEndpoint: port=${ep.airPlayPort} ips=${ep.ipAddresses} gw=${ep.gateway} id=${ep.deviceIdentifier}")
                    maybeStartAirPlay(context, client, ep, profile.id)
                },
                wiredUsb = true,
            )

            val endpoint = session.run(timeoutMillis = 60_000L)
            log("Iap2SenderSession returned endpoint: port=${endpoint.airPlayPort} ips=${endpoint.ipAddresses}")
            maybeStartAirPlay(context, client, endpoint, profile.id)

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
                            maybeStartAirPlayAt(context, client, peerV6, port, profile.id)
                        }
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
                if (state == "connected" && running.get() && coreStarted && testEncoder == null) {
                    val enc = WiredTestPatternEncoder(width = 800, height = 456, fps = 30, log = ::log)
                    testEncoder = enc
                    enc.start()
                }
            }

            override fun onLog(line: String) {
                log("CORE: $line")
            }

            override fun onStats(fps: Int, frames: Long, kbps: Long, audioPlaying: Boolean, ducking: Boolean) {
                log("CORE stats fps=$fps frames=$frames kbps=$kbps audio=$audioPlaying duck=$ducking")
            }

            override fun onNightMode(night: Boolean) {
                log("CORE nightMode=$night")
            }

            override fun onDisplaySize(width: Int, height: Int, maxFps: Int) {
                log("CORE displaySize=${width}x${height}@${maxFps}")
            }

            override fun onForceKeyFrame() {
                testEncoder?.requestKeyFrame()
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
                if (pointers.size >= 3) {
                    val x = pointers[1].toFloat()
                    val y = pointers[2].toFloat()
                    testEncoder?.updateTouch(x, y, action)
                    log("TOUCH action=$action x=$x y=$y canvas=${canvasWidth}x${canvasHeight}")
                }
            }
        })

        val rustProfileId = if (profileId == "peugeot_rcc") "peugeot_rcc" else profile.id
        val identityFile = File(context.filesDir, "wired_ed25519_identity.bin")
        val cfgJson = JSONObject()
            .put("device_id", "02:00:00:00:00:01")
            .put("device_name", "HyperCar")
            .put("car_ip", scopedHost)
            .put("airplay_port", port)
            .put("width", 800)
            .put("height", 456)
            .put("fps", 30)
            .put("video_codec", "h264")
            .put("screen_resource_lifecycle", false)
            .put("enable_audio", false)
            .put("head_unit_profile", rustProfileId)
            .put("skip_bluetooth_handoff", true)
            .put("identity_path", identityFile.absolutePath)
            .toString()

        val started = RustCoreBridge.nativeStart(cfgJson, fd, UsbSocketProvider(client))
        coreStarted = started
        log("RustCoreBridge.nativeStart returned $started (profile=$rustProfileId)")
    }
}
