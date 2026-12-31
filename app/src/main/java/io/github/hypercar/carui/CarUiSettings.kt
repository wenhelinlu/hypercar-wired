package io.github.hypercar.carui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class CarThemeMode { AUTO, LIGHT, DARK }

/**
 * 车机 UI 自己的偏好（与手机 App 的 SettingsStore 分开，避免车机设置污染手机侧）。
 */
object CarUiSettings {
    private const val PREFS = "car_ui_settings"

    private var prefs: android.content.SharedPreferences? = null

    var defaultMap: MapProvider by mutableStateOf(MapProvider.AMAP)
        private set
    var defaultMusicPackage: String by mutableStateOf("")
        private set
    var autoPlayOnConnect: Boolean by mutableStateOf(false)
        private set
    var projectionPackages: Set<String> by mutableStateOf(emptySet())
        private set
    internal var recentProjectionPackage: String by mutableStateOf("")
        private set
    var themeMode: CarThemeMode by mutableStateOf(CarThemeMode.AUTO)
        private set
    internal var drivingMode: CarDrivingMode by mutableStateOf(CarDrivingMode.AUTO)
        private set
    var wallpaper: CarWallpaper by mutableStateOf(CarWallpaper.GUANGYING)
        private set
    var messageBannerEnabled: Boolean by mutableStateOf(true)
        private set
    var messagePrivacyMode: Boolean by mutableStateOf(false)
        private set
    var messageAutoRead: Boolean by mutableStateOf(false)
        private set
    var autoRecordParking: Boolean by mutableStateOf(true)
        private set
    internal var homePlace: SavedCommutePlace by mutableStateOf(SavedCommutePlace())
        private set
    internal var workPlace: SavedCommutePlace by mutableStateOf(SavedCommutePlace())
        private set
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        homeMusicRatio = p.getFloat("home_music_ratio", Float.NaN).takeIf { it.isFinite() }
        defaultMap = MapApps.fromId(p.getString("default_map", MapProvider.AMAP.id))
        defaultMusicPackage = p.getString("default_music", "").orEmpty()
        autoPlayOnConnect = p.getBoolean("auto_play", false)
        projectionPackages = ProjectionApps.eligiblePackages(
            p.getStringSet("projection_packages", emptySet()).orEmpty(), context.packageName,
        ).toSet()
        recentProjectionPackage = p.getString("recent_projection_package", "").orEmpty()
        themeMode = runCatching {
            CarThemeMode.valueOf(p.getString("theme_mode", CarThemeMode.AUTO.name)!!)
        }.getOrDefault(CarThemeMode.AUTO)
        drivingMode = CarDrivingMode.fromPreference(p.getString("driving_mode", null))
        wallpaper = CarWallpapers.fromId(p.getString("wallpaper", CarWallpaper.GUANGYING.id))
        messageBannerEnabled = p.getBoolean("msg_banner_enabled", true)
        messagePrivacyMode = p.getBoolean("msg_privacy_mode", false)
        messageAutoRead = p.getBoolean("msg_auto_read", false)
        autoRecordParking = p.getBoolean("auto_record_parking", true)
        homePlace = loadPlace(p, "home_place")
        workPlace = loadPlace(p, "work_place")
    }

    private fun loadPlace(p: android.content.SharedPreferences, prefix: String): SavedCommutePlace {
        val name = p.getString("${prefix}_name", "").orEmpty()
        val hasCoords = p.contains("${prefix}_lat") && p.contains("${prefix}_lon")
        val lat = if (hasCoords) java.lang.Double.longBitsToDouble(p.getLong("${prefix}_lat", 0L)) else null
        val lon = if (hasCoords) java.lang.Double.longBitsToDouble(p.getLong("${prefix}_lon", 0L)) else null
        return SavedCommutePlace(name = name, latitude = lat, longitude = lon)
    }

    private fun savePlace(prefix: String, place: SavedCommutePlace) {
        prefs?.edit()?.apply {
            putString("${prefix}_name", place.name.trim())
            if (place.hasCoordinates) {
                putLong("${prefix}_lat", java.lang.Double.doubleToRawLongBits(place.latitude!!))
                putLong("${prefix}_lon", java.lang.Double.doubleToRawLongBits(place.longitude!!))
            } else {
                remove("${prefix}_lat")
                remove("${prefix}_lon")
            }
        }?.apply()
    }

    internal var homeMusicRatio by mutableStateOf<Float?>(null)
        private set

    internal fun updateHomeMusicRatio(ratio: Float?) {
        homeMusicRatio = ratio
        prefs?.edit()?.apply {
            if (ratio == null) remove("home_music_ratio") else putFloat("home_music_ratio", ratio)
        }?.apply()
    }

    internal fun mapButtonPosition(): MapButtonPosition? {
        val p = prefs ?: return null
        if (!p.contains("map_buttons_x") || !p.contains("map_buttons_y")) return null
        return MapButtonPosition(p.getFloat("map_buttons_x", 0f), p.getFloat("map_buttons_y", 0f))
    }

    internal fun saveMapButtonPosition(position: MapButtonPosition) {
        prefs?.edit()?.putFloat("map_buttons_x", position.x)?.putFloat("map_buttons_y", position.y)?.apply()
    }

    fun updateDefaultMap(provider: MapProvider) {
        defaultMap = provider
        io.github.hypercar.navigation.AmapNavigation.clear()
        io.github.hypercar.navigation.GoogleNavigation.clear()
        prefs?.edit()?.putString("default_map", provider.id)?.apply()
    }

    fun updateDefaultMusicPackage(packageName: String) {
        defaultMusicPackage = packageName
        prefs?.edit()?.putString("default_music", packageName)?.apply()
    }

    fun updateAutoPlayOnConnect(value: Boolean) {
        autoPlayOnConnect = value
        prefs?.edit()?.putBoolean("auto_play", value)?.apply()
    }

    fun updateProjectionPackage(packageName: String, enabled: Boolean) {
        val selected = if (enabled) projectionPackages + packageName else projectionPackages - packageName
        projectionPackages = selected
        prefs?.edit()?.putStringSet("projection_packages", selected)?.apply()
    }

    internal fun recordRecentProjection(packageName: String, dockMusicPackage: String) {
        if (recentProjectionPackage == packageName || !ProjectionApps.canUseRecentShortcut(packageName, dockMusicPackage)) return
        recentProjectionPackage = packageName
        prefs?.edit()?.putString("recent_projection_package", packageName)?.apply()
    }

    fun updateWallpaper(wallpaper: CarWallpaper) {
        this.wallpaper = wallpaper
        prefs?.edit()?.putString("wallpaper", wallpaper.id)?.apply()
    }

    fun updateThemeMode(mode: CarThemeMode) {
        themeMode = mode
        prefs?.edit()?.putString("theme_mode", mode.name)?.apply()
    }

    internal fun updateDrivingMode(mode: CarDrivingMode) {
        if (drivingMode == mode) return
        drivingMode = mode
        prefs?.edit()?.putString("driving_mode", mode.name)?.apply()
    }

    fun updateMessageBannerEnabled(enabled: Boolean) {
        messageBannerEnabled = enabled
        prefs?.edit()?.putBoolean("msg_banner_enabled", enabled)?.apply()
    }

    fun updateMessagePrivacyMode(enabled: Boolean) {
        messagePrivacyMode = enabled
        prefs?.edit()?.putBoolean("msg_privacy_mode", enabled)?.apply()
    }

    fun updateMessageAutoRead(enabled: Boolean) {
        messageAutoRead = enabled
        prefs?.edit()?.putBoolean("msg_auto_read", enabled)?.apply()
    }

    fun updateAutoRecordParking(enabled: Boolean) {
        autoRecordParking = enabled
        prefs?.edit()?.putBoolean("auto_record_parking", enabled)?.apply()
    }

    internal fun updateHomePlace(place: SavedCommutePlace) {
        homePlace = place
        savePlace("home_place", place)
    }

    internal fun updateWorkPlace(place: SavedCommutePlace) {
        workPlace = place
        savePlace("work_place", place)
    }

    internal fun savedCommutePlace(target: CommuteTarget): SavedCommutePlace? = when (target) {
        CommuteTarget.HOME -> homePlace.takeIf { it.isConfigured }
        CommuteTarget.WORK -> workPlace.takeIf { it.isConfigured }
        else -> null
    }
}
