package com.avas.core.dsp

import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure stateless AVAS gain curves, raised-cosine shaping, snapshot sanitization, and PCM16 conversion.
 */
internal object AvasControlCurves {
    const val IDLE_SPEED_GAIN_FLOOR = 0.22f
    const val VOLUME_CURVE_EXP = 1.5f
    private const val MAX_SAFE_SPEED_KMH = 120f

    fun raisedCosine(progress: Double): Double =
        when {
            progress <= 0.0 -> 0.0
            progress >= 1.0 -> 1.0
            else -> 0.5 * (1.0 - cos(PI * progress))
        }

    fun computeSpeedGain(speedKmh: Float, taperMode: HighSpeedTaperMode): Float {
        if (speedKmh <= 2f) {
            val frac = (speedKmh / 2f).coerceIn(0f, 1f)
            return 0.25f + 0.10f * frac
        }
        if (speedKmh <= 5f) {
            val frac = (speedKmh - 2f) / 3f
            return 0.35f + (0.72f - 0.35f) * frac
        }
        if (speedKmh <= 25f) {
            val frac = (speedKmh - 5f) / 20f
            return 0.72f + (1.00f - 0.72f) * frac
        }
        val over = speedKmh - 25f
        return when (taperMode) {
            HighSpeedTaperMode.GENTLE_PLATEAU -> {
                val frac = (over / 55f).coerceIn(0f, 1f)
                1.00f - 0.10f * frac
            }
            HighSpeedTaperMode.STANDARD_TAPER -> {
                val frac = (over / 55f).coerceIn(0f, 1.0f)
                (1.00f - 0.44f * frac).coerceAtLeast(0.40f)
            }
            HighSpeedTaperMode.NONE -> 1.00f
        }
    }

    fun sanitizeUnit(value: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

    fun sanitizeSpeed(value: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, MAX_SAFE_SPEED_KMH) else 0f

    fun sanitizeSnapshot(snapshot: SynthControlSnapshot): SynthControlSnapshot {
        val cleanSpeed = sanitizeSpeed(snapshot.speedKmh)
        val cleanLoad = sanitizeUnit(snapshot.throttleLoad)
        val cleanOverrun = sanitizeUnit(snapshot.decelOverrun)
        val cleanVol = sanitizeUnit(snapshot.userVolume)
        if (
            cleanSpeed == snapshot.speedKmh &&
            cleanLoad == snapshot.throttleLoad &&
            cleanOverrun == snapshot.decelOverrun &&
            cleanVol == snapshot.userVolume
        ) {
            return snapshot
        }
        return snapshot.copy(
            speedKmh = cleanSpeed,
            throttleLoad = cleanLoad,
            decelOverrun = cleanOverrun,
            userVolume = cleanVol,
        )
    }

    fun initialMasterGain(config: SynthConfig): Float =
        config.volumeMode.gainLinear * sanitizeUnit(config.userVolume).pow(VOLUME_CURVE_EXP)

    fun floatToPcm16(sample: Float): Short {
        if (!sample.isFinite()) return 0
        val scaled = (sample.coerceIn(-1f, 1f) * 32767f).roundToInt()
        return scaled.coerceIn(-32768, 32767).toShort()
    }
}
