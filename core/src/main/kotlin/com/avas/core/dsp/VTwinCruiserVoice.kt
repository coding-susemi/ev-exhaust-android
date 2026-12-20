package com.avas.core.dsp

import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tanh

/**
 * 45-degree V-twin cruiser exhaust voice with uneven firing interval (0 deg & 315 deg),
 * heavy low-end lope, asymmetric saturation, and 0..80 km/h curve.
 */
class VTwinCruiserVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val rpmSmoother = OnePoleSmoother(tauSec = RPM_TAU_SEC, sampleRateHz = sampleRateHz, initialValue = IDLE_RPM)
    private val lowBodyEq = BiquadFilter(sampleRateHz)
    private val bodyLpf = BiquadFilter(sampleRateHz)

    private var phase: Double = 0.0
    private var samplesUntilRefresh: Int = 0
    private var latestRpm: Float = IDLE_RPM

    override val currentRpm: Float
        get() = latestRpm

    override val currentGear: Int
        get() = 1

    init {
        lowBodyEq.setPeakingEq(EQ_FC_HZ, EQ_Q, EQ_GAIN_DB)
        refreshFilters(0f)
    }

    override fun renderSample(speedKmh: Float, throttleLoad: Float, decelOverrun: Float): Float {
        val clampedSpeed = min(speedKmh.coerceAtLeast(0f), MAX_CURVE_SPEED_KMH)
        val clampedLoad = throttleLoad.coerceIn(0f, 1f)
        val targetRpm = IDLE_RPM +
            RPM_SPAN * (clampedSpeed / MAX_CURVE_SPEED_KMH).toDouble().pow(RPM_EXPONENT).toFloat() +
            LOAD_RPM_GAIN * clampedLoad

        val rpm = rpmSmoother.process(targetRpm)
        latestRpm = rpm

        if (samplesUntilRefresh <= 0) {
            refreshFilters(clampedLoad)
            samplesUntilRefresh = CONTROL_REFRESH_INTERVAL
        }
        samplesUntilRefresh--

        val cycleHz = rpm.toDouble() / 60.0
        phase = wrapPhase(phase + cycleHz / sampleRateHz.toDouble())
        val phase2 = wrapPhase(phase - CYLINDER_OFFSET_CYCLES)

        val cyl1 = ChebyshevHarmonics.evaluate(phase, cycleHz, HARMONIC_WEIGHTS)
        val cyl2 = ChebyshevHarmonics.evaluate(phase2, cycleHz, HARMONIC_WEIGHTS)
        val raw = (cyl1 + CYLINDER2_WEIGHT * cyl2) * STACK_NORM

        val asymmetric = tanh(ASYM_DRIVE * (raw + ASYM_BIAS)) - TANH_BIAS
        val eqOut = lowBodyEq.process(asymmetric.toFloat())
        val lpfOut = bodyLpf.process(eqOut)
        return flushSubnormal(lpfOut * OUTPUT_GAIN)
    }

    override fun reset() {
        phase = 0.0
        samplesUntilRefresh = 0
        latestRpm = IDLE_RPM
        rpmSmoother.reset(IDLE_RPM)
        lowBodyEq.reset()
        bodyLpf.reset()
        refreshFilters(0f)
    }

    private fun refreshFilters(load: Float) {
        val lpfFc = 620.0 + 320.0 * load.toDouble()
        bodyLpf.setLowPass(lpfFc, BUTTERWORTH_Q)
    }

    private companion object {
        const val IDLE_RPM = 800f
        const val RPM_SPAN = 7500f
        const val MAX_CURVE_SPEED_KMH = 80f
        const val RPM_EXPONENT = 0.65
        const val LOAD_RPM_GAIN = 350f
        const val RPM_TAU_SEC = 0.095

        // 45-degree V-twin fires at 0 deg and 315 deg in a 720 deg 4-stroke cycle -> 315/720 = 0.4375
        const val CYLINDER_OFFSET_CYCLES = 0.4375
        const val CYLINDER2_WEIGHT = 0.92f
        const val STACK_NORM = 0.36f

        const val ASYM_DRIVE = 1.65
        const val ASYM_BIAS = 0.14
        val TANH_BIAS = tanh(ASYM_DRIVE * ASYM_BIAS)

        const val EQ_FC_HZ = 145.0
        const val EQ_GAIN_DB = 5.5
        const val EQ_Q = 1.2
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val OUTPUT_GAIN = 0.65f

        val HARMONIC_WEIGHTS = floatArrayOf(0.55f, 1.00f, 0.85f, 0.55f, 0.30f, 0.15f)
    }
}
