package com.avas.core.telemetry

object SoundPeak {
    const val DEFAULT_KMH = 60
    const val CAP_KMH = 80
    // Keep the knee clear of takeoff and reserve at least 5 km/h for the plateau.
    val rangeKmh = 20..(CAP_KMH - 5)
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
    val outputBoostEnabled: Boolean = true,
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
    val outputBoostEnabled: Boolean = true,
)
