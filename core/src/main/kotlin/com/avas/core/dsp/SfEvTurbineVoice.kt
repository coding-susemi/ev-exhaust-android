package com.avas.core.dsp

import kotlin.math.min
import kotlin.math.pow

/**
 * Futuristic sci-fi EV turbine voice with dual detuned harmonic sweeps,
 * resonant air-whoosh bandpass noise, and smooth 0..80 km/h pitch progression.
 */
class SfEvTurbineVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val freqSmoother = OnePoleSmoother(tauSec = FREQ_TAU_SEC, sampleRateHz = sampleRateHz, initialValue = BASE_HZ)
    private val airBpf = BiquadFilter(sampleRateHz)
    private val outputLpf = BiquadFilter(sampleRateHz)
    private val noise = Xorshift32Noise(Xorshift32Noise.DEFAULT_SEED xor 0x6F11_3A9B)

    private var phase1: Double = 0.0
    private var phase2: Double = 0.0
    private var samplesUntilRefresh: Int = 0
    private var latestRpm: Float = 1200f

    override val currentRpm: Float
        get() = latestRpm

    override val currentGear: Int
        get() = 1

    init {
        outputLpf.setLowPass(OUTPUT_LPF_HZ, BUTTERWORTH_Q)
        refreshFilters(BASE_HZ.toDouble(), 0f)
    }

    override fun renderSample(speedKmh: Float, throttleLoad: Float, decelOverrun: Float): Float {
        val clampedSpeed = min(speedKmh.coerceAtLeast(0f), MAX_CURVE_SPEED_KMH)
        val clampedLoad = throttleLoad.coerceIn(0f, 1f)

        val norm = (clampedSpeed / MAX_CURVE_SPEED_KMH).toDouble().pow(SWEEP_EXPONENT).toFloat()
        val targetHz = BASE_HZ + HZ_SPAN * norm + LOAD_HZ_GAIN * clampedLoad
        val baseHz = freqSmoother.process(targetHz).toDouble()
        latestRpm = (baseHz * 10.0).toFloat()

        if (samplesUntilRefresh <= 0) {
            refreshFilters(baseHz, clampedLoad)
            samplesUntilRefresh = CONTROL_REFRESH_INTERVAL
        }
        samplesUntilRefresh--

        phase1 = wrapPhase(phase1 + baseHz / sampleRateHz.toDouble())
        phase2 = wrapPhase(phase2 + (baseHz * DETUNE_RATIO) / sampleRateHz.toDouble())

        val h1 = ChebyshevHarmonics.evaluate(phase1, baseHz, HARMONIC_WEIGHTS)
        val h2 = ChebyshevHarmonics.evaluate(phase2, baseHz * DETUNE_RATIO, HARMONIC_WEIGHTS)
        val turbineTone = (h1 + h2 * 0.65f) * TONE_NORM

        val airWhoosh = airBpf.process(noise.nextFloat()) * (0.03f + 0.05f * clampedLoad)
        val filtered = outputLpf.process(turbineTone + airWhoosh)
        return flushSubnormal(filtered * OUTPUT_GAIN)
    }

    override fun reset() {
        phase1 = 0.0
        phase2 = 0.0
        samplesUntilRefresh = 0
        latestRpm = BASE_HZ * 10f
        freqSmoother.reset(BASE_HZ)
        airBpf.reset()
        outputLpf.reset()
        noise.reset(Xorshift32Noise.DEFAULT_SEED xor 0x6F11_3A9B)
        refreshFilters(BASE_HZ.toDouble(), 0f)
    }

    private fun refreshFilters(baseHz: Double, load: Float) {
        val airFc = (baseHz * 2.5 + 300.0 * load.toDouble()).coerceIn(200.0, 4800.0)
        airBpf.setBandPassZeroPeak(airFc, AIR_Q)
    }

    private companion object {
        const val BASE_HZ = 65f
        const val HZ_SPAN = 220f
        const val MAX_CURVE_SPEED_KMH = 80f
        const val SWEEP_EXPONENT = 0.85
        const val LOAD_HZ_GAIN = 120f
        const val FREQ_TAU_SEC = 0.07

        const val DETUNE_RATIO = 1.007
        const val TONE_NORM = 0.28f
        const val AIR_Q = 2.6
        const val OUTPUT_LPF_HZ = 5200.0
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val OUTPUT_GAIN = 0.48f

        val HARMONIC_WEIGHTS = floatArrayOf(1.00f, 0.65f, 0.45f, 0.25f, 0.12f)
    }
}
