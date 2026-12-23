package io.github.hypercar.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Semantic colors scoped to this composition, including dialogs and inactive tabs. */
@Immutable
data class AppPalette(
    val dark: Boolean,
    val background: Color,
    val panel: Color,
    val outline: Color,
    val accent: Color,
    val secondary: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
    val text: Color,
    val secondaryText: Color,
    val onAccent: Color,
    val inset: Color,
    val navigation: Color,
    val scrim: Color,
)

val DarkAppPalette = AppPalette(
    dark = true,
    background = Color(0xFF000000),
    panel = Color(0xFF1C1C1E),
    outline = Color(0xFF38383A),
    accent = Color(0xFF0A84FF),
    secondary = Color(0xFF5E5CE6),
    success = Color(0xFF30D158),
    warning = Color(0xFFFF9F0A),
    error = Color(0xFFFF453A),
    text = Color(0xFFFFFFFF),
    secondaryText = Color(0xFF8E8E93),
    onAccent = Color(0xFFFFFFFF),
    inset = Color(0xFF2C2C2E),
    navigation = Color(0xEB161618),
    scrim = Color(0x99000000),
)

val LightAppPalette = AppPalette(
    dark = false,
    background = Color(0xFFF2F2F7),
    panel = Color(0xFFFFFFFF),
    outline = Color(0xFFE5E5EA),
    accent = Color(0xFF007AFF),
    secondary = Color(0xFF5856D6),
    success = Color(0xFF34C759),
    warning = Color(0xFFFF9500),
    error = Color(0xFFFF3B30),
    text = Color(0xFF000000),
    secondaryText = Color(0xFF6C6C70),
    onAccent = Color(0xFFFFFFFF),
    inset = Color(0xFFE5E5EA),
    navigation = Color(0xEBFFFFFF),
    scrim = Color(0x66000000),
)

val LocalAppPalette = staticCompositionLocalOf { DarkAppPalette }

// Preserve the existing component API while resolving colors per composition.
val DeepSpace: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.background

val PanelGlass: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.panel

val StrokeGlass: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.outline

val ElectricCyan: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.accent

val NebulaViolet: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.secondary

val MintGreen: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.success

val AmberWarning: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.warning

val CoralError: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.error

val TextPrimary: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.text

val TextSecondary: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.secondaryText

val InkBlack: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.onAccent

val SurfaceInset: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.inset

val SurfaceNavBar: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.navigation

val ScrimDeepSpace: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.scrim

/** Map a Material 3 [ColorScheme] (including Monet dynamic palettes) onto [AppPalette]. */
fun appPaletteFromColorScheme(scheme: ColorScheme, dark: Boolean): AppPalette = AppPalette(
    dark = dark,
    background = scheme.background,
    panel = scheme.surfaceContainerLow,
    outline = scheme.outlineVariant,
    accent = scheme.primary,
    secondary = scheme.secondary,
    success = if (dark) Color(0xFF30D158) else Color(0xFF2E7D32),
    warning = if (dark) Color(0xFFFF9F0A) else Color(0xFFED6C02),
    error = scheme.error,
    text = scheme.onSurface,
    secondaryText = scheme.onSurfaceVariant,
    onAccent = scheme.onPrimary,
    inset = scheme.surfaceContainerHigh,
    navigation = scheme.surfaceContainer,
    scrim = scheme.scrim.copy(alpha = if (dark) 0.6f else 0.4f),
)
