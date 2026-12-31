package io.github.hypercar.wired

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.hypercar.carui.CarUiSettings
import io.github.hypercar.carui.MapApps
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Persists the last known parking location when a connected CarPlay session ends,
 * enriches it with reverse-geocoded address text, and opens walking navigation back to the car.
 */
object ParkingSpotStore {
    private const val TAG = "HyperCarWired"
    private const val PREFS = "car_parking_spot"
    private const val KEY_LAT = "lat"
    private const val KEY_LON = "lon"
    private const val KEY_ACC = "acc"
    private const val KEY_TIME = "recorded_at"
    private const val KEY_ADDR = "address"
    private const val KEY_SOURCE = "source"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _spot = MutableStateFlow<ParkingSpot?>(null)
    val spot: StateFlow<ParkingSpot?> = _spot.asStateFlow()

    @Volatile private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.contains(KEY_LAT) && p.contains(KEY_LON)) {
            val lat = java.lang.Double.longBitsToDouble(p.getLong(KEY_LAT, 0L))
            val lon = java.lang.Double.longBitsToDouble(p.getLong(KEY_LON, 0L))
            if (lat.isFinite() && lon.isFinite() && !(lat == 0.0 && lon == 0.0)) {
                _spot.value = ParkingSpot(
                    latitude = lat,
                    longitude = lon,
                    accuracyMeters = p.getFloat(KEY_ACC, 0f),
                    recordedAtMs = p.getLong(KEY_TIME, 0L),
                    address = p.getString(KEY_ADDR, "").orEmpty(),
                    source = p.getString(KEY_SOURCE, "wired").orEmpty(),
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun recordOnDisconnect(context: Context, source: String = "wired") {
        if (!CarUiSettings.autoRecordParking) return
        val appCtx = context.applicationContext
        init(appCtx)

        val hasFine = ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
            Log.i(TAG, "PARKING: skip auto-record (no location permission)")
            return
        }

        scope.launch {
            val lm = appCtx.getSystemService(LocationManager::class.java) ?: return@launch
            val providers = buildList {
                if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
                add(LocationManager.GPS_PROVIDER)
                add(LocationManager.NETWORK_PROVIDER)
            }.filter { runCatching { lm.allProviders.contains(it) }.getOrDefault(false) }

            val now = System.currentTimeMillis()
            val samples = providers.mapNotNull { provider ->
                runCatching { lm.getLastKnownLocation(provider) }.getOrNull()?.toSample()
            }.toMutableList()

            var best = ParkingSpotPolicy.pickBestLocation(samples, now)
            val needsFresh = best == null ||
                now - best.timeMs > 60_000L ||
                best.accuracyMeters <= 0f ||
                best.accuracyMeters > 80f

            if (needsFresh && Build.VERSION.SDK_INT >= 30) {
                val live = fetchCurrentLocation(lm, providers, appCtx)
                if (live != null) {
                    samples.add(live)
                    best = ParkingSpotPolicy.pickBestLocation(samples, System.currentTimeMillis()) ?: live
                }
            }

            val chosen = best ?: run {
                Log.i(TAG, "PARKING: no usable location on disconnect")
                return@launch
            }
            val saved = ParkingSpot(
                latitude = chosen.latitude,
                longitude = chosen.longitude,
                accuracyMeters = chosen.accuracyMeters,
                recordedAtMs = System.currentTimeMillis(),
                address = "",
                source = source,
            )
            persist(appCtx, saved)
            Log.i(
                TAG,
                "PARKING: recorded (${String.format(Locale.US, "%.5f", saved.latitude)}, " +
                    "${String.format(Locale.US, "%.5f", saved.longitude)}) " +
                    "${ParkingSpotPolicy.formatAccuracyLabel(saved.accuracyMeters)} source=$source",
            )

            // Best-effort reverse geocode for a human-readable street/POI label.
            val address = reverseGeocode(appCtx, saved.latitude, saved.longitude)
            if (address.isNotBlank() && _spot.value?.recordedAtMs == saved.recordedAtMs) {
                val updated = saved.copy(address = address)
                persist(appCtx, updated)
                Log.i(TAG, "PARKING: resolved address=$address")
            }
        }
    }

    fun openWalkNavigation(context: Context, spot: ParkingSpot) {
        val provider = runCatching { MapApps.selected(context) }.getOrNull()
        val primaryUri = ParkingSpotPolicy.buildWalkToCarUri(provider, spot.latitude, spot.longitude)
        val fallbackUri = ParkingSpotPolicy.buildWalkToCarUri(null, spot.latitude, spot.longitude)
        val launched = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(primaryUri)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        }.getOrDefault(false)
        if (!launched) {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUri)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
        }
    }

    fun clear(context: Context) {
        _spot.value = null
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }

    private fun Location.toSample() = LocationSample(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = if (hasAccuracy()) accuracy else 0f,
        timeMs = time,
    )

    @SuppressLint("MissingPermission")
    private suspend fun fetchCurrentLocation(
        lm: LocationManager,
        providers: List<String>,
        appCtx: Context,
    ): LocationSample? {
        val target = providers.firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
            ?: return null
        val deferred = CompletableDeferred<LocationSample?>()
        val signal = CancellationSignal()
        return try {
            lm.getCurrentLocation(target, signal, ContextCompat.getMainExecutor(appCtx)) { loc ->
                deferred.complete(loc?.toSample())
            }
            withTimeoutOrNull(4_000L) { deferred.await() }
        } catch (_: Throwable) {
            null
        } finally {
            signal.cancel()
        }
    }

    private fun reverseGeocode(appCtx: Context, lat: Double, lon: Double): String {
        if (!Geocoder.isPresent()) return ""
        return runCatching {
            @Suppress("DEPRECATION")
            val list = Geocoder(appCtx, Locale.CHINA).getFromLocation(lat, lon, 1)
            val addr = list?.firstOrNull() ?: return@runCatching ""
            listOfNotNull(addr.thoroughfare, addr.subThoroughfare, addr.featureName)
                .distinct()
                .joinToString("")
                .ifBlank { addr.getAddressLine(0).orEmpty() }
                .take(48)
        }.getOrDefault("")
    }

    private fun persist(appCtx: Context, spot: ParkingSpot) {
        _spot.value = spot
        appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_LAT, java.lang.Double.doubleToRawLongBits(spot.latitude))
            .putLong(KEY_LON, java.lang.Double.doubleToRawLongBits(spot.longitude))
            .putFloat(KEY_ACC, spot.accuracyMeters)
            .putLong(KEY_TIME, spot.recordedAtMs)
            .putString(KEY_ADDR, spot.address)
            .putString(KEY_SOURCE, spot.source)
            .apply()
    }
}
