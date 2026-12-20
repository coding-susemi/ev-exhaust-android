package com.avas.core.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.tanh

/**
 * High-revving inline-4 supersport exhaust voice with 6-speed gearbox,
 * crisp upper-harmonic scream, 80 ms shift dip, and 0..80 km/h curve.
 */
class Inline4SupersportVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val rpmSmoother = OnePoleSmoother(tauSec = RPM_TAU_SEC, sampleRateHz = sampleRateHz, initialValue = IDLE_RPM)
    private val screamEq = BiquadFilter(sampleRateHz)
    private val loadLpf = BiquadFilter(sampleRateHz)

    private val shiftDipDurationSamples: Int = (SHIFT_DIP_SEC * sampleRateHz).toInt().coerceAtLeast(1)

    private var phase: Double = 0.0
    private var samplesUntilRefresh: Int = 0
    private var gear: Int = 1
    private var shiftDipSampleIndex: Int = shiftDipDurationSamples
    private var latestRpm: Float = IDLE_RPM

    override val currentRpm: Float
        get() = latestRpm

    override val currentGear: Int
        get() = gear

    init {
        refreshFilters(IDLE_RPM, 0f)
    }

    override fun renderSample(speedKmh: Float, throttleLoad: Float, decelOverrun: Float): Float {
        val clampedSpeed = speedKmh.coerceAtLeast(0f)
        val clampedLoad = throttleLoad.coerceIn(0f, 1f)

        updateGear(clampedSpeed)
        val targetRpm = targetRpmForGear(gear, clampedSpeed, clampedLoad)
        val rpm = rpmSmoother.process(targetRpm)
        latestRpm = rpm

        if (samplesUntilRefresh <= 0) {
            refreshFilters(rpm, clampedLoad)
            samplesUntilRefresh = CONTROL_REFRESH_INTERVAL
        }
        samplesUntilRefresh--

        // 4-stroke inline-4 fires twice per revolution -> rpm / 30 Hz
        val firingHz = rpm.toDouble() / 30.0
        phase = wrapPhase(phase + firingHz / sampleRateHz.toDouble())

        val raw = ChebyshevHarmonics.evaluate(phase, firingHz, HARMONIC_WEIGHTS) * HARMONIC_NORM
        val shiftGain = nextShiftDipGain()
        val shaped = (tanh(WAVESHAPER_DRIVE * (raw * shiftGain).toDouble()) / TANH_NORM).toFloat()
        val eqOut = screamEq.process(shaped)
        val lpfOut = loadLpf.process(eqOut)
        return flushSubnormal(lpfOut * OUTPUT_GAIN)
    }

    override fun reset() {
        phase = 0.0
        samplesUntilRefresh = 0
        gear = 1
        shiftDipSampleIndex = shiftDipDurationSamples
        latestRpm = IDLE_RPM
        rpmSmoother.reset(IDLE_RPM)
        screamEq.reset()
        loadLpf.reset()
        refreshFilters(IDLE_RPM, 0f)
    }

    private fun updateGear(speedKmh: Float) {
        var nextGear = gear
        while (nextGear < 6 && speedKmh >= UPSHIFT_THRESHOLDS[nextGear - 1]) {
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
            1 -> 2000f + 580f * speedKmh
            2 -> 4200f + 310f * speedKmh
            3 -> 5200f + 205f * speedKmh
            4 -> 5800f + 150f * speedKmh
            5 -> 6200f + 115f * speedKmh
            else -> 6500f + 92f * speedKmh
        }
        return (base + LOAD_RPM_GAIN * load).coerceAtMost(MAX_RPM)
    }

    private fun nextShiftDipGain(): Float {
        if (shiftDipSampleIndex >= shiftDipDurationSamples) return 1.0f
        val progress = shiftDipSampleIndex.toDouble() / shiftDipDurationSamples.toDouble()
        shiftDipSampleIndex++
        val dipFraction = 0.5 * (1.0 - cos(2.0 * PI * progress))
        return (1.0 - SHIFT_DIP_DEPTH * dipFraction).toFloat()
    }

    private fun refreshFilters(rpm: Float, load: Float) {
        val eqFc = 1100.0 + 0.08 * rpm.toDouble()
        screamEq.setPeakingEq(eqFc, EQ_Q, EQ_GAIN_DB)
        val lpfFc = 2600.0 + 2400.0 * load.toDouble() + 0.15 * rpm.toDouble()
        loadLpf.setLowPass(lpfFc, BUTTERWORTH_Q)
    }

    private companion object {
        const val IDLE_RPM = 2000f
        const val MAX_RPM = 13500f
        const val LOAD_RPM_GAIN = 600f
        const val RPM_TAU_SEC = 0.050

        const val SHIFT_DIP_SEC = 0.080
        const val SHIFT_DIP_DEPTH = 0.38

        const val HARMONIC_NORM = 0.52f
        const val WAVESHAPER_DRIVE = 2.6
        val TANH_NORM = tanh(WAVESHAPER_DRIVE)

        const val EQ_Q = 1.3
        const val EQ_GAIN_DB = 4.5
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val OUTPUT_GAIN = 0.36f

        val UPSHIFT_THRESHOLDS = floatArrayOf(16f, 28f, 41f, 54f, 67f)
        val DOWNSHIFT_THRESHOLDS = floatArrayOf(12f, 23f, 35f, 47f, 59f)
        val HARMONIC_WEIGHTS = floatArrayOf(1.00f, 0.85f, 0.65f, 0.45f, 0.28f, 0.16f)
    }
}
