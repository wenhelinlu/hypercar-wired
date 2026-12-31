package io.github.hypercar.carui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommuteCardPolicyTest {

    @Test
    fun pageCycle_threePages() {
        assertEquals(RightCardPage.COMMUTE, CommuteCardPolicy.nextPage(RightCardPage.MUSIC))
        assertEquals(RightCardPage.CLOCK, CommuteCardPolicy.nextPage(RightCardPage.COMMUTE))
        assertEquals(RightCardPage.MUSIC, CommuteCardPolicy.nextPage(RightCardPage.CLOCK))

        assertEquals(RightCardPage.CLOCK, CommuteCardPolicy.prevPage(RightCardPage.MUSIC))
        assertEquals(RightCardPage.MUSIC, CommuteCardPolicy.prevPage(RightCardPage.COMMUTE))
        assertEquals(RightCardPage.COMMUTE, CommuteCardPolicy.prevPage(RightCardPage.CLOCK))
    }

    @Test
    fun drag_directionalNavigationAndThresholds() {
        assertEquals(
            RightCardPage.COMMUTE,
            CommuteCardPolicy.pageFromVerticalDrag(RightCardPage.MUSIC, -120f, 100f),
        )
        assertEquals(
            RightCardPage.CLOCK,
            CommuteCardPolicy.pageFromVerticalDrag(RightCardPage.MUSIC, 120f, 100f),
        )
        assertEquals(
            RightCardPage.CLOCK,
            CommuteCardPolicy.pageFromVerticalDrag(RightCardPage.COMMUTE, -100f, 100f),
        )
        assertNull(CommuteCardPolicy.pageFromVerticalDrag(RightCardPage.MUSIC, 99f, 100f))
        assertNull(CommuteCardPolicy.pageFromVerticalDrag(RightCardPage.MUSIC, -99f, 100f))
        assertNull(CommuteCardPolicy.pageFromVerticalDrag(RightCardPage.MUSIC, 500f, 0f))
    }

    @Test
    fun recommend_timeWindows() {
        assertEquals(CommuteTarget.WORK, CommuteCardPolicy.recommendForHour(8).primary)
        assertEquals("早高峰推荐", CommuteCardPolicy.recommendForHour(8).badgeText)
        assertEquals(CommuteTarget.HOME, CommuteCardPolicy.recommendForHour(13).primary)
        assertEquals(CommuteTarget.HOME, CommuteCardPolicy.recommendForHour(20).primary)
        assertEquals("周末出行", CommuteCardPolicy.recommendForHour(8, isWeekend = true).badgeText)
    }

    @Test
    fun savedCommutePlace_validation() {
        assertFalse(SavedCommutePlace().isConfigured)
        assertFalse(SavedCommutePlace(latitude = 0.0, longitude = 0.0).hasCoordinates)
        assertFalse(SavedCommutePlace(latitude = 95.0, longitude = 118.0).hasCoordinates)
        assertTrue(SavedCommutePlace(name = "万象城").isConfigured)
        assertFalse(SavedCommutePlace(name = "万象城").hasCoordinates)
        assertTrue(SavedCommutePlace(latitude = 32.03, longitude = 118.59).hasCoordinates)
    }

    @Test
    fun buildShortcutUri_coordinatesNameAndUnconfigured() {
        val withCoords = SavedCommutePlace("南京南站", 31.968, 118.798)
        assertEquals(
            "androidamap://route/plan/?sourceApplication=hypercar&dlat=31.968&dlon=118.798&dname=%E5%8D%97%E4%BA%AC%E5%8D%97%E7%AB%99&dev=0&t=0",
            CommuteCardPolicy.buildShortcutUri(MapProvider.AMAP, CommuteTarget.HOME, withCoords),
        )
        assertEquals(
            "baidumap://map/direction?destination=31.968,118.798&mode=driving&src=hypercar",
            CommuteCardPolicy.buildShortcutUri(MapProvider.BAIDU, CommuteTarget.WORK, withCoords),
        )
        assertEquals(
            "google.navigation:q=31.968,118.798",
            CommuteCardPolicy.buildShortcutUri(MapProvider.GOOGLE, CommuteTarget.HOME, withCoords),
        )

        val withName = SavedCommutePlace("科技园")
        assertEquals(
            "androidamap://keywordNavi?sourceApplication=hypercar&keyword=%E7%A7%91%E6%8A%80%E5%9B%AD&style=2",
            CommuteCardPolicy.buildShortcutUri(MapProvider.AMAP, CommuteTarget.WORK, withName),
        )

        assertEquals(
            "androidamap://navi2SpecialDest?destType=home",
            CommuteCardPolicy.buildShortcutUri(MapProvider.AMAP, CommuteTarget.HOME, null),
        )
        assertEquals(
            "androidamap://navi2SpecialDest?destType=company",
            CommuteCardPolicy.buildShortcutUri(MapProvider.AMAP, CommuteTarget.WORK, null),
        )

        assertEquals(
            "androidamap://arroundpoi?sourceApplication=hypercar&keywords=%E5%8A%A0%E6%B2%B9%E7%AB%99&dev=0",
            CommuteCardPolicy.buildShortcutUri(MapProvider.AMAP, CommuteTarget.GAS),
        )
    }
}
