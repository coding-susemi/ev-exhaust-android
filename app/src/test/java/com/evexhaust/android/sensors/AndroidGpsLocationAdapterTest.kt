package com.evexhaust.android.sensors

import android.Manifest
import android.app.Application
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.RawGpsFix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidGpsLocationAdapterTest {

    private lateinit var app: Application
    private lateinit var locationManager: LocationManager
    private var fakeNowNanos: Long = 9_000_000_000L
    private val fakeClock = MonotonicClock { fakeNowNanos }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        locationManager = app.getSystemService(LocationManager::class.java)
    }

    @Test
    fun startsMapsSpeedAccuracyTimestampAndUnregistersCleanlyOnStop() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val shadowLm = shadowOf(locationManager)
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)

        val adapter = AndroidGpsLocationAdapter(app, fakeClock, locationManager)
        val received = mutableListOf<RawGpsFix>()

        val result = adapter.start(onFix = { received.add(it) })

        assertEquals(GpsStartResult.Started, result)
        assertTrue(adapter.isRegistered)
        assertEquals(1, shadowLm.locationUpdateListeners.size)

        val fixWithSpeed = Location(LocationManager.GPS_PROVIDER).apply {
            elapsedRealtimeNanos = 5_123_456_789L
            speed = 4.2f
            accuracy = 6.0f
            speedAccuracyMetersPerSecond = 0.5f
        }
        shadowLm.simulateLocation(fixWithSpeed)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, received.size)
        val mapped = received.single()
        assertEquals(5_123_456_789L, mapped.timestampNanos)
        assertTrue(mapped.hasSpeed)
        assertEquals(4.2f, mapped.speedMps, 1e-4f)
        assertEquals(6.0f, mapped.horizontalAccuracyM, 1e-4f)
        assertTrue(mapped.hasSpeedAccuracy)
        assertEquals(0.5f, mapped.speedAccuracyMps, 1e-4f)

        val fixWithoutSpeedOrTimestamp = Location(LocationManager.GPS_PROVIDER).apply {
            time = 2_000L
            elapsedRealtimeNanos = 0L
            accuracy = 8.0f
        }
        adapter.stop()
        assertEquals(GpsStartResult.Started, adapter.start(onFix = { received.add(it) }))
        shadowLm.simulateLocation(fixWithoutSpeedOrTimestamp)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(2, received.size)
        val fallback = received[1]
        assertEquals(fakeNowNanos, fallback.timestampNanos)
        assertFalse(fallback.hasSpeed)
        assertEquals(0f, fallback.speedMps, 0f)
        assertFalse(fallback.hasSpeedAccuracy)
        assertTrue(fallback.speedAccuracyMps.isNaN())

        adapter.stop()
        adapter.stop()

        assertFalse(adapter.isRegistered)
        assertTrue(shadowLm.locationUpdateListeners.isEmpty())
    }

    @Test
    fun returnsPermissionMissingWhenFineLocationRevoked() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val shadowLm = shadowOf(locationManager)
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)

        val adapter = AndroidGpsLocationAdapter(app, fakeClock, locationManager)

        val result = adapter.start(onFix = { })

        assertEquals(GpsStartResult.PermissionMissing, result)
        assertFalse(adapter.isRegistered)
        assertTrue(shadowLm.locationUpdateListeners.isEmpty())
    }

    @Test
    fun returnsProviderDisabledWhenGpsProviderDisabled() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val shadowLm = shadowOf(locationManager)
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, false)

        val adapter = AndroidGpsLocationAdapter(app, fakeClock, locationManager)

        val result = adapter.start(onFix = { })

        assertEquals(GpsStartResult.ProviderDisabled, result)
        assertFalse(adapter.isRegistered)
        assertTrue(shadowLm.locationUpdateListeners.isEmpty())
    }

    @Test
    fun returnsProviderUnavailableWhenLocationManagerAbsent() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val adapter = AndroidGpsLocationAdapter(app, fakeClock, locationManager = null)

        val result = adapter.start(onFix = { })

        assertEquals(GpsStartResult.ProviderUnavailable, result)
        assertFalse(adapter.isRegistered)
    }

    @Test
    fun sensorsAndSessionSourcesNeverReferencePositionCoordinatesOrPlayServices() {
        // Privacy & dependency architecture invariant (retention bar: security/privacy boundary).
        val packageRoot = resolveMainPackageRoot()
        val sourceDirs = listOf(File(packageRoot, "sensors"), File(packageRoot, "session"))
        val kotlinFiles = sourceDirs.flatMap { dir ->
            dir.listFiles { file -> file.isFile && file.extension == "kt" }?.toList().orEmpty()
        }
        assertTrue("Expected at least 5 Kotlin files in sensors/ and session/", kotlinFiles.size >= 5)

        val forbiddenTokens = listOf(
            "lat" + "itude",
            "long" + "itude",
            "alt" + "itude",
            "play-" + "services-location",
            "FusedLocation" + "Provider",
        )

        for (file in kotlinFiles) {
            val content = file.readText()
            for (token in forbiddenTokens) {
                assertFalse(
                    "Forbidden token '$token' found in ${file.name}",
                    content.contains(token, ignoreCase = true),
                )
            }
        }
    }

    private fun resolveMainPackageRoot(): File {
        val candidates = listOf(
            File("src/main/java/com/evexhaust/android"),
            File("app/src/main/java/com/evexhaust/android"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate main Android source root from ${File(".").absolutePath}")
    }
}
