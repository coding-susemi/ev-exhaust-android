package com.avas.core.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

internal const val SUBNORMAL_FLUSH_FLOAT = 1e-20f
internal const val SUBNORMAL_FLUSH_DOUBLE = 1e-20
internal const val CONTROL_REFRESH_INTERVAL = 64

internal fun flushSubnormal(value: Float): Float =
    if (abs(value) < SUBNORMAL_FLUSH_FLOAT) 0f else value

internal fun flushSubnormal(value: Double): Double =
    if (abs(value) < SUBNORMAL_FLUSH_DOUBLE) 0.0 else value

/**
 * First-order exponential smoother with subnormal flushing and zero allocations.
 */
class OnePoleSmoother(
    tauSec: Double,
    sampleRateHz: Int,
    initialValue: Float = 0f,
) {
    private val alpha: Double = computeAlpha(tauSec, sampleRateHz)
    private var state: Double = initialValue.toDouble()

    val current: Float
        get() = state.toFloat()

    fun process(target: Float): Float {
        val next = state + alpha * (target.toDouble() - state)
        state = flushSubnormal(next)
        return flushSubnormal(state.toFloat())
    }

    fun reset(value: Float = 0f) {
        state = value.toDouble()
    }

    private companion object {
        fun computeAlpha(tauSec: Double, sampleRateHz: Int): Double {
            if (tauSec <= 0.0 || sampleRateHz <= 0) return 1.0
            return 1.0 - exp(-1.0 / (tauSec * sampleRateHz.toDouble()))
        }
    }
}

/**
 * Direct Form II Transposed biquad filter supporting LPF, HPF, 0 dB-peak BPF, and Peaking EQ.
 * Clamps cutoff to [20.0, 20160.0] Hz and Q to [0.5, 12.0].
 */
class BiquadFilter(private val sampleRateHz: Int) {
    private var b0: Double = 1.0
    private var b1: Double = 0.0
    private var b2: Double = 0.0
    private var a1: Double = 0.0
    private var a2: Double = 0.0
    private var z1: Double = 0.0
    private var z2: Double = 0.0

    fun setLowPass(fcHz: Double, q: Double) {
        val clampedFc = clampFrequency(fcHz)
        val clampedQ = clampQ(q)
        val w0 = 2.0 * PI * clampedFc / sampleRateHz.toDouble()
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * clampedQ)
        val oneMinusCos = 1.0 - cosW0
        val a0 = 1.0 + alpha
        b0 = (oneMinusCos * 0.5) / a0
        b1 = oneMinusCos / a0
        b2 = (oneMinusCos * 0.5) / a0
        a1 = (-2.0 * cosW0) / a0
        a2 = (1.0 - alpha) / a0
    }

    fun setHighPass(fcHz: Double, q: Double) {
        val clampedFc = clampFrequency(fcHz)
        val clampedQ = clampQ(q)
        val w0 = 2.0 * PI * clampedFc / sampleRateHz.toDouble()
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * clampedQ)
        val onePlusCos = 1.0 + cosW0
        val a0 = 1.0 + alpha
        b0 = (onePlusCos * 0.5) / a0
        b1 = -onePlusCos / a0
        b2 = (onePlusCos * 0.5) / a0
        a1 = (-2.0 * cosW0) / a0
        a2 = (1.0 - alpha) / a0
    }

    fun setBandPassZeroPeak(fcHz: Double, q: Double) {
        val clampedFc = clampFrequency(fcHz)
        val clampedQ = clampQ(q)
        val w0 = 2.0 * PI * clampedFc / sampleRateHz.toDouble()
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * clampedQ)
        val a0 = 1.0 + alpha
        b0 = alpha / a0
        b1 = 0.0
        b2 = -alpha / a0
        a1 = (-2.0 * cosW0) / a0
        a2 = (1.0 - alpha) / a0
    }

    fun setPeakingEq(fcHz: Double, q: Double, gainDb: Double) {
        val clampedFc = clampFrequency(fcHz)
        val clampedQ = clampQ(q)
        val w0 = 2.0 * PI * clampedFc / sampleRateHz.toDouble()
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * clampedQ)
        val amp = 10.0.pow(gainDb / 40.0)
        val a0 = 1.0 + alpha / amp
        b0 = (1.0 + alpha * amp) / a0
        b1 = (-2.0 * cosW0) / a0
        b2 = (1.0 - alpha * amp) / a0
        a1 = (-2.0 * cosW0) / a0
        a2 = (1.0 - alpha / amp) / a0
    }

    fun process(input: Float): Float {
        val x = input.toDouble()
        val y = b0 * x + z1
        z1 = flushSubnormal(b1 * x - a1 * y + z2)
        z2 = flushSubnormal(b2 * x - a2 * y)
        return flushSubnormal(y.toFloat())
    }

    fun reset() {
        z1 = 0.0
        z2 = 0.0
    }

    private companion object {
        const val MIN_FC_HZ = 20.0
        const val MAX_FC_HZ = 20_160.0
        const val MIN_Q = 0.5
        const val MAX_Q = 12.0

        fun clampFrequency(fcHz: Double): Double =
            if (fcHz.isFinite()) fcHz.coerceIn(MIN_FC_HZ, MAX_FC_HZ) else MIN_FC_HZ

        fun clampQ(q: Double): Double =
            if (q.isFinite()) q.coerceIn(MIN_Q, MAX_Q) else MIN_Q
    }
}

