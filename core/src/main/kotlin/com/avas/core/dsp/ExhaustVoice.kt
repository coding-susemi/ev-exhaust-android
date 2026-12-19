package com.avas.core.dsp

/**
 * Common interface for zero-allocation procedural exhaust synthesis voices.
 */
interface ExhaustVoice {
    val currentRpm: Float
    val currentGear: Int

    fun renderSample(speedKmh: Float, throttleLoad: Float, decelOverrun: Float): Float

    fun reset()
}

internal fun wrapPhase(phase: Double): Double {
    var wrapped = phase
    while (wrapped >= 1.0) wrapped -= 1.0
    while (wrapped < 0.0) wrapped += 1.0
    return wrapped
}
