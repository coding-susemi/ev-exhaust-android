package com.avas.core.dsp

import kotlin.math.floor
import kotlin.math.sin

/**
 * Mecha servo drive voice: stepped servo harmonics, a continuous torque-boost
 * whistle, and a single electromagnetic damper release burst on deceleration overrun.
 */
class SfMechaServoVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val pitchSmoother = OnePoleSmoother(PITCH_TAU_SEC, sampleRateHz, BASE_HZ)
    private val whistleEnv = OnePoleSmoother(WHISTLE_ENV_TAU_SEC, sampleRateHz, 0f)
    private val damperBpf = BiquadFilter(sampleRateHz)
    private val outputLpf = BiquadFilter(sampleRateHz)
    private val noise = Xorshift32Noise(Xorshift32Noise.DEFAULT_SEED xor 0x51C3_7E29)

    private var servoPhase: Double = 0.0
    private var whistlePhase: Double = 0.0
    private var damperPhase: Double = 0.0
    private var samplesUntilRefresh: Int = 0
    private var damperStage: Int = 0
    private var damperLatched: Boolean = false
    private var damperEnv: Float = 0f
    private var latestRpm: Float = BASE_HZ * RPM_SCALE

    override val currentRpm: Float
        get() = latestRpm

    override val currentGear: Int
        get() = 1

    init {
        outputLpf.setLowPass(OUTPUT_LPF_HZ, BUTTERWORTH_Q)
        refreshFilters(0f)
    }

    override fun renderSample(speedKmh: Float, throttleLoad: Float, decelOverrun: Float): Float {
        val load = throttleLoad.coerceIn(0f, 1f)
        val overrun = decelOverrun.coerceIn(0f, 1f)
        val norm = sfSpeedProgress(speedKmh)

        val steppedNorm = (floor(norm * SERVO_STEPS).coerceAtMost(SERVO_STEPS) / SERVO_STEPS).toFloat()
        val targetHz = BASE_HZ + HZ_SPAN * steppedNorm + LOAD_HZ_GAIN * load
        val baseHz = pitchSmoother.process(targetHz).toDouble()
        latestRpm = (baseHz * RPM_SCALE).toFloat()

        updateDamper(overrun)
        if (samplesUntilRefresh <= 0) {
            refreshFilters(damperEnv)
            samplesUntilRefresh = CONTROL_REFRESH_INTERVAL
        }
        samplesUntilRefresh--

        servoPhase = wrapPhase(servoPhase + baseHz / sampleRateHz.toDouble())
        val servoStack = ChebyshevHarmonics.evaluate(servoPhase, baseHz, SERVO_HARMONICS) * SERVO_NORM

        val whistleTarget = (WHISTLE_BASE_LEVEL + WHISTLE_LOAD_GAIN * load) * (0.40f + 0.60f * norm)
        val whistleLevel = whistleEnv.process(whistleTarget)
        val whistleHz = WHISTLE_BASE_HZ + WHISTLE_SPEED_HZ * norm + WHISTLE_LOAD_HZ * load
        whistlePhase = wrapPhase(whistlePhase + whistleHz / sampleRateHz.toDouble())
        val whistle = sin(2.0 * PI_PHASE * whistlePhase).toFloat() * whistleLevel

        val damperHz = DAMPER_BASE_HZ + DAMPER_ENV_HZ * damperEnv
        damperPhase = wrapPhase(damperPhase + damperHz / sampleRateHz.toDouble())
        val damperTone = sin(2.0 * PI_PHASE * damperPhase).toFloat() * DAMPER_SINE_MIX +
            damperBpf.process(noise.nextFloat()) * DAMPER_NOISE_MIX
        val damper = damperTone * (damperEnv * DAMPER_GAIN)

        val filtered = outputLpf.process(servoStack + whistle + damper)
        return flushSubnormal(filtered * OUTPUT_GAIN)
    }

    override fun reset() {
        servoPhase = 0.0
        whistlePhase = 0.0
        damperPhase = 0.0
        samplesUntilRefresh = 0
        damperStage = 0
        damperLatched = false
        damperEnv = 0f
        latestRpm = BASE_HZ * RPM_SCALE
        pitchSmoother.reset(BASE_HZ)
        whistleEnv.reset(0f)
        damperBpf.reset()
        outputLpf.reset()
        noise.reset(Xorshift32Noise.DEFAULT_SEED xor 0x51C3_7E29)
        refreshFilters(0f)
    }

    private fun updateDamper(overrun: Float) {
        if (overrun > OVERRUN_TRIGGER) {
            if (!damperLatched) {
                damperLatched = true
                damperStage = 1
            }
        } else if (overrun <= OVERRUN_RELEASE) {
            damperLatched = false
            if (damperStage == 1) damperStage = 2
        }

        when (damperStage) {
            1 -> {
                damperEnv += (1f - damperEnv) * DAMPER_ATTACK_ALPHA
                if (damperEnv >= DAMPER_PEAK) damperStage = 2
            }
            2 -> {
                damperEnv *= DAMPER_DECAY_COEFF
                if (damperEnv <= DAMPER_FLOOR) {
                    damperEnv = 0f
                    damperStage = 0
                }
            }
        }
    }

    private fun refreshFilters(damperEnv: Float) {
        val fc = (DAMPER_BPF_BASE_HZ + DAMPER_BPF_SPAN_HZ * damperEnv).coerceIn(200.0, 4800.0)
        damperBpf.setBandPassZeroPeak(fc, DAMPER_BPF_Q)
    }

    private companion object {
        const val PI_PHASE = kotlin.math.PI
        const val BASE_HZ = 78f
        const val HZ_SPAN = 175f
        const val LOAD_HZ_GAIN = 45f
        const val PITCH_TAU_SEC = 0.05
        const val RPM_SCALE = 10f
        const val SERVO_STEPS = 14.0

        const val SERVO_NORM = 0.26f
        const val WHISTLE_BASE_LEVEL = 0.045f
        const val WHISTLE_LOAD_GAIN = 0.090f
        const val WHISTLE_ENV_TAU_SEC = 0.05
        const val WHISTLE_BASE_HZ = 1400f
        const val WHISTLE_SPEED_HZ = 1200f
        const val WHISTLE_LOAD_HZ = 900f

        const val OVERRUN_TRIGGER = 0.05f
        const val OVERRUN_RELEASE = 0.02f
        const val DAMPER_ATTACK_ALPHA = 0.0033f
        const val DAMPER_DECAY_COEFF = 0.999884f
        const val DAMPER_PEAK = 0.98f
        const val DAMPER_FLOOR = 0.001f
        const val DAMPER_BASE_HZ = 240.0
        const val DAMPER_ENV_HZ = 640.0
        const val DAMPER_BPF_BASE_HZ = 700.0
        const val DAMPER_BPF_SPAN_HZ = 1900.0
        const val DAMPER_BPF_Q = 2.2
        const val DAMPER_SINE_MIX = 0.55f
        const val DAMPER_NOISE_MIX = 0.75f
        const val DAMPER_GAIN = 0.35f

        const val OUTPUT_LPF_HZ = 5000.0
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val OUTPUT_GAIN = 0.44f

        val SERVO_HARMONICS = floatArrayOf(1.00f, 0.58f, 0.42f, 0.30f, 0.22f, 0.16f, 0.11f)
    }
}
