package com.avas.core.telemetry

import kotlin.math.round

object SoundPeak {
    const val DEFAULT_KMH = 60
    const val CAP_KMH = 80
    // Keep the knee clear of takeoff and reserve at least 5 km/h for the plateau.
    val rangeKmh = 20..(CAP_KMH - 5)
}

object OutputBoost {
    const val MIN_MULTIPLIER = 1.0f
    const val MAX_MULTIPLIER = 5.0f
    const val DEFAULT_MULTIPLIER = 2.0f
    const val STEP_MULTIPLIER = 0.5f
    val QUICK_PRESETS = listOf(1.0f, 2.0f, 3.0f, 4.0f, 5.0f)

    fun sanitize(value: Float): Float =
        if (value.isFinite()) value.coerceIn(MIN_MULTIPLIER, MAX_MULTIPLIER) else DEFAULT_MULTIPLIER

    fun snapToStep(value: Float): Float {
        val clamped = sanitize(value)
        return (round(clamped / STEP_MULTIPLIER) * STEP_MULTIPLIER)
            .coerceIn(MIN_MULTIPLIER, MAX_MULTIPLIER)
    }
}

enum class ExhaustPreset {
    SF_EV_TURBINE,
    SF_HYPER_ION,
    SF_CYBER_PULSE,
    SF_ORBITAL_WARP,
    SF_MECHA_SERVO,
    SF_STEALTH_GLIDE,
    SF_HEAVY_GLIDER,
}

enum class VolumeMode(val gainLinear: Float) {
    DAY(1.0f),
    NIGHT(0.5623413f),
}

enum class HighSpeedTaperMode {
    GENTLE_PLATEAU,
    STANDARD_TAPER,
    NONE,
}

data class SynthConfig(
    val sampleRateHz: Int = 48_000,
    val blockSizeFrames: Int = 480,
    val preset: ExhaustPreset = ExhaustPreset.SF_EV_TURBINE,
    val volumeMode: VolumeMode = VolumeMode.DAY,
    val userVolume: Float = 0.8f,
    val highSpeedTaperMode: HighSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
    val outputBoostMultiplier: Float = OutputBoost.DEFAULT_MULTIPLIER,
)

data class SynthControlSnapshot(
    val speedKmh: Float = 0f,
    val throttleLoad: Float = 0f,
    val decelOverrun: Float = 0f,
    val preset: ExhaustPreset = ExhaustPreset.SF_EV_TURBINE,
    val volumeMode: VolumeMode = VolumeMode.DAY,
    val userVolume: Float = 0.8f,
    val highSpeedTaperMode: HighSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
    val isExhaustMotionAudible: Boolean = false,
    val masterOutputEnabled: Boolean = false,
    val idleEngineSoundEnabled: Boolean = false,
    val peakSpeedKmh: Int = SoundPeak.DEFAULT_KMH,
    val outputBoostMultiplier: Float = OutputBoost.DEFAULT_MULTIPLIER,
)
