package com.avas.core.dsp

import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.OutputBoost
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Pure stateless AVAS gain curves, raised-cosine shaping, snapshot sanitization, and PCM16 conversion.
 */
internal object AvasControlCurves {
    const val IDLE_SPEED_GAIN_FLOOR = 0.40f
    const val NORMAL_SPEED_GAIN_FLOOR = 0.42f
    const val OUTDOOR_IDLE_SPEED_GAIN_FLOOR = 0.82f
    const val VOLUME_CURVE_EXP = 1.35f
    const val MAKEUP_DRIVE_BOOST = 2.00f
    const val MAKEUP_DRIVE_NORMAL = 1.0f
    const val SOFT_SAT_KNEE = 0.80
    const val SOFT_SAT_CEILING = 1.46
    const val HIGH_BOOST_KNEE = 0.72
    const val HIGH_BOOST_CEILING = 0.955
    const val HIGH_BOOST_BLEND_SPAN = 0.5f
    private const val MAX_SAFE_SPEED_KMH = 120f

    fun raisedCosine(progress: Double): Double =
        when {
            progress <= 0.0 -> 0.0
            progress >= 1.0 -> 1.0
            else -> 0.5 * (1.0 - cos(PI * progress))
        }

    fun computeSpeedGain(
        speedKmh: Float,
        taperMode: HighSpeedTaperMode,
        outdoorMaxLoudness: Boolean = false,
        peakSpeedKmh: Int = SoundPeak.DEFAULT_KMH,
        responseCurve: SoundResponseCurve = SoundResponseCurve.RESPONSIVE,
        volumeFollowsPeakSpeed: Boolean = false,
    ): Float {
        if (volumeFollowsPeakSpeed) {
            val safeSpeed = sanitizeSpeed(speedKmh)
            val peak = (if (peakSpeedKmh in SoundPeak.rangeKmh) peakSpeedKmh else SoundPeak.DEFAULT_KMH).toFloat()
            val floor = if (outdoorMaxLoudness) OUTDOOR_IDLE_SPEED_GAIN_FLOOR else NORMAL_SPEED_GAIN_FLOOR
            if (safeSpeed <= peak) {
                val shaped = responseCurve.apply((safeSpeed / peak).toDouble()).toFloat()
                return floor + (1.00f - floor) * shaped
            }
            val over = safeSpeed - peak
            val span = (SoundPeak.CAP_KMH - peak).coerceAtLeast(1f)
            val frac = (over / span).coerceIn(0f, 1f)
            return computeHighSpeedTaperGain(frac, taperMode, outdoorMaxLoudness)
        }
        if (outdoorMaxLoudness) {
            if (speedKmh <= 2f) {
                val frac = (speedKmh / 2f).coerceIn(0f, 1f)
                return OUTDOOR_IDLE_SPEED_GAIN_FLOOR + 0.04f * frac
            }
            if (speedKmh <= 5f) {
                val frac = (speedKmh - 2f) / 3f
                return 0.86f + 0.06f * frac
            }
            if (speedKmh <= 10f) {
                val frac = (speedKmh - 5f) / 5f
                return 0.92f + 0.04f * frac
            }
            if (speedKmh <= 25f) {
                val frac = (speedKmh - 10f) / 15f
                return 0.96f + 0.04f * frac
            }
            val frac = ((speedKmh - 25f) / 55f).coerceIn(0f, 1f)
            return computeHighSpeedTaperGain(frac, taperMode, outdoorMaxLoudness = true)
        }
        if (speedKmh <= 2f) {
            val frac = (speedKmh / 2f).coerceIn(0f, 1f)
            return NORMAL_SPEED_GAIN_FLOOR + 0.14f * frac
        }
        if (speedKmh <= 5f) {
            val frac = (speedKmh - 2f) / 3f
            return 0.56f + (0.76f - 0.56f) * frac
        }
        if (speedKmh <= 10f) {
            val frac = (speedKmh - 5f) / 5f
            return 0.76f + (0.82f - 0.76f) * frac
        }
        if (speedKmh <= 25f) {
            val frac = (speedKmh - 10f) / 15f
            return 0.82f + (1.00f - 0.82f) * frac
        }
        val frac = ((speedKmh - 25f) / 55f).coerceIn(0f, 1f)
        return computeHighSpeedTaperGain(frac, taperMode, outdoorMaxLoudness = false)
    }

