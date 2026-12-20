package com.avas.core.dsp

import kotlin.math.pow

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

/**
 * Maps 0..80 km/h speed to [0.0, 1.0] with a 60 km/h peak-feel ease-out curve:
 * - 55 km/h -> ~0.92, 60 km/h -> 0.95 (strongest acceleration & pitch energy)
 * - 60..80 km/h -> smooth soft-plateau up to 1.00
 */
internal fun sfSpeedProgress(speedKmh: Float): Float {
    val clamped = speedKmh.coerceIn(0f, 80f)
    return if (clamped <= 60f) {
        val u = (clamped / 60f).toDouble()
        (0.95 * (1.0 - (1.0 - u).pow(1.45))).toFloat()
    } else {
        val u = ((clamped - 60f) / 20f).toDouble()
        (0.95 + 0.05 * (1.0 - (1.0 - u).pow(1.5))).toFloat()
    }
}
