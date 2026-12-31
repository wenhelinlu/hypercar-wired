package io.github.hypercar.wired

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import androidx.core.content.ContextCompat
import io.github.hypercar.carui.CarHomePresentation
import io.github.hypercar.carui.CarHomeWindow
import io.github.hypercar.carui.LockedProjectionProbe
import io.github.hypercar.carui.MapController
import io.github.hypercar.carui.MapPresentation
import io.github.hypercar.carui.MapPreview
import io.github.hypercar.carui.ProjectionPowerRecovery
import io.github.hypercar.shizuku.ShizukuTools
import io.github.hypercar.spike.SpikeCaster
import io.github.hypercar.spike.SpikeShell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Wired USB session CPU WakeLock and screen-off/lock-screen anti-freeze watchdog.
 *
 * Keeps CPU alive via [PowerManager.PARTIAL_WAKE_LOCK], listens to screen/keyguard
 * transitions, restores virtual map display power if a ROM forces it off, pokes idle
 * home/map frames while the phone screen is off, and probes/recovers black encoder frames.
 */
internal object WiredScreenKeepAlive {
    private const val TAG = "HyperCarWired"
    private const val WAKELOCK_TAG = "hypercar:wired-cpu"
    private const val WAKELOCK_TIMEOUT_MS = 4L * 60L * 60L * 1000L
    private const val POLL_INTERVAL_MS = 1_500L

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var cpuLock: PowerManager.WakeLock? = null
    private var receiver: BroadcastReceiver? = null
    private var receiverContext: Context? = null
    private var watchdogJob: Job? = null
    private var lockedFrames: LockedProjectionProbe? = null

