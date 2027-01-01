package io.github.hypercar.carui

import org.junit.Assert.assertEquals
import org.junit.Test

class ChineseLunarFormatterTest {

    @Test
    fun formatLunarParts_zhengYueChuYi() {
        assertEquals("甲子 · 正月初一", ChineseLunarFormatter.formatLunarParts(1, 1, 1, false))
    }

    @Test
    fun formatLunarParts_dongYueNianEr() {
        assertEquals("农历冬月廿二", ChineseLunarFormatter.formatLunarParts(0, 11, 22, false))
    }

    @Test
    fun formatLunarParts_laYueSanShi() {
        assertEquals("农历腊月三十", ChineseLunarFormatter.formatLunarParts(0, 12, 30, false))
    }

    @Test
    fun formatLunarParts_runSiYueChuShi() {
        assertEquals("农历闰四月初十", ChineseLunarFormatter.formatLunarParts(0, 4, 10, true))
    }

    @Test
    fun formatLunarParts_erShi() {
        assertEquals("农历正月二十", ChineseLunarFormatter.formatLunarParts(0, 1, 20, false))
    }

    @Test
    fun formatLunarParts_ganZhiCycles() {
        assertEquals("丙午 · 正月初一", ChineseLunarFormatter.formatLunarParts(43, 1, 1, false))
        assertEquals("癸亥 · 正月初一", ChineseLunarFormatter.formatLunarParts(60, 1, 1, false))
        assertEquals("农历正月初一", ChineseLunarFormatter.formatLunarParts(0, 1, 1, false))
    }

    @Test
    fun formatLunarParts_invalidInputs() {
        assertEquals("", ChineseLunarFormatter.formatLunarParts(1, 0, 1, false))
        assertEquals("", ChineseLunarFormatter.formatLunarParts(1, 13, 1, false))
        assertEquals("", ChineseLunarFormatter.formatLunarParts(1, 1, 0, false))
        assertEquals("", ChineseLunarFormatter.formatLunarParts(1, 1, 31, false))
    }

    @Test
    fun formatLunarParts_ganZhiShortStyle() {
        assertEquals("丙午 · 冬月廿二", ChineseLunarFormatter.formatLunarParts(43, 11, 22, false))
        assertEquals("丙午 · 闰四月初十", ChineseLunarFormatter.formatLunarParts(43, 4, 10, true))
    }
}
