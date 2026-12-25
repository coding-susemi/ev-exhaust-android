package com.evexhaust.android.session

import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.GpsImuFusionConfig
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.OutputBoost
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.SpeedSourceKind
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import com.avas.core.telemetry.VolumeMode
import com.avas.core.telemetry.WheelCircumferencePreset
import com.evexhaust.android.sensors.AndroidBleCscAdapter
import com.evexhaust.android.sensors.AndroidGpsLocationAdapter
import com.evexhaust.android.sensors.AndroidImuSensorAdapter
import com.evexhaust.android.sensors.AndroidMonotonicClock
import com.evexhaust.android.sensors.GpsStartResult

enum class RideMode {
    GPS_RIDE,
    SIMULATOR,
    ;

    fun speedSourceKind(): SpeedSourceKind = when (this) {
        GPS_RIDE -> SpeedSourceKind.GPS_IMU
        SIMULATOR -> SpeedSourceKind.SIMULATOR
    }
}

enum class SessionError {
    NONE,
    GPS_PERMISSION_MISSING,
    GPS_PROVIDER_DISABLED,
    GPS_PROVIDER_UNAVAILABLE,
}

internal fun GpsStartResult.toSessionError(): SessionError = when (this) {
    GpsStartResult.Started -> SessionError.NONE
    GpsStartResult.PermissionMissing -> SessionError.GPS_PERMISSION_MISSING
    GpsStartResult.ProviderDisabled -> SessionError.GPS_PROVIDER_DISABLED
    GpsStartResult.ProviderUnavailable -> SessionError.GPS_PROVIDER_UNAVAILABLE
}

data class AudioControlSettings(
    val preset: ExhaustPreset = ExhaustPreset.SF_EV_TURBINE,
    val volumeMode: VolumeMode = VolumeMode.DAY,
    val userVolume: Float = 0.8f,
    val highSpeedTaperMode: HighSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
    val idleEngineSoundEnabled: Boolean = false,
    val peakSpeedKmh: Int = SoundPeak.DEFAULT_KMH,
    val outputBoostMultiplier: Float = OutputBoost.DEFAULT_MULTIPLIER,
    val virtualShiftEnabled: Boolean = false,
    val ignitionCeremonyEnabled: Boolean = false,
    val chassisResonanceEnabled: Boolean = false,
    val speakerProfileEnabled: Boolean = false,
    val speakerProfile: SpeakerProfile = SpeakerProfile.CAR_AUDIO,
    val bleCscEnabled: Boolean = false,
    val bleCscDeviceAddress: String? = null,
    val wheelCircumferenceMm: Int = WheelCircumferencePreset.DEFAULT_MM,
    val shiftFeelMode: ShiftFeelMode = ShiftFeelMode.SPORTY,
    val outdoorMaxLoudnessEnabled: Boolean = false,
    val soundResponseCurve: SoundResponseCurve = SoundResponseCurve.RESPONSIVE,
    val volumeFollowsPeakSpeed: Boolean = false,
    val throttleResponseEnabled: Boolean = true,
) {
    fun toLiveSnapshot(
        motion: MotionTelemetry,
        masterOutputEnabled: Boolean,
        manualShiftSeq: Long = 0L,
        manualShiftDelta: Int = 0,
        ignitionTriggerSeq: Long = 0L,
        takeoffTriggerSeq: Long = 0L,
    ): SynthControlSnapshot = SynthControlSnapshot(
        speedKmh = motion.speedKmh,
        peakSpeedKmh = peakSpeedKmh,
        throttleLoad = if (throttleResponseEnabled) motion.throttleLoad else 0f,
        decelOverrun = if (throttleResponseEnabled) motion.decelOverrun else 0f,
        preset = preset,
        volumeMode = volumeMode,
        userVolume = userVolume,
        highSpeedTaperMode = highSpeedTaperMode,
        isExhaustMotionAudible = motion.isExhaustMotionAudible,
        masterOutputEnabled = masterOutputEnabled,
        idleEngineSoundEnabled = this.idleEngineSoundEnabled && masterOutputEnabled && !motion.isStale,
        outputBoostMultiplier = outputBoostMultiplier,
        virtualShiftEnabled = virtualShiftEnabled,
        shiftFeelMode = shiftFeelMode,
        ignitionCeremonyEnabled = ignitionCeremonyEnabled,
        chassisResonanceEnabled = chassisResonanceEnabled,
        speakerProfileEnabled = speakerProfileEnabled,
        speakerProfile = speakerProfile,
        isTakeoffActive = throttleResponseEnabled && motion.isTakeoffActive,
        manualShiftSeq = manualShiftSeq,
        manualShiftDelta = if (virtualShiftEnabled) manualShiftDelta else 0,
        ignitionTriggerSeq = ignitionTriggerSeq,
        takeoffTriggerSeq = takeoffTriggerSeq,
        outdoorMaxLoudnessEnabled = outdoorMaxLoudnessEnabled,
        soundResponseCurve = soundResponseCurve,
        volumeFollowsPeakSpeed = volumeFollowsPeakSpeed,
        throttleResponseEnabled = throttleResponseEnabled,
    )

    fun toSilencedSnapshot(
        manualShiftSeq: Long = 0L,
        ignitionTriggerSeq: Long = 0L,
        takeoffTriggerSeq: Long = 0L,
    ): SynthControlSnapshot = SynthControlSnapshot(
        speedKmh = 0f,
        peakSpeedKmh = peakSpeedKmh,
        throttleLoad = 0f,
        decelOverrun = 0f,
        preset = preset,
        volumeMode = volumeMode,
        userVolume = userVolume,
        highSpeedTaperMode = highSpeedTaperMode,
        isExhaustMotionAudible = false,
        masterOutputEnabled = false,
        idleEngineSoundEnabled = false,
        outputBoostMultiplier = outputBoostMultiplier,
        virtualShiftEnabled = virtualShiftEnabled,
        shiftFeelMode = shiftFeelMode,
        ignitionCeremonyEnabled = ignitionCeremonyEnabled,
        chassisResonanceEnabled = chassisResonanceEnabled,
        speakerProfileEnabled = speakerProfileEnabled,
        speakerProfile = speakerProfile,
        isTakeoffActive = false,
        manualShiftSeq = manualShiftSeq,
        manualShiftDelta = 0,
        ignitionTriggerSeq = ignitionTriggerSeq,
        takeoffTriggerSeq = takeoffTriggerSeq,
        outdoorMaxLoudnessEnabled = outdoorMaxLoudnessEnabled,
        soundResponseCurve = soundResponseCurve,
        volumeFollowsPeakSpeed = volumeFollowsPeakSpeed,
        throttleResponseEnabled = throttleResponseEnabled,
    )

    companion object {
        fun fromConfig(config: SynthConfig): AudioControlSettings = AudioControlSettings(
            preset = config.preset,
            volumeMode = config.volumeMode,
            userVolume = config.userVolume,
            highSpeedTaperMode = config.highSpeedTaperMode,
            outputBoostMultiplier = config.outputBoostMultiplier,
            virtualShiftEnabled = config.virtualShiftEnabled,
            shiftFeelMode = config.shiftFeelMode,
            ignitionCeremonyEnabled = config.ignitionCeremonyEnabled,
            chassisResonanceEnabled = config.chassisResonanceEnabled,
            speakerProfileEnabled = config.speakerProfileEnabled,
            speakerProfile = config.speakerProfile,
            outdoorMaxLoudnessEnabled = config.outdoorMaxLoudnessEnabled,
            soundResponseCurve = config.soundResponseCurve,
            volumeFollowsPeakSpeed = config.volumeFollowsPeakSpeed,
            throttleResponseEnabled = config.throttleResponseEnabled,
        )
    }
}

