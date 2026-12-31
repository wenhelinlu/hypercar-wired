package io.github.hypercar.wired

import io.github.hypercar.carui.CarThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WiredNightModeHelperTest {

    @Test
    fun lightModeAlwaysReturnsDay() {
        assertFalse(
            WiredNightModeHelper.resolveEffectiveMapDark(
                themeMode = CarThemeMode.LIGHT,
                receiverMapNight = true,
                receiverUiNight = true,
                systemDark = true,
            ),
        )
    }

    @Test
    fun darkModeAlwaysReturnsNight() {
        assertTrue(
            WiredNightModeHelper.resolveEffectiveMapDark(
                themeMode = CarThemeMode.DARK,
                receiverMapNight = false,
                receiverUiNight = false,
                systemDark = false,
            ),
        )
    }

    @Test
    fun autoPrefersMapNightOverUiNightAndSystem() {
        assertTrue(
            WiredNightModeHelper.resolveEffectiveMapDark(
                themeMode = CarThemeMode.AUTO,
                receiverMapNight = true,
                receiverUiNight = false,
                systemDark = false,
            ),
        )
        assertFalse(
            WiredNightModeHelper.resolveEffectiveMapDark(
                themeMode = CarThemeMode.AUTO,
                receiverMapNight = false,
                receiverUiNight = true,
                systemDark = true,
            ),
        )
    }

    @Test
    fun autoFallsBackToUiNightWhenMapNightMissing() {
        assertTrue(
            WiredNightModeHelper.resolveEffectiveMapDark(
                themeMode = CarThemeMode.AUTO,
                receiverMapNight = null,
                receiverUiNight = true,
                systemDark = false,
            ),
        )
        assertFalse(
            WiredNightModeHelper.resolveEffectiveMapDark(
                themeMode = CarThemeMode.AUTO,
                receiverMapNight = null,
                receiverUiNight = false,
                systemDark = true,
            ),
        )
    }

    @Test
    fun autoFallsBackToSystemDarkWhenBothReceiverFlagsMissing() {
        assertTrue(
            WiredNightModeHelper.resolveEffectiveMapDark(
                themeMode = CarThemeMode.AUTO,
                receiverMapNight = null,
                receiverUiNight = null,
                systemDark = true,
            ),
        )
        assertFalse(
            WiredNightModeHelper.resolveEffectiveMapDark(
                themeMode = CarThemeMode.AUTO,
                receiverMapNight = null,
                receiverUiNight = null,
                systemDark = false,
            ),
        )
    }

    @Test
    fun amapDayNightExtraMatchesSpec() {
        assertEquals(1, WiredNightModeHelper.amapDayNightExtra(dark = false))
        assertEquals(2, WiredNightModeHelper.amapDayNightExtra(dark = true))
    }
}
