package io.github.hypercar.wired

import android.os.SystemClock
import io.github.hypercar.core.RustCoreBridge
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.sin

/**
 * Zero-Shizuku 48kHz stereo PCM test chime for verifying CarPlay speaker output.
 * Plays a soft triad beep (440 / 554 / 659 Hz at -18 dBFS) every 1.5s with silence between.
 */
class WiredTestTone(
    private val sampleRate: Int = 48_000,
    private val channels: Int = 2,
    private val log: (String) -> Unit,
) {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        thread = Thread(::loop, "hypercar-wired-tone").apply {
            isDaemon = true
            start()
        }
        log("test tone started (${sampleRate}Hz ${channels}ch PCM chime every 1.5s)")
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        thread?.interrupt()
        thread = null
        log("test tone stopped")
    }

    private fun loop() {
        val framesPerChunk = 960 // 20ms at 48kHz
        val chunkMs = (framesPerChunk * 1000L) / sampleRate
        val buf = ShortArray(framesPerChunk * channels)
        val freqs = doubleArrayOf(440.0, 554.37, 659.25)
        val amp = 4096.0 // ~ -18 dBFS (safe cabin volume)
        var frameIdx = 0L
        var phase = 0.0
        var nextDeadline = SystemClock.elapsedRealtime()
        var pushedChunks = 0L

        while (running.get()) {
            val cycleFrame = frameIdx % (sampleRate * 3L / 2L) // 1.5s cycle
            val noteIndex = when {
                cycleFrame < 7_200L -> 0      // 0..150ms
                cycleFrame < 14_400L -> 1     // 150..300ms
                cycleFrame < 21_600L -> 2     // 300..450ms
                else -> -1                    // silence 450..1500ms
            }
            for (i in 0 until framesPerChunk) {
                val sample = if (noteIndex >= 0) {
                    phase += 2.0 * PI * freqs[noteIndex] / sampleRate
                    if (phase >= 2.0 * PI) phase -= 2.0 * PI
                    (sin(phase) * amp).toInt().toShort()
                } else {
                    phase = 0.0
                    0
                }
                val off = i * channels
                buf[off] = sample
                if (channels > 1) buf[off + 1] = sample
                frameIdx++
            }
            try {
                RustCoreBridge.nativePushAudioPcm(buf, sampleRate, channels, SystemClock.elapsedRealtimeNanos())
                pushedChunks++
                if (pushedChunks == 1L || pushedChunks % 250L == 0L) {
                    log("pushed PCM48 tone chunk #$pushedChunks")
                }
            } catch (_: Throwable) {
                break
            }
            nextDeadline += chunkMs
            val waitMs = nextDeadline - SystemClock.elapsedRealtime()
            if (waitMs > 0) {
                try {
                    Thread.sleep(waitMs)
                } catch (_: InterruptedException) {
                    break
                }
            } else if (waitMs < -200) {
                nextDeadline = SystemClock.elapsedRealtime()
            }
        }
    }
}
