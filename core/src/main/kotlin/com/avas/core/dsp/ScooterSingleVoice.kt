package com.avas.core.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tanh

/**
 * CVT single-cylinder scooter exhaust voice with 10-harmonic Chebyshev stack,
 * pipe resonance BPF, firing-modulated intake noise BPF, tanh saturation, and 2400 Hz LPF.
 */
class ScooterSingleVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val rpmSmoother = OnePoleSmoother(tauSec = RPM_TAU_SEC, sampleRateHz = sampleRateHz, initialValue = IDLE_RPM)
    private val pipeBpf = BiquadFilter(sampleRateHz)
    private val intakeBpf = BiquadFilter(sampleRateHz)
    private val outputLpf = BiquadFilter(sampleRateHz)
    private val noise = Xorshift32Noise(Xorshift32Noise.DEFAULT_SEED)
    private val scaledWeights = BASE_HARMONICS.copyOf()

    private var phase: Double = 0.0
    private var samplesUntilRefresh: Int = 0
    private var latestRpm: Float = IDLE_RPM

    override val currentRpm: Float
        get() = latestRpm

    override val currentGear: Int
        get() = 1

    init {
        outputLpf.setLowPass(OUTPUT_LPF_HZ, BUTTERWORTH_Q)
        refreshFilters(IDLE_RPM, 0f)
    }

    override fun renderSample(speedKmh: Float, throttleLoad: Float, decelOverrun: Float): Float {
        val clampedSpeed = min(speedKmh.coerceAtLeast(0f), MAX_CURVE_SPEED_KMH)
        val clampedLoad = throttleLoad.coerceIn(0f, 1f)
        val targetRpm = IDLE_RPM +
            RPM_SPAN * (clampedSpeed / MAX_CURVE_SPEED_KMH).toDouble().pow(CVT_EXPONENT).toFloat() +
            LOAD_RPM_GAIN * clampedLoad

        val rpm = rpmSmoother.process(targetRpm)
        latestRpm = rpm

        if (samplesUntilRefresh <= 0) {
            refreshFilters(rpm, clampedLoad)
            samplesUntilRefresh = CONTROL_REFRESH_INTERVAL
        }
        samplesUntilRefresh--

        val firingHz = rpm.toDouble() / 120.0
        phase = wrapPhase(phase + firingHz / sampleRateHz.toDouble())

        val harmonics = ChebyshevHarmonics.evaluate(phase, firingHz, scaledWeights) * HARMONIC_NORM
        val pipeResonance = pipeBpf.process(harmonics)

        val firingEnvelope = 0.55 + 0.45 * cos(2.0 * PI * phase)
        val intakeLevel = INTAKE_BASE_GAIN * (0.5f + 0.5f * clampedLoad)
        val intakeNoise = intakeBpf.process(noise.nextFloat()) * firingEnvelope.toFloat() * intakeLevel

        val driven = harmonics * DRY_HARMONIC_MIX + pipeResonance * PIPE_RESONANCE_MIX
        val shaped = (tanh(SATURATION_DRIVE * driven.toDouble()) / TANH_NORM).toFloat()
        val filtered = outputLpf.process(shaped + intakeNoise * INTAKE_POST_MIX)
        return flushSubnormal(filtered * OUTPUT_GAIN)
    }

    override fun reset() {
        phase = 0.0
        samplesUntilRefresh = 0
        latestRpm = IDLE_RPM
        rpmSmoother.reset(IDLE_RPM)
        pipeBpf.reset()
        intakeBpf.reset()
        outputLpf.reset()
        noise.reset()
        refreshFilters(IDLE_RPM, 0f)
    }

    private fun refreshFilters(rpm: Float, load: Float) {
        val highScale = 0.75f + 0.5f * load
        for (i in BASE_HARMONICS.indices) {
            scaledWeights[i] = if (i >= 3) BASE_HARMONICS[i] * highScale else BASE_HARMONICS[i]
        }
        val pipeFc = 220.0 + 0.055 * rpm.toDouble()
        val intakeFc = 1150.0 + 0.12 * rpm.toDouble()
        pipeBpf.setBandPassZeroPeak(pipeFc, PIPE_Q)
        intakeBpf.setBandPassZeroPeak(intakeFc, INTAKE_Q)
    }

    private companion object {
        const val IDLE_RPM = 2400f
        const val RPM_SPAN = 5200f
        const val MAX_CURVE_SPEED_KMH = 40f
        const val CVT_EXPONENT = 0.72
        const val LOAD_RPM_GAIN = 450f
        const val RPM_TAU_SEC = 0.08

        const val PIPE_Q = 2.4
        const val INTAKE_Q = 1.6
        const val INTAKE_BASE_GAIN = 0.14f
        const val OUTPUT_LPF_HZ = 2400.0
        const val BUTTERWORTH_Q = 0.7071067811865476

        const val HARMONIC_NORM = 0.55f
        const val DRY_HARMONIC_MIX = 0.25f
        const val PIPE_RESONANCE_MIX = 1.15f
        const val INTAKE_POST_MIX = 3.20f
        const val SATURATION_DRIVE = 1.6
        val TANH_NORM = tanh(SATURATION_DRIVE)
        const val OUTPUT_GAIN = 0.45f

        val BASE_HARMONICS = floatArrayOf(
            0.20f, 0.55f, 0.80f, 1.00f, 0.90f,
            0.78f, 0.58f, 0.44f, 0.30f, 0.22f,
        )
    }
}
