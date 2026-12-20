package com.avas.core.dsp

import kotlin.math.sin

/**
 * Cyber pulse voice: wavefolded harmonic morphing with a speed-tracking pulse train
 * and a regenerative-braking downward glide while decel overrun is active.
 */
class SfCyberPulseVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val pitchSmoother = OnePoleSmoother(PITCH_TAU_SEC, sampleRateHz, BASE_HZ)
    private val glideLevelSmoother = OnePoleSmoother(
        GLIDE_TAU_SEC,
        sampleRateHz,
        GLIDE_HIGH_MULT,
    )
    private val glideEnvSmoother = OnePoleSmoother(GLIDE_ENV_TAU_SEC, sampleRateHz, 0f)
    private val outputLpf = BiquadFilter(sampleRateHz)

    private var mainPhase: Double = 0.0
    private var pulsePhase: Double = 0.0
    private var glidePhase: Double = 0.0
    private var latestRpm: Float = BASE_HZ * RPM_SCALE

    override val currentRpm: Float
        get() = latestRpm

    override val currentGear: Int
        get() = 1

    init {
        outputLpf.setLowPass(OUTPUT_LPF_HZ, BUTTERWORTH_Q)
    }

    override fun renderSample(speedKmh: Float, throttleLoad: Float, decelOverrun: Float): Float {
        val load = throttleLoad.coerceIn(0f, 1f)
        val overrun = decelOverrun.coerceIn(0f, 1f)
        val norm = sfSpeedProgress(speedKmh)

        val targetHz = BASE_HZ + HZ_SPAN * norm + LOAD_HZ_GAIN * load
        val baseHz = pitchSmoother.process(targetHz).toDouble()
        latestRpm = (baseHz * RPM_SCALE).toFloat()

        mainPhase = wrapPhase(mainPhase + baseHz / sampleRateHz.toDouble())
        val carrier = sin(2.0 * PI_PHASE * mainPhase)
        val morph = (MORPH_SPEED * norm + MORPH_LOAD * load).coerceIn(0.0, 1.0)
        val drive = MIN_DRIVE + DRIVE_SPAN * morph
        val folded = waveFold(carrier * drive)
        val mainTone = (carrier * (1.0 - FOLD_MIX) + folded * FOLD_MIX) * TONE_GAIN

        val pulseRate = PULSE_BASE_HZ + PULSE_SPEED_HZ * norm
        pulsePhase = wrapPhase(pulsePhase + pulseRate / sampleRateHz.toDouble())
        val pulseDepth = 0.12 + 0.22 * norm
        val pulseWave = 0.5 + 0.5 * sin(2.0 * PI_PHASE * pulsePhase)
        val pulseMod = (1.0 - pulseDepth + pulseDepth * pulseWave).toFloat()

        val regenActive = overrun > OVERRUN_THRESHOLD
        val glideLevel = glideLevelSmoother.process(if (regenActive) GLIDE_LOW_MULT else GLIDE_HIGH_MULT)
        val glideEnv = glideEnvSmoother.process(if (regenActive) REGEN_ENV_GAIN * overrun else 0f)
        val glideHz = baseHz * glideLevel
        glidePhase = wrapPhase(glidePhase + glideHz / sampleRateHz.toDouble())
        val regenTone = (
            sin(2.0 * PI_PHASE * glidePhase) * 0.7 +
                sin(2.0 * PI_PHASE * glidePhase * 2.0) * 0.3
            ) * glideEnv

        val filtered = outputLpf.process((mainTone * pulseMod + regenTone).toFloat())
        return flushSubnormal(filtered * OUTPUT_GAIN)
    }

    override fun reset() {
        mainPhase = 0.0
        pulsePhase = 0.0
        glidePhase = 0.0
        latestRpm = BASE_HZ * RPM_SCALE
        pitchSmoother.reset(BASE_HZ)
        glideLevelSmoother.reset(GLIDE_HIGH_MULT)
        glideEnvSmoother.reset(0f)
        outputLpf.reset()
    }

    private companion object {
        const val PI_PHASE = kotlin.math.PI
        const val BASE_HZ = 72f
        const val HZ_SPAN = 155f
        const val LOAD_HZ_GAIN = 55f
        const val PITCH_TAU_SEC = 0.06
        const val RPM_SCALE = 10f

        const val MIN_DRIVE = 1.34
        const val DRIVE_SPAN = 1.56
        const val MORPH_SPEED = 0.55
        const val MORPH_LOAD = 0.45
        const val FOLD_MIX = 0.74
        const val TONE_GAIN = 0.50

        const val PULSE_BASE_HZ = 3.5
        const val PULSE_SPEED_HZ = 5.5

        const val GLIDE_HIGH_MULT = 1.85f
        const val GLIDE_LOW_MULT = 0.45f
        const val GLIDE_TAU_SEC = 0.18
        const val GLIDE_ENV_TAU_SEC = 0.07
        const val REGEN_ENV_GAIN = 0.28f
        const val OVERRUN_THRESHOLD = 0.02f

        const val OUTPUT_LPF_HZ = 4500.0
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val OUTPUT_GAIN = 0.58f
    }
}

private fun waveFold(value: Double): Double {
    var v = value
    if (v > 1.0) v = 2.0 - v
    if (v < -1.0) v = -2.0 - v
    if (v > 1.0) v = 2.0 - v
    if (v < -1.0) v = -2.0 - v
    return v
}
