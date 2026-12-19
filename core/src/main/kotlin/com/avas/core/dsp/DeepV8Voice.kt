package com.avas.core.dsp

import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Cross-plane deep V8 exhaust voice with cross-plane lope modulation,
 * missing-fundamental 8x firing stack, inter-harmonics (6x/12x), asymmetric tanh,
 * 175 Hz +4 dB peaking EQ, and 440 + 200*L Hz Butterworth LPF.
 */
class DeepV8Voice(private val sampleRateHz: Int) : ExhaustVoice {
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

        val cycleHz = rpm.toDouble() / 120.0
        phase = wrapPhase(phase + cycleHz / sampleRateHz.toDouble())

        val lope = 1.0 +
            0.22 * sin(4.0 * PI * phase) +
            0.16 * sin(6.0 * PI * phase + 0.9)

        val firingPhase = wrapPhase(phase * 8.0)
        val firingHz = cycleHz * 8.0
        val mainStack = ChebyshevHarmonics.evaluate(firingPhase, firingHz, MAIN_HARMONICS)

        val inter6 = if (cycleHz * 6.0 < ChebyshevHarmonics.ALIAS_SUPPRESSION_HZ) {
            sin(12.0 * PI * phase) * INTER_6_WEIGHT
        } else {
            0.0
        }
        val inter12 = if (cycleHz * 12.0 < ChebyshevHarmonics.ALIAS_SUPPRESSION_HZ) {
            sin(24.0 * PI * phase) * INTER_12_WEIGHT
        } else {
            0.0
        }

        val raw = (mainStack.toDouble() + inter6 + inter12) * lope * STACK_NORM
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
        val lpfFc = 440.0 + 200.0 * load.toDouble()
        bodyLpf.setLowPass(lpfFc, BUTTERWORTH_Q)
    }

    private companion object {
        const val IDLE_RPM = 850f
        const val RPM_SPAN = 2150f
        const val MAX_CURVE_SPEED_KMH = 40f
        const val RPM_EXPONENT = 0.78
        const val LOAD_RPM_GAIN = 320f
        const val RPM_TAU_SEC = 0.11

        const val INTER_6_WEIGHT = 0.30
        const val INTER_12_WEIGHT = 0.14
        const val STACK_NORM = 0.28

        const val ASYM_DRIVE = 1.10
        const val ASYM_BIAS = 0.12
        val TANH_BIAS = tanh(ASYM_DRIVE * ASYM_BIAS)

        const val EQ_FC_HZ = 175.0
        const val EQ_GAIN_DB = 4.0
        const val EQ_Q = 1.1
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val OUTPUT_GAIN = 0.72f

        val MAIN_HARMONICS = floatArrayOf(0.65f, 1.00f, 0.78f, 0.36f, 0.16f)
    }
}
