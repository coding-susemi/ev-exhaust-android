package com.avas.core.dsp

import com.avas.core.telemetry.SpeakerProfile
import kotlin.math.PI
import kotlin.math.tan
import kotlin.math.tanh

/** One mono limiter sample in, one allocation-free, fold-down-safe stereo frame out. */
class StereoSpatializer(sampleRateHz: Int = 48_000) {
    private val mix = ProfileFade(sampleRateHz, 3)
    private val high = BiquadFilter(sampleRateHz).apply { setHighPass(430.0, BUTTERWORTH_Q) }
    private val low = BiquadFilter(sampleRateHz).apply {
        setLowPass(minOf(4_600.0, sampleRateHz * 0.45), BUTTERWORTH_Q)
    }
    private val allPass = tan(PI * 1_650.0 / sampleRateHz).let { (it - 1.0) / (it + 1.0) }
    private var allPassState = 0.0
    private val delay = FloatArray(CAR_DELAY)
    private var writeIndex = 0
    private val mid = Projection(MID_CEILING)
    private val side = Projection(SIDE_CEILING)
    private var active = false

    var lastLeft = 0f
        private set
    var lastRight = 0f
        private set
    val lastMid: Float get() = mid.value
    var lastSide = 0f
        private set

    fun processFrame(x: Float, enabled: Boolean, profile: SpeakerProfile) {
        val clean = when {
            !x.isFinite() -> 0f
            x == 0f -> x
            else -> flushSubnormal(x)
        }
        if (!enabled) {
            // A hard bypass must not replay a delayed sample or change even one limiter bit.
            if (active) reset()
            mid.reset(clean.coerceIn(-MID_CEILING, MID_CEILING))
            side.reset(0f)
            lastLeft = clean
            lastRight = clean
            return
        }
        active = true
        mix.advance(
            when (profile) {
                SpeakerProfile.COMPACT_EXTERNAL -> MONO
                SpeakerProfile.CAR_AUDIO -> CAR
                SpeakerProfile.HEADPHONES_HELMET -> HELMET
            },
        )
        val input = clean.coerceIn(-0.96595f, 0.96595f)
        val m = 0.888 * input
        val band = low.process(high.process(m.toFloat()))
        val shifted = flushSubnormal(allPass * band + allPassState)
        allPassState = flushSubnormal(band - allPass * shifted)

        // Read both fixed taps before overwriting the oldest sample. Never move a live tap.
        val car = delay[writeIndex]
        val helmet = delay[(writeIndex + CAR_DELAY - HELMET_DELAY) % CAR_DELAY]
        delay[writeIndex] = shifted.toFloat()
        if (++writeIndex == CAR_DELAY) writeIndex = 0

        // All enabled profiles share one gain and DC history, even during interrupted fades.
        mid.project(m)
        val weighted = 0.15 * mix[CAR] * car + 0.07 * mix[HELMET] * helmet
        side.project(0.1 * tanh(weighted / 0.1))
        // Finish the fade at exact mono without scaling or freezing the side's DC feedback.
        val sideLimit = (SIDE_CEILING * (mix[CAR] + mix[HELMET])).toFloat()
        lastSide = flushSubnormal(side.value.coerceIn(-sideLimit, sideLimit))
        lastLeft = flushSubnormal(lastMid + lastSide)
        lastRight = flushSubnormal(lastMid - lastSide)
    }

    fun reset() {
        active = false
        mix.reset()
        high.reset()
        low.reset()
        allPassState = 0.0
        delay.fill(0f)
        writeIndex = 0
        mid.reset()
        side.reset()
        lastSide = 0f
        lastLeft = 0f
        lastRight = 0f
    }

    // Integrate the projected output, not the input: clipping and slew can themselves create DC.
    // With no constraints this is y[n] = x[n] - x[n-1] + R*y[n-1].
    private class Projection(private val ceiling: Float) {
        private val maxStep = 0.158f * ceiling - Math.ulp(ceiling)
        private var bias = 0.0
        var value = 0f
            private set

        fun project(target: Double) {
            val centered = (target - bias).toFloat()
            val slewed = centered.coerceIn(value - maxStep, value + maxStep)
            value = flushSubnormal(slewed.coerceIn(-ceiling, ceiling))
            bias = flushSubnormal(bias + (1.0 - DcBlocker.DEFAULT_R) * value)
        }

        fun reset(initial: Float = 0f) {
            bias = 0.0
            value = initial
        }
    }

    private companion object {
        const val MID_CEILING = 0.858f
        const val SIDE_CEILING = 0.100f
        const val MONO = 0
        const val CAR = 1
        const val HELMET = 2
        const val CAR_DELAY = 357
        const val HELMET_DELAY = 278
        const val BUTTERWORTH_Q = 0.7071067811865476
    }
}
