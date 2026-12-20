package com.avas.core.telemetry

enum class ExhaustPreset {
    SCOOTER_SINGLE,
    STREET_BIKE,
    DEEP_V8,
    INLINE4_SUPERSPORT,
    V_TWIN_CRUISER,
    TURBO_POPCORN,
    SF_EV_TURBINE,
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
    val preset: ExhaustPreset = ExhaustPreset.STREET_BIKE,
    val volumeMode: VolumeMode = VolumeMode.DAY,
    val userVolume: Float = 0.8f,
    val highSpeedTaperMode: HighSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
)

data class SynthControlSnapshot(
    val speedKmh: Float = 0f,
    val throttleLoad: Float = 0f,
    val decelOverrun: Float = 0f,
    val preset: ExhaustPreset = ExhaustPreset.STREET_BIKE,
    val volumeMode: VolumeMode = VolumeMode.DAY,
    val userVolume: Float = 0.8f,
    val highSpeedTaperMode: HighSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
    val isExhaustMotionAudible: Boolean = false,
    val masterOutputEnabled: Boolean = false,
)