/**
 * Evaluates a band-limited harmonic stack using Chebyshev polynomials of the first kind.
 * Suppresses any harmonic with k * fundamentalHz >= 19_000.0 Hz to zero.
 */
object ChebyshevHarmonics {
    const val ALIAS_SUPPRESSION_HZ = 19_000.0

    fun evaluate(
        phaseCycles: Double,
        fundamentalHz: Double,
        weights: FloatArray,
    ): Float {
        if (weights.isEmpty() || fundamentalHz <= 0.0) return 0f
        val x = cos(2.0 * PI * phaseCycles)
        var tPrev2 = 1.0
        var tPrev1 = x
        var sum = 0.0

        for (i in weights.indices) {
            val k = i + 1
            if (k * fundamentalHz >= ALIAS_SUPPRESSION_HZ) break
            val tk = when (k) {
                1 -> tPrev1
                else -> {
                    val next = 2.0 * x * tPrev1 - tPrev2
                    tPrev2 = tPrev1
                    tPrev1 = next
                    next
                }
            }
            sum += weights[i].toDouble() * tk
        }
        return flushSubnormal(sum.toFloat())
    }
}

/**
 * Deterministic zero-allocation Xorshift32 white noise generator producing samples in [-1f, 1f].
 */
class Xorshift32Noise(seed: Int = DEFAULT_SEED) {
    private var state: Int = if (seed == 0) DEFAULT_SEED else seed

    fun nextFloat(): Float {
        var x = state
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        state = x
        return (x shr 8) * INV_24_BIT
    }

    fun reset(seed: Int = DEFAULT_SEED) {
        state = if (seed == 0) DEFAULT_SEED else seed
    }

    companion object {
        const val DEFAULT_SEED = 0x5A17_9C3D
        private const val INV_24_BIT = 1.0f / 8_388_608.0f
    }
}

/**
 * First-order DC blocker using Double state for numerical precision.
 */
class DcBlocker(private val r: Double = DEFAULT_R) {
    private var prevX: Double = 0.0
    private var prevY: Double = 0.0

    fun process(input: Float): Float {
        val x = input.toDouble()
        val y = flushSubnormal(x - prevX + r * prevY)
        prevX = x
        prevY = y
        return flushSubnormal(y.toFloat())
    }

    fun reset() {
        prevX = 0.0
        prevY = 0.0
    }

    companion object {
        const val DEFAULT_R = 0.997382
    }
}

/**
 * Peak limiter with fast attack (0.5 ms), smooth release (80 ms), and asymptotic tanh knee
 * guaranteeing |yOut| < 0.966f (-0.300 dBFS) for any finite input.
 */
class PeakLimiter(sampleRateHz: Int) {
    private val releaseAlpha: Double = 1.0 - exp(-1.0 / (TAU_RELEASE_SEC * sampleRateHz.toDouble()))
    private val holdSamples: Int = (HOLD_SEC * sampleRateHz.toDouble()).toInt().coerceAtLeast(1)
    private var envelope: Double = 0.0
    private var holdRemaining: Int = 0

    fun process(input: Float): Float {
        if (!input.isFinite()) return 0f
        val x = input.toDouble()
        val absX = abs(x)
        if (absX >= envelope) {
            envelope = flushSubnormal(absX)
            holdRemaining = holdSamples
        } else if (holdRemaining > 0) {
            holdRemaining--
        } else {
            envelope = flushSubnormal(envelope + releaseAlpha * (absX - envelope))
        }

        val gain = if (envelope > THRESHOLD) {
            val compressed = THRESHOLD + HEADROOM * tanh((envelope - THRESHOLD) / HEADROOM)
            compressed / envelope
        } else {
            1.0
        }

        val y1 = x * gain
        val yOut = y1.coerceIn(-ASYMPTOTE, ASYMPTOTE)
        return flushSubnormal(yOut.toFloat())
    }

    fun reset() {
        envelope = 0.0
        holdRemaining = 0
    }

    companion object {
        const val CEILING_STRICT = 0.966f
        private const val ASYMPTOTE = 0.96595
        const val THRESHOLD = 0.855
        private const val HEADROOM = ASYMPTOTE - THRESHOLD
        const val HOLD_SEC = 0.160
        const val TAU_ATTACK_SEC = 0.0005
        const val TAU_RELEASE_SEC = 0.100
    }
}
