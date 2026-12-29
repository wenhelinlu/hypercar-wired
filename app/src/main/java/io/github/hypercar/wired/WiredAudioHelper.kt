package io.github.hypercar.wired

import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Binder
import android.os.Bundle
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.Os
import io.github.hypercar.spike.ShellPlaybackAudio
import io.github.hypercar.spike.SpikeShellService
import java.io.File
import java.io.IOException

/**
 * Standalone Root/Shell (`app_process64`) helper that captures system playback audio
 * via `REMOTE_SUBMIX` (48kHz stereo PCM16 LE) using HyperCar's existing [ShellPlaybackAudio]
 * — zero Shizuku, zero MediaProjection popup.
 *
 * Launch (from root/m4-start.sh as uid=2000 or uid=0):
 *   APK=$(pm path io.github.hypercar | sed 's/^package://')
 *   CLASSPATH="$APK" app_process64 / io.github.hypercar.wired.WiredAudioHelper /data/data/io.github.hypercar/cache/carplay_audio.sock
 */
object WiredAudioHelper {
    private const val DEFAULT_SOCKET = "/data/data/io.github.hypercar/cache/carplay_audio.sock"
    private const val CHUNK_BYTES = 3840 // 960 stereo frames = 20ms at 48kHz PCM16

    @JvmStatic
    fun main(args: Array<String>) {
        val sockPath = args.firstOrNull()?.takeIf { it.isNotBlank() } ?: DEFAULT_SOCKET
        println("[audio-helper] starting uid=${android.os.Process.myUid()} sock=$sockPath")
        Looper.prepareMainLooper()
        val ctx = obtainSystemContext()
        println("[audio-helper] system context ok: pkg=${ctx.packageName}")

        // Push zero-Shizuku Root shell (SpikeShellService + exec) to the app process.
        val shellBridge = startRootShellBridge(ctx)

        File(sockPath).delete()
        val bindSock = LocalSocket(LocalSocket.SOCKET_STREAM)
        bindSock.bind(LocalSocketAddress(sockPath, LocalSocketAddress.Namespace.FILESYSTEM))
        val fd = bindSock.fileDescriptor ?: error("bindSock returned null fd")
        Os.listen(fd, 4)
        val server = LocalServerSocket(fd)
        println("[audio-helper] listening on $sockPath")

        val capture = ShellPlaybackAudio()
        // Pre-warm REMOTE_SUBMIX once before accept() so cold AudioFlinger/AudioPolicy setup
        // doesn't sit on the user's first-playback critical path, then immediately stop to
        // keep the phone speaker normal until a CarPlay client connects.
        run {
            val t0 = android.os.SystemClock.elapsedRealtime()
            val warmOwner = Binder()
            val warmPfd = runCatching { capture.start(ctx, warmOwner, timedMedia = false, eagerRoute = false) }.getOrNull()
            val dt = android.os.SystemClock.elapsedRealtime() - t0
            runCatching { warmPfd?.close() }
            runCatching { capture.stop() }
            println("[audio-helper] warmup REMOTE_SUBMIX ok=${warmPfd != null} in ${dt}ms status=${capture.status}")
        }
        while (true) {
            val client = try {
                server.accept()
            } catch (e: IOException) {
                println("[audio-helper] accept failed: ${e.message}")
                break
            }
            val acceptMs = android.os.SystemClock.elapsedRealtime()
            println("[audio-helper] client connected")
            shellBridge?.tryAttachAsync(ctx)
            val owner = Binder()
            val pfd = capture.start(ctx, owner, timedMedia = false, eagerRoute = true)
            if (pfd == null) {
                println("[audio-helper] ShellPlaybackAudio.start failed: ${capture.status}")
                runCatching { client.close() }
                Thread.sleep(500L)
                continue
            }
            val startDoneMs = android.os.SystemClock.elapsedRealtime()
            println("[audio-helper] capture active in ${startDoneMs - acceptMs}ms: ${capture.status}")
            var chunks = 0L
            try {
                ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                    val out = client.outputStream
                    val buf = ByteArray(CHUNK_BYTES)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        chunks++
                        if (chunks == 1L) {
                            val firstChunkMs = android.os.SystemClock.elapsedRealtime() - startDoneMs
                            println("[audio-helper] first chunk streamed (+${firstChunkMs}ms, ${n}B)")
                        } else if (chunks % 250L == 0L) {
                            println("[audio-helper] streamed chunk #$chunks (${n}B) status=${capture.status}")
                        }
                    }
                }
            } catch (e: Throwable) {
                println("[audio-helper] stream ended: ${e.message}")
            } finally {
                runCatching { capture.stop() }
                runCatching { client.close() }
                println("[audio-helper] capture stopped (phone speaker restored), chunks=$chunks")
            }
        }
        runCatching { capture.stop() }
        runCatching { server.close() }
        runCatching { bindSock.close() }
    }

    private fun obtainSystemContext(): Context {
        val atClass = Class.forName("android.app.ActivityThread")
        val sysMain = atClass.getDeclaredMethod("systemMain").apply { isAccessible = true }
        val at = sysMain.invoke(null) ?: error("ActivityThread.systemMain returned null")
        val getSysCtx = atClass.getDeclaredMethod("getSystemContext").apply { isAccessible = true }
        return getSysCtx.invoke(at) as Context
    }

    private class RootShellBridge(
        private val spikeShell: SpikeShellService,
        private val execStub: WiredRootShell.RootExecStub,
    ) {
        private val token = Binder()

        fun attachOnce(sysCtx: Context): Boolean {
            return try {
                val bundle = Bundle().apply {
                    putBinder(WiredRootShell.EXTRA_SPIKE_SHELL, spikeShell.asBinder())
                    putBinder(WiredRootShell.EXTRA_EXEC, execStub)
                }
                val res = callProviderExternal(
                    authority = WiredRootShell.AUTHORITY,
                    method = WiredRootShell.METHOD_ATTACH,
                    arg = null,
                    extras = bundle,
                )
                val ok = res?.getBoolean("ok", false) == true
                println("[shell-bridge] attach ok=$ok exec=${res?.getBoolean("exec")} spike=${res?.getBoolean("spike")}")
                ok
            } catch (t: Throwable) {
                val cause = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t
                println("[shell-bridge] attach failed: ${cause.javaClass.simpleName}: ${cause.message}")
                false
            }
        }

        private fun callProviderExternal(
            authority: String,
            method: String,
            arg: String?,
            extras: Bundle,
        ): Bundle? {
            val amClass = Class.forName("android.app.ActivityManager")
            val am = amClass.getMethod("getService").invoke(null)
                ?: error("ActivityManager.getService returned null")
            val getExt = am.javaClass.methods.firstOrNull {
                it.name == "getContentProviderExternal" && it.parameterTypes.size == 4
            } ?: error("getContentProviderExternal(4) not found")
            val holder = getExt.invoke(am, authority, 0, token, "*wired-shell*")
                ?: error("getContentProviderExternal returned null for $authority")
            return try {
                val providerField = holder.javaClass.getField("provider")
                val provider = providerField.get(holder)
                    ?: error("ContentProviderHolder.provider is null")
                val callMethod = provider.javaClass.methods.firstOrNull { m ->
                    m.name == "call" && m.parameterTypes.size == 5 &&
                        m.parameterTypes[0].name == "android.content.AttributionSource"
                } ?: error("IContentProvider.call(AttributionSource, ...) not found")
                val attrSrcClass = Class.forName("android.content.AttributionSource")
                val attrCtor = attrSrcClass.getConstructor(Int::class.javaPrimitiveType, String::class.java, String::class.java)
                val pkg = if (android.os.Process.myUid() == 0) "android" else "com.android.shell"
                val attrSrc = attrCtor.newInstance(android.os.Process.myUid(), pkg, null)
                callMethod.invoke(provider, attrSrc, authority, method, arg, extras) as? Bundle
            } finally {
                runCatching {
                    val rm = am.javaClass.methods.firstOrNull {
                        it.name == "removeContentProviderExternalAsUser" && it.parameterTypes.size == 3
                    }
                    rm?.invoke(am, authority, token, 0)
                }
            }
        }

        fun tryAttachAsync(sysCtx: Context) {
            Thread({ attachOnce(sysCtx) }, "wired-shell-attach").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun startRootShellBridge(sysCtx: Context): RootShellBridge? {
        return try {
            val appCtx = sysCtx.createPackageContext("io.github.hypercar", Context.CONTEXT_IGNORE_SECURITY)
            val appUid = appCtx.applicationInfo.uid
            val spike = SpikeShellService(appCtx).apply {
                disableIdleRetirement = true
            }
            val exec = WiredRootShell.RootExecStub(appUid)
            val bridge = RootShellBridge(spike, exec)
            println("[shell-bridge] initialized for io.github.hypercar uid=$appUid")
            Thread({
                for (attempt in 1..15) {
                    if (bridge.attachOnce(sysCtx)) return@Thread
                    Thread.sleep(1_000L)
                }
            }, "wired-shell-init").apply {
                isDaemon = true
                start()
            }
            bridge
        } catch (t: Throwable) {
            println("[shell-bridge] init failed (audio unaffected): ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }
}