    private fun computeHighSpeedTaperGain(
        frac: Float,
        taperMode: HighSpeedTaperMode,
        outdoorMaxLoudness: Boolean,
    ): Float = if (outdoorMaxLoudness) {
        when (taperMode) {
            HighSpeedTaperMode.GENTLE_PLATEAU -> 1.00f - 0.02f * frac
            HighSpeedTaperMode.STANDARD_TAPER -> 1.00f - 0.06f * frac
            HighSpeedTaperMode.NONE -> 1.00f
        }
    } else {
        when (taperMode) {
            HighSpeedTaperMode.GENTLE_PLATEAU -> 1.00f - 0.10f * frac
            HighSpeedTaperMode.STANDARD_TAPER -> (1.00f - 0.44f * frac).coerceAtLeast(0.40f)
            HighSpeedTaperMode.NONE -> 1.00f
        }
    }

    fun softSaturate(
        sample: Float,
        knee: Double = SOFT_SAT_KNEE,
        ceiling: Double = SOFT_SAT_CEILING,
    ): Float {
        if (!sample.isFinite()) return 0f
        val x = sample.toDouble()
        val absX = abs(x)
        if (absX <= knee) return flushSubnormal(sample)
        val headroom = ceiling - knee
        val shaped = knee + headroom * tanh((absX - knee) / headroom)
        val signed = if (x >= 0.0) shaped else -shaped
        return flushSubnormal(signed.toFloat())
    }

    fun boostDriveForMultiplier(multiplier: Float): Float =
        OutputBoost.sanitize(multiplier)

    fun initialBoostDrive(config: SynthConfig): Float =
        boostDriveForMultiplier(config.outputBoostMultiplier)

    fun sanitizeUnit(value: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

    fun sanitizeSpeed(value: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, MAX_SAFE_SPEED_KMH) else 0f

    fun sanitizeSnapshot(snapshot: SynthControlSnapshot): SynthControlSnapshot {
        val cleanSpeed = sanitizeSpeed(snapshot.speedKmh)
        val cleanLoad = sanitizeUnit(snapshot.throttleLoad)
        val cleanOverrun = sanitizeUnit(snapshot.decelOverrun)
        val cleanVol = sanitizeUnit(snapshot.userVolume)
        val cleanBoost = OutputBoost.sanitize(snapshot.outputBoostMultiplier)
        val cleanManualShiftDelta = snapshot.manualShiftDelta.coerceIn(-1, 1)
        val cleanManualShiftSeq = snapshot.manualShiftSeq.coerceAtLeast(0L)
        val cleanIgnitionTriggerSeq = snapshot.ignitionTriggerSeq.coerceAtLeast(0L)
        val cleanTakeoffTriggerSeq = snapshot.takeoffTriggerSeq.coerceAtLeast(0L)
        if (
            cleanSpeed == snapshot.speedKmh &&
            cleanLoad == snapshot.throttleLoad &&
            cleanOverrun == snapshot.decelOverrun &&
            cleanVol == snapshot.userVolume &&
            cleanBoost == snapshot.outputBoostMultiplier &&
            cleanManualShiftDelta == snapshot.manualShiftDelta &&
            cleanManualShiftSeq == snapshot.manualShiftSeq &&
            cleanIgnitionTriggerSeq == snapshot.ignitionTriggerSeq &&
            cleanTakeoffTriggerSeq == snapshot.takeoffTriggerSeq
        ) {
            return snapshot
        }
        return snapshot.copy(
            speedKmh = cleanSpeed,
            throttleLoad = cleanLoad,
            decelOverrun = cleanOverrun,
            userVolume = cleanVol,
            outputBoostMultiplier = cleanBoost,
            manualShiftSeq = cleanManualShiftSeq,
            manualShiftDelta = cleanManualShiftDelta,
            ignitionTriggerSeq = cleanIgnitionTriggerSeq,
            takeoffTriggerSeq = cleanTakeoffTriggerSeq,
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
