package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.SpeakerProfile
import kotlin.math.tanh

/** Pre-drive virtual bass and post-master, post-DC speaker EQ, in signal-chain order. */
class SpeakerProfileProcessor(sampleRateHz: Int = 48_000) {
    private val bassMix = ProfileFade(sampleRateHz, 2)
    private val subFirst = BiquadFilter(sampleRateHz).apply { setBandPassZeroPeak(72.0, 2.7) }
    private val subSecond = BiquadFilter(sampleRateHz).apply { setBandPassZeroPeak(72.0, 2.7) }
    private val squareMean = OnePoleSmoother(0.020, sampleRateHz)
    private val bassHigh = BiquadFilter(sampleRateHz).apply { setHighPass(116.0, BUTTERWORTH_Q) }
    private val bassLow = BiquadFilter(sampleRateHz).apply { setLowPass(260.0, BUTTERWORTH_Q) }

    private val eqMix = ProfileFade(sampleRateHz, 7)
    private val legacy = BiquadFilter(sampleRateHz).apply { setHighPass(75.0, BUTTERWORTH_Q) }
    private val compactHigh = BiquadFilter(sampleRateHz).apply { setHighPass(96.0, BUTTERWORTH_Q) }
    private val compactPeak = BiquadFilter(sampleRateHz).apply { setPeakingEq(205.0, 0.95, -1.0) }
    private val glide = BiquadFilter(sampleRateHz).apply { setPeakingEq(550.0, 1.0, -3.6) }
    private val warp = BiquadFilter(sampleRateHz).apply { setPeakingEq(1_100.0, 1.0, -1.25) }
    private val turbine = BiquadFilter(sampleRateHz).apply { setPeakingEq(950.0, 1.0, 3.2) }
    private val carHigh = BiquadFilter(sampleRateHz).apply { setHighPass(50.0, BUTTERWORTH_Q) }
    private val carPeak = BiquadFilter(sampleRateHz).apply { setPeakingEq(220.0, 1.0, -1.5) }
    private val helmetHigh = BiquadFilter(sampleRateHz).apply { setHighPass(64.0, BUTTERWORTH_Q) }
    private val helmetPeak = BiquadFilter(sampleRateHz).apply { setPeakingEq(2_700.0, 0.85, -1.65) }
    private val helmetLow = BiquadFilter(sampleRateHz).apply {
        setLowPass(minOf(10_200.0, sampleRateHz * 0.45), BUTTERWORTH_Q)
    }

    fun processPreDriveBass(sample: Float, enabled: Boolean, profile: SpeakerProfile): Float {
        val x = clean(sample)
        val active = enabled && profile == SpeakerProfile.COMPACT_EXTERNAL
        if (!active && bassMix[1] == 0.0) return x
        bassMix.advance(if (active) 1 else 0)
        if (bassMix[1] == 0.0) {
            resetBass()
            return x
        }

        val sub = subSecond.process(subFirst.process(x))
        val z = tanh(2.5 * sub)
        val zz = z * z
        val a = squareMean.process(zz.toFloat()).toDouble()
        val q = 0.72 * (2.0 * (zz - a)) + 0.42 * (4.0 * zz * z - 6.0 * a * z)
        val band = bassLow.process(bassHigh.process(q.toFloat()))
        val bass = 0.080 * tanh(1.5 * band)
        return flushSubnormal((x + bassMix[1] * bass).toFloat())
    }

    fun processOutputEq(sample: Float, enabled: Boolean, profile: SpeakerProfile, preset: ExhaustPreset): Float {
        val x = clean(sample)
        // Keep the original filter warm, including during a return to legacy mode.
        val dry = legacy.process(x)
        if (!enabled && eqMix[LEGACY] == 1.0) return dry
        val target = if (!enabled) LEGACY else when (profile) {
            SpeakerProfile.COMPACT_EXTERNAL -> when (preset) {
                ExhaustPreset.SF_STEALTH_GLIDE -> GLIDE
                ExhaustPreset.SF_ORBITAL_WARP -> WARP
                ExhaustPreset.SF_EV_TURBINE -> TURBINE
                else -> COMPACT
            }
            SpeakerProfile.CAR_AUDIO -> CAR
            SpeakerProfile.HEADPHONES_HELMET -> HELMET
        }
        eqMix.advance(target)
        if (eqMix[LEGACY] == 1.0) {
            resetEnabledEq()
            return dry
        }

        // Crossfade outputs, not coefficients: even a retarget mid-fade keeps valid filter history.
        val compact = compactPeak.process(compactHigh.process(x))
        val car = carPeak.process(carHigh.process(x))
        val helmet = helmetLow.process(helmetPeak.process(helmetHigh.process(x))) * 0.65f
        val out = eqMix[LEGACY] * dry + eqMix[COMPACT] * compact +
            eqMix[GLIDE] * glide.process(compact) + eqMix[WARP] * warp.process(compact) +
            eqMix[TURBINE] * turbine.process(compact) + eqMix[CAR] * car + eqMix[HELMET] * helmet
        return flushSubnormal(out.toFloat())
    }

    fun reset() {
        bassMix.reset()
        eqMix.reset()
        legacy.reset()
        resetBass()
        resetEnabledEq()
    }

    private fun resetBass() {
        subFirst.reset()
        subSecond.reset()
        squareMean.reset()
        bassHigh.reset()
        bassLow.reset()
    }

    private fun resetEnabledEq() {
        compactHigh.reset()
        compactPeak.reset()
        glide.reset()
        warp.reset()
        turbine.reset()
        carHigh.reset()
        carPeak.reset()
        helmetHigh.reset()
        helmetPeak.reset()
        helmetLow.reset()
    }

    // Leave ample headroom for cascaded Float filter outputs even on malformed finite input.
    private fun clean(sample: Float): Float =
        if (sample.isFinite()) flushSubnormal(sample.coerceIn(-Float.MAX_VALUE / 16f, Float.MAX_VALUE / 16f)) else 0f

    private companion object {
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val LEGACY = 0
        const val COMPACT = 1
        const val GLIDE = 2
        const val WARP = 3
        const val TURBINE = 4
        const val CAR = 5
        const val HELMET = 6
    }
}

/** Linear 25 ms ramp from the current mix to one destination, including interrupted fades. */
internal class ProfileFade(sampleRateHz: Int, paths: Int) {
    private val length = (sampleRateHz / 40).coerceAtLeast(1)
    private val weights = DoubleArray(paths).apply { this[0] = 1.0 }
    private var target = 0
    private var remaining = 0

    operator fun get(path: Int): Double = weights[path]

    fun advance(path: Int) {
        if (path != target) {
            target = path
            remaining = length
        }
        if (remaining == 0) return
        val step = 1.0 / remaining--
        for (i in weights.indices) {
            val end = if (i == target) 1.0 else 0.0
            weights[i] += (end - weights[i]) * step
        }
    }

    fun reset() {
        weights.fill(0.0)
        weights[0] = 1.0
        target = 0
        remaining = 0
    }
}
