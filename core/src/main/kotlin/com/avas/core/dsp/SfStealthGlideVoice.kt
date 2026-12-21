package com.avas.core.dsp

import kotlin.math.exp
import kotlin.math.sin

/**
 * Stealth glide voice: low-stimulation deep ambient sub with slow breathing
 * and a smooth low-Q airflow resonance for city/night riding.
 */
class SfStealthGlideVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val pitchSmoother = OnePoleSmoother(PITCH_TAU_SEC, sampleRateHz, BASE_HZ)
    private val airBpf = BiquadFilter(sampleRateHz)
    private val outputLpf = BiquadFilter(sampleRateHz)
    private val noise = Xorshift32Noise(Xorshift32Noise.DEFAULT_SEED xor 0x24E7_1B5D)
    private val regenAttackAlpha: Double = computeOnePoleAlpha(REGEN_ATTACK_TAU_SEC, sampleRateHz)
    private val regenReleaseAlpha: Double = computeOnePoleAlpha(REGEN_RELEASE_TAU_SEC, sampleRateHz)

    private var phaseA: Double = 0.0
    private var phaseB: Double = 0.0
    private var lfoPhase: Double = 0.0
    private var regenEnv: Double = 0.0
    private var samplesUntilRefresh: Int = 0
    private var latestRpm: Float = BASE_HZ * RPM_SCALE

    override val currentRpm: Float
        get() = latestRpm

    override val currentGear: Int
        get() = 1

    init {
        outputLpf.setLowPass(OUTPUT_LPF_HZ, BUTTERWORTH_Q)
        refreshFilters(0f, 0f, 0f)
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

        val targetHz = BASE_HZ + HZ_SPAN * norm + LOAD_HZ_GAIN * load
        val baseHz = pitchSmoother.process(targetHz).toDouble()
        latestRpm = (baseHz * RPM_SCALE).toFloat()

        if (samplesUntilRefresh <= 0) {
            refreshFilters(norm, load, e)
            samplesUntilRefresh = CONTROL_REFRESH_INTERVAL
        }
        samplesUntilRefresh--

        phaseA = wrapPhase(phaseA + baseHz / sampleRateHz.toDouble())
        phaseB = wrapPhase(phaseB + baseHz * SHADOW_DETUNE / sampleRateHz.toDouble())
        lfoPhase = wrapPhase(lfoPhase + (LFO_BASE_HZ + LFO_SPEED_HZ * norm) / sampleRateHz.toDouble())

        val subA = ChebyshevHarmonics.evaluate(phaseA, baseHz, SUB_HARMONICS)
        val subB = ChebyshevHarmonics.evaluate(phaseB, baseHz * SHADOW_DETUNE, SHADOW_HARMONICS)
        val breath = (0.84 + 0.16 * sin(2.0 * PI_PHASE * lfoPhase)).toFloat()
        val subTone = (subA + subB * SHADOW_MIX) * SUB_NORM * breath

        val airLevel = AIR_LEVEL_BASE + AIR_LEVEL_SPEED * norm + AIR_LEVEL_LOAD * load
        val airflow = airBpf.process(noise.nextFloat()) * airLevel

        val mixed = if (e > 0f) {
            subTone * (1f - REGEN_SUB_DROP * e) + airflow * (1f + REGEN_AIR_BOOST * e)
        } else {
            subTone + airflow
        }
        val filtered = outputLpf.process(mixed)
        return flushSubnormal(filtered * OUTPUT_GAIN)
    }

    override fun reset() {
        phaseA = 0.0
        phaseB = 0.0
        lfoPhase = 0.0
        regenEnv = 0.0
        samplesUntilRefresh = 0
        latestRpm = BASE_HZ * RPM_SCALE
        pitchSmoother.reset(BASE_HZ)
        airBpf.reset()
        outputLpf.reset()
        noise.reset(Xorshift32Noise.DEFAULT_SEED xor 0x24E7_1B5D)
        refreshFilters(0f, 0f, 0f)
    }

    private fun refreshFilters(norm: Float, load: Float, regenEnv: Float) {
        val baseAirFc = AIR_BASE_HZ + AIR_SPEED_HZ * norm + AIR_LOAD_HZ * load
        val airFc = (if (regenEnv > 0f) baseAirFc * (1.0 - REGEN_AIR_FC_DROP * regenEnv.toDouble()) else baseAirFc)
            .coerceIn(120.0, 1600.0)
        airBpf.setBandPassZeroPeak(airFc, AIR_Q)
    }

    private companion object {
        const val PI_PHASE = kotlin.math.PI
        const val BASE_HZ = 36f
        const val HZ_SPAN = 68f
        const val LOAD_HZ_GAIN = 8f
        const val PITCH_TAU_SEC = 0.08
        const val RPM_SCALE = 10f

        const val SHADOW_DETUNE = 1.0025
        const val SHADOW_MIX = 0.42f
        const val SUB_NORM = 0.58f
        const val LFO_BASE_HZ = 0.25
        const val LFO_SPEED_HZ = 0.35

        const val AIR_BASE_HZ = 100.0
        const val AIR_SPEED_HZ = 260.0
        const val AIR_LOAD_HZ = 50.0
        const val AIR_Q = 0.8
        const val AIR_LEVEL_BASE = 0.044f
        const val AIR_LEVEL_SPEED = 0.046f
        const val AIR_LEVEL_LOAD = 0.030f

        const val OVERRUN_DEADZONE = 0.02f
        const val OVERRUN_ACTIVE_SPAN = 0.98f
        const val OVERRUN_LOAD_ATTEN = 0.65f
        const val REGEN_ATTACK_TAU_SEC = 0.045
        const val REGEN_RELEASE_TAU_SEC = 0.120
        const val REGEN_ENV_FLUSH = 1e-5
        const val REGEN_AIR_FC_DROP = 0.18
        const val REGEN_AIR_BOOST = 0.75f
        const val REGEN_SUB_DROP = 0.105f

        const val OUTPUT_LPF_HZ = 1300.0
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val OUTPUT_GAIN = 0.62f

        val SUB_HARMONICS = floatArrayOf(1.00f, 0.30f, 0.16f)
        val SHADOW_HARMONICS = floatArrayOf(1.00f, 0.20f)

        fun computeOnePoleAlpha(tauSec: Double, sampleRateHz: Int): Double {
            if (tauSec <= 0.0 || sampleRateHz <= 0) return 1.0
            return 1.0 - exp(-1.0 / (tauSec * sampleRateHz.toDouble()))
        }
    }
}
