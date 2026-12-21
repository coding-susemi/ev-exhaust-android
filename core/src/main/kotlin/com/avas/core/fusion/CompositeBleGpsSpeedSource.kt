package com.avas.core.fusion

import com.avas.core.telemetry.RawBleCscMeasurement
import com.avas.core.telemetry.RawGpsFix
import com.avas.core.telemetry.RawImuSample
import com.avas.core.telemetry.SpeedSample
import com.avas.core.telemetry.SpeedSampleListener
import com.avas.core.telemetry.SpeedSource
import com.avas.core.telemetry.SpeedSourceKind
import kotlin.math.abs

class CompositeBleGpsSpeedSource(
    private val gpsImuSource: GpsImuFusionSource,
    private val bleCscDecoder: BleCscDecoder,
) : SpeedSource {

    private val lock = Any()
    private var listener: SpeedSampleListener? = null
    private var isRunning: Boolean = false

    private var gpsAvailable: Boolean = true
    private var bleDisconnected: Boolean = false
    private var isBleActive: Boolean = false
    private var lastTickNanos: Long? = null
    private var lastOutputSpeedMps: Float = 0f
    private var isHandoffSlewActive: Boolean = false

    override val kind: SpeedSourceKind
        get() = synchronized(lock) {
            if (isBleActive) SpeedSourceKind.BLE_CSC else gpsImuSource.kind
        }

    val isGpsAvailable: Boolean
        get() = synchronized(lock) { gpsAvailable }

    val isBleConnected: Boolean
        get() = synchronized(lock) { !bleDisconnected }

    fun setGpsAvailable(available: Boolean) {
        synchronized(lock) {
            gpsAvailable = available
        }
    }

    fun setBleConnected(connected: Boolean) {
        synchronized(lock) {
            if (connected) {
                if (bleDisconnected) {
                    bleDisconnected = false
                    // Require a fresh baseline + valid delta before promoting after reconnect.
                    bleCscDecoder.reset()
                }
            } else {
                bleDisconnected = true
                bleCscDecoder.reset()
            }
        }
    }

    fun setWheelCircumferenceM(meters: Float) {
        synchronized(lock) {
            bleCscDecoder.setWheelCircumferenceM(meters)
        }
    }

    fun onBleMeasurement(measurement: RawBleCscMeasurement): SpeedSample? = synchronized(lock) {
        if (bleDisconnected) {
            null
        } else {
            bleCscDecoder.onMeasurement(measurement)
        }
    }

    fun onGpsFix(fix: RawGpsFix): Boolean = synchronized(lock) {
        if (!gpsAvailable) {
            false
        } else {
            gpsImuSource.onGpsFix(fix)
        }
    }

    fun onImuSample(sample: RawImuSample) {
        synchronized(lock) {
            gpsImuSource.onImuSample(sample)
        }
    }

    override fun start(listener: SpeedSampleListener) {
        synchronized(lock) {
            this.listener = listener
            this.isRunning = true
        }
    }

    override fun stop() {
        synchronized(lock) {
            isRunning = false
            listener = null
        }
    }

    override fun reset() {
        synchronized(lock) {
            gpsImuSource.reset()
            bleCscDecoder.reset()
            gpsAvailable = true
            bleDisconnected = false
            isBleActive = false
            lastTickNanos = null
            lastOutputSpeedMps = 0f
            isHandoffSlewActive = false
        }
    }

    override fun tick(nowNanos: Long): SpeedSample {
        val outputSample: SpeedSample
        val activeListener: SpeedSampleListener?

        synchronized(lock) {
            val prevTick = lastTickNanos
            val dtSec = if (prevTick != null && nowNanos > prevTick) {
                nanosToSeconds(nowNanos - prevTick).coerceAtMost(MAX_TICK_DT_SEC)
            } else {
                0f
            }
            if (prevTick == null || nowNanos >= prevTick) {
                lastTickNanos = nowNanos
            }

            // Always advance GPS+IMU so its filter and IMU takeoff tracker remain warm and synced.
            val gpsSample = gpsImuSource.tick(nowNanos)
            val bleSample = if (!bleDisconnected) bleCscDecoder.tick(nowNanos) else null

            val activeBleSample = if (
                !bleDisconnected &&
                bleSample != null &&
                !bleSample.isStale &&
                bleCscDecoder.hasValidDelta &&
                bleCscDecoder.isFreshAt(nowNanos)
            ) {
                bleSample
            } else {
                null
            }

            val wasBleActive = isBleActive
            outputSample = when {
                activeBleSample != null -> {
                    isBleActive = true
                    isHandoffSlewActive = false
                    val cleanSpeed = sanitizeFinite(activeBleSample.speedMps).coerceAtLeast(0f)
                    lastOutputSpeedMps = cleanSpeed
                    SpeedSample(
                        timestampNanos = nowNanos,
                        speedMps = cleanSpeed,
                        accelMps2 = sanitizeFinite(activeBleSample.accelMps2),
                        confidence = sanitizeFinite(activeBleSample.confidence).coerceIn(0f, 1f),
                        isTakeoffActive = false,
                        isStale = false,
                        sourceKind = SpeedSourceKind.BLE_CSC,
                    )
                }

                !gpsAvailable -> {
                    isBleActive = false
                    isHandoffSlewActive = false
                    lastOutputSpeedMps = 0f
                    SpeedSample(
                        timestampNanos = nowNanos,
                        speedMps = 0f,
                        accelMps2 = 0f,
                        confidence = 0f,
                        isTakeoffActive = false,
                        isStale = true,
                        sourceKind = if (wasBleActive) SpeedSourceKind.BLE_CSC else gpsImuSource.kind,
                    )
                }

                else -> {
                    isBleActive = false
                    if (wasBleActive) {
                        isHandoffSlewActive = true
                    }

                    val targetSpeedMps = sanitizeFinite(gpsSample.speedMps).coerceAtLeast(0f)
                    val prevSpeedMps = lastOutputSpeedMps
                    val emittedSpeedMps: Float
                    val emittedAccelMps2: Float

                    if (isHandoffSlewActive) {
                        val maxDelta = HANDOFF_SLEW_LIMIT_MPS2 * dtSec
                        val diff = targetSpeedMps - prevSpeedMps
                        if (abs(diff) <= maxDelta + SLEW_CONVERGENCE_EPS_MPS) {
                            emittedSpeedMps = targetSpeedMps
                            isHandoffSlewActive = false
                            emittedAccelMps2 = if (dtSec > 0f && abs(diff) > SLEW_CONVERGENCE_EPS_MPS) {
                                ((emittedSpeedMps - prevSpeedMps) / dtSec).coerceIn(MIN_ACCEL_MPS2, MAX_ACCEL_MPS2)
                            } else {
                                sanitizeFinite(gpsSample.accelMps2)
                            }
                        } else {
                            val step = if (diff > 0f) maxDelta else -maxDelta
                            emittedSpeedMps = (prevSpeedMps + step).coerceAtLeast(0f)
                            emittedAccelMps2 = if (dtSec > 0f) {
                                ((emittedSpeedMps - prevSpeedMps) / dtSec).coerceIn(MIN_ACCEL_MPS2, MAX_ACCEL_MPS2)
                            } else {
                                0f
                            }
                        }
                    } else {
                        emittedSpeedMps = targetSpeedMps
                        emittedAccelMps2 = sanitizeFinite(gpsSample.accelMps2)
                    }

                    lastOutputSpeedMps = emittedSpeedMps
                    val effectiveTakeoffActive = !gpsSample.isStale &&
                        gpsSample.isTakeoffActive &&
                        !isHandoffSlewActive &&
                        emittedSpeedMps <= TAKEOFF_SYNC_MAX_SPEED_MPS

                    SpeedSample(
                        timestampNanos = nowNanos,
                        speedMps = emittedSpeedMps,
                        accelMps2 = emittedAccelMps2,
                        confidence = sanitizeFinite(gpsSample.confidence).coerceIn(0f, 1f),
                        isTakeoffActive = effectiveTakeoffActive,
                        isStale = gpsSample.isStale,
                        sourceKind = gpsSample.sourceKind,
                    )
                }
            }
            activeListener = if (isRunning) listener else null
        }

        activeListener?.onSpeedSample(outputSample)
        return outputSample
    }

    companion object {
        const val HANDOFF_SLEW_LIMIT_MPS2 = 6.0f
        private const val SLEW_CONVERGENCE_EPS_MPS = 1e-3f
        private const val TAKEOFF_SYNC_MAX_SPEED_MPS = 2.50f
        private const val MAX_TICK_DT_SEC = 0.25f
        private const val MIN_ACCEL_MPS2 = -15f
        private const val MAX_ACCEL_MPS2 = 15f
    }
}
