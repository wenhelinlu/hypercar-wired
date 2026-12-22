package io.github.hypercar.wired

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.hypercar.net.UsbBridgeClient

/**
 * DUMP-permission receiver (`adb shell`) for M4/M5 wired USB CarPlay bring-up.
 *
 * Start:      `adb shell am broadcast -a io.github.hypercar.START_WIRED_USB --es profile peugeot_rcc --es mode test|ui --ez audio false|true --ez tone false|true`
 * Request UI: `adb shell am broadcast -a io.github.hypercar.REQUEST_UI`
 * Local UI:   `adb shell am broadcast -a io.github.hypercar.TEST_UI_LOCAL`
 * Stop:       `adb shell am broadcast -a io.github.hypercar.STOP_WIRED_USB`
 */
class WiredUsbReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_START -> {
                val socketPath = intent.getStringExtra("socket_path")
                    ?: UsbBridgeClient.DEFAULT_SOCKET_PATH
                val observeOnly = intent.getBooleanExtra("observe_only", false)
                val profileId = intent.getStringExtra("profile") ?: "generic"
                val videoMode = intent.getStringExtra("mode") ?: "test"
                val enableAudio = intent.getBooleanExtra("audio", false)
                val enableTone = intent.getBooleanExtra("tone", false)
                WiredUsbController.start(
                    context = context,
                    socketPath = socketPath,
                    observeOnly = observeOnly,
                    profileId = profileId,
                    videoMode = videoMode,
                    enableAudio = enableAudio,
                    enableTone = enableTone,
                )
            }
            ACTION_REQUEST_UI -> WiredUsbController.requestHostUi()
            ACTION_REQUEST_AUDIO -> WiredUsbController.requestAudioOwnership()
            ACTION_FORCE_KEY_FRAME -> WiredUsbController.forceKeyFrame()
            ACTION_TEST_UI_LOCAL -> WiredUsbController.testPrivateUiLocal(context)
            ACTION_STOP -> WiredUsbController.stop()
        }
    }

    companion object {
        const val ACTION_START = "io.github.hypercar.START_WIRED_USB"
        const val ACTION_REQUEST_UI = "io.github.hypercar.REQUEST_UI"
        const val ACTION_REQUEST_AUDIO = "io.github.hypercar.REQUEST_AUDIO"
        const val ACTION_FORCE_KEY_FRAME = "io.github.hypercar.FORCE_KEY_FRAME"
        const val ACTION_TEST_UI_LOCAL = "io.github.hypercar.TEST_UI_LOCAL"
        const val ACTION_STOP = "io.github.hypercar.STOP_WIRED_USB"
    }
}
