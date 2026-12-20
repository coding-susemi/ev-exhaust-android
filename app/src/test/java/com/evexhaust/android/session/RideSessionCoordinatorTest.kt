package com.evexhaust.android.session

import android.Manifest
import android.app.Application
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.MotionState
import com.evexhaust.android.sensors.AndroidGpsLocationAdapter
import com.evexhaust.android.sensors.AndroidImuSensorAdapter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import kotlin.math.abs
import kotlin.math.sqrt

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RideSessionCoordinatorTest {

    private lateinit var app: Application
    private lateinit var locationManager: LocationManager
    private lateinit var sensorManager: SensorManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        locationManager = app.getSystemService(LocationManager::class.java)
        sensorManager = app.getSystemService(SensorManager::class.java)
    }

    @Test
    fun gpsRideHappyPathTransitionsToMovingDrivesSynthAndUnregistersOnStop() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val shadowLm = shadowOf(locationManager)
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val linearSensor = ShadowSensor.newInstance(Sensor.TYPE_LINEAR_ACCELERATION)
        val shadowSm = shadowOf(sensorManager)
        shadowSm.addSensor(linearSensor)

        var nowNanos = 1_000_000_000L
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { nowNanos }

        val startError = coordinator.start(RideMode.GPS_RIDE)
        assertEquals(SessionError.NONE, startError)
        assertTrue(coordinator.telemetry.value.isRunning)
        assertTrue(coordinator.telemetry.value.gpsActive)
        assertTrue(coordinator.telemetry.value.imuActive)
        assertTrue(coordinator.telemetry.value.imuLinearAccelActive)

        val movingFix = Location(LocationManager.GPS_PROVIDER).apply {
            elapsedRealtimeNanos = nowNanos
            speed = 4.2f
            accuracy = 6.0f
            speedAccuracyMetersPerSecond = 0.5f
        }
        shadowLm.simulateLocation(movingFix)
        shadowOf(Looper.getMainLooper()).idle()

        val imuEvent = SensorEventBuilder.newBuilder()
            .setSensor(linearSensor)
            .setTimestamp(nowNanos)
            .setValues(floatArrayOf(0.8f, 0.2f, 0.1f))
            .build()
        shadowSm.sendSensorEventToListeners(imuEvent)

        repeat(20) {
            nowNanos += STEP_20MS_NANOS
            coordinator.stepOnce(nowNanos)
        }

        val movingTelemetry = coordinator.telemetry.value
        assertEquals(MotionState.MOVING, movingTelemetry.motionTelemetry.motionState)
        assertTrue(movingTelemetry.motionTelemetry.isExhaustMotionAudible)
        assertTrue(movingTelemetry.isMasterOutputEnabled)
        coordinator.updateAudioSettings(AudioControlSettings(peakSpeedKmh = 35))
        val adjusted = coordinator.telemetry.value
        assertEquals(movingTelemetry.motionTelemetry, adjusted.motionTelemetry)
        val live = adjusted.audioSettings.toLiveSnapshot(adjusted.motionTelemetry, adjusted.isMasterOutputEnabled)
        assertEquals(35, live.peakSpeedKmh)
        assertEquals(movingTelemetry.motionTelemetry.speedKmh, live.speedKmh, 0f)

        val activeRms = renderRms(coordinator.synthEngine, blocks = 40)
        assertTrue("Expected audible synth energy when moving, got $activeRms", activeRms > 0.001f)
        assertTrue(
            "Expected positive RPM, got ${coordinator.synthEngine.currentRpm}",
            coordinator.synthEngine.currentRpm > 0f,
        )

        coordinator.stop()

        val stoppedTelemetry = coordinator.telemetry.value
        assertFalse(stoppedTelemetry.isRunning)
        assertFalse(stoppedTelemetry.isMasterOutputEnabled)
        assertFalse(stoppedTelemetry.gpsActive)
        assertFalse(stoppedTelemetry.imuActive)
        assertTrue(shadowLm.locationUpdateListeners.isEmpty())

        renderRms(coordinator.synthEngine, blocks = 5)
        assertEquals(0f, renderMaxAbs(coordinator.synthEngine, blocks = 5), 0f)
    }

    @Test
    fun revokedPermissionSurfacesErrorStaysOutOfSimulatorAndSilencesOutput() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)

        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { 1_000_000_000L }

        val error = coordinator.start(RideMode.GPS_RIDE)
        val state = coordinator.telemetry.value

        assertEquals(SessionError.GPS_PERMISSION_MISSING, error)
        assertEquals(SessionError.GPS_PERMISSION_MISSING, state.sessionError)
        assertEquals(RideMode.GPS_RIDE, state.mode)
        assertNotEquals(RideMode.SIMULATOR, state.mode)
        assertFalse(state.isRunning)
        assertFalse(state.isMasterOutputEnabled)
        assertFalse(state.gpsActive)
        assertEquals(0f, renderMaxAbs(coordinator.synthEngine, blocks = 5), 0f)
    }

    @Test
    fun disabledGpsProviderSurfacesErrorStaysOutOfSimulatorAndSilencesOutput() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, false)

        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { 1_000_000_000L }

        val error = coordinator.start(RideMode.GPS_RIDE)
        val state = coordinator.telemetry.value

        assertEquals(SessionError.GPS_PROVIDER_DISABLED, error)
        assertEquals(SessionError.GPS_PROVIDER_DISABLED, state.sessionError)
        assertEquals(RideMode.GPS_RIDE, state.mode)
        assertNotEquals(RideMode.SIMULATOR, state.mode)
        assertFalse(state.isRunning)
        assertFalse(state.isMasterOutputEnabled)
        assertFalse(state.gpsActive)
        assertEquals(0f, renderMaxAbs(coordinator.synthEngine, blocks = 5), 0f)
    }

    private fun createCoordinator(
        scope: TestScope,
        dispatcher: TestDispatcher,
        clock: MonotonicClock,
    ): RideSessionCoordinator {
        val deps = RideSessionDependencies(
            gpsAdapter = AndroidGpsLocationAdapter(app, clock, locationManager),
            imuAdapter = AndroidImuSensorAdapter(app, clock, sensorManager),
            exhaustSynthEngine = ExhaustSynthEngine(),
            clock = clock,
        )
        return RideSessionCoordinator(deps, scope, dispatcher)
    }

    internal companion object {
        const val STEP_20MS_NANOS = 20_000_000L
        const val BLOCK_FRAMES = 480

        fun renderRms(engine: ExhaustSynthEngine, blocks: Int): Float {
            val buffer = FloatArray(BLOCK_FRAMES)
            var sumSq = 0.0
            var totalSamples = 0
            repeat(blocks) {
                engine.renderBlockFloat(buffer, BLOCK_FRAMES)
                for (s in buffer) {
                    sumSq += (s * s).toDouble()
                }
                totalSamples += BLOCK_FRAMES
            }
            return sqrt(sumSq / totalSamples.toDouble()).toFloat()
        }

        fun renderMaxAbs(engine: ExhaustSynthEngine, blocks: Int): Float {
            val buffer = FloatArray(BLOCK_FRAMES)
            var peak = 0f
            repeat(blocks) {
                engine.renderBlockFloat(buffer, BLOCK_FRAMES)
                for (s in buffer) {
                    val a = abs(s)
                    if (a > peak) peak = a
                }
            }
            return peak
        }
    }
}
