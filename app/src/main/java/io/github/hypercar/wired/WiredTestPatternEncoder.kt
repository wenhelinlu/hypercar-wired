package io.github.hypercar.wired

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.view.Surface
import io.github.hypercar.core.RustCoreBridge
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Zero-permission, zero-Shizuku H.264 test card encoder for M5 wired CarPlay bring-up.
 *
 * Uses `MediaCodec` (`video/avc`) with an input [Surface] drawn via [Canvas] at ~30 fps,
 * prepending cached SPS/PPS before every IDR frame, and visualizing live HID touch events
 * returned by the car head unit.
 */
class WiredTestPatternEncoder(
    width: Int = 800,
    height: Int = 456,
    private val fps: Int = 30,
    private val log: (String) -> Unit = {},
) {
    // H.264 encoders require even dimensions.
    val width: Int = width and 1.inv()
    val height: Int = height and 1.inv()

    private val running = AtomicBoolean(false)
    private var codec: MediaCodec? = null
    private var surface: Surface? = null
    private var renderThread: Thread? = null
    private var drainThread: Thread? = null
    @Volatile private var spsPps: ByteArray? = null
    @Volatile private var touchX = -1f
    @Volatile private var touchY = -1f
    @Volatile private var touchAction = -1

    fun updateTouch(x: Float, y: Float, action: Int) {
        touchX = x
        touchY = y
        touchAction = action
    }

    fun requestKeyFrame() {
        try {
            val b = Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }
            codec?.setParameters(b)
        } catch (_: Throwable) {
        }
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 2_500_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
                setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel31)
                setInteger(MediaFormat.KEY_LATENCY, 0)
                setInteger(MediaFormat.KEY_PRIORITY, 0)
            }
            val mc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            mc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = mc.createInputSurface()
            mc.start()
            codec = mc
            surface = inputSurface
            log("test pattern encoder started (${width}x${height}@${fps}fps)")

            drainThread = Thread(::drainLoop, "wired-h264-drain").apply {
                isDaemon = true
                start()
            }
            renderThread = Thread(::renderLoop, "wired-h264-render").apply {
                isDaemon = true
                start()
            }
        } catch (t: Throwable) {
            log("test pattern encoder start failed: ${t.message}")
            stop()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        val rt = renderThread
        val dt = drainThread
        renderThread = null
        drainThread = null
        rt?.interrupt()
        dt?.interrupt()
        // Wait for render/drain loops to exit before tearing down native MediaCodec/Surface
        // to avoid native use-after-free crashes when stopping test-card mode.
        runCatching { rt?.join(500L) }
        runCatching { dt?.join(500L) }
        try {
            codec?.stop()
        } catch (_: Throwable) {
        }
        try {
            codec?.release()
        } catch (_: Throwable) {
        }
        try {
            surface?.release()
        } catch (_: Throwable) {
        }
        codec = null
        surface = null
        spsPps = null
    }

    private fun renderLoop() {
        val frameMs = (1000L / fps).coerceAtLeast(16L)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            isSubpixelText = true
        }
        val barColors = intArrayOf(
            Color.rgb(0x2E, 0x86, 0xDE),
            Color.rgb(0x10, 0xAC, 0x84),
            Color.rgb(0xF3, 0x9C, 0x12),
            Color.rgb(0xEE, 0x52, 0x53),
        )
        val labels = arrayOf("Nav", "Music", "Phone", "CarPlay")
        var frameIdx = 0L

        while (running.get()) {
            val s = surface ?: break
            val t0 = System.currentTimeMillis()
            try {
                val canvas: Canvas = s.lockCanvas(null)
                try {
                    drawFrame(canvas, bgPaint, textPaint, barColors, labels, frameIdx++)
                } finally {
                    s.unlockCanvasAndPost(canvas)
                }
            } catch (_: Throwable) {
                if (!running.get()) break
            }
            val elapsed = System.currentTimeMillis() - t0
            val wait = frameMs - elapsed
            if (wait > 0) {
                try {
                    Thread.sleep(wait)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
    }

    private fun drawFrame(
        c: Canvas,
        p: Paint,
        tp: Paint,
        colors: IntArray,
        labels: Array<String>,
        frameIdx: Long,
    ) {
        // Dark slate background
        c.drawColor(Color.rgb(0x10, 0x16, 0x22))

        // Top accent bar
        p.style = Paint.Style.FILL
        p.color = Color.rgb(0x1E, 0x90, 0xFF)
        c.drawRect(0f, 0f, width.toFloat(), 6f, p)

        // Header title
        tp.textSize = 34f
        tp.color = Color.WHITE
        c.drawText("Wired CarPlay OK  ·  Redmi K90 Pro Max", 32f, 64f, tp)

        tp.textSize = 22f
        tp.color = Color.rgb(0x9A, 0xB0, 0xCC)
        c.drawText("2016 Peugeot 308 RCC  |  ${width}x${height}@${fps}fps  |  Frame #$frameIdx", 32f, 102f, tp)

        // 4 interactive-style color cards
        val pad = 32f
        val gap = 20f
        val cardW = (width - pad * 2 - gap * 3) / 4f
        val cardTop = 140f
        val cardH = 175f
        for (i in 0 until 4) {
            val left = pad + i * (cardW + gap)
            p.color = colors[i]
            c.drawRoundRect(RectF(left, cardTop, left + cardW, cardTop + cardH), 22f, 22f, p)
            tp.color = Color.WHITE
            tp.textSize = 26f
            c.drawText(labels[i], left + 20f, cardTop + 102f, tp)
        }

        // Animated progress bar (confirms live smooth 30fps stream)
        val barTop = 355f
        val barH = 18f
        p.color = Color.rgb(0x2A, 0x35, 0x4A)
        c.drawRoundRect(RectF(pad, barTop, width - pad, barTop + barH), 9f, 9f, p)
        val frac = ((frameIdx % (fps * 3L)).toFloat()) / (fps * 3L)
        val knobW = (width - pad * 2) * 0.25f
        val knobX = pad + ((width - pad * 2) - knobW) * frac
        p.color = Color.rgb(0x38, 0xD9, 0xA9)
        c.drawRoundRect(RectF(knobX, barTop, knobX + knobW, barTop + barH), 9f, 9f, p)

        // Touch status footer
        val tx = touchX
        val ty = touchY
        tp.textSize = 20f
        tp.color = Color.rgb(0xCE, 0xDA, 0xEA)
        val touchMsg = if (tx >= 0 && ty >= 0) {
            "Last touch: (${tx.toInt()}, ${ty.toInt()}) action=$touchAction"
        } else {
            "Tap anywhere on screen to test HID touch..."
        }
        c.drawText(touchMsg, pad, height - 30f, tp)

        // Crosshair at last touch position
        if (tx >= 0 && ty >= 0) {
            p.color = Color.argb(210, 0xFF, 0x47, 0x57)
            c.drawCircle(tx, ty, 22f, p)
            p.color = Color.WHITE
            c.drawCircle(tx, ty, 6f, p)
        }
    }

    private fun drainLoop() {
        val info = MediaCodec.BufferInfo()
        var pushed = 0L
        while (running.get()) {
            val mc = codec ?: break
            val idx = try {
                mc.dequeueOutputBuffer(info, 50_000L)
            } catch (_: Throwable) {
                break
            }
            if (idx >= 0) {
                try {
                    val buf = mc.getOutputBuffer(idx)
                    if (buf != null && info.size > 0) {
                        val raw = ByteArray(info.size)
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        buf.get(raw)

                        val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        val isKey = (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                        if (isConfig) {
                            spsPps = raw
                            log("cached H.264 SPS/PPS (${raw.size}B)")
                        } else {
                            val payload = if (isKey) {
                                val cfg = spsPps
                                if (cfg != null) {
                                    ByteArrayOutputStream(cfg.size + raw.size).apply {
                                        write(cfg)
                                        write(raw)
                                    }.toByteArray()
                                } else raw
                            } else raw
                            RustCoreBridge.nativePushVideoFrame(payload, info.presentationTimeUs)
                            pushed++
                            if (pushed == 1L || pushed % 90L == 0L) {
                                log("pushed H.264 frame #$pushed (${payload.size}B key=$isKey)")
                            }
                        }
                    }
                } finally {
                    try {
                        mc.releaseOutputBuffer(idx, false)
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }
}
