package io.github.hypercar.carui

internal enum class RightCardPage { MUSIC, COMMUTE }

internal enum class CommuteTarget(
    val id: String,
    val labelZh: String,
    val keyword: String,
    val isNearbyPoi: Boolean,
) {
    HOME("home", "回家", "家", false),
    WORK("work", "去公司", "公司", false),
    GAS("gas", "加油站", "加油站", true),
    CHARGING("charging", "充电站", "充电站", true),
    PARKING("parking", "停车场", "停车场", true),
    FOOD("food", "附近美食", "美食", true),
}

internal data class CommuteRecommendation(
    val primary: CommuteTarget,
    val secondary: CommuteTarget,
    val badgeText: String,
    val greeting: String,
)

internal object CommuteCardPolicy {

    fun nextPage(current: RightCardPage): RightCardPage = when (current) {
        RightCardPage.MUSIC -> RightCardPage.COMMUTE
        RightCardPage.COMMUTE -> RightCardPage.MUSIC
    }

    fun pageFromVerticalDrag(
        current: RightCardPage,
        totalDyPx: Float,
        thresholdPx: Float,
    ): RightCardPage? {
        if (thresholdPx <= 0f) return null
        return if (kotlin.math.abs(totalDyPx) >= thresholdPx) nextPage(current) else null
    }

    fun recommendForHour(hourOfDay: Int, isWeekend: Boolean = false): CommuteRecommendation {
        if (isWeekend) {
            return CommuteRecommendation(
                primary = CommuteTarget.HOME,
                secondary = CommuteTarget.WORK,
                badgeText = "周末出行",
                greeting = "周末愉快",
            )
        }
        return when (hourOfDay) {
            in 5..10 -> CommuteRecommendation(
                primary = CommuteTarget.WORK,
                secondary = CommuteTarget.HOME,
                badgeText = "早高峰推荐",
                greeting = "早安 · 准备出发",
            )
            in 11..15 -> CommuteRecommendation(
                primary = CommuteTarget.HOME,
                secondary = CommuteTarget.WORK,
                badgeText = "快捷通勤",
                greeting = "午间 · 顺畅出行",
            )
            else -> CommuteRecommendation(
                primary = CommuteTarget.HOME,
                secondary = CommuteTarget.WORK,
                badgeText = "晚间推荐",
                greeting = "晚安 · 一键回家",
            )
        }
    }

    fun buildShortcutUri(
        provider: MapProvider,
        target: CommuteTarget,
        customAddress: String? = null,
    ): String {
        val query = customAddress?.trim().takeUnless { it.isNullOrEmpty() } ?: target.keyword
        val encoded = java.net.URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        return if (target.isNearbyPoi) {
            when (provider) {
                MapProvider.AMAP -> "androidamap://arroundpoi?sourceApplication=hypercar&keywords=$encoded&dev=0"
                MapProvider.BAIDU -> "baidumap://map/place/nearby?query=$encoded&src=hypercar"
                MapProvider.GOOGLE -> "geo:0,0?q=$encoded"
            }
        } else {
            when (provider) {
                MapProvider.AMAP -> "androidamap://keywordNavi?sourceApplication=hypercar&keyword=$encoded&style=2"
                MapProvider.BAIDU -> "baidumap://map/navi?query=$encoded&src=hypercar"
                MapProvider.GOOGLE -> "google.navigation:q=$encoded"
            }
        }
    }
}
