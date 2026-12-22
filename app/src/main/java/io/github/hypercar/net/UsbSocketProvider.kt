package io.github.hypercar.net

import io.github.hypercar.core.RustCoreBridge

/**
 * [RustCoreBridge.SocketProvider] backed by `carplay-usbd` (`SO_BINDTODEVICE` + `SCM_RIGHTS`).
 *
 * Keeps AirPlay RTSP/video/audio/timing sockets pinned to the car head unit's USB CDC NCM
 * interface without disrupting cellular or Wi-Fi traffic.
 */
class UsbSocketProvider(
    private val client: UsbBridgeClient,
) : RustCoreBridge.SocketProvider {

    override fun openTcpFd(host: String, port: Int, timeoutMs: Int): Int {
        val scoped = EndpointScope.onNetwork(host, client.state.ncmIfname.ifBlank { null })
        return client.openTcpFd(scoped, port, timeoutMs)
    }

    override fun openUdpFd(host: String, port: Int): Int {
        val scoped = EndpointScope.onNetwork(host, client.state.ncmIfname.ifBlank { null })
        return client.openUdpFd(scoped, port)
    }

    override fun bindTimingFd(fd: Int): Boolean = client.bindTimingFd(fd)
}