internal data class OutputControlState(
    val isUserMuted: Boolean = false,
    val isExternalRouteAllowed: Boolean = true,
    val isSafetyMuted: Boolean = false,
    val safetyMuteReason: String? = null,
    val audioSettings: AudioControlSettings = AudioControlSettings(),
) {
    fun isMasterOutputEnabled(isRunning: Boolean, sessionError: SessionError): Boolean =
        isRunning &&
            !isUserMuted &&
            isExternalRouteAllowed &&
            !isSafetyMuted &&
            sessionError == SessionError.NONE

    fun snapshotFor(
        isRunning: Boolean,
        sessionError: SessionError,
        motion: MotionTelemetry,
        manualShiftSeq: Long = 0L,
        manualShiftDelta: Int = 0,
        ignitionTriggerSeq: Long = 0L,
        takeoffTriggerSeq: Long = 0L,
    ): SynthControlSnapshot = if (isRunning) {
        audioSettings.toLiveSnapshot(
            motion = motion,
            masterOutputEnabled = isMasterOutputEnabled(isRunning, sessionError),
            manualShiftSeq = manualShiftSeq,
            manualShiftDelta = manualShiftDelta,
            ignitionTriggerSeq = ignitionTriggerSeq,
            takeoffTriggerSeq = takeoffTriggerSeq,
        )
    } else {
        audioSettings.toSilencedSnapshot(
            manualShiftSeq = manualShiftSeq,
            ignitionTriggerSeq = ignitionTriggerSeq,
            takeoffTriggerSeq = takeoffTriggerSeq,
        )
    }
}

data class RideSessionDependencies(
    val gpsAdapter: AndroidGpsLocationAdapter,
    val imuAdapter: AndroidImuSensorAdapter,
    val exhaustSynthEngine: ExhaustSynthEngine = ExhaustSynthEngine(),
    val clock: MonotonicClock = AndroidMonotonicClock(),
    val gpsImuFusionConfig: GpsImuFusionConfig = GpsImuFusionConfig.KALMAN_V2,
    val bleCscAdapter: AndroidBleCscAdapter? = null,
)

data class RideUiTelemetry(
    val mode: RideMode = RideMode.GPS_RIDE,
    val isRunning: Boolean = false,
    val motionTelemetry: MotionTelemetry = MotionTelemetry.stopped(),
    val currentRpm: Float = 0f,
    val currentGear: Int = 1,
    val isUserMuted: Boolean = false,
    val isExternalRouteAllowed: Boolean = true,
    val isSafetyMuted: Boolean = false,
    val safetyMuteReason: String? = null,
    val isMasterOutputEnabled: Boolean = false,
    val sessionError: SessionError = SessionError.NONE,
    val gpsActive: Boolean = false,
    val imuActive: Boolean = false,
    val imuLinearAccelActive: Boolean = false,
    val audioSettings: AudioControlSettings = AudioControlSettings(),
    val simulatorTargetKmh: Float = 0f,
    val simulatorTunnelStale: Boolean = false,
    val manualShiftSeq: Long = 0L,
    val manualShiftDelta: Int = 0,
    val ignitionTriggerSeq: Long = 0L,
    val takeoffTriggerSeq: Long = 0L,
    val bleCscConnected: Boolean = false,
    val tripDistanceKm: Float = 0f,
    val maxSpeedKmh: Float = 0f,
    val rideElapsedSeconds: Long = 0L,
)
