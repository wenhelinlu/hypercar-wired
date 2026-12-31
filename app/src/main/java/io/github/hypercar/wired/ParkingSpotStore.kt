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
import io.github.hypercar.shizuku.ShizukuTools
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    suspend fun captureCurrentLocation(context: Context, source: String = "manual"): ParkingSpot? =
        withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            val hasFine = ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            val hasCoarse = ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

            var best: LocationSample? = null
            if (hasFine || hasCoarse) {
                val lm = appCtx.getSystemService(LocationManager::class.java)
                if (lm != null) {
                    val providers = buildList {
                        if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
                        add(LocationManager.GPS_PROVIDER)
                        add(LocationManager.NETWORK_PROVIDER)
                    }.filter { runCatching { lm.allProviders.contains(it) }.getOrDefault(false) }

                    val now = System.currentTimeMillis()
                    val samples = providers.mapNotNull { provider ->
                        runCatching { lm.getLastKnownLocation(provider) }.getOrNull()?.toSample()
                    }.toMutableList()

                    best = ParkingSpotPolicy.pickBestLocation(samples, now)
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
                }
            }

            // Fallback via Root/Shizuku dumpsys location when runtime location permission isn't granted.
            var resolvedSource = source
            if (best == null && ShizukuTools.isReady) {
                val dump = runCatching {
                    ShizukuTools.exec("dumpsys location | grep -E 'last location=Location\\[' | head -n 16", 3_000)
                }.getOrNull()
                val now = System.currentTimeMillis()
                val parsed = dump?.takeIf { it.ok }?.out?.let {
                    ParkingSpotPolicy.parseDumpsysLocations(it, now)
                }.orEmpty()
                best = ParkingSpotPolicy.pickBestLocation(parsed, now)
                if (best != null) resolvedSource = "$source-shell"
            }

            val chosen = best ?: return@withContext null
            val address = reverseGeocode(appCtx, chosen.latitude, chosen.longitude)
            ParkingSpot(
                latitude = chosen.latitude,
                longitude = chosen.longitude,
                accuracyMeters = chosen.accuracyMeters,
                recordedAtMs = System.currentTimeMillis(),
                address = address,
                source = resolvedSource,
            )
        }

    fun recordOnDisconnect(context: Context, source: String = "wired") {
        if (!CarUiSettings.autoRecordParking) return
        val appCtx = context.applicationContext
        init(appCtx)

        scope.launch {
            val saved = captureCurrentLocation(appCtx, source)
            if (saved == null) {
                Log.i(TAG, "PARKING: no usable location on disconnect (perm/shell unavailable)")
                return@launch
            }
            persist(appCtx, saved)
            Log.i(
                TAG,
                "PARKING: recorded (${String.format(Locale.US, "%.5f", saved.latitude)}, " +
                    "${String.format(Locale.US, "%.5f", saved.longitude)}) " +
                    "${ParkingSpotPolicy.formatAccuracyLabel(saved.accuracyMeters)} " +
                    "source=${saved.source} addr=${saved.address}",
            )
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
