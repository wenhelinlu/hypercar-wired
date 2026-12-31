package io.github.hypercar.wired

import io.github.hypercar.carui.MapProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParkingSpotPolicyTest {

    private val now = 1_000_000L

    private fun sample(
        lat: Double = 31.23,
        lon: Double = 121.47,
        acc: Float = 10f,
        time: Long = now - 1_000L,
    ) = LocationSample(lat, lon, acc, time)

    @Test
    fun pickBestLocation_filtersInvalidAndExpired() {
        assertNull(ParkingSpotPolicy.pickBestLocation(emptyList(), now))
        assertNull(ParkingSpotPolicy.pickBestLocation(listOf(sample(lat = 0.0, lon = 0.0)), now))
        assertNull(ParkingSpotPolicy.pickBestLocation(listOf(sample(lat = Double.NaN)), now))
        assertNull(ParkingSpotPolicy.pickBestLocation(listOf(sample(lat = 91.0)), now))
        assertNull(ParkingSpotPolicy.pickBestLocation(listOf(sample(lon = -181.0)), now))
        assertNull(ParkingSpotPolicy.pickBestLocation(listOf(sample(time = now + 1_000L)), now))
        assertNull(ParkingSpotPolicy.pickBestLocation(listOf(sample(time = now - ParkingSpotPolicy.DEFAULT_MAX_AGE_MS - 1L)), now))
    }

    @Test
    fun pickBestLocation_prefersAccuracyInFreshWindowThenNewest() {
        val freshAccurate = sample(acc = 5f, time = now - 10_000L)
        val freshCoarse = sample(acc = 50f, time = now - 1_000L)
        val staleAccurate = sample(acc = 1f, time = now - ParkingSpotPolicy.FRESH_WINDOW_MS - 1_000L)
        assertEquals(freshAccurate, ParkingSpotPolicy.pickBestLocation(listOf(freshCoarse, freshAccurate, staleAccurate), now))

        val olderStale = sample(acc = 1f, time = now - ParkingSpotPolicy.FRESH_WINDOW_MS - 10_000L)
        val newerStale = sample(acc = 100f, time = now - ParkingSpotPolicy.FRESH_WINDOW_MS - 1_000L)
        assertEquals(newerStale, ParkingSpotPolicy.pickBestLocation(listOf(olderStale, newerStale), now))
    }

    @Test
    fun buildWalkToCarUri_matchesProviders() {
        assertEquals(
            "amapuri://route/plan/?sourceApplication=hypercar&dlat=31.23&dlon=121.47&dname=%E5%81%9C%E8%BD%A6%E4%BD%8D%E7%BD%AE&dev=0&t=2",
            ParkingSpotPolicy.buildWalkToCarUri(MapProvider.AMAP, 31.23, 121.47),
        )
        assertEquals(
            "baidumap://map/direction?destination=31.23,121.47&mode=walking&src=hypercar",
            ParkingSpotPolicy.buildWalkToCarUri(MapProvider.BAIDU, 31.23, 121.47),
        )
        assertEquals(
            "google.navigation:q=31.23,121.47&mode=w",
            ParkingSpotPolicy.buildWalkToCarUri(MapProvider.GOOGLE, 31.23, 121.47),
        )
        assertEquals(
            "geo:31.23,121.47?q=31.23,121.47(%E5%81%9C%E8%BD%A6%E4%BD%8D%E7%BD%AE)",
            ParkingSpotPolicy.buildWalkToCarUri(null, 31.23, 121.47),
        )
    }

    @Test
    fun formatAccuracyLabel_formatsAndGuards() {
        assertEquals("±10m", ParkingSpotPolicy.formatAccuracyLabel(10f))
        assertEquals("±3m", ParkingSpotPolicy.formatAccuracyLabel(3.9f))
        assertEquals("±1m", ParkingSpotPolicy.formatAccuracyLabel(0.4f))
        assertEquals("", ParkingSpotPolicy.formatAccuracyLabel(0f))
        assertEquals("", ParkingSpotPolicy.formatAccuracyLabel(-5f))
        assertEquals("", ParkingSpotPolicy.formatAccuracyLabel(Float.NaN))
    }
}
