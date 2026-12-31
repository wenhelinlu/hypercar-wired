package io.github.hypercar.wired

import io.github.hypercar.carui.MapProvider

data class ParkingSpot(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val recordedAtMs: Long,
    val address: String = "",
    val source: String = "wired",
)

data class LocationSample(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val timeMs: Long,
)

internal object ParkingSpotPolicy {

    const val DEFAULT_MAX_AGE_MS = 300_000L
    const val FRESH_WINDOW_MS = 180_000L

    fun pickBestLocation(
        samples: List<LocationSample>,
        nowMs: Long,
        maxAgeMs: Long = DEFAULT_MAX_AGE_MS,
    ): LocationSample? {
        val valid = samples.filter { s ->
            !(s.latitude == 0.0 && s.longitude == 0.0) &&
                s.latitude.isFinite() && s.longitude.isFinite() &&
                s.latitude in -90.0..90.0 && s.longitude in -180.0..180.0 &&
                nowMs >= s.timeMs &&
                nowMs - s.timeMs <= maxAgeMs
        }
        if (valid.isEmpty()) return null

        val fresh = valid.filter { nowMs - it.timeMs <= FRESH_WINDOW_MS }
        if (fresh.isNotEmpty()) {
            return fresh.minWithOrNull(
                compareBy<LocationSample> { if (it.accuracyMeters.isFinite() && it.accuracyMeters > 0f) 0 else 1 }
                    .thenBy { if (it.accuracyMeters.isFinite() && it.accuracyMeters > 0f) it.accuracyMeters else Float.MAX_VALUE }
                    .thenByDescending { it.timeMs },
            )
        }
        return valid.maxByOrNull { it.timeMs }
    }

    fun buildWalkToCarUri(provider: MapProvider?, lat: Double, lon: Double): String = when (provider) {
        MapProvider.AMAP ->
            "amapuri://route/plan/?sourceApplication=hypercar&dlat=$lat&dlon=$lon&dname=%E5%81%9C%E8%BD%A6%E4%BD%8D%E7%BD%AE&dev=0&t=2"
        MapProvider.BAIDU ->
            "baidumap://map/direction?destination=$lat,$lon&mode=walking&src=hypercar"
        MapProvider.GOOGLE ->
            "google.navigation:q=$lat,$lon&mode=w"
        null ->
            "geo:$lat,$lon?q=$lat,$lon(%E5%81%9C%E8%BD%A6%E4%BD%8D%E7%BD%AE)"
    }

    fun parseDumpsysLocations(output: String, nowMs: Long): List<LocationSample> {
        val regex = Regex("""Location\[\s*(\w+)\s+(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)(?:[^\]]*?\bhAcc=(\d+(?:\.\d+)?))?""")
        val result = mutableListOf<LocationSample>()
        for (match in regex.findAll(output)) {
            val lat = match.groupValues[2].toDoubleOrNull() ?: continue
            val lon = match.groupValues[3].toDoubleOrNull() ?: continue
            if (!lat.isFinite() || !lon.isFinite()) continue
            if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) continue
            if (lat == 0.0 && lon == 0.0) continue
            val hAcc = match.groupValues[4].toFloatOrNull() ?: 0f
            result.add(LocationSample(lat, lon, hAcc, nowMs))
        }
        return result
    }

    fun formatAccuracyLabel(accuracyMeters: Float): String {
        return if (accuracyMeters.isFinite() && accuracyMeters > 0f) {
            "±${accuracyMeters.toInt().coerceAtLeast(1)}m"
        } else {
            ""
        }
    }
}
