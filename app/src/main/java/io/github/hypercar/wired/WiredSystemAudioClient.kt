package io.github.hypercar.wired

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.SystemClock
import io.github.hypercar.core.RustCoreBridge
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Connects to [WiredAudioHelper]'s Unix socket and feeds raw 48kHz stereo PCM16 LE
 * frames into [RustCoreBridge.nativePushAudioPcm].
 */
class WiredSystemAudioClient(
    private val socketPath: String = DEFAULT_SOCKET_PATH,
    private val log: (String) -> Unit,
) {
    private val running = AtomicBoolean(false)
    @Volatile private var socket: LocalSocket? = null
    private var thread: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        thread = Thread(::loop, "hypercar-wired-sysaudio").apply {
            isDaemon = true
            start()
        }
        log("system audio client started (sock=$socketPath)")
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { socket?.close() }
        socket = null
        thread?.interrupt()
        thread = null
        log("system audio client stopped")
    }

    private fun loop() {
        val raw = ByteArray(CHUNK_BYTES)
        val shorts = ShortArray(CHUNK_BYTES / 2)
        val shortBuf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var chunks = 0L
        var peak = 0
        var loggedAudible = false
        val loopStartMs = SystemClock.elapsedRealtime()

        while (running.get()) {
            val local = LocalSocket(LocalSocket.SOCKET_STREAM)
            try {
                local.connect(LocalSocketAddress(socketPath, LocalSocketAddress.Namespace.FILESYSTEM))
                socket = local
                val connectMs = SystemClock.elapsedRealtime() - loopStartMs
                log("system audio connected to $socketPath (+${connectMs}ms)")
                val input = local.inputStream
                while (running.get()) {
                    readFully(input, raw)
                    shortBuf.clear()
                    shortBuf.get(shorts)
                    var chunkPeak = 0
                    for (s in shorts) {
                        val a = abs(s.toInt())
                        if (a > chunkPeak) chunkPeak = a
                    }
                    if (chunkPeak > peak) peak = chunkPeak
                    RustCoreBridge.nativePushAudioPcm(
                        shorts,
                        SAMPLE_RATE,
                        CHANNELS,
                        SystemClock.elapsedRealtimeNanos(),
                    )
                    chunks++
                    if (!loggedAudible && chunkPeak > 50) {
                        loggedAudible = true
                        log("first audible sysaudio PCM chunk #$chunks peak=$chunkPeak (+${SystemClock.elapsedRealtime() - loopStartMs}ms)")
                    }
                    if (chunks == 1L || chunks % 250L == 0L) {
                        log("pushed sysaudio PCM48 chunk #$chunks peak=$peak (+${SystemClock.elapsedRealtime() - loopStartMs}ms)")
                        peak = 0
                    }
                }
            } catch (e: Throwable) {
                if (running.get()) {
                    log("system audio reconnect ($socketPath): ${e.message}")
                    try {
                        Thread.sleep(500L)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            } finally {
                runCatching { local.close() }
                if (socket === local) socket = null
            }
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) throw EOFException("audio helper closed stream")
            off += n
        }
    }

    companion object {
        const val DEFAULT_SOCKET_PATH = "/data/data/io.github.hypercar/cache/carplay_audio.sock"
        private const val SAMPLE_RATE = 48_000
        private const val CHANNELS = 2
        private const val CHUNK_BYTES = 3840 // 960 stereo frames = 20ms
    }
}
