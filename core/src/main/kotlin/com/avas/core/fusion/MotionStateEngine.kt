package com.avas.core.fusion

import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.SpeedSample
import kotlin.math.max

class MotionStateEngine {
    private var lastTimestampNanos: Long? = null
    private var isExhaustMotionAudible: Boolean = false
    private var unmuteHoldNanos: Long = 0L
    private var muteHoldNanos: Long = 0L
    private var throttleLoad: Float = 0f
    private var decelOverrun: Float = 0f

    fun update(sample: SpeedSample): MotionTelemetry {
        val prevNanos = lastTimestampNanos
        val dtNanos = if (prevNanos != null && sample.timestampNanos > prevNanos) {
            (sample.timestampNanos - prevNanos).coerceAtMost(MAX_DT_NANOS)
        } else {
            0L
        }
        val dtSec = nanosToSeconds(dtNanos)
        if (prevNanos == null || sample.timestampNanos >= prevNanos) {
            lastTimestampNanos = sample.timestampNanos
        }

        val speedMps = sanitizeFinite(sample.speedMps).coerceAtLeast(0f)
        val input = SanitizedInput(
            speedMps = speedMps,
            speedKmh = speedMps * MPS_TO_KMH,
            accelMps2 = sanitizeFinite(sample.accelMps2),
            confidence = sanitizeFinite(sample.confidence).coerceIn(0f, 1f),
        )

        updateAudibilityHysteresis(dtNanos, input, sample)
        updateDynamics(dtSec, input, sample)

        val motionState = resolveMotionState(input, sample)

        return MotionTelemetry(
            timestampNanos = sample.timestampNanos,
            speedMps = input.speedMps,
            speedKmh = input.speedKmh,
            accelMps2 = input.accelMps2,
            motionState = motionState,
            throttleLoad = throttleLoad.coerceIn(0f, 1f),
            decelOverrun = decelOverrun.coerceIn(0f, 1f),
            isExhaustMotionAudible = isExhaustMotionAudible,
            isTakeoffActive = sample.isTakeoffActive && !sample.isStale,
            isStale = sample.isStale,
            confidence = input.confidence,
            sourceKind = sample.sourceKind,
        )
    }

    fun reset() {
        lastTimestampNanos = null
        isExhaustMotionAudible = false
        unmuteHoldNanos = 0L
        muteHoldNanos = 0L
        throttleLoad = 0f
        decelOverrun = 0f
    }

    private fun updateAudibilityHysteresis(dtNanos: Long, input: SanitizedInput, sample: SpeedSample) {
        if (!isExhaustMotionAudible) {
            val shouldUnmute = !sample.isStale && (
                (sample.isTakeoffActive && input.speedKmh >= UNMUTE_TAKEOFF_KMH) ||
                    input.speedKmh >= UNMUTE_SPEED_KMH
                )
            unmuteHoldNanos = if (shouldUnmute) unmuteHoldNanos + dtNanos else 0L
            if (unmuteHoldNanos >= UNMUTE_HOLD_NANOS) {
                isExhaustMotionAudible = true
                muteHoldNanos = 0L
            }
            return
        }

        if (sample.isStale && input.speedKmh <= MUTE_SPEED_KMH) {
            isExhaustMotionAudible = false
            unmuteHoldNanos = 0L
            muteHoldNanos = 0L
            return
        }

        val shouldMute = input.speedKmh <= MUTE_SPEED_KMH && !sample.isTakeoffActive
        muteHoldNanos = if (shouldMute) muteHoldNanos + dtNanos else 0L
        if (muteHoldNanos >= MUTE_HOLD_NANOS) {
            isExhaustMotionAudible = false
            unmuteHoldNanos = 0L
        }
    }

