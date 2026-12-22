package io.github.hypercar.carui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import io.github.hypercar.ui.theme.LocalAppPalette

internal fun CarThemeMode.isDark(receiverNight: Boolean?, systemNight: Boolean) = when (this) {
    CarThemeMode.LIGHT -> false
    CarThemeMode.DARK -> true
    CarThemeMode.AUTO -> receiverNight ?: systemNight
}

internal val CarDark: Boolean
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.dark

val CarBg: Color
    @Composable @ReadOnlyComposable get() = if (CarDark) Color(0xFF0B0B0F) else Color(0xFFF2F2F7)


internal val DayCarInk = Color(0xFF1C1C1E)
val CarInk: Color
    @Composable @ReadOnlyComposable get() = if (CarDark) Color(0xFFFFFFFF) else DayCarInk

val CarMuted: Color
    @Composable @ReadOnlyComposable get() = if (CarDark) Color(0xFFAEAEB2) else Color(0xFF636366)

val CarAccent: Color
    @Composable @ReadOnlyComposable get() = if (CarDark) Color(0xFF0A84FF) else Color(0xFF007AFF)
