package io.github.hypercar.wired

import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.Uri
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
        while (true) {
            val client = try {
                server.accept()
            } catch (e: IOException) {
                println("[audio-helper] accept failed: ${e.message}")
                break
            }
            println("[audio-helper] client connected")
            shellBridge?.tryAttachAsync(ctx)
            val owner = Binder()
            val pfd = capture.start(ctx, owner, timedMedia = false)
            if (pfd == null) {
                println("[audio-helper] ShellPlaybackAudio.start failed: ${capture.status}")
                runCatching { client.close() }
                Thread.sleep(500L)
                continue
            }
            println("[audio-helper] capture active: ${capture.status}")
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
                        if (chunks == 1L || chunks % 250L == 0L) {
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
        private val uri = Uri.parse("content://${WiredRootShell.AUTHORITY}")

        fun attachOnce(sysCtx: Context): Boolean {
            return try {
                val bundle = Bundle().apply {
                    putBinder(WiredRootShell.EXTRA_SPIKE_SHELL, spikeShell.asBinder())
                    putBinder(WiredRootShell.EXTRA_EXEC, execStub)
                }
                val res = sysCtx.contentResolver.call(uri, WiredRootShell.METHOD_ATTACH, null, bundle)
                val ok = res?.getBoolean("ok", false) == true
                println("[shell-bridge] attach ok=$ok exec=${res?.getBoolean("exec")} spike=${res?.getBoolean("spike")}")
                ok
            } catch (t: Throwable) {
                println("[shell-bridge] attach failed: ${t.javaClass.simpleName}: ${t.message}")
                false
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
