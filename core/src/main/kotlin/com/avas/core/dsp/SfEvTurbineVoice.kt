package com.avas.core.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Sci-fi EV turbine voice: dual detuned harmonic sweeps, resonant air-whoosh
 * bandpass noise, and a configurable ease-out pitch curve with a soft plateau to 80 km/h.
 */
class SfEvTurbineVoice(private val sampleRateHz: Int) : ExhaustVoice {
    private val freqSmoother = OnePoleSmoother(tauSec = FREQ_TAU_SEC, sampleRateHz = sampleRateHz, initialValue = BASE_HZ)
    private val airBpf = BiquadFilter(sampleRateHz)
    private val outputLpf = BiquadFilter(sampleRateHz)
    private val noise = Xorshift32Noise(Xorshift32Noise.DEFAULT_SEED xor 0x6F11_3A9B)
    private val regenAttackAlpha: Double = computeOnePoleAlpha(REGEN_ATTACK_TAU_SEC, sampleRateHz)
    private val regenReleaseAlpha: Double = computeOnePoleAlpha(REGEN_RELEASE_TAU_SEC, sampleRateHz)

    private var phase1: Double = 0.0
    private var phase2: Double = 0.0
    private var regenFlutterPhase: Double = 0.0
    private var regenEnv: Double = 0.0
    private var samplesUntilRefresh: Int = 0
    private var latestRpm: Float = BASE_HZ * RPM_SCALE

    override val currentRpm: Float
        get() = latestRpm

    override val currentGear: Int
        get() = 1

    init {
        outputLpf.setLowPass(OUTPUT_LPF_HZ, BUTTERWORTH_Q)
        refreshFilters(BASE_HZ.toDouble(), 0f, 0f)
    }

    override fun renderAtProgress(norm: Float, throttleLoad: Float, decelOverrun: Float): Float {
        val clampedLoad = if (throttleLoad.isFinite()) throttleLoad.coerceIn(0f, 1f) else 0f
        val cleanOverrun = if (decelOverrun.isFinite()) decelOverrun.coerceIn(0f, 1f) else 0f
        val eTarget = ((cleanOverrun - OVERRUN_DEADZONE) / OVERRUN_ACTIVE_SPAN).coerceIn(0f, 1f) *
            (1f - OVERRUN_LOAD_ATTEN * clampedLoad)
        val regenAlpha = if (eTarget.toDouble() > regenEnv) regenAttackAlpha else regenReleaseAlpha
        regenEnv += (eTarget.toDouble() - regenEnv) * regenAlpha
        if (regenEnv < REGEN_ENV_FLUSH) regenEnv = 0.0
        val e = regenEnv.toFloat()

        val targetHz = BASE_HZ + HZ_SPAN * norm + LOAD_HZ_GAIN * clampedLoad
        val baseHz = freqSmoother.process(targetHz).toDouble()
        latestRpm = (baseHz * RPM_SCALE).toFloat()

        if (samplesUntilRefresh <= 0) {
            refreshFilters(baseHz, clampedLoad, e)
            samplesUntilRefresh = CONTROL_REFRESH_INTERVAL
        }
        samplesUntilRefresh--

        phase1 = wrapPhase(phase1 + baseHz / sampleRateHz.toDouble())
        phase2 = wrapPhase(phase2 + (baseHz * DETUNE_RATIO) / sampleRateHz.toDouble())
        regenFlutterPhase = wrapPhase(regenFlutterPhase + REGEN_FLUTTER_HZ / sampleRateHz.toDouble())

        val h1 = ChebyshevHarmonics.evaluate(phase1, baseHz, HARMONIC_WEIGHTS)
        val h2 = ChebyshevHarmonics.evaluate(phase2, baseHz * DETUNE_RATIO, HARMONIC_WEIGHTS)
        val turbineTone = (h1 + h2 * 0.65f) * TONE_NORM

        val airLevel = AIR_BASE + AIR_SPEED_GAIN * norm + AIR_LOAD_GAIN * clampedLoad
        val airWhoosh = airBpf.process(noise.nextFloat()) * airLevel
        val mixed = if (e > 0f) {
            val rotor = turbineTone * (1f - REGEN_ROTOR_DROP * e)
            val air = airWhoosh * (1f + REGEN_AIR_BOOST * e)
            val flutter = (
                REGEN_FLUTTER_GAIN * e.toDouble() *
                    cos(4.0 * PI * phase1) *
                    sin(2.0 * PI * regenFlutterPhase)
                ).toFloat()
            rotor + air + flutter
        } else {
            turbineTone + airWhoosh
        }
        val filtered = outputLpf.process(mixed)
        return flushSubnormal(filtered * OUTPUT_GAIN)
    }

    override fun reset() {
        phase1 = 0.0
        phase2 = 0.0
        regenFlutterPhase = 0.0
        regenEnv = 0.0
        samplesUntilRefresh = 0
        latestRpm = BASE_HZ * RPM_SCALE
        freqSmoother.reset(BASE_HZ)
        airBpf.reset()
        outputLpf.reset()
        noise.reset(Xorshift32Noise.DEFAULT_SEED xor 0x6F11_3A9B)
        refreshFilters(BASE_HZ.toDouble(), 0f, 0f)
    }

    private fun refreshFilters(baseHz: Double, load: Float, regenEnv: Float) {
        val baseAirFc = baseHz * 2.5 + 300.0 * load.toDouble()
        val airFc = (if (regenEnv > 0f) baseAirFc * (1.0 - REGEN_AIR_FC_DROP * regenEnv.toDouble()) else baseAirFc)
            .coerceIn(200.0, 4800.0)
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

        const val OVERRUN_DEADZONE = 0.02f
        const val OVERRUN_ACTIVE_SPAN = 0.98f
        const val OVERRUN_LOAD_ATTEN = 0.65f
        const val REGEN_ATTACK_TAU_SEC = 0.045
        const val REGEN_RELEASE_TAU_SEC = 0.120
        const val REGEN_ENV_FLUSH = 1e-5
        const val REGEN_ROTOR_DROP = 0.08f
        const val REGEN_AIR_BOOST = 0.95f
        const val REGEN_AIR_FC_DROP = 0.25
        const val REGEN_FLUTTER_GAIN = 0.050
        const val REGEN_FLUTTER_HZ = 6.0

        const val OUTPUT_LPF_HZ = 5200.0
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val OUTPUT_GAIN = 0.48f

        val HARMONIC_WEIGHTS = floatArrayOf(1.00f, 0.65f, 0.45f, 0.25f, 0.12f)

        fun computeOnePoleAlpha(tauSec: Double, sampleRateHz: Int): Double {
            if (tauSec <= 0.0 || sampleRateHz <= 0) return 1.0
            return 1.0 - exp(-1.0 / (tauSec * sampleRateHz.toDouble()))
        }
    }
}
