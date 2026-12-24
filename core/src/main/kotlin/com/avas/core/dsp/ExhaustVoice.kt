package com.avas.core.dsp

import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import kotlin.math.pow

/**
 * Common interface for zero-allocation procedural exhaust synthesis voices.
 */
interface ExhaustVoice {
    val currentRpm: Float
    val currentGear: Int

    fun renderSample(speedKmh: Float, throttleLoad: Float, decelOverrun: Float): Float =
        renderAtProgress(sfSpeedProgress(speedKmh), throttleLoad, decelOverrun)

    fun renderAtProgress(norm: Float, throttleLoad: Float, decelOverrun: Float): Float

    fun reset()
}

internal fun wrapPhase(phase: Double): Double {
    var wrapped = phase
    while (wrapped >= 1.0) wrapped -= 1.0
    while (wrapped < 0.0) wrapped += 1.0
    return wrapped
}

/** Pitch/timbre and HUD share a 95% knee, then ease into the fixed cap. */
fun sfSpeedProgress(
    speedKmh: Float,
    peakSpeedKmh: Int = SoundPeak.DEFAULT_KMH,
    curve: SoundResponseCurve = SoundResponseCurve.RESPONSIVE,
): Float {
    if (!speedKmh.isFinite() || speedKmh <= 0f) return 0f
    if (speedKmh >= SoundPeak.CAP_KMH) return 1f
    val peak = if (peakSpeedKmh in SoundPeak.rangeKmh) peakSpeedKmh else SoundPeak.DEFAULT_KMH
    return if (speedKmh <= peak) {
        val u = (speedKmh / peak).toDouble()
        (0.95 * curve.apply(u)).toFloat()
    } else {
        val u = ((speedKmh - peak) / (SoundPeak.CAP_KMH - peak)).toDouble()
        (0.95 + 0.05 * (1.0 - (1.0 - u).pow(1.5))).toFloat()
    }
}
