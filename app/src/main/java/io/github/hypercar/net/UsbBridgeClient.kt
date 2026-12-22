package io.github.hypercar.net

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.ParcelFileDescriptor
import org.json.JSONObject
import java.io.Closeable
import java.io.EOFException
import java.io.FileDescriptor
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Framed Unix Domain Socket client for `carplay-usbd` (`carplay-usb-bridge/docs/PROTOCOL-IPC.md`).
 *
 * Frame format: `type: u8 | len: u32 LE | payload: [u8; len]` (max payload 65536 bytes).
 * Supports `SCM_RIGHTS` FD passing natively via Android [LocalSocket].
 */
class UsbBridgeClient(
    private val socketPath: String = DEFAULT_SOCKET_PATH,
    private val log: (String) -> Unit = {},
) : Closeable {

    data class StateSnapshot(
        val state: String = "idle",
        val detail: String = "",
        val ncmIfname: String = "",
        val carIpv6: String = "",
        val iap2Ready: Boolean = false,
    )

    private data class FdReply(val status: Int, val fd: Int)

    private val closed = AtomicBoolean(false)
    private val writeLock = Any()
    private val fdLock = Any()
    private val fdReplies = LinkedBlockingQueue<FdReply>()
    private val iap2RxQueue = LinkedBlockingQueue<ByteArray>()

    @Volatile private var socket: LocalSocket? = null
    @Volatile private var input: InputStream? = null
    @Volatile private var output: OutputStream? = null
    @Volatile private var readerThread: Thread? = null

    @Volatile var state: StateSnapshot = StateSnapshot()
        private set
    @Volatile var closeReason: String? = null
        private set

    @Volatile var onState: (StateSnapshot) -> Unit = {}
    @Volatile var onEp0VendorEvent: (String) -> Unit = {}

    val isConnected: Boolean
        get() = !closed.get() && socket?.isConnected == true

    fun connect(observeOnly: Boolean = false) {
        if (isConnected) return
        val local = LocalSocket(LocalSocket.SOCKET_STREAM)
        local.connect(LocalSocketAddress(socketPath, LocalSocketAddress.Namespace.FILESYSTEM))
        socket = local
        input = local.inputStream
        output = local.outputStream
        closed.set(false)
        closeReason = null

        readerThread = Thread({ readLoop(local) }, "carplay-usbd-rx").apply {
            isDaemon = true
            start()
        }

        val startJson = JSONObject().put("observe_only", observeOnly).toString()
        sendFrame(MSG_START_SESSION, startJson.toByteArray(Charsets.UTF_8))
    }

    fun stopSession() {
        try {
            sendFrame(MSG_STOP_SESSION, ByteArray(0))
        } catch (_: IOException) {
            // Best-effort shutdown command
        }
    }

    fun sendIap2Tx(bytes: ByteArray): Boolean = try {
        sendFrame(MSG_IAP2_TX, bytes)
        true
    } catch (e: IOException) {
        log("usb-bridge IAP2_TX failed: ${e.message}")
        false
    }

    fun pollIap2Rx(timeoutMillis: Long): ByteArray? =
        iap2RxQueue.poll(timeoutMillis, TimeUnit.MILLISECONDS)

    /** Opens a TCP socket bound to the car CDC NCM interface via `carplay-usbd` (`SCM_RIGHTS`). */
    fun openTcpFd(host: String, port: Int, timeoutMs: Int): Int {
        val json = JSONObject()
            .put("host", host)
            .put("port", port)
            .put("timeout_ms", timeoutMs)
            .toString()
        val reply = requestFd(MSG_OPEN_TCP_FD, json.toByteArray(Charsets.UTF_8), null, (timeoutMs + 2000).toLong())
        return if (reply != null && reply.status == 0) reply.fd else -1
    }

    /** Opens a UDP socket bound to the car CDC NCM interface via `carplay-usbd` (`SCM_RIGHTS`). */
    fun openUdpFd(host: String, port: Int): Int {
        val json = JSONObject()
            .put("host", host)
            .put("port", port)
            .toString()
        val reply = requestFd(MSG_OPEN_UDP_FD, json.toByteArray(Charsets.UTF_8), null, 5000L)
        return if (reply != null && reply.status == 0) reply.fd else -1
    }

    /** Binds an existing native UDP FD to the car CDC NCM interface via `SO_BINDTODEVICE`. */
    fun bindTimingFd(fd: Int): Boolean {
        val dup = try {
            ParcelFileDescriptor.fromFd(fd)
        } catch (e: IOException) {
            log("usb-bridge bindTimingFd dup failed: ${e.message}")
            return false
        }
        return dup.use { pfd ->
            val reply = requestFd(MSG_BIND_TIMING_FD, ByteArray(0), arrayOf(pfd.fileDescriptor), 5000L)
            reply != null && reply.status == 0
        }
    }

    private fun requestFd(
        type: Int,
        payload: ByteArray,
        fds: Array<FileDescriptor>?,
        timeoutMillis: Long,
    ): FdReply? = synchronized(fdLock) {
        fdReplies.clear()
        try {
            sendFrame(type, payload, fds)
            fdReplies.poll(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (e: IOException) {
            log("usb-bridge fd request 0x${type.toString(16)} failed: ${e.message}")
            null
        }
    }

    private fun sendFrame(type: Int, payload: ByteArray, fds: Array<FileDescriptor>? = null) {
        require(payload.size <= MAX_PAYLOAD_LEN) { "IPC payload too large: ${payload.size}" }
        val local = socket ?: throw IOException("usb-bridge socket not connected")
        val out = output ?: throw IOException("usb-bridge output stream closed")
        val frame = ByteBuffer.allocate(5 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        frame.put(type.toByte())
        frame.putInt(payload.size)
        frame.put(payload)
        synchronized(writeLock) {
            if (fds != null) {
                local.setFileDescriptorsForSend(fds)
            }
            out.write(frame.array())
            out.flush()
            if (fds != null) {
                local.setFileDescriptorsForSend(null)
            }
        }
    }

    private fun readLoop(local: LocalSocket) {
        val inp = local.inputStream
        try {
            while (!closed.get()) {
                val attachedFds = ArrayList<FileDescriptor>(1)
                val hdr = readExact(local, inp, 5, attachedFds)
                val type = hdr[0].toInt() and 0xFF
                val len = ByteBuffer.wrap(hdr, 1, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (len < 0 || len > MAX_PAYLOAD_LEN) {
                    closeAncillary(attachedFds)
                    throw IOException("invalid IPC frame length: $len")
                }
                val payload = if (len > 0) readExact(local, inp, len, attachedFds) else ByteArray(0)
                when (type) {
                    MSG_STATE_EVENT -> {
                        closeAncillary(attachedFds)
                        val json = JSONObject(String(payload, Charsets.UTF_8))
                        val snap = StateSnapshot(
                            state = json.optString("state", "idle"),
                            detail = json.optString("detail", ""),
                            ncmIfname = json.optString("ncm_ifname", ""),
                            carIpv6 = json.optString("car_ipv6", ""),
                            iap2Ready = json.optBoolean("iap2_ready", false),
                        )
                        state = snap
                        onState(snap)
                    }
                    MSG_IAP2_RX -> {
                        closeAncillary(attachedFds)
                        iap2RxQueue.offer(payload)
                    }
                    MSG_EP0_VENDOR_EVENT -> {
                        closeAncillary(attachedFds)
                        onEp0VendorEvent(String(payload, Charsets.UTF_8))
                    }
                    MSG_FD_REPLY -> {
                        val status = if (payload.isNotEmpty()) payload[0].toInt() and 0xFF else 1
                        val fd = if (status == 0 && attachedFds.isNotEmpty()) {
                            // Adopt & detach ownership so RustCoreBridge receives a valid raw Linux FD.
                            val adopted = ParcelFileDescriptor.dup(attachedFds[0])
                            closeAncillary(attachedFds)
                            adopted.detachFd()
                        } else {
                            closeAncillary(attachedFds)
                            -1
                        }
                        fdReplies.offer(FdReply(status, fd))
                    }
                    MSG_PONG -> closeAncillary(attachedFds)
                    else -> closeAncillary(attachedFds)
                }
            }
        } catch (e: IOException) {
            if (!closed.get()) {
                closeReason = e.message ?: e.javaClass.simpleName
                log("usb-bridge read loop ended: $closeReason")
            }
        } finally {
            close()
        }
    }

    private fun readExact(
        local: LocalSocket,
        inp: InputStream,
        count: Int,
        collectedFds: MutableList<FileDescriptor>,
    ): ByteArray {
        val buf = ByteArray(count)
        var off = 0
        while (off < count) {
            val n = inp.read(buf, off, count - off)
            if (n < 0) throw EOFException("EOF reading IPC frame")
            local.ancillaryFileDescriptors?.let { fds ->
                collectedFds.addAll(fds)
            }
            off += n
        }
        return buf
    }

    private fun closeAncillary(fds: List<FileDescriptor>) {
        fds.forEach { fd ->
            try {
                ParcelFileDescriptor.dup(fd).close()
            } catch (_: IOException) {
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            socket?.close()
        } catch (_: IOException) {
        }
        socket = null
        input = null
        output = null
        fdReplies.offer(FdReply(1, -1))
    }

    companion object {
        const val DEFAULT_SOCKET_PATH = "/dev/socket/carplay_usb.sock"
        const val MAX_PAYLOAD_LEN = 65_536

        // Bridge -> Client
        const val MSG_STATE_EVENT = 0x01
        const val MSG_IAP2_RX = 0x02
        const val MSG_EP0_VENDOR_EVENT = 0x03
        const val MSG_FD_REPLY = 0x11
        const val MSG_PONG = 0x7F

        // Client -> Bridge
        const val MSG_START_SESSION = 0x80
        const val MSG_STOP_SESSION = 0x81
        const val MSG_IAP2_TX = 0x82
        const val MSG_OPEN_TCP_FD = 0x90
        const val MSG_OPEN_UDP_FD = 0x91
        const val MSG_BIND_TIMING_FD = 0x92
        const val MSG_PING = 0xFE
    }
}
