package io.github.hypercar.iap2

import io.github.hypercar.net.UsbBridgeClient
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * [Iap2LinkChannel] implementation over wired USB bulk iAP2 bridged by `carplay-usbd`.
 *
 * Reuses HyperCar's existing [Iap2LinkEngine] (`SYN`/`SYN|ACK`, seq/ack, CSM framing) while
 * moving raw link bytes across [UsbBridgeClient] (`IAP2_RX` 0x02 / `IAP2_TX` 0x82).
 */
class UsbIap2LinkChannel(
    private val bridge: UsbBridgeClient,
    private val log: (String) -> Unit = {},
) : Iap2LinkChannel {

    private val engineLock = Any()
    private val engine = Iap2LinkEngine(reliableTransport = true)
    private val controlQueue = LinkedBlockingQueue<ByteArray>()
    private val fileTransferQueue = LinkedBlockingQueue<Iap2LinkEngine.Event.FileTransfer>()
    private val closed = AtomicBoolean(false)
    private val worker: Thread

    @Volatile private var deadReason: String? = null

    private val markerSent = AtomicBoolean(false)
    private val markerEchoed = AtomicBoolean(false)
    private val pendingPostMarkerTx = ArrayDeque<ByteArray>()

    init {
        synchronized(engineLock) {
            engine.start(nowMillis())
            flushEngineOutputLocked()
        }
        worker = Thread(::ioLoop, "carplay-usb-iap2").apply {
            isDaemon = true
            start()
        }
    }

    private fun hexPreview(bytes: ByteArray, limit: Int = 40): String {
        val n = minOf(bytes.size, limit)
        val sb = StringBuilder(n * 3)
        for (i in 0 until n) {
            if (i > 0) sb.append(' ')
            sb.append(String.format("%02x", bytes[i].toInt() and 0xFF))
        }
        if (bytes.size > limit) sb.append(" ...")
        return sb.toString()
    }

    private fun startsWithMarker(bytes: ByteArray): Boolean =
        bytes.size >= IAP2_DETECT_MARKER.size &&
            IAP2_DETECT_MARKER.indices.all { bytes[it] == IAP2_DETECT_MARKER[it] }

    private fun nowMillis(): Long = System.nanoTime() / 1_000_000L

    private fun ioLoop() {
        val postMarkerDeadline = nowMillis() + 600L
        while (!closed.get() && bridge.isConnected) {
            val rx = bridge.pollIap2Rx(50L)
            synchronized(engineLock) {
                val now = nowMillis()
                if (rx != null && rx.isNotEmpty()) {
                    log("usb-iap2 RX (${rx.size}B): ${hexPreview(rx)}")
                    if (startsWithMarker(rx) && markerEchoed.compareAndSet(false, true)) {
                        flushPendingPostMarkerLocked()
                    }
                    engine.feed(rx, now)
                }
                if (markerSent.get() && !markerEchoed.get() && now >= postMarkerDeadline) {
                    markerEchoed.set(true)
                    log("usb-iap2 marker echo wait elapsed; flushing SYN")
                    flushPendingPostMarkerLocked()
                }
                engine.advanceTime(now)
                flushEngineOutputLocked()
                drainEngineEventsLocked()
                if (engine.isDead) {
                    closed.set(true)
                    return
                }
            }
        }
        if (deadReason == null) {
            deadReason = bridge.closeReason ?: "usb bridge disconnected"
        }
        closed.set(true)
    }

    private fun sendRawTxLocked(bytes: ByteArray) {
        log("usb-iap2 TX (${bytes.size}B): ${hexPreview(bytes)}")
        if (!bridge.sendIap2Tx(bytes)) {
            deadReason = bridge.closeReason ?: "usb IAP2_TX write failed"
            closed.set(true)
        }
    }

    private fun flushPendingPostMarkerLocked() {
        while (pendingPostMarkerTx.isNotEmpty()) {
            sendRawTxLocked(pendingPostMarkerTx.removeFirst())
            if (closed.get()) return
        }
    }

    private fun flushEngineOutputLocked() {
        val out = engine.takeOutput()
        if (out.isEmpty()) return
        // USB Bulk is message-framed: send FF 55 02 00 EE 10 alone first, then SYN after echo.
        if (!markerSent.get() && startsWithMarker(out) && out.size > IAP2_DETECT_MARKER.size) {
            markerSent.set(true)
            sendRawTxLocked(out.copyOfRange(0, IAP2_DETECT_MARKER.size))
            pendingPostMarkerTx.addLast(out.copyOfRange(IAP2_DETECT_MARKER.size, out.size))
            return
        }
        if (markerSent.get() && !markerEchoed.get()) {
            pendingPostMarkerTx.addLast(out)
            return
        }
        sendRawTxLocked(out)
    }

    private fun drainEngineEventsLocked() {
        while (true) {
            when (val ev = engine.pollEvent() ?: return) {
                is Iap2LinkEngine.Event.Control -> controlQueue.offer(ev.bytes)
                is Iap2LinkEngine.Event.FileTransfer -> fileTransferQueue.offer(ev)
                is Iap2LinkEngine.Event.Dead -> {
                    deadReason = ev.reason ?: "iAP2 link dead"
                    log("usb-iap2 link dead: $deadReason")
                    closed.set(true)
                    return
                }
            }
        }
    }

    override fun awaitReady(timeoutMillis: Long): Boolean {
        val deadline = nowMillis() + timeoutMillis
        while (!closed.get() && nowMillis() < deadline) {
            val state = synchronized(engineLock) { engine.state }
            if (state == Iap2LinkEngine.State.NORMAL) return true
            if (state == Iap2LinkEngine.State.DEAD) return false
            try {
                Thread.sleep(20L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return synchronized(engineLock) { engine.state == Iap2LinkEngine.State.NORMAL }
    }

    override fun peerMaxControlPayload(): Int? = synchronized(engineLock) {
        engine.peerSynchronization?.maxLength?.let { (it - LINK_FRAME_OVERHEAD).coerceAtLeast(0) }
    }

    override fun sendControl(bytes: ByteArray, awaitAck: Boolean): Boolean {
        if (closed.get()) return false
        synchronized(engineLock) {
            val ok = engine.sendControl(bytes, nowMillis(), awaitAck)
            flushEngineOutputLocked()
            return ok
        }
    }

    override fun recvControl(timeoutMillis: Long): ByteArray? =
        controlQueue.poll(timeoutMillis, TimeUnit.MILLISECONDS)

    override fun recvFileTransfer(): Iap2LinkEngine.Event.FileTransfer? =
        fileTransferQueue.poll()

    override val isAlive: Boolean
        get() = !closed.get() && bridge.isConnected && synchronized(engineLock) { !engine.isDead }

    override val closeReason: String?
        get() = deadReason ?: bridge.closeReason

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            worker.interrupt()
        }
    }

    private companion object {
        // 9-byte iAP2 link packet header + 1-byte payload checksum
        const val LINK_FRAME_OVERHEAD = 10
        val IAP2_DETECT_MARKER = byteArrayOf(0xFF.toByte(), 0x55, 0x02, 0x00, 0xEE.toByte(), 0x10)
    }
}
