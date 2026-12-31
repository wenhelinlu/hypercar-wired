package io.github.hypercar.wired

import android.content.Intent
import io.github.hypercar.carui.CarThemeMode

internal object WiredNightModeHelper {
    const val AMAP_BROADCAST_ACTION = "AUTONAVI_STANDARD_BROADCAST_RECV"
    const val AMAP_PACKAGE = "com.autonavi.minimap"
    const val KEY_TYPE_DAY_NIGHT = 10048
    const val DAY_MODE = 1
    const val NIGHT_MODE = 2
    const val SOURCE_APP = "hypercar"

    fun resolveEffectiveMapDark(
        themeMode: CarThemeMode,
        receiverMapNight: Boolean?,
        receiverUiNight: Boolean?,
        systemDark: Boolean,
    ): Boolean = when (themeMode) {
        CarThemeMode.LIGHT -> false
        CarThemeMode.DARK -> true
        CarThemeMode.AUTO -> receiverMapNight ?: receiverUiNight ?: systemDark
    }

    fun amapDayNightExtra(dark: Boolean): Int = if (dark) NIGHT_MODE else DAY_MODE

    fun buildAmapNightBroadcastIntent(dark: Boolean): Intent = Intent(AMAP_BROADCAST_ACTION).apply {
        setPackage(AMAP_PACKAGE)
        putExtra("KEY_TYPE", KEY_TYPE_DAY_NIGHT)
        putExtra("EXTRA_DAY_NIGHT_MODE", amapDayNightExtra(dark))
        putExtra("SOURCE_APP", SOURCE_APP)
    }
}
