package io.github.hypercar.carui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommuteCardPolicyTest {

    @Test
    fun nextPage_music_toCommute() {
        assertEquals(RightCardPage.COMMUTE, CommuteCardPolicy.nextPage(RightCardPage.MUSIC))
    }

    @Test
    fun nextPage_commute_toMusic() {
        assertEquals(RightCardPage.MUSIC, CommuteCardPolicy.nextPage(RightCardPage.COMMUTE))
    }

    @Test
    fun drag_positiveReachThreshold_returnsNext() {
        assertEquals(
            RightCardPage.COMMUTE,
            CommuteCardPolicy.pageFromVerticalDrag(RightCardPage.MUSIC, 120f, 100f),
        )
    }

    @Test
    fun drag_negativeReachThreshold_returnsNext() {
        assertEquals(
            RightCardPage.MUSIC,
            CommuteCardPolicy.pageFromVerticalDrag(RightCardPage.COMMUTE, -120f, 100f),
        )
    }

    @Test
    fun drag_exactThreshold_returnsNext() {
        assertEquals(
            RightCardPage.COMMUTE,
            CommuteCardPolicy.pageFromVerticalDrag(RightCardPage.MUSIC, 100f, 100f),
        )
    }

    @Test
    fun drag_belowThreshold_returnsNull() {
        assertNull(CommuteCardPolicy.pageFromVerticalDrag(RightCardPage.MUSIC, 99f, 100f))
        assertNull(CommuteCardPolicy.pageFromVerticalDrag(RightCardPage.MUSIC, -99f, 100f))
    }

    @Test
    fun drag_zeroThreshold_returnsNull() {
        assertNull(CommuteCardPolicy.pageFromVerticalDrag(RightCardPage.MUSIC, 500f, 0f))
        assertNull(CommuteCardPolicy.pageFromVerticalDrag(RightCardPage.MUSIC, 500f, -10f))
    }

    @Test
    fun recommend_morningPeak() {
        val r = CommuteCardPolicy.recommendForHour(8)
        assertEquals(CommuteTarget.WORK, r.primary)
        assertEquals(CommuteTarget.HOME, r.secondary)
        assertEquals("早高峰推荐", r.badgeText)
        assertEquals("早安 · 准备出发", r.greeting)
    }

    @Test
    fun recommend_midday() {
        val r = CommuteCardPolicy.recommendForHour(13)
        assertEquals(CommuteTarget.HOME, r.primary)
        assertEquals(CommuteTarget.WORK, r.secondary)
        assertEquals("快捷通勤", r.badgeText)
        assertEquals("午间 · 顺畅出行", r.greeting)
    }

    @Test
    fun recommend_evening() {
        val r = CommuteCardPolicy.recommendForHour(20)
        assertEquals(CommuteTarget.HOME, r.primary)
        assertEquals(CommuteTarget.WORK, r.secondary)
        assertEquals("晚间推荐", r.badgeText)
        assertEquals("晚安 · 一键回家", r.greeting)
    }

    @Test
    fun recommend_earlyMorning() {
        val r = CommuteCardPolicy.recommendForHour(3)
        assertEquals(CommuteTarget.HOME, r.primary)
        assertEquals(CommuteTarget.WORK, r.secondary)
        assertEquals("晚间推荐", r.badgeText)
        assertEquals("晚安 · 一键回家", r.greeting)
    }

    @Test
    fun recommend_weekend() {
        val r = CommuteCardPolicy.recommendForHour(8, isWeekend = true)
        assertEquals(CommuteTarget.HOME, r.primary)
        assertEquals(CommuteTarget.WORK, r.secondary)
        assertEquals("周末出行", r.badgeText)
        assertEquals("周末愉快", r.greeting)
    }

    @Test
    fun uri_amap_home() {
        assertEquals(
            "androidamap://keywordNavi?sourceApplication=hypercar&keyword=%E5%AE%B6&style=2",
            CommuteCardPolicy.buildShortcutUri(MapProvider.AMAP, CommuteTarget.HOME),
        )
    }

    @Test
    fun uri_amap_work() {
        assertEquals(
            "androidamap://keywordNavi?sourceApplication=hypercar&keyword=%E5%85%AC%E5%8F%B8&style=2",
            CommuteCardPolicy.buildShortcutUri(MapProvider.AMAP, CommuteTarget.WORK),
        )
    }

    @Test
    fun uri_amap_gas() {
        assertEquals(
            "androidamap://arroundpoi?sourceApplication=hypercar&keywords=%E5%8A%A0%E6%B2%B9%E7%AB%99&dev=0",
            CommuteCardPolicy.buildShortcutUri(MapProvider.AMAP, CommuteTarget.GAS),
        )
    }

    @Test
    fun uri_baidu_home() {
        assertEquals(
            "baidumap://map/navi?query=%E5%AE%B6&src=hypercar",
            CommuteCardPolicy.buildShortcutUri(MapProvider.BAIDU, CommuteTarget.HOME),
        )
    }

    @Test
    fun uri_baidu_work() {
        assertEquals(
            "baidumap://map/navi?query=%E5%85%AC%E5%8F%B8&src=hypercar",
            CommuteCardPolicy.buildShortcutUri(MapProvider.BAIDU, CommuteTarget.WORK),
        )
    }

    @Test
    fun uri_baidu_gas() {
        assertEquals(
            "baidumap://map/place/nearby?query=%E5%8A%A0%E6%B2%B9%E7%AB%99&src=hypercar",
            CommuteCardPolicy.buildShortcutUri(MapProvider.BAIDU, CommuteTarget.GAS),
        )
    }

    @Test
    fun uri_google_home() {
        assertEquals(
            "google.navigation:q=%E5%AE%B6",
            CommuteCardPolicy.buildShortcutUri(MapProvider.GOOGLE, CommuteTarget.HOME),
        )
    }

    @Test
    fun uri_google_work() {
        assertEquals(
            "google.navigation:q=%E5%85%AC%E5%8F%B8",
            CommuteCardPolicy.buildShortcutUri(MapProvider.GOOGLE, CommuteTarget.WORK),
        )
    }

    @Test
    fun uri_google_gas() {
        assertEquals(
            "geo:0,0?q=%E5%8A%A0%E6%B2%B9%E7%AB%99",
            CommuteCardPolicy.buildShortcutUri(MapProvider.GOOGLE, CommuteTarget.GAS),
        )
    }

    @Test
    fun uri_customAddress_amap() {
        assertEquals(
            "androidamap://keywordNavi?sourceApplication=hypercar&keyword=%E5%8C%97%E4%BA%AC%E5%8D%97%E7%AB%99&style=2",
            CommuteCardPolicy.buildShortcutUri(MapProvider.AMAP, CommuteTarget.HOME, "北京南站"),
        )
    }

    @Test
    fun uri_customAddress_baidu() {
        assertEquals(
            "baidumap://map/navi?query=%E5%8C%97%E4%BA%AC%E5%8D%97%E7%AB%99&src=hypercar",
            CommuteCardPolicy.buildShortcutUri(MapProvider.BAIDU, CommuteTarget.WORK, "北京南站"),
        )
    }

    @Test
    fun uri_customAddress_google() {
        assertEquals(
            "google.navigation:q=%E5%8C%97%E4%BA%AC%E5%8D%97%E7%AB%99",
            CommuteCardPolicy.buildShortcutUri(MapProvider.GOOGLE, CommuteTarget.HOME, "北京南站"),
        )
    }

    @Test
    fun uri_customAddress_blankFallsBackToKeyword() {
        assertEquals(
            "google.navigation:q=%E5%AE%B6",
            CommuteCardPolicy.buildShortcutUri(MapProvider.GOOGLE, CommuteTarget.HOME, "   "),
        )
        assertEquals(
            "google.navigation:q=%E5%AE%B6",
            CommuteCardPolicy.buildShortcutUri(MapProvider.GOOGLE, CommuteTarget.HOME, null),
        )
    }

    @Test
    fun uri_customAddress_withSpaces_encodedAsPercent20() {
        assertEquals(
            "google.navigation:q=New%20York",
            CommuteCardPolicy.buildShortcutUri(MapProvider.GOOGLE, CommuteTarget.HOME, "New York"),
        )
    }
}