    private fun updateDynamics(dtSec: Float, input: SanitizedInput, sample: SpeedSample) {
        val throttleTarget = if (!isExhaustMotionAudible || sample.isStale) {
            0f
        } else {
            val accelLoad = (input.accelMps2 / THROTTLE_ACCEL_FULL_MPS2).coerceIn(0f, 1f)
            val cruiseLoad = (input.speedKmh / THROTTLE_CRUISE_REF_KMH).coerceIn(0f, THROTTLE_CRUISE_MAX)
            val takeoffLoad = if (sample.isTakeoffActive) THROTTLE_TAKEOFF_FLOOR else 0f
            val baseLoad = if (input.accelMps2 < DECEL_THROTTLE_CUT_MPS2) {
                0f
            } else {
                (accelLoad * 0.85f + cruiseLoad).coerceIn(0f, 1f)
            }
            max(takeoffLoad, baseLoad).coerceIn(0f, 1f)
        }
        val throttleAlpha = expSmoothingAlpha(dtSec, THROTTLE_TAU_SEC)
        throttleLoad = (throttleLoad + throttleAlpha * (throttleTarget - throttleLoad)).coerceIn(0f, 1f)

        val isOverrunCondition = isExhaustMotionAudible &&
            !sample.isStale &&
            input.accelMps2 < DECEL_OVERRUN_ACCEL_MPS2 &&
            input.speedKmh > DECEL_OVERRUN_MIN_KMH
        val decelTarget = if (isOverrunCondition) {
            ((-input.accelMps2 - (-DECEL_OVERRUN_ACCEL_MPS2)) / DECEL_OVERRUN_SPAN_MPS2).coerceIn(0f, 1f)
        } else {
            0f
        }
        val decelTau = if (decelTarget > decelOverrun) DECEL_ATTACK_TAU_SEC else DECEL_RELEASE_TAU_SEC
        val decelAlpha = expSmoothingAlpha(dtSec, decelTau)
        decelOverrun = (decelOverrun + decelAlpha * (decelTarget - decelOverrun)).coerceIn(0f, 1f)
    }

    private fun resolveMotionState(input: SanitizedInput, sample: SpeedSample): MotionState = when {
        sample.isStale -> MotionState.STALE_FALLBACK
        !isExhaustMotionAudible -> MotionState.STOPPED_MUTED
        sample.isTakeoffActive -> MotionState.TAKEOFF_ANTICIPATION
        (input.accelMps2 < DECEL_OVERRUN_ACCEL_MPS2 && input.speedKmh > DECEL_OVERRUN_MIN_KMH) ||
            decelOverrun > DECEL_STATE_THRESHOLD -> MotionState.COASTING_DECEL
        else -> MotionState.MOVING
    }

    private data class SanitizedInput(
        val speedMps: Float,
        val speedKmh: Float,
        val accelMps2: Float,
        val confidence: Float,
    )

    private companion object {
        const val MAX_DT_NANOS = 250_000_000L
        const val UNMUTE_TAKEOFF_KMH = 1.8f
        const val UNMUTE_SPEED_KMH = 2.2f
        const val UNMUTE_HOLD_NANOS = 150_000_000L
        const val MUTE_SPEED_KMH = 1.0f
        const val MUTE_HOLD_NANOS = 1_200_000_000L
        const val THROTTLE_TAU_SEC = 0.15f
        const val THROTTLE_ACCEL_FULL_MPS2 = 3.0f
        const val THROTTLE_CRUISE_REF_KMH = 40.0f
        const val THROTTLE_CRUISE_MAX = 0.35f
        const val THROTTLE_TAKEOFF_FLOOR = 0.45f
        const val DECEL_THROTTLE_CUT_MPS2 = -0.30f
        const val DECEL_OVERRUN_ACCEL_MPS2 = -0.60f
        const val DECEL_OVERRUN_MIN_KMH = 5.0f
        const val DECEL_OVERRUN_SPAN_MPS2 = 2.40f
        const val DECEL_ATTACK_TAU_SEC = 0.08f
        const val DECEL_RELEASE_TAU_SEC = 0.25f
        const val DECEL_STATE_THRESHOLD = 0.15f
    }
}
