package com.evexhaust.android.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.RawGpsFix

sealed interface GpsStartResult {
    data object Started : GpsStartResult
    data object PermissionMissing : GpsStartResult
    data object ProviderDisabled : GpsStartResult
    data object ProviderUnavailable : GpsStartResult
}

/**
 * Reads only speed, accuracy, and monotonic timestamp from Android GPS_PROVIDER.
 * Never accesses or logs geographic position fields.
 */
class AndroidGpsLocationAdapter(
    private val context: Context,
    private val clock: MonotonicClock = AndroidMonotonicClock(),
    private val locationManager: LocationManager? = context.getSystemService(LocationManager::class.java),
) {
    private val lock = Any()
    private var activeListener: LocationListener? = null

    val isRegistered: Boolean
        get() = synchronized(lock) { activeListener != null }

    @SuppressLint("MissingPermission")
    fun start(
        onFix: (RawGpsFix) -> Unit,
        onProviderDisabled: () -> Unit = {},
    ): GpsStartResult {
        stop()

        if (!hasFineLocationPermission()) {
            return GpsStartResult.PermissionMissing
        }

        val manager = locationManager ?: return GpsStartResult.ProviderUnavailable
        if (!hasGpsProvider(manager)) {
            return GpsStartResult.ProviderUnavailable
        }
        if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            return GpsStartResult.ProviderDisabled
        }

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                onFix(toRawGpsFix(location))
            }

            override fun onProviderDisabled(provider: String) {
                if (provider == LocationManager.GPS_PROVIDER) {
                    onProviderDisabled()
                }
            }
        }

        return try {
            manager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                MIN_TIME_MS,
                MIN_DISTANCE_M,
                listener,
                Looper.getMainLooper(),
            )
            synchronized(lock) {
                activeListener = listener
            }
            GpsStartResult.Started
        } catch (_: SecurityException) {
            GpsStartResult.PermissionMissing
        } catch (_: IllegalArgumentException) {
            GpsStartResult.ProviderUnavailable
        }
    }

    fun stop() {
        val listenerToRemove = synchronized(lock) {
            val current = activeListener
            activeListener = null
            current
        }
        if (listenerToRemove != null) {
            locationManager?.removeUpdates(listenerToRemove)
        }
    }

    private fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    private fun hasGpsProvider(manager: LocationManager): Boolean =
        manager.allProviders.contains(LocationManager.GPS_PROVIDER)

    private fun toRawGpsFix(location: Location): RawGpsFix {
        val timestampNanos = location.elapsedRealtimeNanos.takeIf { it > 0L } ?: clock.nowNanos()
        val hasSpeed = location.hasSpeed()
        val speedMps = if (hasSpeed) location.speed else 0f
        val hasSpeedAccuracy = location.hasSpeedAccuracy()
        val speedAccuracyMps = if (hasSpeedAccuracy) location.speedAccuracyMetersPerSecond else Float.NaN
        return RawGpsFix(
            timestampNanos = timestampNanos,
            hasSpeed = hasSpeed,
            speedMps = speedMps,
            horizontalAccuracyM = location.accuracy,
            hasSpeedAccuracy = hasSpeedAccuracy,
            speedAccuracyMps = speedAccuracyMps,
        )
    }

    companion object {
        const val MIN_TIME_MS = 1000L
        const val MIN_DISTANCE_M = 0f
    }
}
