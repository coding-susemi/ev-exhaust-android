package com.evexhaust.android.session

import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.OutputBoost
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SpeedSourceKind
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import com.avas.core.telemetry.VolumeMode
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
) {
    fun toLiveSnapshot(
        motion: MotionTelemetry,
        masterOutputEnabled: Boolean,
    ): SynthControlSnapshot = SynthControlSnapshot(
        speedKmh = motion.speedKmh,
        peakSpeedKmh = peakSpeedKmh,
        throttleLoad = motion.throttleLoad,
        decelOverrun = motion.decelOverrun,
        preset = preset,
        volumeMode = volumeMode,
        userVolume = userVolume,
        highSpeedTaperMode = highSpeedTaperMode,
        isExhaustMotionAudible = motion.isExhaustMotionAudible,
        masterOutputEnabled = masterOutputEnabled,
        idleEngineSoundEnabled = this.idleEngineSoundEnabled && masterOutputEnabled && !motion.isStale,
        outputBoostMultiplier = outputBoostMultiplier,
    )

    fun toSilencedSnapshot(): SynthControlSnapshot = SynthControlSnapshot(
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
    )

    companion object {
        fun fromConfig(config: SynthConfig): AudioControlSettings = AudioControlSettings(
            preset = config.preset,
            volumeMode = config.volumeMode,
            userVolume = config.userVolume,
            highSpeedTaperMode = config.highSpeedTaperMode,
            outputBoostMultiplier = config.outputBoostMultiplier,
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
    ): SynthControlSnapshot = if (isRunning) {
        audioSettings.toLiveSnapshot(motion, isMasterOutputEnabled(isRunning, sessionError))
    } else {
        audioSettings.toSilencedSnapshot()
    }
}

data class RideSessionDependencies(
    val gpsAdapter: AndroidGpsLocationAdapter,
    val imuAdapter: AndroidImuSensorAdapter,
    val exhaustSynthEngine: ExhaustSynthEngine = ExhaustSynthEngine(),
    val clock: MonotonicClock = AndroidMonotonicClock(),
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
)
