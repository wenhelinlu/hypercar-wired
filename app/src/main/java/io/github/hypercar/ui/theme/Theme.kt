package io.github.hypercar.ui.theme

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.hypercar.settings.AppThemeMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 渐变集合：全局通过 [LocalGradients] 提供，组件用它保持视觉一致。 */
@Immutable
data class GradientSpecs(
    /** 主强调渐变（实心主按钮等）。 */
    val accent: Brush,
    /** 待机态英雄卡渐变。 */
    val heroIdle: Brush,
    /** 协商态英雄卡渐变。 */
    val heroNegotiating: Brush,
    /** 已连接英雄卡渐变。 */
    val heroConnected: Brush,
    /** 失败态英雄卡渐变。 */
    val heroFailed: Brush,
    /** 屏幕底色渐变。 */
    val screenBase: Brush,
)

/** 玻璃拟态参数：全局通过 [LocalGlass] 提供。 */
@Immutable
data class GlassSpecs(
    /** 面板半透填充。 */
    val panelTint: Color,
    /** 1px 描边基色。 */
    val strokeColor: Color,
    /** 描边宽度。 */
    val strokeWidth: Dp = 1.dp,
    /** 圆角。 */
    val cornerRadius: Dp = 20.dp,
    /** 辉光颜色（可选发光）。 */
    val glowColor: Color,
    /** 遮罩色（弹窗）。 */
    val scrimColor: Color,
)

private fun gradientsFor(p: AppPalette) = GradientSpecs(
    accent = Brush.horizontalGradient(listOf(p.accent, p.accent)),
    heroIdle = Brush.linearGradient(listOf(p.accent, p.secondary)),
    heroNegotiating = Brush.linearGradient(listOf(p.secondary, p.accent)),
    heroConnected = Brush.linearGradient(listOf(p.success, p.accent)),
    heroFailed = Brush.linearGradient(listOf(p.error, p.warning)),
    screenBase = Brush.verticalGradient(
        if (p.dark) listOf(Color(0xFF000000), Color(0xFF050507))
        else listOf(p.background, p.background),
    ),
)

private fun glassFor(p: AppPalette, dynamic: Boolean = false) = GlassSpecs(
    panelTint = if (dynamic) p.panel else if (p.dark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF),
    strokeColor = if (dynamic) p.outline.copy(alpha = if (p.dark) 0.55f else 0.45f)
    else if (p.dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f),
    strokeWidth = if (dynamic) 0.5.dp else 0.75.dp,
    glowColor = p.accent,
    scrimColor = p.scrim,
    cornerRadius = if (dynamic) 20.dp else 18.dp,
)

val LocalGradients = staticCompositionLocalOf { gradientsFor(DarkAppPalette) }
val LocalGlass = staticCompositionLocalOf { glassFor(DarkAppPalette) }

@Composable
fun HyperCarTheme(
    mode: AppThemeMode = AppThemeMode.System,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = mode.isDark(isSystemInDarkTheme())
    val context = LocalContext.current
    val useDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colorScheme = if (useDynamic) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        val basePalette = if (dark) DarkAppPalette else LightAppPalette
        val base = if (dark) darkColorScheme() else lightColorScheme()
        base.copy(
            primary = basePalette.accent,
            onPrimary = basePalette.onAccent,
            primaryContainer = basePalette.accent.copy(alpha = if (dark) 0.16f else 0.10f),
            onPrimaryContainer = basePalette.accent,
            secondary = basePalette.secondary,
            onSecondary = basePalette.onAccent,
            secondaryContainer = basePalette.secondary.copy(alpha = if (dark) 0.22f else 0.10f),
            onSecondaryContainer = basePalette.secondary,
            tertiary = basePalette.success,
            onTertiary = basePalette.onAccent,
            tertiaryContainer = basePalette.success.copy(alpha = 0.12f),
            onTertiaryContainer = basePalette.success,
            error = basePalette.error,
            onError = basePalette.onAccent,
            errorContainer = basePalette.error.copy(alpha = 0.12f),
            onErrorContainer = basePalette.error,
            background = basePalette.background,
            onBackground = basePalette.text,
            surface = if (dark) basePalette.background else basePalette.panel,
            onSurface = basePalette.text,
            surfaceVariant = basePalette.inset,
            onSurfaceVariant = basePalette.secondaryText,
            surfaceTint = basePalette.accent,
            inverseSurface = basePalette.text,
            inverseOnSurface = basePalette.background,
            inversePrimary = if (dark) Color(0xFF0055B3) else Color(0xFFB0D4FF),
            outline = basePalette.outline,
            outlineVariant = if (dark) Color(0xFF2C2C2E) else basePalette.outline,
            scrim = Color.Black,
            surfaceContainerLowest = if (dark) Color(0xFF000000) else Color.White,
            surfaceContainerLow = if (dark) Color(0xFF0D0D0F) else Color(0xFFF7F7FA),
            surfaceContainer = if (dark) Color(0xFF141416) else Color(0xFFF2F2F7),
            surfaceContainerHigh = if (dark) Color(0xFF1C1C1E) else Color(0xFFEBEBF0),
            surfaceContainerHighest = if (dark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA),
        )
    }
    val p = remember(colorScheme, dark, useDynamic) {
        if (useDynamic) appPaletteFromColorScheme(colorScheme, dark)
        else if (dark) DarkAppPalette else LightAppPalette
    }
    val gradients = remember(p, useDynamic) {
        if (useDynamic) {
            gradientsFor(p).copy(
                screenBase = Brush.verticalGradient(listOf(p.background, p.background)),
            )
        } else {
            gradientsFor(p)
        }
    }
    val glass = remember(p, useDynamic) { glassFor(p, dynamic = useDynamic) }
    CompositionLocalProvider(
        LocalAppPalette provides p,
        LocalGradients provides gradients,
        LocalGlass provides glass,
    ) {
        MaterialTheme(colorScheme = colorScheme, typography = HyperCarTypography, content = content)
    }
}

@Composable
fun HyperCarBackground(modifier: Modifier = Modifier) {
    val base = LocalGradients.current.screenBase
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(base)
    }
}
