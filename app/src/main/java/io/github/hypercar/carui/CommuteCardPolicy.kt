package io.github.hypercar.carui

internal enum class RightCardPage { MUSIC, COMMUTE, CLOCK }

internal data class SavedCommutePlace(
    val name: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
) {
    val hasCoordinates: Boolean
        get() = latitude != null &&
            longitude != null &&
            latitude.isFinite() &&
            longitude.isFinite() &&
            !(latitude == 0.0 && longitude == 0.0) &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0

    val isConfigured: Boolean
        get() = hasCoordinates || name.isNotBlank()
}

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
        RightCardPage.COMMUTE -> RightCardPage.CLOCK
        RightCardPage.CLOCK -> RightCardPage.MUSIC
    }

    fun prevPage(current: RightCardPage): RightCardPage = when (current) {
        RightCardPage.MUSIC -> RightCardPage.CLOCK
        RightCardPage.COMMUTE -> RightCardPage.MUSIC
        RightCardPage.CLOCK -> RightCardPage.COMMUTE
    }

    fun pageFromVerticalDrag(
        current: RightCardPage,
        totalDyPx: Float,
        thresholdPx: Float,
    ): RightCardPage? {
        if (thresholdPx <= 0f) return null
        return when {
            totalDyPx <= -thresholdPx -> nextPage(current)
            totalDyPx >= thresholdPx -> prevPage(current)
            else -> null
        }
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

    private fun encode(s: String): String =
        java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun buildShortcutUri(
        provider: MapProvider,
        target: CommuteTarget,
        savedPlace: SavedCommutePlace? = null,
    ): String {
        if (target.isNearbyPoi) {
            val encoded = encode(target.keyword)
            return when (provider) {
                MapProvider.AMAP -> "androidamap://arroundpoi?sourceApplication=hypercar&keywords=$encoded&dev=0"
                MapProvider.BAIDU -> "baidumap://map/place/nearby?query=$encoded&src=hypercar"
                MapProvider.GOOGLE -> "geo:0,0?q=$encoded"
            }
        }
        if (savedPlace != null && savedPlace.hasCoordinates) {
            val lat = savedPlace.latitude!!
            val lon = savedPlace.longitude!!
            val dname = encode(savedPlace.name.trim().ifBlank { target.keyword })
            return when (provider) {
                MapProvider.AMAP -> "androidamap://route/plan/?sourceApplication=hypercar&dlat=$lat&dlon=$lon&dname=$dname&dev=0&t=0"
                MapProvider.BAIDU -> "baidumap://map/direction?destination=$lat,$lon&mode=driving&src=hypercar"
                MapProvider.GOOGLE -> "google.navigation:q=$lat,$lon"
            }
        }
        if (savedPlace != null && savedPlace.name.isNotBlank()) {
            val encoded = encode(savedPlace.name.trim())
            return when (provider) {
                MapProvider.AMAP -> "androidamap://keywordNavi?sourceApplication=hypercar&keyword=$encoded&style=2"
                MapProvider.BAIDU -> "baidumap://map/navi?query=$encoded&src=hypercar"
                MapProvider.GOOGLE -> "google.navigation:q=$encoded"
            }
        }
        val destType = if (target == CommuteTarget.HOME) "home" else "company"
        val encoded = encode(target.keyword)
        return when (provider) {
            MapProvider.AMAP -> "androidamap://navi2SpecialDest?destType=$destType"
            MapProvider.BAIDU -> "baidumap://map/navi?query=$encoded&src=hypercar"
            MapProvider.GOOGLE -> "google.navigation:q=$encoded"
        }
    }
}
