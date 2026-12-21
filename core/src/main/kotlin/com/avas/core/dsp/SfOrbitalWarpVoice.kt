package com.avas.core.dsp

import kotlin.math.exp
import kotlin.math.sin

/**
 * Orbital warp voice: formant resonant bandpass sweeps over a low core hum
 * with high-speed shimmer that builds in the upper speed range.
 */
class SfOrbitalWarpVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val pitchSmoother = OnePoleSmoother(PITCH_TAU_SEC, sampleRateHz, BASE_HZ)
    private val formant1 = BiquadFilter(sampleRateHz)
    private val formant2 = BiquadFilter(sampleRateHz)
    private val shimmerBpf = BiquadFilter(sampleRateHz)
    private val outputLpf = BiquadFilter(sampleRateHz)
    private val noise = Xorshift32Noise(Xorshift32Noise.DEFAULT_SEED xor 0x3B7D_9F21)
    private val regenAttackAlpha: Double = computeOnePoleAlpha(REGEN_ATTACK_TAU_SEC, sampleRateHz)
    private val regenReleaseAlpha: Double = computeOnePoleAlpha(REGEN_RELEASE_TAU_SEC, sampleRateHz)

    private var corePhase: Double = 0.0
    private var shimmerPhase: Double = 0.0
    private var regenEnv: Double = 0.0
    private var samplesUntilRefresh: Int = 0
    private var latestRpm: Float = BASE_HZ * RPM_SCALE

    override val currentRpm: Float
        get() = latestRpm

    override val currentGear: Int
        get() = 1

    init {
        shimmerBpf.setBandPassZeroPeak(SHIMMER_BPF_HZ, SHIMMER_Q)
        outputLpf.setLowPass(OUTPUT_LPF_HZ, BUTTERWORTH_Q)
        refreshFilters(BASE_HZ.toDouble(), 0f, 0f, 0f)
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
        val coreHz = pitchSmoother.process(targetHz).toDouble()
        latestRpm = (coreHz * RPM_SCALE).toFloat()

        if (samplesUntilRefresh <= 0) {
            refreshFilters(coreHz, norm, load, e)
            samplesUntilRefresh = CONTROL_REFRESH_INTERVAL
        }
        samplesUntilRefresh--

        corePhase = wrapPhase(corePhase + coreHz / sampleRateHz.toDouble())
        val noiseSample = noise.nextFloat()
        val coreHum = ChebyshevHarmonics.evaluate(corePhase, coreHz, CORE_HARMONICS) * CORE_NORM
        val formantSource = ChebyshevHarmonics.evaluate(corePhase, coreHz, FORMANT_SOURCE_HARMONICS) +
            noiseSample * SOURCE_NOISE_MIX
        val formant = formant1.process(formantSource) * FORMANT1_MIX +
            formant2.process(formantSource) * FORMANT2_MIX

        val shimmerAmt = norm * norm * norm * norm
        val shimmerHz = SHIMMER_BASE_HZ + SHIMMER_SPEED_HZ * norm
        shimmerPhase = wrapPhase(shimmerPhase + shimmerHz / sampleRateHz.toDouble())
        val shimmerTone = sin(2.0 * PI_PHASE * shimmerPhase).toFloat() * SHIMMER_SINE_MIX +
            shimmerBpf.process(noiseSample) * SHIMMER_NOISE_MIX
        val shimmer = shimmerTone * (SHIMMER_LEVEL * shimmerAmt)

        val mixed = if (e > 0f) {
            coreHum +
                formant * FORMANT_NORM * (1f + REGEN_FORMANT_BOOST * e) +
                shimmer * (1f - REGEN_SHIMMER_CUT * e)
        } else {
            coreHum + formant * FORMANT_NORM + shimmer
        }
        val filtered = outputLpf.process(mixed)
        return flushSubnormal(filtered * OUTPUT_GAIN)
    }

    override fun reset() {
        corePhase = 0.0
        shimmerPhase = 0.0
        regenEnv = 0.0
        samplesUntilRefresh = 0
        latestRpm = BASE_HZ * RPM_SCALE
        pitchSmoother.reset(BASE_HZ)
        formant1.reset()
        formant2.reset()
        shimmerBpf.reset()
        outputLpf.reset()
        noise.reset(Xorshift32Noise.DEFAULT_SEED xor 0x3B7D_9F21)
        refreshFilters(BASE_HZ.toDouble(), 0f, 0f, 0f)
    }

    private fun refreshFilters(coreHz: Double, norm: Float, load: Float, regenEnv: Float) {
        val baseFc1 = FORMANT1_BASE_HZ + FORMANT1_SPEED_HZ * norm + FORMANT_LOAD_HZ * load
        val baseFc2 = FORMANT2_BASE_HZ + FORMANT2_SPEED_HZ * norm + FORMANT2_LOAD_HZ * load
        val fc1 = (if (regenEnv > 0f) baseFc1 * (1.0 - REGEN_FORMANT1_FC_DROP * regenEnv.toDouble()) else baseFc1)
            .coerceIn(220.0, 4800.0)
        val fc2 = (if (regenEnv > 0f) baseFc2 * (1.0 - REGEN_FORMANT2_FC_DROP * regenEnv.toDouble()) else baseFc2)
            .coerceIn(400.0, 6400.0)
        formant1.setBandPassZeroPeak(fc1, FORMANT1_Q)
        formant2.setBandPassZeroPeak(fc2, FORMANT2_Q)
    }

    private companion object {
        const val PI_PHASE = kotlin.math.PI
        const val BASE_HZ = 42f
        const val HZ_SPAN = 115f
        const val LOAD_HZ_GAIN = 24f
        const val PITCH_TAU_SEC = 0.07
        const val RPM_SCALE = 10f

        const val CORE_NORM = 0.36f
        const val SOURCE_NOISE_MIX = 0.05f
        const val FORMANT_NORM = 0.13f
        const val FORMANT1_MIX = 0.60f
        const val FORMANT2_MIX = 0.40f
        const val FORMANT1_BASE_HZ = 240.0
        const val FORMANT1_SPEED_HZ = 900.0
        const val FORMANT_LOAD_HZ = 200.0
        const val FORMANT1_Q = 2.8
        const val FORMANT2_BASE_HZ = 600.0
        const val FORMANT2_SPEED_HZ = 1300.0
        const val FORMANT2_LOAD_HZ = 300.0
        const val FORMANT2_Q = 3.0

        const val SHIMMER_BASE_HZ = 2800.0
        const val SHIMMER_SPEED_HZ = 800.0
        const val SHIMMER_BPF_HZ = 3700.0
        const val SHIMMER_Q = 2.0
        const val SHIMMER_SINE_MIX = 0.6f
        const val SHIMMER_NOISE_MIX = 0.8f
        const val SHIMMER_LEVEL = 0.06f

        const val OVERRUN_DEADZONE = 0.02f
        const val OVERRUN_ACTIVE_SPAN = 0.98f
        const val OVERRUN_LOAD_ATTEN = 0.65f
        const val REGEN_ATTACK_TAU_SEC = 0.045
        const val REGEN_RELEASE_TAU_SEC = 0.120
        const val REGEN_ENV_FLUSH = 1e-5
        const val REGEN_FORMANT1_FC_DROP = 0.18
        const val REGEN_FORMANT2_FC_DROP = 0.25
        const val REGEN_FORMANT_BOOST = 0.35f
        const val REGEN_SHIMMER_CUT = 0.60f

        const val OUTPUT_LPF_HZ = 4400.0
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val OUTPUT_GAIN = 0.50f

        val CORE_HARMONICS = floatArrayOf(1.00f, 0.22f, 0.08f)
        val FORMANT_SOURCE_HARMONICS = floatArrayOf(
            1.00f, 0.85f, 0.72f, 0.60f, 0.50f, 0.42f, 0.36f,
            0.31f, 0.27f, 0.24f, 0.21f, 0.19f, 0.17f, 0.15f,
        )

        fun computeOnePoleAlpha(tauSec: Double, sampleRateHz: Int): Double {
            if (tauSec <= 0.0 || sampleRateHz <= 0) return 1.0
            return 1.0 - exp(-1.0 / (tauSec * sampleRateHz.toDouble()))
        }
    }
}
