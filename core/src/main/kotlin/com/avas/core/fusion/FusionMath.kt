package com.avas.core.fusion

import kotlin.math.exp

internal const val NANOS_PER_SECOND: Double = 1_000_000_000.0
internal const val MPS_TO_KMH: Float = 3.6f

internal fun nanosToSeconds(deltaNanos: Long): Float =
    (deltaNanos.toDouble() / NANOS_PER_SECOND).toFloat()

internal fun expDecayFactor(dtSeconds: Float, tauSeconds: Float): Float {
    if (dtSeconds <= 0f) return 1f
    if (tauSeconds <= 0f) return 0f
    return exp((-dtSeconds / tauSeconds).toDouble()).toFloat()
}

internal fun expSmoothingAlpha(dtSeconds: Float, tauSeconds: Float): Float =
    1f - expDecayFactor(dtSeconds, tauSeconds)

internal fun sanitizeFinite(value: Float, fallback: Float = 0f): Float =
    if (value.isFinite()) value else fallback
