package io.github.hypercar.wired

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.hypercar.net.UsbBridgeClient

/**
 * DUMP-permission receiver (`adb shell`) for M4 wired USB CarPlay bring-up.
 *
 * Start: `adb shell am broadcast -a io.github.hypercar.START_WIRED_USB --ez observe_only false`
 * Stop:  `adb shell am broadcast -a io.github.hypercar.STOP_WIRED_USB`
 */
class WiredUsbReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_START -> {
                val socketPath = intent.getStringExtra("socket_path")
                    ?: UsbBridgeClient.DEFAULT_SOCKET_PATH
                val observeOnly = intent.getBooleanExtra("observe_only", false)
                val profileId = intent.getStringExtra("profile") ?: "generic"
                WiredUsbController.start(
                    context = context,
                    socketPath = socketPath,
                    observeOnly = observeOnly,
                    profileId = profileId,
                )
            }
            ACTION_STOP -> WiredUsbController.stop()
        }
    }

    companion object {
        const val ACTION_START = "io.github.hypercar.START_WIRED_USB"
        const val ACTION_STOP = "io.github.hypercar.STOP_WIRED_USB"
    }
}
