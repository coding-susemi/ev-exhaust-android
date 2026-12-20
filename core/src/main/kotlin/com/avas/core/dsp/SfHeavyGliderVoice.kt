package com.avas.core.dsp

class SfHeavyGliderVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val pitch = OnePoleSmoother(0.095, sampleRateHz, BASE_HZ)
    private val thrust = OnePoleSmoother(0.085, sampleRateHz)
    private val overrun = OnePoleSmoother(0.18, sampleRateHz)
    private val noise = Xorshift32Noise(AIR_SEED)
    private val air = BiquadFilter(sampleRateHz)
    private val body = BiquadFilter(sampleRateHz)
    private val output = BiquadFilter(sampleRateHz)
    private var corePhase = 0.0
    private var lowerPhase = 0.0
    private var upperPhase = 0.0
    private var samplesUntilRefresh = 0

    init {
        body.setPeakingEq(124.0, 0.9, 4.5)
        output.setLowPass(300.0, 0.7071067811865476)
    }

    override val currentRpm: Float
        get() = pitch.current * 10f

    override val currentGear: Int
        get() = 1

    override fun renderSample(speedKmh: Float, throttleLoad: Float, decelOverrun: Float): Float {
        val progress = sfSpeedProgress(speedKmh)
        val load = thrust.process(throttleLoad.coerceIn(0f, 1f))
        val coast = overrun.process(decelOverrun.coerceIn(0f, 1f))
        val hz = pitch.process(BASE_HZ + 54f * progress + 4.5f * load).toDouble()
        val step = hz / sampleRateHz
        corePhase = wrapPhase(corePhase + step)
        lowerPhase = wrapPhase(lowerPhase + step * LOWER)
        upperPhase = wrapPhase(upperPhase + step * UPPER)

        val core = ChebyshevHarmonics.evaluate(corePhase, hz, CORE)
        val lower = ChebyshevHarmonics.evaluate(lowerPhase, hz * LOWER, WING)
        val upper = ChebyshevHarmonics.evaluate(upperPhase, hz * UPPER, WING)
        val swell = 0.32f * load + 0.44f * coast
        val rumble = body.process(core + 0.21f * (lower + upper)) * 0.275f * (1f + swell)

        if (samplesUntilRefresh == 0) {
            air.setBandPassZeroPeak(88.0 + 105.0 * progress + 25.0 * load, 1.25)
            samplesUntilRefresh = CONTROL_REFRESH_INTERVAL
        }
        samplesUntilRefresh--
        val rush = air.process(noise.nextFloat()) * (0.115f + 0.14f * progress + 0.17f * swell)
        return flushSubnormal(output.process(rumble + rush))
    }

    override fun reset() {
        pitch.reset(BASE_HZ)
        thrust.reset()
        overrun.reset()
        noise.reset(AIR_SEED)
        air.reset()
        body.reset()
        output.reset()
        corePhase = 0.0
        lowerPhase = 0.0
        upperPhase = 0.0
        samplesUntilRefresh = 0
    }

    private companion object {
        const val BASE_HZ = 29.5f
        const val LOWER = 0.9965
        const val UPPER = 1.0035
        const val AIR_SEED = 0x4A27_8E31
        val CORE = floatArrayOf(1f, 0.90f, 0.56f, 0.22f, 0.09f, 0.04f, 0.018f, 0.008f)
        val WING = floatArrayOf(1f, 0.58f, 0.26f, 0.10f)
    }
}
