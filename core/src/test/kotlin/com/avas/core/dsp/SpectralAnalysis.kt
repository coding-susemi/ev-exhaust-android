package com.avas.core.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin spectral and waveform verification helpers:
 * 16384-pt Hann-windowed radix-2 FFT, Goertzel tone detector, Harmonic Sum Spectrum (HSS),
 * spectral centroid, RMS, peak, and max sample-to-sample slew.
 */
object SpectralAnalysis {
    const val FFT_SIZE = 16_384

    fun rms(samples: FloatArray, startSample: Int, endSample: Int): Float {
        val start = startSample.coerceIn(0, samples.size)
        val end = endSample.coerceIn(start, samples.size)
        if (end <= start) return 0f
        var sumSq = 0.0
        for (i in start until end) {
            val v = samples[i].toDouble()
            sumSq += v * v
        }
        return sqrt(sumSq / (end - start).toDouble()).toFloat()
    }

    fun peakAbs(samples: FloatArray): Float {
        var peak = 0f
        for (v in samples) {
            val a = abs(v)
            if (a > peak) peak = a
        }
        return peak
    }

    fun maxSampleDelta(samples: FloatArray): Float {
        if (samples.size < 2) return 0f
        var maxDelta = 0f
        for (i in 1 until samples.size) {
            val d = abs(samples[i] - samples[i - 1])
            if (d > maxDelta) maxDelta = d
        }
        return maxDelta
    }

    fun hasAllFinite(samples: FloatArray): Boolean {
        for (v in samples) {
            if (!v.isFinite()) return false
        }
        return true
    }

    fun averagedMagnitudeSpectrum(
        samples: FloatArray,
        startSample: Int,
        endSample: Int,
    ): DoubleArray {
        val bins = FFT_SIZE / 2 + 1
        val accum = DoubleArray(bins)
        val hop = FFT_SIZE / 2
        var pos = startSample
        var frames = 0

        while (pos + FFT_SIZE <= endSample && pos + FFT_SIZE <= samples.size) {
            val frameMag = magnitudeSpectrum16384(samples, pos)
            for (k in 0 until bins) {
                accum[k] += frameMag[k]
            }
            frames++
            pos += hop
        }

        if (frames == 0 && startSample + FFT_SIZE <= samples.size) {
            return magnitudeSpectrum16384(samples, startSample)
        }
        if (frames > 0) {
            val inv = 1.0 / frames.toDouble()
            for (k in 0 until bins) {
                accum[k] *= inv
            }
        }
        return accum
    }

    fun magnitudeSpectrum16384(samples: FloatArray, startSample: Int): DoubleArray {
        val real = DoubleArray(FFT_SIZE)
        val imag = DoubleArray(FFT_SIZE)
        val nMinus1 = (FFT_SIZE - 1).toDouble()
        for (i in 0 until FFT_SIZE) {
            val idx = startSample + i
            val sample = if (idx in samples.indices) samples[idx].toDouble() else 0.0
            val window = 0.5 * (1.0 - cos(2.0 * PI * i.toDouble() / nMinus1))
            real[i] = sample * window
        }

        fftRadix2(real, imag)

        val bins = FFT_SIZE / 2 + 1
        val mag = DoubleArray(bins)
        val scale = 2.0 / FFT_SIZE.toDouble()
        for (k in 0 until bins) {
            mag[k] = sqrt(real[k] * real[k] + imag[k] * imag[k]) * scale
        }
        return mag
    }

    fun goertzelMagnitude(
        samples: FloatArray,
        startSample: Int,
        length: Int,
        targetHz: Double,
        sampleRateHz: Int,
    ): Double {
        if (length <= 1) return 0.0
        val omega = 2.0 * PI * targetHz / sampleRateHz.toDouble()
        val coeff = 2.0 * cos(omega)
        val denom = (length - 1).toDouble()

        var s1 = 0.0
        var s2 = 0.0
        for (i in 0 until length) {
            val idx = startSample + i
            val x = if (idx in samples.indices) samples[idx].toDouble() else 0.0
            val w = 0.5 * (1.0 - cos(2.0 * PI * i.toDouble() / denom))
            val s0 = x * w + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        val power = (s1 * s1 + s2 * s2 - coeff * s1 * s2).coerceAtLeast(0.0)
        return sqrt(power) / (length.toDouble() * 0.25)
    }

    fun dbRatio(numerator: Double, denominator: Double): Double =
        20.0 * log10(max(numerator, 1e-12) / max(denominator, 1e-12))

    fun estimateFundamentalHss(
        magnitudeSpectrum: DoubleArray,
        sampleRateHz: Int,
        minHz: Double = 25.0,
        maxHz: Double = 220.0,
        harmonics: Int = 6,
    ): Double {
        val binHz = sampleRateHz.toDouble() / FFT_SIZE.toDouble()
        val maxBin = magnitudeSpectrum.size - 1
        var bestFreq = minHz
        var bestScore = -1.0

        var candidate = minHz
        while (candidate <= maxHz) {
            var score = 0.0
            for (h in 1..harmonics) {
                val freq = candidate * h.toDouble()
                val exactBin = freq / binHz
                val lowBin = exactBin.toInt()
                if (lowBin >= maxBin) break
                val frac = exactBin - lowBin.toDouble()
                val mag = magnitudeSpectrum[lowBin] * (1.0 - frac) + magnitudeSpectrum[lowBin + 1] * frac
                val weight = 1.0 / h.toDouble().pow(0.45)
                score += mag * weight
            }
            if (score > bestScore) {
                bestScore = score
                bestFreq = candidate
            }
            candidate += 0.5
        }
        return bestFreq
    }

    fun spectralCentroidHz(
        magnitudeSpectrum: DoubleArray,
        sampleRateHz: Int,
        minHz: Double = 20.0,
        maxHz: Double = 8000.0,
    ): Double {
        val binHz = sampleRateHz.toDouble() / FFT_SIZE.toDouble()
        var weightedSum = 0.0
        var magSum = 0.0
        for (k in magnitudeSpectrum.indices) {
            val freq = k * binHz
            if (freq < minHz || freq > maxHz) continue
            val m = magnitudeSpectrum[k]
            weightedSum += freq * m
            magSum += m
        }
        return if (magSum > 0.0) weightedSum / magSum else 0.0
    }

    private fun fftRadix2(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tmpR = real[i]
                real[i] = real[j]
                real[j] = tmpR
                val tmpI = imag[i]
                imag[i] = imag[j]
                imag[j] = tmpI
            }
        }

        var len = 2
        while (len <= n) {
            val half = len shr 1
            val angleStep = -2.0 * PI / len.toDouble()
            val wStepR = cos(angleStep)
            val wStepI = sin(angleStep)
            var i = 0
            while (i < n) {
                var wR = 1.0
                var wI = 0.0
                for (k in 0 until half) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + half] * wR - imag[i + k + half] * wI
                    val vI = real[i + k + half] * wI + imag[i + k + half] * wR
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + half] = uR - vR
                    imag[i + k + half] = uI - vI
                    val nextWR = wR * wStepR - wI * wStepI
                    wI = wR * wStepI + wI * wStepR
                    wR = nextWR
                }
                i += len
            }
            len = len shl 1
        }
    }
}
