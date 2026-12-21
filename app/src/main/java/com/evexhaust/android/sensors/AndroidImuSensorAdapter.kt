package com.evexhaust.android.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.RawImuSample
import kotlin.math.sqrt

sealed interface ImuStartResult {
    data object LinearAccelerationStarted : ImuStartResult
    data object AccelerometerFallbackStarted : ImuStartResult
    data object SensorUnavailable : ImuStartResult
}

/**
 * Streams 3-axis IMU samples via SensorManager using SENSOR_DELAY_GAME.
 * Prefers TYPE_LINEAR_ACCELERATION and falls back to TYPE_ACCELEROMETER when unavailable.
 */
class AndroidImuSensorAdapter(
    context: Context,
    private val clock: MonotonicClock = AndroidMonotonicClock(),
    private val sensorManager: SensorManager? = context.getSystemService(SensorManager::class.java),
) {
    private val lock = Any()
    private var activeListener: SensorEventListener? = null
    private var linearAccelerationActive: Boolean = false

    val isRegistered: Boolean
        get() = synchronized(lock) { activeListener != null }

    val isUsingLinearAcceleration: Boolean
        get() = synchronized(lock) { activeListener != null && linearAccelerationActive }

    fun start(onSample: (RawImuSample) -> Unit): ImuStartResult {
        stop()

        val manager = sensorManager ?: return ImuStartResult.SensorUnavailable

        val linearSensor = manager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        if (linearSensor != null && register(linearSensor, isLinear = true, onSample = onSample)) {
            return ImuStartResult.LinearAccelerationStarted
        }

        val accelSensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accelSensor != null && register(accelSensor, isLinear = false, onSample = onSample)) {
            return ImuStartResult.AccelerometerFallbackStarted
        }

        return ImuStartResult.SensorUnavailable
    }

    fun stop() {
        val listenerToRemove = synchronized(lock) {
            val current = activeListener
            activeListener = null
            linearAccelerationActive = false
            current
        }
        if (listenerToRemove != null) {
            // The same listener owns both registrations.
            sensorManager?.unregisterListener(listenerToRemove)
        }
    }

    private fun register(
        sensor: Sensor,
        isLinear: Boolean,
        onSample: (RawImuSample) -> Unit,
    ): Boolean {
        val manager = sensorManager ?: return false
        val listener = object : SensorEventListener {
            var rotationType = 0
            private var hasRotation = false
            private var qx = 0f
            private var qy = 0f
            private var qz = 0f
            private var qw = 1f

            override fun onSensorChanged(event: SensorEvent?) {
                val values = event?.values ?: return
                val type = event.sensor?.type ?: return
                if (type == rotationType) {
                    updateRotation(values)
                    return
                }
                if (type != sensor.type || values.size < 3) return
                val timestampNanos = if (event.timestamp > 0L) event.timestamp else clock.nowNanos()
                onSample(
                    RawImuSample(
                        timestampNanos = timestampNanos,
                        ax = values[0],
                        ay = values[1],
                        az = values[2],
                        isLinearAcceleration = isLinear,
                        hasRotation = hasRotation,
                        qx = if (hasRotation) qx else 0f,
                        qy = if (hasRotation) qy else 0f,
                        qz = if (hasRotation) qz else 0f,
                        qw = if (hasRotation) qw else 1f,
                    ),
                )
            }

            private fun updateRotation(values: FloatArray) {
                hasRotation = false
                if (values.size < 3) return
                val x = values[0]
                val y = values[1]
                val z = values[2]
                val xyzSquared = x * x + y * y + z * z
                val w = if (values.size >= 4) values[3] else sqrt((1f - xyzSquared).coerceAtLeast(0f))
                val norm = sqrt(xyzSquared + w * w)
                if (!norm.isFinite() || norm < 1e-6f) return
                qx = x / norm
                qy = y / norm
                qz = z / norm
                qw = w / norm
                hasRotation = true
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        synchronized(lock) {
            val rate = SensorManager.SENSOR_DELAY_GAME
            if (!manager.registerListener(listener, sensor, rate)) return false
            for (type in intArrayOf(Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR)) {
                val rotation = manager.getDefaultSensor(type) ?: continue
                if (manager.registerListener(listener, rotation, rate)) {
                    listener.rotationType = type
                    break
                }
            }
            activeListener = listener
            linearAccelerationActive = isLinear
        }
        return true
    }
}
