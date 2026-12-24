package com.avas.core.dsp

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

internal class OutdoorLoudnessProcessor(sampleRateHz: Int = 48_000) {
    private val mix = ProfileFade(sampleRateHz, 2)
    private val envAttackAlpha = computeAlpha(ENV_ATTACK_TAU_SEC, sampleRateHz)
    private val envReleaseAlpha = computeAlpha(ENV_RELEASE_TAU_SEC, sampleRateHz)
    private val gainAttackAlpha = computeAlpha(GAIN_ATTACK_TAU_SEC, sampleRateHz)
    private val gainReleaseAlpha = computeAlpha(GAIN_RELEASE_TAU_SEC, sampleRateHz)
    private val highCutLpf = BiquadFilter(sampleRateHz).apply {
        setLowPass(minOf(HIGH_CUT_HZ, sampleRateHz * 0.42), BUTTERWORTH_Q)
    }
    private val residualDcBlocker = DcBlocker(RESIDUAL_DC_R)

    private var envSq = 0.0
    private var gainState = 1.0
    private var dcBias = 0.0

    fun process(
        input: Float,
        active: Boolean,
        boostDrive: Float,
        masterVol: Float,
    ): Float {
        if (!active && mix[WET] == 0.0) return input
        mix.advance(if (active) WET else DRY)
        if (mix[WET] == 0.0) {
            resetWetState()
            return input
        }

        val x = if (input.isFinite()) input.toDouble() else 0.0
        val xSq = x * x
        val envAlpha = if (xSq > envSq) envAttackAlpha else envReleaseAlpha
        envSq = flushSubnormal(envSq + envAlpha * (xSq - envSq))
        val rms = sqrt(envSq)

        val drive = if (boostDrive.isFinite()) boostDrive.toDouble().coerceIn(1.0, 5.0) else 1.0
        val vol = if (masterVol.isFinite()) masterVol.toDouble().coerceIn(0.0, 1.0) else 0.0
        val boostLow = (drive - 1.0).coerceIn(0.0, 1.0)
        val boostHigh = ((drive - 2.0) / 3.0).coerceIn(0.0, 1.0)

        val targetRms = (TARGET_RMS_1X + TARGET_RMS_2X_ADD * boostLow + TARGET_RMS_5X_ADD * boostHigh) * vol
        val minDensityGain = MIN_GAIN_1X + MIN_GAIN_2X_ADD * boostLow + MIN_GAIN_5X_ADD * boostHigh

        val gateT = ((rms - GATE_FLOOR_RMS) / GATE_SPAN_RMS).coerceIn(0.0, 1.0)
        val gate = gateT * gateT * (3.0 - 2.0 * gateT)

        val ratioGain = if (rms > RMS_EPSILON && targetRms > 0.0) {
            (targetRms / rms).pow(COMPRESSION_EXPONENT)
        } else {
            1.0
        }
        val clampedGain = maxOf(ratioGain, minDensityGain).coerceIn(MIN_COMP_GAIN, MAX_UPWARD_GAIN)
        val desiredGain = 1.0 + gate * (clampedGain - 1.0)

        val gainAlpha = if (desiredGain < gainState) gainAttackAlpha else gainReleaseAlpha
        gainState = flushSubnormal(gainState + gainAlpha * (desiredGain - gainState))

        val compressed = x * gainState
        val centered = (compressed - dcBias).toFloat()
        val shaped = AvasControlCurves.softSaturate(
            sample = centered,
            knee = SOFT_KNEE,
            ceiling = SOFT_CEILING,
        )
        val filtered = highCutLpf.process(shaped)
        val wetSample = residualDcBlocker.process(filtered).toDouble()
        dcBias = flushSubnormal((dcBias + DC_LEAK * filtered.toDouble()).coerceIn(-DC_BIAS_CLAMP, DC_BIAS_CLAMP))

        val out = mix[DRY] * x + mix[WET] * wetSample
        return flushSubnormal(out.toFloat())
    }

    fun reset() {
        mix.reset()
        resetWetState()
    }

    private fun resetWetState() {
        envSq = 0.0
        gainState = 1.0
        dcBias = 0.0
        highCutLpf.reset()
        residualDcBlocker.reset()
    }

    private companion object {
        const val DRY = 0
        const val WET = 1
        const val ENV_ATTACK_TAU_SEC = 0.008
        const val ENV_RELEASE_TAU_SEC = 0.095
        const val GAIN_ATTACK_TAU_SEC = 0.005
        const val GAIN_RELEASE_TAU_SEC = 0.055
        const val TARGET_RMS_1X = 0.48
        const val TARGET_RMS_2X_ADD = 0.24
        const val TARGET_RMS_5X_ADD = 0.26
        const val MIN_GAIN_1X = 1.40
        const val MIN_GAIN_2X_ADD = 0.25
        const val MIN_GAIN_5X_ADD = 0.50
        const val GATE_FLOOR_RMS = 0.002
        const val GATE_SPAN_RMS = 0.012
        const val RMS_EPSILON = 1e-4
        const val COMPRESSION_EXPONENT = 0.90
        const val MIN_COMP_GAIN = 1.0
        const val MAX_UPWARD_GAIN = 6.5
        const val SOFT_KNEE = 0.56
        const val SOFT_CEILING = 0.935
        const val DC_LEAK = 0.008
        const val RESIDUAL_DC_R = 0.9985
        const val DC_BIAS_CLAMP = 2.0
        const val HIGH_CUT_HZ = 9_000.0
        const val BUTTERWORTH_Q = 0.7071067811865476

        fun computeAlpha(tauSec: Double, sampleRateHz: Int): Double {
            if (tauSec <= 0.0 || sampleRateHz <= 0) return 1.0
            return 1.0 - exp(-1.0 / (tauSec * sampleRateHz.toDouble()))
        }
    }
}