    fun acquireCpuWakeLock(context: Context) {
        synchronized(lock) {
            if (cpuLock?.isHeld == true) return
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            runCatching {
                cpuLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG).apply {
                    setReferenceCounted(false)
                    acquire(WAKELOCK_TIMEOUT_MS)
                }
                Log.i(TAG, "WIRED-KEEPALIVE: acquired PARTIAL_WAKE_LOCK ($WAKELOCK_TAG)")
            }.onFailure { t ->
                Log.w(TAG, "WIRED-KEEPALIVE: acquire wake lock failed: ${t.message}")
            }
        }
    }

    fun releaseCpuWakeLock() {
        synchronized(lock) {
            val wl = cpuLock
            cpuLock = null
            if (wl != null) {
                runCatching { if (wl.isHeld) wl.release() }
                    .onFailure { t -> Log.w(TAG, "WIRED-KEEPALIVE: release wake lock failed: ${t.message}") }
                Log.i(TAG, "WIRED-KEEPALIVE: released PARTIAL_WAKE_LOCK")
            }
        }
    }

    fun startUiWatchdog(
        context: Context,
        width: Int,
        height: Int,
        mainHandler: Handler,
        homeCasterProvider: () -> SpikeCaster?,
        privateHomeProvider: () -> CarHomePresentation?,
        onUnlockMapCardRecover: () -> Unit,
        isSessionActive: () -> Boolean,
        log: (String) -> Unit,
    ) {
        stopUiWatchdog()
        val appCtx = context.applicationContext
        val power = appCtx.getSystemService(PowerManager::class.java)
        val keyguard = appCtx.getSystemService(KeyguardManager::class.java)
        val displays = appCtx.getSystemService(DisplayManager::class.java)
        val mapPower = ProjectionPowerRecovery()
        val probe = LockedProjectionProbe(scope, mainHandler)

        fun isUnlocked(): Boolean =
            keyguard?.isKeyguardLocked == false && !keyguard.isDeviceLocked

        val lastLocked = AtomicBoolean(!isUnlocked())

        fun handleUnlockTransition(nowMs: Long, reason: String) {
            val wasLocked = lastLocked.getAndSet(false)
            if (MapController.mapActive) {
                MapController.requestKeyFrame()
            } else {
                homeCasterProvider()?.requestSyncFrame()
                mainHandler.post { CarHomeWindow.current?.refreshFrame() }
            }
            if (WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                    wasLocked = wasLocked,
                    nowUnlocked = true,
                    mapActive = MapController.mapActive,
                    lastCardFrameAtMs = MapPreview.lastCardFrameAtMs(),
                    nowMs = nowMs,
                )
            ) {
                log("WIRED-KEEPALIVE: unlock map card recover ($reason)")
                onUnlockMapCardRecover()
            }
        }

        val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (!isSessionActive()) return
                val action = intent.action.orEmpty()
                val interactive = power?.isInteractive
                val keyguardLocked = keyguard?.isKeyguardLocked == true
                val unlocked = isUnlocked()
                MapController.advanceScreenCycle()
                MapController.cancelRetiredFullscreenTouch()
                MapController.updateMapPhoneLock(!unlocked, screenCycleChanged = true)
                log("WIRED-KEEPALIVE: event=$action interactive=$interactive keyguard=$keyguardLocked unlocked=$unlocked")
                if (action == Intent.ACTION_USER_PRESENT || (action != Intent.ACTION_SCREEN_OFF && unlocked)) {
                    handleUnlockTransition(SystemClock.uptimeMillis(), action)
                } else {
                    lastLocked.set(true)
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        val registered = runCatching {
            ContextCompat.registerReceiver(appCtx, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }.onFailure { t ->
            log("WIRED-KEEPALIVE: screen receiver unavailable: ${t.message}")
        }.isSuccess

        val job = scope.launch {
            log("WIRED-KEEPALIVE: watchdog started (${width}x${height} interactive=${power?.isInteractive} keyguard=${keyguard?.isKeyguardLocked})")
            try {
                while (isActive && isSessionActive()) {
                    delay(POLL_INTERVAL_MS)
                    if (!isSessionActive()) break

                    val interactive = power?.isInteractive ?: true
                    val keyguardLocked = keyguard?.isKeyguardLocked == true
                    val unlocked = isUnlocked()
                    val nowMs = SystemClock.uptimeMillis()
                    val cycle = MapController.screenCycle
                    val userService = SpikeShell.userServiceBinder

                    if (unlocked) {
                        if (lastLocked.get()) {
                            MapController.updateMapPhoneLock(false, screenCycleChanged = false)
                            handleUnlockTransition(nowMs, "poll_unlocked")
                        }
                    } else {
                        lastLocked.set(true)
                        MapController.updateMapPhoneLock(true, screenCycleChanged = false)
                    }

                    // 1. Restore virtual map display power if a ROM forced it OFF (never touch privateHome).
                    if ((!interactive || keyguardLocked) && ShizukuTools.isReady && userService != null && displays != null) {
                        val map = MapPreview.diagnosticDisplay()
                        val output = MapPreview.currentProjectionOutput()
                        if (map != null && output?.display === map && displays.getDisplay(map.id)?.state == Display.STATE_OFF) {
                            val res = mapPower.restoreIfOff(
                                displayId = map.id,
                                screenCycle = cycle,
                                state = { displays.getDisplay(map.id)?.state },
                                current = {
                                    isSessionActive() && ShizukuTools.isReady &&
                                        SpikeShell.userServiceBinder === userService &&
                                        MapPreview.currentProjectionOutput() === output
                                },
                                request = { target -> SpikeShell.restoreProjectionDisplayPower(userService, target) },
                            )
                            if (res != null) log("WIRED-KEEPALIVE: map_power $res")
                        }
                    }

                    // 2. Poke idle home/map frames while phone screen is off to prevent compositor freeze.
                    if (!interactive) {
                        val mapActive = MapController.mapActive
                        if (WiredScreenKeepAlivePolicy.shouldRedrawIdleMap(
                                interactive = false,
                                mapActive = mapActive,
                                lastFullscreenFrameAtMs = MapController.lastFullscreenFrameAtMs,
                                nowMs = nowMs,
                            )
                        ) {
                            MapController.redrawIdleMap { isSessionActive() && power?.isInteractive == false }
                        } else {
                            val mounted = CarHomeWindow.current
                            if (mounted != null && WiredScreenKeepAlivePolicy.shouldPokeHomeFrame(
                                    interactive = false,
                                    mapActive = mapActive,
                                    lastPulseDrawMs = mounted.lastPulseDrawMs,
                                    nowMs = nowMs,
                                )
                            ) {
                                mainHandler.post {
                                    CarHomeWindow.current?.let { win ->
                                        if (win === mounted && isSessionActive()) {
                                            win.root.invalidate()
                                            win.refreshFrame()
                                        }
                                    }
                                }
                                homeCasterProvider()?.requestSyncFrame()
                            }
                        }
                    }

                    // 3. Probe and recover black encoder frames when screen is off.
                    if (!interactive && !MapController.mapPausedForLock && userService != null) {
                        val sourcePage = MapController.touchPageStamp()
                        val pageRequest = MapController.stablePageRequest(sourcePage)
                        val mounted = CarHomeWindow.current
                        val output = MapPreview.currentProjectionOutput()
                        val home = homeCasterProvider()
                        val pres = privateHomeProvider()
                        val lockedEncoder = when {
                            sourcePage.map -> MapController.fullscreenEncoder?.takeIf {
                                output?.mode == MapPresentation.FULLSCREEN && output.display.id > 0 &&
                                    displays?.getDisplay(output.display.id)?.state == Display.STATE_ON
                            }
                            mounted != null && pres != null && mounted.displayId == pres.displayId -> home
                            else -> null
                        }
                        if (lockedEncoder == null || pageRequest == null) {
                            probe.clear()
                        } else {
                            val target = LockedProjectionProbe.Target(
                                page = sourcePage,
                                pageRequest = pageRequest,
                                encoder = lockedEncoder,
                                home = mounted,
                                output = output,
                                presentation = pres,
                            )
                            fun currentLocked(): Boolean =
                                isSessionActive() &&
                                    power?.isInteractive == false &&
                                    !MapController.mapPausedForLock &&
                                    SpikeShell.userServiceBinder === userService &&
                                    privateHomeProvider() === target.presentation &&
                                    CarHomeWindow.current === mounted &&
                                    lockedEncoder.videoBinding === target.binding &&
                                    output === MapPreview.currentProjectionOutput()
                            if (probe.poll(target, width, height, log, ::currentLocked)) {
                                val sampledAt = probe.sampledAt
                                val refreshed = MapController.refreshLockedProjection(target, userService, probe) {
                                    SystemClock.uptimeMillis() - sampledAt in 0..1_500L && currentLocked()
                                }
                                log("WIRED-KEEPALIVE: locked_black_recovery map=${sourcePage.map} refreshed=$refreshed")
                            }
                        }
                    } else {
                        probe.clear()
                    }
                }
            } catch (_: CancellationException) {
                // Expected on teardown.
            } catch (t: Throwable) {
                Log.w(TAG, "WIRED-KEEPALIVE: watchdog error: ${t.message}", t)
            } finally {
                probe.clear()
                log("WIRED-KEEPALIVE: watchdog stopped")
            }
        }

        synchronized(lock) {
            if (registered) {
                receiver = screenReceiver
                receiverContext = appCtx
            }
            lockedFrames = probe
            watchdogJob = job
        }
    }

    fun stopUiWatchdog() {
        val jobToCancel: Job?
        val probeToClear: LockedProjectionProbe?
        val rcv: BroadcastReceiver?
        val ctx: Context?
        synchronized(lock) {
            jobToCancel = watchdogJob
            watchdogJob = null
            probeToClear = lockedFrames
            lockedFrames = null
            rcv = receiver
            receiver = null
            ctx = receiverContext
            receiverContext = null
        }
        jobToCancel?.cancel()
        probeToClear?.clear()
        if (rcv != null && ctx != null) {
            runCatching { ctx.unregisterReceiver(rcv) }
        }
    }
}
