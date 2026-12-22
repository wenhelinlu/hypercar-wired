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

    private fun nowMillis(): Long = System.nanoTime() / 1_000_000L

    private fun ioLoop() {
        while (!closed.get() && bridge.isConnected) {
            val rx = bridge.pollIap2Rx(50L)
            synchronized(engineLock) {
                val now = nowMillis()
                if (rx != null && rx.isNotEmpty()) {
                    engine.feed(rx, now)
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

    private fun flushEngineOutputLocked() {
        val out = engine.takeOutput()
        if (out.isNotEmpty()) {
            if (!bridge.sendIap2Tx(out)) {
                deadReason = bridge.closeReason ?: "usb IAP2_TX write failed"
                closed.set(true)
            }
        }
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
    }
}
