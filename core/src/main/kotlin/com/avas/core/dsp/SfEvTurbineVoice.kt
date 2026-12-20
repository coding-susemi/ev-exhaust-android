package com.avas.core.dsp

/**
 * Sci-fi EV turbine voice: dual detuned harmonic sweeps, resonant air-whoosh
 * bandpass noise, and a 60 km/h ease-out pitch curve with a soft plateau to 80 km/h.
 */
class SfEvTurbineVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val freqSmoother = OnePoleSmoother(tauSec = FREQ_TAU_SEC, sampleRateHz = sampleRateHz, initialValue = BASE_HZ)
    private val airBpf = BiquadFilter(sampleRateHz)
    private val outputLpf = BiquadFilter(sampleRateHz)
    private val noise = Xorshift32Noise(Xorshift32Noise.DEFAULT_SEED xor 0x6F11_3A9B)

    private var phase1: Double = 0.0
    private var phase2: Double = 0.0
    private var samplesUntilRefresh: Int = 0
    private var latestRpm: Float = BASE_HZ * RPM_SCALE

    override val currentRpm: Float
        get() = latestRpm

    override val currentGear: Int
        get() = 1

    init {
        outputLpf.setLowPass(OUTPUT_LPF_HZ, BUTTERWORTH_Q)
        refreshFilters(BASE_HZ.toDouble(), 0f)
    }

    override fun renderSample(speedKmh: Float, throttleLoad: Float, decelOverrun: Float): Float {
        val clampedLoad = throttleLoad.coerceIn(0f, 1f)

        val norm = sfSpeedProgress(speedKmh)
        val targetHz = BASE_HZ + HZ_SPAN * norm + LOAD_HZ_GAIN * clampedLoad
        val baseHz = freqSmoother.process(targetHz).toDouble()
        latestRpm = (baseHz * RPM_SCALE).toFloat()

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

        val airLevel = AIR_BASE + AIR_SPEED_GAIN * norm + AIR_LOAD_GAIN * clampedLoad
        val airWhoosh = airBpf.process(noise.nextFloat()) * airLevel
        val filtered = outputLpf.process(turbineTone + airWhoosh)
        return flushSubnormal(filtered * OUTPUT_GAIN)
    }

    override fun reset() {
        phase1 = 0.0
        phase2 = 0.0
        samplesUntilRefresh = 0
        latestRpm = BASE_HZ * RPM_SCALE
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
        const val BASE_HZ = 58f
        const val HZ_SPAN = 190f
        const val LOAD_HZ_GAIN = 55f
        const val FREQ_TAU_SEC = 0.07
        const val RPM_SCALE = 10f

        const val DETUNE_RATIO = 1.007
        const val TONE_NORM = 0.28f
        const val AIR_BASE = 0.025f
        const val AIR_SPEED_GAIN = 0.04f
        const val AIR_LOAD_GAIN = 0.035f
        const val AIR_Q = 2.6
        const val OUTPUT_LPF_HZ = 5200.0
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val OUTPUT_GAIN = 0.48f

        val HARMONIC_WEIGHTS = floatArrayOf(1.00f, 0.65f, 0.45f, 0.25f, 0.12f)
    }
}
