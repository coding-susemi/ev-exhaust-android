package com.avas.core.dsp

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Turbocharged rally exhaust voice with 5-speed gearbox, turbo spool whistle under load,
 * and pronounced popcorn/burble backfire on deceleration overrun (0..80 km/h).
 */
class TurboPopcornVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val rpmSmoother = OnePoleSmoother(tauSec = RPM_TAU_SEC, sampleRateHz = sampleRateHz, initialValue = IDLE_RPM)
    private val boostSmoother = OnePoleSmoother(tauSec = BOOST_TAU_SEC, sampleRateHz = sampleRateHz, initialValue = 0f)
    private val toneEq = BiquadFilter(sampleRateHz)
    private val loadLpf = BiquadFilter(sampleRateHz)
    private val popLowBpf = BiquadFilter(sampleRateHz)
    private val popCrackleBpf = BiquadFilter(sampleRateHz)
    private val noise = Xorshift32Noise(Xorshift32Noise.DEFAULT_SEED xor 0x4C2A_7E19)

    private val popDecayCoeff: Double = exp(-1.0 / (POP_TAU_SEC * sampleRateHz.toDouble()))

    private var phase: Double = 0.0
    private var turboPhase: Double = 0.0
    private var samplesUntilRefresh: Int = 0
    private var gear: Int = 1
    private var popEnvelope: Double = 0.0
    private var latestRpm: Float = IDLE_RPM

    override val currentRpm: Float
        get() = latestRpm

    override val currentGear: Int
        get() = gear

    init {
        popLowBpf.setBandPassZeroPeak(POP_LOW_BPF_HZ, POP_Q)
        popCrackleBpf.setBandPassZeroPeak(POP_CRACKLE_BPF_HZ, POP_Q)
        refreshFilters(IDLE_RPM, 0f)
    }

    override fun renderSample(speedKmh: Float, throttleLoad: Float, decelOverrun: Float): Float {
        val clampedSpeed = speedKmh.coerceAtLeast(0f)
        val clampedLoad = throttleLoad.coerceIn(0f, 1f)
        val clampedOverrun = decelOverrun.coerceIn(0f, 1f)

        updateGear(clampedSpeed)
        val targetRpm = targetRpmForGear(gear, clampedSpeed, clampedLoad)
        val rpm = rpmSmoother.process(targetRpm)
        latestRpm = rpm

        val boost = boostSmoother.process(clampedLoad)

        if (samplesUntilRefresh <= 0) {
            refreshFilters(rpm, clampedLoad)
            samplesUntilRefresh = CONTROL_REFRESH_INTERVAL
        }
        samplesUntilRefresh--

        val firingHz = rpm.toDouble() / 60.0
        phase = wrapPhase(phase + firingHz / sampleRateHz.toDouble())
        val rawExhaust = ChebyshevHarmonics.evaluate(phase, firingHz, HARMONIC_WEIGHTS) * HARMONIC_NORM

        // Turbo spool whistle
        val turboHz = (2100.0 + 0.35 * rpm.toDouble()).coerceAtMost(ChebyshevHarmonics.ALIAS_SUPPRESSION_HZ)
        turboPhase = wrapPhase(turboPhase + turboHz / sampleRateHz.toDouble())
        val turboWhine = (sin(2.0 * PI * turboPhase) * TURBO_GAIN * boost.toDouble()).toFloat()

        val shaped = (tanh(WAVESHAPER_DRIVE * rawExhaust.toDouble()) / TANH_NORM).toFloat()
        val eqOut = toneEq.process(shaped)
        val lpfOut = loadLpf.process(eqOut)

        val popcorn = renderPopcorn(clampedOverrun)
        return flushSubnormal((lpfOut + turboWhine + popcorn) * OUTPUT_GAIN)
    }

    override fun reset() {
        phase = 0.0
        turboPhase = 0.0
        samplesUntilRefresh = 0
        gear = 1
        popEnvelope = 0.0
        latestRpm = IDLE_RPM
        rpmSmoother.reset(IDLE_RPM)
        boostSmoother.reset(0f)
        toneEq.reset()
        loadLpf.reset()
        popLowBpf.reset()
        popCrackleBpf.reset()
        noise.reset(Xorshift32Noise.DEFAULT_SEED xor 0x4C2A_7E19)
        refreshFilters(IDLE_RPM, 0f)
    }

    private fun updateGear(speedKmh: Float) {
        var nextGear = gear
        while (nextGear < 5 && speedKmh >= UPSHIFT_THRESHOLDS[nextGear - 1]) {
            nextGear++
        }
        while (nextGear > 1 && speedKmh <= DOWNSHIFT_THRESHOLDS[nextGear - 2]) {
            nextGear--
        }
        gear = nextGear
    }

    private fun targetRpmForGear(activeGear: Int, speedKmh: Float, load: Float): Float {
        val base = when (activeGear) {
            1 -> 1400f + 320f * speedKmh
            2 -> 3800f + 170f * speedKmh
            3 -> 2900f + 115f * speedKmh
            4 -> 3200f + 85f * speedKmh
            else -> 3500f + 68f * speedKmh
        }
        return base + LOAD_RPM_GAIN * load
    }

    private fun renderPopcorn(overrun: Float): Float {
        val rand = noise.nextFloat()
        if (overrun > OVERRUN_THRESHOLD) {
            val triggerProb = POP_RATE_HZ * overrun.toDouble() / sampleRateHz.toDouble()
            if (rand > 1.0f - (2.0 * triggerProb).toFloat()) {
                val popAmp = (overrun - OVERRUN_THRESHOLD) / (1.0f - OVERRUN_THRESHOLD)
                popEnvelope = (popEnvelope + 0.95 * popAmp).coerceAtMost(1.0)
            }
        }
        popEnvelope = flushSubnormal(popEnvelope * popDecayCoeff)
        if (popEnvelope <= 0.0) return 0f
        val burst = rand * popEnvelope.toFloat()
        val low = popLowBpf.process(burst)
        val crackle = popCrackleBpf.process(burst)
        return (low * 0.65f + crackle * 0.55f) * POPCORN_GAIN
    }

    private fun refreshFilters(rpm: Float, load: Float) {
        val eqFc = 320.0 + 0.04 * rpm.toDouble()
        toneEq.setPeakingEq(eqFc, EQ_Q, EQ_GAIN_DB)
        val lpfFc = 1100.0 + 900.0 * load.toDouble()
        loadLpf.setLowPass(lpfFc, BUTTERWORTH_Q)
    }

    private companion object {
        const val IDLE_RPM = 1400f
        const val LOAD_RPM_GAIN = 450f
        const val RPM_TAU_SEC = 0.060
        const val BOOST_TAU_SEC = 0.140

        const val HARMONIC_NORM = 0.62f
        const val WAVESHAPER_DRIVE = 3.2
        val TANH_NORM = tanh(WAVESHAPER_DRIVE)
        const val TURBO_GAIN = 0.12

        const val EQ_Q = 1.3
        const val EQ_GAIN_DB = 4.0
        const val BUTTERWORTH_Q = 0.7071067811865476

        const val OVERRUN_THRESHOLD = 0.10f
        const val POP_LOW_BPF_HZ = 185.0
        const val POP_CRACKLE_BPF_HZ = 950.0
        const val POP_Q = 1.8
        const val POP_TAU_SEC = 0.026
        const val POP_RATE_HZ = 28.0
        const val POPCORN_GAIN = 0.68f
        const val OUTPUT_GAIN = 0.42f

        val UPSHIFT_THRESHOLDS = floatArrayOf(18f, 34f, 50f, 65f)
        val DOWNSHIFT_THRESHOLDS = floatArrayOf(14f, 28f, 43f, 57f)
        val HARMONIC_WEIGHTS = floatArrayOf(0.85f, 1.00f, 0.72f, 0.48f, 0.25f)
    }
}
