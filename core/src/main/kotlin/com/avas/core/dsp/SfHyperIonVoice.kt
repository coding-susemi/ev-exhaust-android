package com.avas.core.dsp

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Hyper-ion drive voice: heavy sub-harmonic stack, detuned fifth/octave chorus,
 * and a load-gated high-frequency plasma inverter tone on acceleration.
 */
class SfHyperIonVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val subSmoother = OnePoleSmoother(PITCH_TAU_SEC, sampleRateHz, SUB_BASE_HZ)
    private val plasmaEnv = OnePoleSmoother(PLASMA_ENV_TAU_SEC, sampleRateHz, 0f)
    private val outputLpf = BiquadFilter(sampleRateHz)
    private val regenAttackAlpha: Double = computeOnePoleAlpha(REGEN_ATTACK_TAU_SEC, sampleRateHz)
    private val regenReleaseAlpha: Double = computeOnePoleAlpha(REGEN_RELEASE_TAU_SEC, sampleRateHz)

    private var subPhase: Double = 0.0
    private var octAPhase: Double = 0.0
    private var octBPhase: Double = 0.0
    private var fifthAPhase: Double = 0.0
    private var fifthBPhase: Double = 0.0
    private var plasmaPhase: Double = 0.0
    private var regenEnv: Double = 0.0
    private var latestRpm: Float = SUB_BASE_HZ * 2f * RPM_SCALE

    override val currentRpm: Float
        get() = latestRpm

    override val currentGear: Int
        get() = 1

    init {
        outputLpf.setLowPass(OUTPUT_LPF_HZ, BUTTERWORTH_Q)
    }

    override fun renderAtProgress(norm: Float, throttleLoad: Float, decelOverrun: Float): Float {
        val load = if (throttleLoad.isFinite()) throttleLoad.coerceIn(0f, 1f) else 0f
        val cleanOverrun = if (decelOverrun.isFinite()) decelOverrun.coerceIn(0f, 1f) else 0f
        val eTarget = ((cleanOverrun - OVERRUN_DEADZONE) / OVERRUN_ACTIVE_SPAN).coerceIn(0f, 1f) *
            (1f - OVERRUN_LOAD_ATTEN * load)
        val regenAlpha = if (eTarget.toDouble() > regenEnv) regenAttackAlpha else regenReleaseAlpha
        regenEnv += (eTarget.toDouble() - regenEnv) * regenAlpha
        if (regenEnv < REGEN_ENV_FLUSH) regenEnv = 0.0
        val e = regenEnv.toFloat()

        val subTarget = SUB_BASE_HZ + SUB_SPAN_HZ * norm + SUB_LOAD_HZ * load
        val subHz = subSmoother.process(subTarget).toDouble()
        val octaveHz = subHz * 2.0
        latestRpm = (octaveHz * RPM_SCALE).toFloat()

        subPhase = wrapPhase(subPhase + subHz / sampleRateHz.toDouble())
        octAPhase = wrapPhase(octAPhase + octaveHz * OCT_A_RATIO / sampleRateHz.toDouble())
        octBPhase = wrapPhase(octBPhase + octaveHz * OCT_B_RATIO / sampleRateHz.toDouble())
        fifthAPhase = wrapPhase(fifthAPhase + subHz * FIFTH_A_RATIO / sampleRateHz.toDouble())
        fifthBPhase = wrapPhase(fifthBPhase + subHz * FIFTH_B_RATIO / sampleRateHz.toDouble())

        val subStack = ChebyshevHarmonics.evaluate(subPhase, subHz, SUB_HARMONICS) * SUB_NORM
        val octChorus = (
            ChebyshevHarmonics.evaluate(octAPhase, octaveHz * OCT_A_RATIO, OCT_HARMONICS) +
                ChebyshevHarmonics.evaluate(octBPhase, octaveHz * OCT_B_RATIO, OCT_HARMONICS)
            ) * OCT_NORM
        val fifthChorus = (
            ChebyshevHarmonics.evaluate(fifthAPhase, subHz * FIFTH_A_RATIO, FIFTH_HARMONICS) +
                ChebyshevHarmonics.evaluate(fifthBPhase, subHz * FIFTH_B_RATIO, FIFTH_HARMONICS)
            ) * FIFTH_NORM

        val plasmaLevel = plasmaEnv.process(
            PLASMA_LEVEL_GAIN * load * (PLASMA_LOAD_FLOOR + (1f - PLASMA_LOAD_FLOOR) * norm),
        )
        val plasmaHz = PLASMA_BASE_HZ + PLASMA_SPEED_HZ * norm + PLASMA_LOAD_HZ * load
        plasmaPhase = wrapPhase(plasmaPhase + plasmaHz / sampleRateHz.toDouble())
        val plasma = (
            sin(2.0 * PI_PHASE * plasmaPhase).toFloat() +
                PLASMA_H2_MIX * sin(2.0 * PI_PHASE * (plasmaPhase * 2.0)).toFloat()
            ) * plasmaLevel

        val mixed = if (e > 0f) {
            val regenFifth = fifthChorus * (1f + REGEN_FIFTH_BOOST * e)
            val regenPlasma = plasma * (1f - REGEN_PLASMA_CUT * e)
            val regenHarmonic = (REGEN_H3_GAIN * e.toDouble() * cos(6.0 * PI_PHASE * subPhase)).toFloat()
            subStack + octChorus + regenFifth + regenPlasma + regenHarmonic
        } else {
            subStack + octChorus + fifthChorus + plasma
        }
        val filtered = outputLpf.process(mixed)
        return flushSubnormal(filtered * OUTPUT_GAIN)
    }

    override fun reset() {
        subPhase = 0.0
        octAPhase = 0.0
        octBPhase = 0.0
        fifthAPhase = 0.0
        fifthBPhase = 0.0
        plasmaPhase = 0.0
        regenEnv = 0.0
        latestRpm = SUB_BASE_HZ * 2f * RPM_SCALE
        subSmoother.reset(SUB_BASE_HZ)
        plasmaEnv.reset(0f)
        outputLpf.reset()
    }

    private companion object {
        const val PI_PHASE = kotlin.math.PI
        const val SUB_BASE_HZ = 31f
        const val SUB_SPAN_HZ = 130f
        const val SUB_LOAD_HZ = 18f
        const val PITCH_TAU_SEC = 0.06
        const val RPM_SCALE = 10f

        const val OCT_A_RATIO = 1.006
        const val OCT_B_RATIO = 0.994
        const val FIFTH_A_RATIO = 1.005
        const val FIFTH_B_RATIO = 0.995

        const val SUB_NORM = 0.25f
        const val OCT_NORM = 0.085f
        const val FIFTH_NORM = 0.065f

        const val PLASMA_BASE_HZ = 2100f
        const val PLASMA_SPEED_HZ = 1200f
        const val PLASMA_LOAD_HZ = 900f
        const val PLASMA_LEVEL_GAIN = 0.085f
        const val PLASMA_LOAD_FLOOR = 0.18f
        const val PLASMA_ENV_TAU_SEC = 0.045
        const val PLASMA_H2_MIX = 0.56f

        const val OVERRUN_DEADZONE = 0.02f
        const val OVERRUN_ACTIVE_SPAN = 0.98f
        const val OVERRUN_LOAD_ATTEN = 0.65f
        const val REGEN_ATTACK_TAU_SEC = 0.045
        const val REGEN_RELEASE_TAU_SEC = 0.120
        const val REGEN_ENV_FLUSH = 1e-5
        const val REGEN_FIFTH_BOOST = 0.16f
        const val REGEN_PLASMA_CUT = 0.65f
        const val REGEN_H3_GAIN = 0.055

        const val OUTPUT_LPF_HZ = 4800.0
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val OUTPUT_GAIN = 0.42f

        val SUB_HARMONICS = floatArrayOf(1.00f, 0.55f, 0.32f, 0.18f)
        val OCT_HARMONICS = floatArrayOf(1.00f, 0.45f, 0.22f)
        val FIFTH_HARMONICS = floatArrayOf(1.00f, 0.35f)

        fun computeOnePoleAlpha(tauSec: Double, sampleRateHz: Int): Double {
            if (tauSec <= 0.0 || sampleRateHz <= 0) return 1.0
            return 1.0 - exp(-1.0 / (tauSec * sampleRateHz.toDouble()))
        }
    }
}
