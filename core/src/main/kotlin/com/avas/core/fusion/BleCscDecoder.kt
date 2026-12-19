package com.avas.core.fusion

import com.avas.core.telemetry.RawBleCscMeasurement
import com.avas.core.telemetry.SpeedSample
import com.avas.core.telemetry.SpeedSampleListener
import com.avas.core.telemetry.SpeedSource
import com.avas.core.telemetry.SpeedSourceKind
import kotlin.math.max

class BleCscDecoder(
    val wheelCircumferenceM: Float = DEFAULT_WHEEL_CIRCUMFERENCE_M,
) : SpeedSource {

    init {
        require(wheelCircumferenceM.isFinite() && wheelCircumferenceM > 0f) {
            "wheelCircumferenceM must be finite and positive, got $wheelCircumferenceM"
        }
    }

    override val kind: SpeedSourceKind = SpeedSourceKind.BLE_CSC

    private var listener: SpeedSampleListener? = null
    private var isRunning: Boolean = false

    private var hasBaseline: Boolean = false
    private var prevWheelRevolutions: Long = 0L
    private var prevWheelEventTime1024: Int = 0
    private var lastPacketNanos: Long = 0L
    private var lastRevChangeNanos: Long = 0L
    private var lastTickNanos: Long? = null

    private var speedMps: Float = 0f
    private var accelMps2: Float = 0f

    override fun start(listener: SpeedSampleListener) {
        this.listener = listener
        this.isRunning = true
    }

    override fun stop() {
        isRunning = false
        listener = null
    }

    override fun reset() {
        hasBaseline = false
        prevWheelRevolutions = 0L
        prevWheelEventTime1024 = 0
        lastPacketNanos = 0L
        lastRevChangeNanos = 0L
        lastTickNanos = null
        speedMps = 0f
        accelMps2 = 0f
    }

    fun onMeasurement(measurement: RawBleCscMeasurement): SpeedSample {
        if (!hasBaseline) {
            hasBaseline = true
            prevWheelRevolutions = measurement.cumulativeWheelRevolutions
            prevWheelEventTime1024 = measurement.lastWheelEventTime1024
            lastPacketNanos = measurement.timestampNanos
            lastRevChangeNanos = measurement.timestampNanos
            lastTickNanos = measurement.timestampNanos
            speedMps = 0f
            accelMps2 = 0f
            return buildSample(measurement.timestampNanos, isStale = false, confidence = 1f)
        }

        if (measurement.timestampNanos <= lastPacketNanos) {
            return buildSample(lastPacketNanos, isStale = false, confidence = 1f)
        }

        val packetDtSec = nanosToSeconds(measurement.timestampNanos - lastPacketNanos)
        val deltaRevs = (measurement.cumulativeWheelRevolutions - prevWheelRevolutions) and UINT32_MASK
        val deltaTimeTicks = (measurement.lastWheelEventTime1024 - prevWheelEventTime1024) and UINT16_MASK

        if (deltaRevs == 0L) {
            lastPacketNanos = measurement.timestampNanos
            lastTickNanos = measurement.timestampNanos
            val noRevAgeSec = max(0f, nanosToSeconds(measurement.timestampNanos - lastRevChangeNanos))
            if (noRevAgeSec > NO_REV_DECAY_SEC) {
                decaySpeed(packetDtSec, NO_REV_DECAY_TAU_SEC)
            }
            return buildSample(measurement.timestampNanos, isStale = false, confidence = 1f)
        }

        if (deltaRevs > MAX_PLAUSIBLE_REV_DELTA || deltaTimeTicks == 0) {
            lastPacketNanos = measurement.timestampNanos
            lastTickNanos = measurement.timestampNanos
            return buildSample(measurement.timestampNanos, isStale = false, confidence = 1f)
        }

        val dtEventSec = deltaTimeTicks.toDouble() / TICKS_PER_SECOND
        val computedSpeedMps = ((deltaRevs.toDouble() * wheelCircumferenceM.toDouble()) / dtEventSec).toFloat()
        if (!computedSpeedMps.isFinite() || computedSpeedMps !in 0f..MAX_PLAUSIBLE_SPEED_MPS) {
            lastPacketNanos = measurement.timestampNanos
            lastTickNanos = measurement.timestampNanos
            return buildSample(measurement.timestampNanos, isStale = false, confidence = 1f)
        }

        val prevSpeed = speedMps
        speedMps = computedSpeedMps
        accelMps2 = ((computedSpeedMps - prevSpeed) / dtEventSec.toFloat()).coerceIn(-15f, 15f)
        prevWheelRevolutions = measurement.cumulativeWheelRevolutions
        prevWheelEventTime1024 = measurement.lastWheelEventTime1024
        lastPacketNanos = measurement.timestampNanos
        lastRevChangeNanos = measurement.timestampNanos
        lastTickNanos = measurement.timestampNanos
        return buildSample(measurement.timestampNanos, isStale = false, confidence = 1f)
    }

    override fun tick(nowNanos: Long): SpeedSample {
        if (!hasBaseline) {
            val zero = SpeedSample.zero(kind, nowNanos)
            if (isRunning) {
                listener?.onSpeedSample(zero)
            }
            return zero
        }

        val prevTick = lastTickNanos
        val dtSec = if (prevTick != null && nowNanos > prevTick) {
            nanosToSeconds(nowNanos - prevTick).coerceAtMost(MAX_TICK_DT_SEC)
        } else {
            0f
        }
        if (prevTick == null || nowNanos >= prevTick) {
            lastTickNanos = nowNanos
        }

        val packetAgeSec = max(0f, nanosToSeconds(nowNanos - lastPacketNanos))
        val noRevAgeSec = max(0f, nanosToSeconds(nowNanos - lastRevChangeNanos))

        val isDisconnected = packetAgeSec > DISCONNECT_STALE_SEC
        when {
            isDisconnected -> decaySpeed(dtSec, STALE_DECAY_TAU_SEC)
            noRevAgeSec > NO_REV_DECAY_SEC -> decaySpeed(dtSec, NO_REV_DECAY_TAU_SEC)
        }

        val sample = buildSample(
            timestampNanos = nowNanos,
            isStale = isDisconnected,
            confidence = if (isDisconnected) 0f else 1f,
        )
        if (isRunning) {
            listener?.onSpeedSample(sample)
        }
        return sample
    }

    private fun decaySpeed(dtSec: Float, tauSec: Float) {
        val prevSpeed = speedMps
        speedMps *= expDecayFactor(dtSec, tauSec)
        if (speedMps < STOP_SNAP_MPS) speedMps = 0f
        if (dtSec > 0f) {
            accelMps2 = ((speedMps - prevSpeed) / dtSec).coerceIn(-15f, 15f)
        }
    }

    private fun buildSample(timestampNanos: Long, isStale: Boolean, confidence: Float): SpeedSample = SpeedSample(
        timestampNanos = timestampNanos,
        speedMps = sanitizeFinite(speedMps).coerceAtLeast(0f),
        accelMps2 = sanitizeFinite(accelMps2),
        confidence = sanitizeFinite(confidence).coerceIn(0f, 1f),
        isTakeoffActive = false,
        isStale = isStale,
        sourceKind = kind,
    )

    private companion object {
        const val DEFAULT_WHEEL_CIRCUMFERENCE_M = 2.096f
        const val UINT16_MASK = 0xFFFF
        const val UINT32_MASK = 0xFFFF_FFFFL
        const val TICKS_PER_SECOND = 1024.0
        const val MAX_PLAUSIBLE_REV_DELTA = 10_000L
        const val MAX_PLAUSIBLE_SPEED_MPS = 50f
        const val NO_REV_DECAY_SEC = 2.0f
        const val DISCONNECT_STALE_SEC = 2.5f
        const val NO_REV_DECAY_TAU_SEC = 0.35f
        const val STALE_DECAY_TAU_SEC = 1.50f
        const val STOP_SNAP_MPS = 0.02f
        const val MAX_TICK_DT_SEC = 0.25f
    }
}
