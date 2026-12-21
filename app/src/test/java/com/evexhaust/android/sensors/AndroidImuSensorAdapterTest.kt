package com.evexhaust.android.sensors

import android.app.Application
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.test.core.app.ApplicationProvider
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.RawImuSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor

/** Simulated sensor events under Robolectric, not physical scooter field rides. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidImuSensorAdapterTest {

    private lateinit var app: Application
    private lateinit var sensorManager: SensorManager
    private var fakeNowNanos: Long = 7_500_000_000L
    private val fakeClock = MonotonicClock { fakeNowNanos }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        sensorManager = app.getSystemService(SensorManager::class.java)
    }

    @Test
    fun prefersLinearAccelerationMapsSamplesAndUnregistersOnStop() {
        val shadowSm = shadowOf(sensorManager)
        val linearSensor = ShadowSensor.newInstance(Sensor.TYPE_LINEAR_ACCELERATION)
        val accelSensor = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)
        shadowSm.addSensor(linearSensor)
        shadowSm.addSensor(accelSensor)

        val adapter = AndroidImuSensorAdapter(app, fakeClock, sensorManager)
        val samples = mutableListOf<RawImuSample>()

        val result = adapter.start { samples.add(it) }

        assertEquals(ImuStartResult.LinearAccelerationStarted, result)
        assertTrue(adapter.isRegistered)
        assertTrue(adapter.isUsingLinearAcceleration)

        val event = SensorEventBuilder.newBuilder()
            .setSensor(linearSensor)
            .setTimestamp(4_200_000_000L)
            .setValues(floatArrayOf(1.25f, -0.50f, 0.75f))
            .build()
        shadowSm.sendSensorEventToListeners(event)

        assertEquals(1, samples.size)
        val first = samples.single()
        assertEquals(4_200_000_000L, first.timestampNanos)
        assertEquals(1.25f, first.ax, 1e-5f)
        assertEquals(-0.50f, first.ay, 1e-5f)
        assertEquals(0.75f, first.az, 1e-5f)
        assertTrue(first.isLinearAcceleration)
        assertFalse(first.hasRotation)

        val zeroTimestampEvent = SensorEventBuilder.newBuilder()
            .setSensor(linearSensor)
            .setTimestamp(0L)
            .setValues(floatArrayOf(0.1f, 0.2f, 0.3f))
            .build()
        shadowSm.sendSensorEventToListeners(zeroTimestampEvent)
        assertEquals(fakeNowNanos, samples[1].timestampNanos)

        adapter.stop()
        adapter.stop()

        assertFalse(adapter.isRegistered)
        assertFalse(adapter.isUsingLinearAcceleration)

        shadowSm.sendSensorEventToListeners(event)
        assertEquals(2, samples.size)
    }

    @Test
    fun fallsBackToAccelerometerWhenLinearAccelerationIsNullAndUnregistersOnStop() {
        val shadowSm = shadowOf(sensorManager)
        val accelSensor = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)
        shadowSm.addSensor(accelSensor)

        val adapter = AndroidImuSensorAdapter(app, fakeClock, sensorManager)
        val samples = mutableListOf<RawImuSample>()

        val result = adapter.start { samples.add(it) }

        assertEquals(ImuStartResult.AccelerometerFallbackStarted, result)
        assertTrue(adapter.isRegistered)
        assertFalse(adapter.isUsingLinearAcceleration)

        val event = SensorEventBuilder.newBuilder()
            .setSensor(accelSensor)
            .setTimestamp(6_000_000_000L)
            .setValues(floatArrayOf(0.3f, 9.81f, 1.4f))
            .build()
        shadowSm.sendSensorEventToListeners(event)

        assertEquals(1, samples.size)
        val sample = samples.single()
        assertEquals(6_000_000_000L, sample.timestampNanos)
        assertEquals(0.3f, sample.ax, 1e-5f)
        assertEquals(9.81f, sample.ay, 1e-5f)
        assertEquals(1.4f, sample.az, 1e-5f)
        assertFalse(sample.isLinearAcceleration)
        assertFalse(sample.hasRotation)

        adapter.stop()
        assertFalse(adapter.isRegistered)
        assertFalse(adapter.isUsingLinearAcceleration)

        shadowSm.sendSensorEventToListeners(event)
        assertEquals(1, samples.size)
    }

    @Test
    fun returnsSensorUnavailableWhenNeitherImuSensorExists() {
        val adapter = AndroidImuSensorAdapter(app, fakeClock, sensorManager)

        val result = adapter.start { }

        assertEquals(ImuStartResult.SensorUnavailable, result)
        assertFalse(adapter.isRegistered)
        assertFalse(adapter.isUsingLinearAcceleration)
    }

    @Test
    fun rotationVectorWinsAndMapsThreeAndFourElementsUntilBothSensorsStop() {
        val sm = shadowOf(sensorManager)
        val linear = ShadowSensor.newInstance(Sensor.TYPE_LINEAR_ACCELERATION)
        val rotation = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        val game = ShadowSensor.newInstance(Sensor.TYPE_GAME_ROTATION_VECTOR)
        sm.addSensor(linear)
        sm.addSensor(rotation)
        sm.addSensor(game)
        val adapter = AndroidImuSensorAdapter(app, fakeClock, sensorManager)
        val samples = mutableListOf<RawImuSample>()
        assertEquals(ImuStartResult.LinearAccelerationStarted, adapter.start { samples.add(it) })
        val listener = sm.listeners.single()
        assertTrue(sm.hasListener(listener, linear))
        assertTrue(sm.hasListener(listener, rotation))
        assertFalse(sm.hasListener(listener, game))

        emit(rotation, 0.6f, 0f, 0f)
        assertTrue(samples.isEmpty())
        emit(linear, 1f, 2f, 3f)
        assertTrue(samples.single().hasRotation)
        assertEquals(0.6f, samples.single().qx, 1e-6f)
        assertEquals(0.8f, samples.single().qw, 1e-6f)
        emit(rotation, 0f, 2f, 2f, -1f)
        emit(linear, 4f, 5f, 6f)
        assertEquals(2, samples.size)
        assertTrue(samples.last().hasRotation)
        assertEquals(0f, samples.last().qx, 0f)
        assertEquals(2f / 3f, samples.last().qy, 1e-6f)
        assertEquals(2f / 3f, samples.last().qz, 1e-6f)
        assertEquals(-1f / 3f, samples.last().qw, 1e-6f)
        assertEquals(4f, samples.last().ax, 0f)

        adapter.stop()
        assertFalse(sm.hasListener(listener, linear))
        assertFalse(sm.hasListener(listener, rotation))
        emit(rotation, 0f, 0f, 0f, 1f)
        emit(linear, 1f, 2f, 3f)
        assertEquals(2, samples.size)
        adapter.start { samples.add(it) }
        emit(linear, 1f, 2f, 3f)
        assertFalse(samples.last().hasRotation)
        adapter.stop()
    }

    @Test
    fun gameRotationFallbackDropsInvalidQuaternionsAndRecoversWithRawAcceleration() {
        val sm = shadowOf(sensorManager)
        val accel = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)
        val game = ShadowSensor.newInstance(Sensor.TYPE_GAME_ROTATION_VECTOR)
        sm.addSensor(accel)
        sm.addSensor(game)
        val adapter = AndroidImuSensorAdapter(app, fakeClock, sensorManager)
        val samples = mutableListOf<RawImuSample>()
        assertEquals(ImuStartResult.AccelerometerFallbackStarted, adapter.start { samples.add(it) })
        val listener = sm.listeners.single()
        assertTrue(sm.hasListener(listener, accel))
        assertTrue(sm.hasListener(listener, game))

        emit(game, 0f, 0f, 0f)
        emit(accel, 0f, 0f, 9.8f)
        assertTrue(samples.single().hasRotation)
        assertEquals(1f, samples.single().qw, 0f)
        assertFalse(samples.single().isLinearAcceleration)
        for (bad in listOf(
            floatArrayOf(0f, 0f, 0f, 0f),
            floatArrayOf(Float.NaN, 0f, 0f),
            floatArrayOf(0f, 0f, 0f, Float.POSITIVE_INFINITY),
        )) {
            emit(game, *bad)
            emit(accel, 0f, 0f, 9.8f)
            val sample = samples.last()
            assertFalse(sample.hasRotation)
            assertEquals(0f, sample.qx, 0f)
            assertEquals(1f, sample.qw, 0f)
        }
        emit(game, 0f, 0f, 2f)
        emit(accel, 0f, 0f, 9.8f)
        assertEquals(5, samples.size)
        assertTrue(samples.last().hasRotation)
        assertEquals(1f, samples.last().qz, 0f)
        assertEquals(0f, samples.last().qw, 0f)
        adapter.stop()
        assertFalse(sm.hasListener(listener, accel))
        assertFalse(sm.hasListener(listener, game))
    }

    private fun emit(sensor: Sensor, vararg values: Float) {
        val event = SensorEventBuilder.newBuilder()
            .setSensor(sensor)
            .setTimestamp(fakeNowNanos)
            .setValues(values)
            .build()
        shadowOf(sensorManager).sendSensorEventToListeners(event)
    }
}
