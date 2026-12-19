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
}
