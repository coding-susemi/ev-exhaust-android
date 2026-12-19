package com.avas.core.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.tanh

/**
 * 270-degree parallel-twin street bike exhaust voice with 4-speed hysteresis gearbox,
 * 110 ms shift dip, peaking EQ, load-tracking LPF, tanh waveshaper, and decel overrun burble.
 */
class StreetBikeVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val rpmSmoother = OnePoleSmoother(tauSec = RPM_TAU_SEC, sampleRateHz = sampleRateHz, initialValue = IDLE_RPM)
    private val toneEq = BiquadFilter(sampleRateHz)
    private val loadLpf = BiquadFilter(sampleRateHz)
    private val burbleBpf = BiquadFilter(sampleRateHz)
    private val noise = Xorshift32Noise(Xorshift32Noise.DEFAULT_SEED xor 0x1B3C_5D7E)

    private val shiftDipDurationSamples: Int = (SHIFT_DIP_SEC * sampleRateHz).toInt().coerceAtLeast(1)
    private val popDecayCoeff: Double = exp(-1.0 / (POP_TAU_SEC * sampleRateHz.toDouble()))

    private var phase: Double = 0.0
    private var samplesUntilRefresh: Int = 0
    private var gear: Int = 1
    private var shiftDipSampleIndex: Int = shiftDipDurationSamples
    private var popEnvelope: Double = 0.0
    private var latestRpm: Float = IDLE_RPM

    override val currentRpm: Float
        get() = latestRpm

    override val currentGear: Int
        get() = gear

    init {
        burbleBpf.setBandPassZeroPeak(BURBLE_BPF_HZ, BURBLE_Q)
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

        if (samplesUntilRefresh <= 0) {
            refreshFilters(rpm, clampedLoad)
            samplesUntilRefresh = CONTROL_REFRESH_INTERVAL
        }
        samplesUntilRefresh--

        val cycleHz = rpm.toDouble() / 120.0
        phase = wrapPhase(phase + cycleHz / sampleRateHz.toDouble())
        val phase2 = wrapPhase(phase - CYLINDER_OFFSET_CYCLES)

        val cyl1 = ChebyshevHarmonics.evaluate(phase, cycleHz, HARMONIC_WEIGHTS)
        val cyl2 = ChebyshevHarmonics.evaluate(phase2, cycleHz, HARMONIC_WEIGHTS)
        val twinRaw = (cyl1 + CYLINDER2_WEIGHT * cyl2) * HARMONIC_NORM

        val shiftGain = nextShiftDipGain()
        val shaped = (tanh(WAVESHAPER_DRIVE * (twinRaw * shiftGain).toDouble()) / TANH_NORM).toFloat()
        val eqOut = toneEq.process(shaped)
        val lpfOut = loadLpf.process(eqOut)

        val burble = renderBurble(clampedOverrun)
        return flushSubnormal((lpfOut + burble) * OUTPUT_GAIN)
    }

    override fun reset() {
        phase = 0.0
        samplesUntilRefresh = 0
        gear = 1
        shiftDipSampleIndex = shiftDipDurationSamples
        popEnvelope = 0.0
        latestRpm = IDLE_RPM
        rpmSmoother.reset(IDLE_RPM)
        toneEq.reset()
        loadLpf.reset()
        burbleBpf.reset()
        noise.reset(Xorshift32Noise.DEFAULT_SEED xor 0x1B3C_5D7E)
        refreshFilters(IDLE_RPM, 0f)
    }

    private fun updateGear(speedKmh: Float) {
        var nextGear = gear
        while (nextGear < 4 && speedKmh >= UPSHIFT_THRESHOLDS[nextGear - 1]) {
            nextGear++
        }
        while (nextGear > 1 && speedKmh <= DOWNSHIFT_THRESHOLDS[nextGear - 2]) {
            nextGear--
        }
        if (nextGear != gear) {
            gear = nextGear
            shiftDipSampleIndex = 0
        }
    }

    private fun targetRpmForGear(activeGear: Int, speedKmh: Float, load: Float): Float {
        val base = when (activeGear) {
            1 -> 1800f + 380f * speedKmh
            2 -> 2100f + 210f * speedKmh
            3 -> 2500f + 150f * speedKmh
            else -> 2800f + 115f * speedKmh
        }
        return base + LOAD_RPM_GAIN * load
    }

    private fun nextShiftDipGain(): Float {
        if (shiftDipSampleIndex >= shiftDipDurationSamples) return 1.0f
        val progress = shiftDipSampleIndex.toDouble() / shiftDipDurationSamples.toDouble()
        shiftDipSampleIndex++
        val dipFraction = 0.5 * (1.0 - cos(2.0 * PI * progress))
        return (1.0 - SHIFT_DIP_DEPTH * dipFraction).toFloat()
    }

    private fun renderBurble(overrun: Float): Float {
        val rand = noise.nextFloat()
        if (overrun > OVERRUN_THRESHOLD) {
            val triggerProb = POP_RATE_HZ * overrun.toDouble() / sampleRateHz.toDouble()
            if (rand > 1.0f - (2.0 * triggerProb).toFloat()) {
                val popAmp = (overrun - OVERRUN_THRESHOLD) / (1.0f - OVERRUN_THRESHOLD)
                popEnvelope = (popEnvelope + 0.85 * popAmp).coerceAtMost(1.0)
            }
        }
        popEnvelope = flushSubnormal(popEnvelope * popDecayCoeff)
        if (popEnvelope <= 0.0) return 0f
        val filteredPop = burbleBpf.process(rand * popEnvelope.toFloat())
        return filteredPop * BURBLE_GAIN
    }

    private fun refreshFilters(rpm: Float, load: Float) {
        val eqFc = 280.0 + 0.032 * rpm.toDouble()
        toneEq.setPeakingEq(eqFc, EQ_Q, EQ_GAIN_DB)
        val lpfFc = 950.0 + 450.0 * load.toDouble()
        loadLpf.setLowPass(lpfFc, BUTTERWORTH_Q)
    }

    private companion object {
        const val IDLE_RPM = 1800f
        const val LOAD_RPM_GAIN = 300f
        const val RPM_TAU_SEC = 0.065

        const val SHIFT_DIP_SEC = 0.110
        const val SHIFT_DIP_DEPTH = 0.42 // 1.0 -> 0.58 -> 1.0

        const val CYLINDER_OFFSET_CYCLES = 0.375
        const val CYLINDER2_WEIGHT = 0.88f
        const val HARMONIC_NORM = 0.95f

        const val EQ_Q = 1.4
        const val EQ_GAIN_DB = 5.0
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val WAVESHAPER_DRIVE = 4.80
        val TANH_NORM = tanh(WAVESHAPER_DRIVE)

        const val OVERRUN_THRESHOLD = 0.15f
        const val BURBLE_BPF_HZ = 320.0
        const val BURBLE_Q = 2.0
        const val POP_TAU_SEC = 0.022
        const val POP_RATE_HZ = 14.0
        const val BURBLE_GAIN = 0.32f
        const val OUTPUT_GAIN = 0.38f

        val UPSHIFT_THRESHOLDS = floatArrayOf(10.5f, 19.5f, 29.5f)
        val DOWNSHIFT_THRESHOLDS = floatArrayOf(8.0f, 16.0f, 25.5f)
        val HARMONIC_WEIGHTS = floatArrayOf(0.30f, 0.90f, 0.85f, 0.70f, 0.50f, 0.32f)
    }
}
