# Wired USB CarPlay Adapter Plan (`hypercar-wired`)

This fork (`feat/wired-usb` branch) stays a **thin adapter** over upstream [fw867/hypercar](https://github.com/fw867/hypercar).
All Root / Kernel Gadget / USB Role Switch logic lives in the companion repo `D:\Work\AndroidStudioProjects\carplay-usb-bridge`.

## Minimal Touchpoints in `hypercar-wired`

1. **`app/src/main/java/io/github/hypercar/iap2/UsbIap2LinkChannel.kt`** *(new)*
   - Implements existing `Iap2LinkChannel` (`Iap2SenderSession.kt`).
   - Exchanges framed `IAP2_RX` (`0x02`) / `IAP2_TX` (`0x82`) packets with `carplay-usbd` over Unix Domain Socket.
2. **`app/src/main/java/io/github/hypercar/iap2/Iap2SenderSession.kt`** *(minimal branch)*
   - Add wired mode flag: skip `0x5702`/`0x5703` Wi-Fi credential exchange, enable `0x4300` wired group 0 (`Iap2Messages.kt`), keep `Mfi3AccessoryVerifier` unchanged.
3. **`app/src/main/java/io/github/hypercar/net/UsbSocketProvider.kt`** *(new)*
   - Implements `RustCoreBridge.SocketProvider`.
   - Requests `SO_BINDTODEVICE`-bound TCP/UDP FDs from `carplay-usbd` via `SCM_RIGHTS` (`OPEN_TCP_FD` / `OPEN_UDP_FD` / `BIND_TIMING_FD`).
   - Reuses existing IPv6 link-local `fe80::%iface` handling (`EndpointScope.kt`, `rust-core/src/rtsp_uri.rs`).
4. **Rust Core (`rust-core/src/airplay.rs`, `rust-core/src/engine.rs`)**
   - No protocol rewrite planned; verify whether the target car keeps iAP2 solely on USB bulk vs RTSP `iAPSendMessage` (`rust-core/src/wifi_iap2.rs`).

## IPC Contract

See `carplay-usb-bridge/docs/PROTOCOL-IPC.md`.
