package com.avas.core.telemetry

import kotlin.math.pow
import kotlin.math.round

object SoundPeak {
    const val DEFAULT_KMH = 60
    const val CAP_KMH = 110
    val rangeKmh = 20..100
    val QUICK_PRESETS = listOf(40, 60, 80, 100)
}

enum class SoundResponseCurve {
    RESPONSIVE,
    BALANCED,
    GRADUAL,
    ;

    fun apply(unitProgress: Double): Double {
        if (unitProgress.isNaN()) return 0.0
        val u = unitProgress.coerceIn(0.0, 1.0)
        return when (this) {
            RESPONSIVE -> 1.0 - (1.0 - u).pow(1.45)
            BALANCED -> u
            GRADUAL -> u.pow(1.35)
        }
    }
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

enum class ShiftFeelMode { SOFT, SPORTY, HARD }

enum class SpeakerProfile {
    COMPACT_EXTERNAL,
    CAR_AUDIO,
    HEADPHONES_HELMET,
}

enum class HandlebarRemoteMode {
    OFF,
    PRESET_SWITCH,
    MANUAL_SHIFT,
}

enum class WheelCircumferencePreset(val circumferenceMm: Int) {
    SCOOTER_8_IN(638),
    SCOOTER_8_5_IN(678),
    SCOOTER_10_IN(798),
    SCOOTER_11_IN(878),
    BIKE_700C(2096);

    val circumferenceM: Float
        get() = circumferenceMm / 1000f

    companion object {
        const val MIN_MM = 400
        const val MAX_MM = 2600
        const val DEFAULT_MM = 798

        fun sanitizeMm(value: Int): Int = value.coerceIn(MIN_MM, MAX_MM)

        fun fromMmOrNull(mm: Int): WheelCircumferencePreset? =
            entries.firstOrNull { it.circumferenceMm == mm }
    }
}

data class SynthConfig(
    val sampleRateHz: Int = 48_000,
    val blockSizeFrames: Int = 480,
    val preset: ExhaustPreset = ExhaustPreset.SF_EV_TURBINE,
    val volumeMode: VolumeMode = VolumeMode.DAY,
    val userVolume: Float = 0.8f,
    val highSpeedTaperMode: HighSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
    val outputBoostMultiplier: Float = OutputBoost.DEFAULT_MULTIPLIER,
    val virtualShiftEnabled: Boolean = false,
    val ignitionCeremonyEnabled: Boolean = false,
    val chassisResonanceEnabled: Boolean = false,
    val speakerProfileEnabled: Boolean = false,
    val speakerProfile: SpeakerProfile = SpeakerProfile.CAR_AUDIO,
    val shiftFeelMode: ShiftFeelMode = ShiftFeelMode.SPORTY,
    val outdoorMaxLoudnessEnabled: Boolean = false,
    val soundResponseCurve: SoundResponseCurve = SoundResponseCurve.RESPONSIVE,
    val volumeFollowsPeakSpeed: Boolean = false,
    val throttleResponseEnabled: Boolean = true,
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
    val virtualShiftEnabled: Boolean = false,
    val ignitionCeremonyEnabled: Boolean = false,
    val chassisResonanceEnabled: Boolean = false,
    val speakerProfileEnabled: Boolean = false,
    val speakerProfile: SpeakerProfile = SpeakerProfile.CAR_AUDIO,
    val isTakeoffActive: Boolean = false,
    val manualShiftSeq: Long = 0L,
    val manualShiftDelta: Int = 0,
    val ignitionTriggerSeq: Long = 0L,
    val takeoffTriggerSeq: Long = 0L,
    val shiftFeelMode: ShiftFeelMode = ShiftFeelMode.SPORTY,
    val outdoorMaxLoudnessEnabled: Boolean = false,
    val soundResponseCurve: SoundResponseCurve = SoundResponseCurve.RESPONSIVE,
    val volumeFollowsPeakSpeed: Boolean = false,
    val throttleResponseEnabled: Boolean = true,
) {
    fun isOutdoorLoudnessActive(): Boolean =
        outdoorMaxLoudnessEnabled && !(speakerProfileEnabled && speakerProfile == SpeakerProfile.HEADPHONES_HELMET)
}
