package com.evexhaust.android.ui

import android.media.AudioDeviceInfo
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.OutputBoost
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.VolumeMode
import com.avas.core.telemetry.WheelCircumferencePreset
import com.evexhaust.android.audio.AudioOutputDevice
import com.evexhaust.android.audio.AudioRoutingState
import com.evexhaust.android.audio.RouteBlockCause
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.audio.SafetyAudioState
import com.evexhaust.android.audio.SafetyMuteReason
import com.evexhaust.android.audio.audioDeviceTypeDiagnosticName
import com.evexhaust.android.sensors.BleCscConnectionState
import com.evexhaust.android.sensors.BleCscDeviceCandidate
import com.evexhaust.android.service.ServiceErrorReason
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.session.SessionError
import com.evexhaust.android.storage.CockpitAccentPreset
import com.evexhaust.android.storage.ExhaustPreferences

internal val LocalCockpitRecompositionObserver = staticCompositionLocalOf<((String) -> Unit)?> { null }

private const val IDLE_MAX_SPEED_KMH = 2f

data class RiderDashboardUiState(
    val selectedMode: RideMode = RideMode.GPS_RIDE,
    val telemetry: RideUiTelemetry = RideUiTelemetry(),
    val routingState: AudioRoutingState = AudioRoutingState(),
    val safetyState: SafetyAudioState = SafetyAudioState(),
    val serviceLifecycleState: ServiceLifecycleState = ServiceLifecycleState.Idle,
    val preferences: ExhaustPreferences = ExhaustPreferences(),
    val gpsPermissionDenied: Boolean = false,
    val gpsPermissionGranted: Boolean = false,
    val notificationPermissionDenied: Boolean = false,
    val allowPhoneSpeakerPreview: Boolean = false,
    val audioOutputGateOpen: Boolean? = null,
    val samsungGuideExpanded: Boolean = true,
    val simulatorPanelExpanded: Boolean = true,
    val blePermissionGranted: Boolean = false,
    val blePermissionDenied: Boolean = false,
    val bleScanCandidates: List<BleCscDeviceCandidate> = emptyList(),
    val bleConnectionState: BleCscConnectionState = BleCscConnectionState.Disconnected,
    val isClusterMode: Boolean = false,
    val odometerKm: Float = 0f,
) {
    val isRunning: Boolean
        get() = telemetry.isRunning || serviceLifecycleState is ServiceLifecycleState.Running

    val isStarting: Boolean
        get() = serviceLifecycleState is ServiceLifecycleState.Starting

    val isActiveOrStarting: Boolean
        get() = isRunning || isStarting

    val isGpsPermissionDeniedBannerVisible: Boolean
        get() = selectedMode == RideMode.GPS_RIDE &&
            !gpsPermissionGranted &&
            (
                gpsPermissionDenied ||
                    telemetry.sessionError == SessionError.GPS_PERMISSION_MISSING ||
                    (serviceLifecycleState as? ServiceLifecycleState.Error)?.reason ==
                    ServiceErrorReason.LOCATION_PERMISSION_MISSING
                )

    val isRouteVerifiedForCurrentMode: Boolean
        get() = routingState.verificationState == RouteVerificationState.VERIFIED_EXTERNAL ||
            (selectedMode == RideMode.SIMULATOR && allowPhoneSpeakerPreview)

    val effectiveSafetyMuteReason: SafetyMuteReason
        get() = when {
            safetyState.isSafetyMuted && safetyState.reason != SafetyMuteReason.NONE -> safetyState.reason
            telemetry.isSafetyMuted -> parseSafetyMuteReason(telemetry.safetyMuteReason)
            else -> SafetyMuteReason.NONE
        }

    val isSafetyMuted: Boolean
        get() = safetyState.isSafetyMuted || telemetry.isSafetyMuted

    val isRouteBlocked: Boolean
        get() = !isRouteVerifiedForCurrentMode &&
            (routingState.verificationState == RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH ||
                !telemetry.isExternalRouteAllowed)

    val showSafetyOrRouteBanner: Boolean
        get() = isSafetyMuted ||
            (!isRouteVerifiedForCurrentMode &&
                routingState.verificationState == RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH)

    val activePreset: ExhaustPreset
        get() = preferences.preset

    val activeVolumeMode: VolumeMode
        get() = preferences.volumeMode

    val activeVolume: Float
        get() = preferences.userVolume

    val activeHighSpeedTaper: HighSpeedTaperMode
        get() = preferences.highSpeedTaper

    val activeAccentPreset: CockpitAccentPreset
        get() = preferences.accentPreset

    val effectiveOutputGateOpen: Boolean
        get() = audioOutputGateOpen ?: (!isSafetyMuted && isRouteVerifiedForCurrentMode)

    val isIdleEngineSoundEnabled: Boolean
        get() = preferences.idleEngineSoundEnabled

    val isVirtualShiftEnabled: Boolean
        get() = preferences.virtualShiftEnabled

    val isThrottleResponseEnabled: Boolean
        get() = preferences.throttleResponseEnabled

    val activeOutputBoostMultiplier: Float
        get() = preferences.outputBoostMultiplier

    val activeOutdoorMaxLoudnessEnabled: Boolean
        get() = preferences.outdoorMaxLoudnessEnabled
}

@Immutable
data class CockpitTelemetrySlice(
    val speedKmh: Float = 0f,
    val throttleLoad: Float = 0f,
    val decelOverrun: Float = 0f,
    val currentRpm: Float = 0f,
    val currentGear: Int = 1,
    val virtualShiftEnabled: Boolean = true,
    val throttleResponseEnabled: Boolean = true,
    val motionState: MotionState = MotionState.STOPPED_MUTED,
    val activePreset: ExhaustPreset = ExhaustPreset.SF_EV_TURBINE,
    val isRunning: Boolean = false,
    val isActiveOrStarting: Boolean = isRunning,
    val isSafetyMuted: Boolean = false,
    val isUserMuted: Boolean = false,
    val routeVerificationState: RouteVerificationState = RouteVerificationState.PROBING_SILENT,
    val isPhoneSpeakerPreviewActive: Boolean = false,
    val routeStatusLabel: String = "",
    val isIdleEngineSoundAudible: Boolean = false,
    val activeVolume: Float = 0.8f,
    val activeVolumeMode: VolumeMode = VolumeMode.DAY,
    val isMasterOutputEnabled: Boolean = false,
    val peakSpeedKmh: Int = SoundPeak.DEFAULT_KMH,
    val soundResponseCurve: SoundResponseCurve = SoundResponseCurve.RESPONSIVE,
    val selectedMode: RideMode = RideMode.GPS_RIDE,
    val bleCscConnected: Boolean = false,
    val tripDistanceKm: Float = 0f,
    val maxSpeedKmh: Float = 0f,
    val rideElapsedSeconds: Long = 0L,
    val odometerKm: Float = 0f,
)

@Immutable
data class RiderDockSlice(
    val isActiveOrStarting: Boolean = false,
    val isRunning: Boolean = false,
    val isUserMuted: Boolean = false,
)

@Immutable
data class PresetAndTuningSlice(
    val activePreset: ExhaustPreset = ExhaustPreset.SF_EV_TURBINE,
    val activeVolumeMode: VolumeMode = VolumeMode.DAY,
    val activeVolume: Float = 0.8f,
    val activeHighSpeedTaper: HighSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
    val accentPreset: CockpitAccentPreset = ExhaustPreferences.DEFAULT_ACCENT_PRESET,
    val idleEngineSoundEnabled: Boolean = false,
    val virtualShiftEnabled: Boolean = true,
    val throttleResponseEnabled: Boolean = true,
    val outputBoostMultiplier: Float = OutputBoost.DEFAULT_MULTIPLIER,
    val outdoorMaxLoudnessEnabled: Boolean = false,
    val speakerProfile: SpeakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
    val isUserMuted: Boolean = false,
)

@Immutable
data class SoundEngineV2Slice(
    val virtualShiftEnabled: Boolean = true,
    val throttleResponseEnabled: Boolean = true,
    val ignitionCeremonyEnabled: Boolean = true,
    val speakerProfile: SpeakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
    val shiftFeelMode: ShiftFeelMode = ShiftFeelMode.SPORTY,
)

@Immutable
data class ScooterConnectionSlice(
    val bleCscEnabled: Boolean = false,
    val bleCscDeviceAddress: String? = null,
    val bleCscDeviceName: String? = null,
    val wheelCircumferenceMm: Int = WheelCircumferencePreset.DEFAULT_MM,
    val handlebarRemoteMode: HandlebarRemoteMode = HandlebarRemoteMode.PRESET_SWITCH,
    val blePermissionGranted: Boolean = false,
    val blePermissionDenied: Boolean = false,
    val bleScanCandidates: List<BleCscDeviceCandidate> = emptyList(),
    val bleConnectionState: BleCscConnectionState = BleCscConnectionState.Disconnected,
) {
    val isScanning: Boolean get() = bleConnectionState == BleCscConnectionState.Scanning
}

@Immutable
data class ModeAndSimulatorSlice(
    val peakSpeedKmh: Int = SoundPeak.DEFAULT_KMH,
    val selectedMode: RideMode = RideMode.GPS_RIDE,
    val allowPhoneSpeakerPreview: Boolean = false,
    val simulatorTargetKmh: Float = 0f,
    val simulatorTunnelStale: Boolean = false,
    val simulatorPanelExpanded: Boolean = true,
)

@Immutable
data class AudioRoutingSlice(
    val availableExternalOutputs: List<AudioOutputDevice> = emptyList(),
    val preferredDeviceId: Int? = null,
    val routedDeviceName: String? = null,
    val routeVerificationState: RouteVerificationState = RouteVerificationState.PROBING_SILENT,
    val routeStatusSummary: String = "",
    val routeDiagnosticLine: String = "",
    val allowUsbHeadsetAsExternal: Boolean = ExhaustPreferences.DEFAULT_ALLOW_USB_HEADSET,
    val samsungGuideExpanded: Boolean = true,
)

fun RiderDashboardUiState.toCockpitTelemetrySlice(): CockpitTelemetrySlice = CockpitTelemetrySlice(
    speedKmh = telemetry.motionTelemetry.speedKmh,
    peakSpeedKmh = preferences.peakSpeedKmh,
    soundResponseCurve = preferences.soundResponseCurve,
    throttleLoad = telemetry.motionTelemetry.throttleLoad,
    decelOverrun = telemetry.motionTelemetry.decelOverrun,
    currentRpm = telemetry.currentRpm,
    currentGear = telemetry.currentGear,
    virtualShiftEnabled = preferences.virtualShiftEnabled,
    throttleResponseEnabled = preferences.throttleResponseEnabled,
    motionState = telemetry.motionTelemetry.motionState,
    activePreset = activePreset,
    isRunning = isRunning,
    isActiveOrStarting = isActiveOrStarting,
    isSafetyMuted = isSafetyMuted,
    isUserMuted = telemetry.isUserMuted,
    routeVerificationState = routingState.verificationState,
    isPhoneSpeakerPreviewActive = selectedMode == RideMode.SIMULATOR && allowPhoneSpeakerPreview && !isSafetyMuted,
    routeStatusLabel = routeVerificationLabel(this),
    isIdleEngineSoundAudible = isIdleEngineSoundEnabled &&
        telemetry.isMasterOutputEnabled &&
        !telemetry.motionTelemetry.isStale &&
        telemetry.motionTelemetry.speedKmh.let { speed ->
            val sanitized = if (speed.isFinite()) speed.coerceAtLeast(0f) else 0f
            sanitized <= IDLE_MAX_SPEED_KMH
        },
    activeVolume = activeVolume,
    activeVolumeMode = activeVolumeMode,
    isMasterOutputEnabled = telemetry.isMasterOutputEnabled,
    selectedMode = selectedMode,
    bleCscConnected = telemetry.bleCscConnected || bleConnectionState is BleCscConnectionState.Connected,
    tripDistanceKm = telemetry.tripDistanceKm.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f,
    maxSpeedKmh = telemetry.maxSpeedKmh.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f,
    rideElapsedSeconds = telemetry.rideElapsedSeconds.coerceAtLeast(0L),
    odometerKm = odometerKm.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f,
)

fun RiderDashboardUiState.toRiderDockSlice(): RiderDockSlice = RiderDockSlice(
    isActiveOrStarting = isActiveOrStarting,
    isRunning = isRunning,
    isUserMuted = telemetry.isUserMuted,
)

fun RiderDashboardUiState.toPresetAndTuningSlice(): PresetAndTuningSlice = PresetAndTuningSlice(
    activePreset = activePreset,
    activeVolumeMode = activeVolumeMode,
    activeVolume = activeVolume,
    activeHighSpeedTaper = activeHighSpeedTaper,
    accentPreset = activeAccentPreset,
    idleEngineSoundEnabled = isIdleEngineSoundEnabled,
    virtualShiftEnabled = isVirtualShiftEnabled,
    throttleResponseEnabled = isThrottleResponseEnabled,
    outputBoostMultiplier = activeOutputBoostMultiplier,
    outdoorMaxLoudnessEnabled = activeOutdoorMaxLoudnessEnabled,
    speakerProfile = preferences.speakerProfile,
    isUserMuted = telemetry.isUserMuted,
)

fun RiderDashboardUiState.toSoundEngineV2Slice() = SoundEngineV2Slice(
    virtualShiftEnabled = preferences.virtualShiftEnabled,
    throttleResponseEnabled = preferences.throttleResponseEnabled,
    shiftFeelMode = preferences.shiftFeelMode,
    ignitionCeremonyEnabled = preferences.ignitionCeremonyEnabled,
    speakerProfile = preferences.speakerProfile,
)

fun RiderDashboardUiState.toScooterConnectionSlice() = ScooterConnectionSlice(
    bleCscEnabled = preferences.bleCscEnabled,
    bleCscDeviceAddress = preferences.bleCscDeviceAddress,
    bleCscDeviceName = preferences.bleCscDeviceName,
    wheelCircumferenceMm = preferences.wheelCircumferenceMm,
    handlebarRemoteMode = preferences.handlebarRemoteMode,
    blePermissionGranted = blePermissionGranted,
    blePermissionDenied = blePermissionDenied,
    bleScanCandidates = bleScanCandidates,
    bleConnectionState = bleConnectionState,
)

fun RiderDashboardUiState.toModeAndSimulatorSlice(): ModeAndSimulatorSlice = ModeAndSimulatorSlice(
    peakSpeedKmh = preferences.peakSpeedKmh,
    selectedMode = selectedMode,
    allowPhoneSpeakerPreview = allowPhoneSpeakerPreview,
    simulatorTargetKmh = telemetry.simulatorTargetKmh,
    simulatorTunnelStale = telemetry.simulatorTunnelStale,
    simulatorPanelExpanded = simulatorPanelExpanded,
)

fun RiderDashboardUiState.toAudioRoutingSlice(): AudioRoutingSlice {
    val routedName = routingState.routedDeviceName?.trim()?.takeIf { it.isNotEmpty() }
    val base = routeVerificationLabel(this)
    val summary = if (routedName != null) "$base · $routedName" else base
    return AudioRoutingSlice(
        availableExternalOutputs = routingState.availableExternalOutputs,
        preferredDeviceId = routingState.preferredDeviceId,
        routedDeviceName = routedName,
        routeVerificationState = routingState.verificationState,
        routeStatusSummary = summary,
        routeDiagnosticLine = routeDiagnosticLine(this),
        allowUsbHeadsetAsExternal = preferences.allowUsbHeadsetAsExternal,
        samsungGuideExpanded = samsungGuideExpanded,
    )
}

@Immutable
data class DashboardActions(
    val onToggleStartStop: () -> Unit = {},
    val onRequestGpsPermission: () -> Unit = {},
    val onRequestNotificationPermission: () -> Unit = {},
    val onSelectMode: (RideMode) -> Unit = {},
    val onSimulatorSpeedChange: (Float) -> Unit = {},
    val onSimulatorTakeoffPulse: () -> Unit = {},
    val onSimulatorTunnelToggle: (Boolean) -> Unit = {},
    val onTogglePhoneSpeakerPreview: (Boolean) -> Unit = {},
    val onToggleAllowUsbHeadset: (Boolean) -> Unit = {},
    val onSelectPreset: (ExhaustPreset) -> Unit = {},
    val onToggleVolumeMode: (VolumeMode) -> Unit = {},
    val onVolumeChange: (Float) -> Unit = {},
    val onHighSpeedTaperChange: (HighSpeedTaperMode) -> Unit = {},
    val onPeakSpeedChange: (Int) -> Unit = {},
    val onSoundResponseCurveChange: (SoundResponseCurve) -> Unit = {},
    val onVolumeFollowsPeakSpeedChange: (Boolean) -> Unit = {},
    val onToggleMute: () -> Unit = {},
    val onRequestResume: () -> Unit = {},
    val onSelectOutputDevice: (Int?) -> Unit = {},
    val onOpenSoundSettings: () -> Unit = {},
    val onToggleSamsungGuide: () -> Unit = {},
    val onSwitchToSimulatorFromBanner: () -> Unit = {},
    val onSelectAccentPreset: (CockpitAccentPreset) -> Unit = {},
    val onToggleSimulatorPanel: () -> Unit = {},
    val onToggleIdleEngineSound: (Boolean) -> Unit = {},
    val onOutputBoostMultiplierChange: (Float) -> Unit = {},
    val onOutdoorMaxLoudnessEnabledChange: (Boolean) -> Unit = {},
    val onVirtualShiftEnabledChange: (Boolean) -> Unit = {},
    val onThrottleResponseEnabledChange: (Boolean) -> Unit = {},
    val onShiftFeelModeChange: (ShiftFeelMode) -> Unit = {},
    val onIgnitionCeremonyEnabledChange: (Boolean) -> Unit = {},
    val onSpeakerProfileChange: (SpeakerProfile) -> Unit = {},
    val onBleCscEnabledChange: (Boolean) -> Unit = {},
    val onRequestBlePermission: () -> Unit = {},
    val onStartBleScan: () -> Unit = {},
    val onStopBleScan: () -> Unit = {},
    val onSelectBleDevice: (address: String, name: String?) -> Unit = { _, _ -> },
    val onDisconnectBleDevice: () -> Unit = {},
    val onWheelCircumferenceMmChange: (Int) -> Unit = {},
    val onHandlebarRemoteModeChange: (HandlebarRemoteMode) -> Unit = {},
    val onEnterClusterMode: () -> Unit = {},
    val onExitClusterMode: () -> Unit = {},
)

object DashboardTestTags {
    const val SETTINGS_BUTTON = "settings_button"
    const val CLOSE_SETTINGS = "close_settings"
    const val SETTINGS_HUB_LIST = "settings_hub_list"
    const val SETTINGS_HUB_GROUPS = "settings_hub_groups"
    const val SETTINGS_BACK_BUTTON = "settings_back_button"
    const val SETTINGS_SUBPAGE_TITLE = "settings_subpage_title"
    const val SETTINGS_ROW_SOUND_ENGINE = "settings_row_sound_engine"
    const val SETTINGS_ROW_OUTPUT_TUNING = "settings_row_output_tuning"
    const val SETTINGS_ROW_ACCENT_COLOR = "settings_row_accent_color"
    const val SETTINGS_ROW_RIDE_BLE = "settings_row_ride_ble"
    const val SETTINGS_ROW_AUDIO_ROUTING = "settings_row_audio_routing"
    const val SETTINGS_ROW_SIMULATOR = "settings_row_simulator"
    const val GPS_PERMISSION_BANNER = "gps_permission_banner"
    const val GPS_PERMISSION_REQUEST_BUTTON = "gps_permission_request_button"
    const val BANNER_SWITCH_SIMULATOR_BUTTON = "banner_switch_simulator_button"
    const val NOTIFICATION_PERMISSION_BANNER = "notification_permission_banner"
    const val NOTIFICATION_PERMISSION_REQUEST_BUTTON = "notification_permission_request_button"
    const val SAFETY_ROUTE_BANNER = "safety_route_banner"
    const val SAFETY_RESUME_BUTTON = "safety_resume_button"
    const val SERVICE_ERROR_BANNER = "service_error_banner"

    const val TELEMETRY_HERO_CARD = "telemetry_hero_card"
    const val SPEED_READOUT = "speed_readout"
    const val RPM_READOUT = "rpm_readout"
    const val GEAR_READOUT = "gear_readout"
    const val MOTION_STATE_PILL = "motion_state_pill"
    const val ROUTE_STATUS_CHIP = "route_status_chip"

    const val START_STOP_BUTTON = "start_stop_button"
    const val MUTE_BUTTON = "mute_button"
    const val PEAK_FIELD = "peak_speed_kmh"
    const val PEAK_APPLY = "peak_apply"
    const val PEAK_RESET = "peak_reset"
    const val SOUND_RESPONSE_CURVE_SELECTOR = "sound_response_curve_selector"
    const val SOUND_RESPONSE_CURVE_CAPTION = "sound_response_curve_caption"
    const val VOLUME_FOLLOWS_PEAK_SWITCH = "volume_follows_peak_switch"

    const val MODE_GPS_BUTTON = "mode_gps_button"
    const val MODE_SIMULATOR_BUTTON = "mode_simulator_button"
    const val SIMULATOR_CONTROLS_SECTION = "simulator_controls_section"
    const val SIMULATOR_SPEED_SLIDER = "simulator_speed_slider"
    const val SIMULATOR_TAKEOFF_BUTTON = "simulator_takeoff_button"
    const val SIMULATOR_TUNNEL_BUTTON = "simulator_tunnel_button"
    const val PHONE_SPEAKER_PREVIEW_SWITCH = "phone_speaker_preview_switch"
    const val USB_HEADSET_TOGGLE_SWITCH = "usb_headset_toggle_switch"
    const val AUX_CONNECTION_ORDER_TIP = "aux_connection_order_tip"

    const val VOLUME_MODE_DAY_BUTTON = "volume_mode_day_button"
    const val VOLUME_MODE_NIGHT_BUTTON = "volume_mode_night_button"
    const val VOLUME_SLIDER = "volume_slider"

    const val AUDIO_ROUTING_CARD = "audio_routing_card"
    const val ROUTING_STATUS_TEXT = "routing_status_text"
    const val ROUTING_DIAGNOSTIC_TEXT = "routing_diagnostic_text"
    const val OUTPUT_SYSTEM_DEFAULT_CHIP = "output_system_default_chip"
    const val SAMSUNG_GUIDE_TOGGLE = "samsung_guide_toggle"
    const val SAMSUNG_GUIDE_CONTENT = "samsung_guide_content"
    const val OPEN_SOUND_SETTINGS_BUTTON = "open_sound_settings_button"

    const val COCKPIT_GAUGE_CANVAS = "cockpit_gauge_canvas"
    const val ACTIVE_PRESET_BADGE = "active_preset_badge"
    const val RIDER_ACTION_DOCK = "rider_action_dock"
    const val SIMULATOR_PANEL_TOGGLE = "simulator_panel_toggle"
    const val ACCENT_COLOR_SELECTOR = "accent_color_selector"
    const val IDLE_ENGINE_SOUND_SWITCH = "idle_engine_sound_switch"
    const val MAIN_VIRTUAL_SHIFT_SWITCH = "main_virtual_shift_switch"
    const val MAIN_THROTTLE_RESPONSE_SWITCH = "main_throttle_response_switch"
    const val OUTPUT_BOOST_CARD = "output_boost_card"
    const val OUTPUT_BOOST_VALUE_TEXT = "output_boost_value_text"
    const val OUTPUT_BOOST_SLIDER = "output_boost_slider"
    const val OUTDOOR_MAX_LOUDNESS_CARD = "outdoor_max_loudness_card"
    const val OUTDOOR_MAX_LOUDNESS_SWITCH = "outdoor_max_loudness_switch"
    const val OUTDOOR_MAX_LOUDNESS_HELMET_NOTICE = "outdoor_max_loudness_helmet_notice"
    const val SOUND_ENGINE_V2_CARD = "sound_engine_v2_card"
    const val VIRTUAL_SHIFT_SWITCH = "virtual_shift_switch"
    const val THROTTLE_RESPONSE_SWITCH = "throttle_response_switch"
    const val IGNITION_CEREMONY_SWITCH = "ignition_ceremony_switch"
    const val SPEAKER_PROFILE_SELECTOR = "speaker_profile_selector"
    const val SCOOTER_CONNECTION_CARD = "scooter_connection_card"
    const val SCOOTER_PANEL_TOGGLE = "scooter_panel_toggle"
    const val BLE_CSC_SWITCH = "ble_csc_switch"
    const val BLE_PERMISSION_BANNER = "ble_permission_banner"
    const val BLE_PERMISSION_REQUEST_BUTTON = "ble_permission_request_button"
    const val BLE_CONNECTION_STATUS = "ble_connection_status"
    const val BLE_SCAN_BUTTON = "ble_scan_button"
    const val BLE_STOP_SCAN_BUTTON = "ble_stop_scan_button"
    const val BLE_SAVED_DEVICE = "ble_saved_device"
    const val BLE_DISCONNECT_BUTTON = "ble_disconnect_button"
    const val WHEEL_FIELD = "wheel_circumference_mm"
    const val WHEEL_ERROR = "wheel_error"
    const val WHEEL_APPLY = "wheel_apply"
    const val HANDLEBAR_REMOTE_SELECTOR = "handlebar_remote_selector"
    const val THROTTLE_VERTICAL_METER = "throttle_vertical_meter"
    const val AUDIO_OUTPUT_VERTICAL_METER = "audio_output_vertical_meter"
    const val VOLUME_MUTE_ROW = "volume_mute_row"
    const val IDLE_ENGINE_ROW = "idle_engine_row"
    const val VOLUME_PERCENT_TEXT = "volume_percent_text"
    const val IGNITION_STATUS_PILL = "ignition_status_pill"
    const val IGNITION_STOP_HINT_PILL = "ignition_stop_hint_pill"
    const val IGNITION_POWER_GLYPH = "ignition_power_glyph"
    const val IGNITION_STANDBY_HINT = "ignition_standby_hint"
    const val GEAR_SHIFT_SLOT = "gear_shift_slot"
    const val GEAR_SHIFT_LEDS = "gear_shift_leds"
    const val DRIVING_SAFETY_NOTICE_CARD = "driving_safety_notice_card"
    const val INTRO_OMO_WATERMARK = "intro_omo_watermark"
    const val SETTINGS_OMO_CREDIT_CARD = "settings_omo_credit_card"
    const val SETTINGS_OMO_CREDIT_HEADER = "settings_omo_credit_header"
    const val SETTINGS_OMO_CREDIT_DIVIDER = "settings_omo_credit_divider"
    const val SETTINGS_OMO_CREDIT_EMBLEM = "settings_omo_credit_emblem"
    const val SETTINGS_OMO_CREDIT_ARROW = "settings_omo_credit_arrow"
    const val CLUSTER_MODE_BUTTON = "cluster_mode_button"
    const val GENERAL_MODE_BUTTON = "general_mode_button"
    const val LANDSCAPE_CLUSTER_SCREEN = "landscape_cluster_screen"
    const val CLUSTER_SHIFT_BAR = "cluster_shift_bar"
    const val CLUSTER_TRIP_BANK = "cluster_trip_bank"
    const val CLUSTER_SOURCE_BADGE = "cluster_source_badge"
    const val CLUSTER_PRESET_BUTTON = "cluster_preset_button"
    const val CLUSTER_VIRTUAL_SHIFT_SWITCH = "cluster_virtual_shift_switch"
    const val CLUSTER_THROTTLE_RESPONSE_SWITCH = "cluster_throttle_response_switch"
    const val CLUSTER_WAVEFORM_BAY = "cluster_waveform_bay"
    const val CLUSTER_VOLUME_DOWN_BUTTON = "cluster_volume_down_button"
    const val CLUSTER_MUTE_BUTTON = "cluster_mute_button"
    const val CLUSTER_VOLUME_UP_BUTTON = "cluster_volume_up_button"

    fun presetCardTag(preset: ExhaustPreset): String = "preset_${preset.name}"
    fun taperChipTag(mode: HighSpeedTaperMode): String = "taper_${mode.name}"
    fun outputDeviceChipTag(deviceId: Int): String = "output_device_$deviceId"
    fun accentSwatchTag(preset: CockpitAccentPreset): String = "accent_swatch_${preset.name}"
    fun outputBoostPresetTag(multiplierInt: Int): String = "output_boost_${multiplierInt}x"
    fun speakerProfileTag(profile: SpeakerProfile) = "speaker_profile_${profile.name}"
    fun shiftFeelTag(mode: ShiftFeelMode) = "shift_feel_${mode.name}"
    fun peakQuickPresetTag(speedKmh: Int) = "peak_preset_$speedKmh"
    fun soundResponseCurveTag(curve: SoundResponseCurve) = "sound_response_curve_${curve.name}"
    fun bleCandidateTag(address: String) = "ble_candidate_$address"
    fun wheelPresetTag(preset: WheelCircumferencePreset) = "wheel_preset_${preset.name}"
    fun handlebarRemoteTag(mode: HandlebarRemoteMode) = "handlebar_remote_${mode.name}"
}

fun MotionState.toKoreanLabel(): String = when (this) {
    MotionState.STOPPED_MUTED -> "정지 음소거"
    MotionState.TAKEOFF_ANTICIPATION -> "출발 보정"
    MotionState.MOVING -> "주행 중"
    MotionState.COASTING_DECEL -> "감속 버블"
    MotionState.STALE_FALLBACK -> "GPS 신호 끊김"
}

fun ExhaustPreset.toKoreanTitle(): String = when (this) {
    ExhaustPreset.SF_EV_TURBINE -> "SF EV 터빈"
    ExhaustPreset.SF_HYPER_ION -> "하이퍼 이온 드라이브"
    ExhaustPreset.SF_CYBER_PULSE -> "사이버 펄스"
    ExhaustPreset.SF_ORBITAL_WARP -> "오비탈 워프"
    ExhaustPreset.SF_MECHA_SERVO -> "메카 서보 드라이브"
    ExhaustPreset.SF_STEALTH_GLIDE -> "스텔스 글라이드"
    ExhaustPreset.SF_HEAVY_GLIDER -> "헤비 글라이더"
}

fun ExhaustPreset.toKoreanCaption(): String = when (this) {
    ExhaustPreset.SF_EV_TURBINE -> "듀얼 디튠 하모닉 스윕 · 공진 에어 후쉬"
    ExhaustPreset.SF_HYPER_ION -> "묵직한 서브 하모닉 · 5도/옥타브 코러스 · 플라즈마 인버터"
    ExhaustPreset.SF_CYBER_PULSE -> "웨이브폴딩 하모닉 모핑 · 회생제동 하강 글라이드"
    ExhaustPreset.SF_ORBITAL_WARP -> "포르만트 공진 밴드패스 스윕 · 저역 코어 험 · 고속 쉬머"
    ExhaustPreset.SF_MECHA_SERVO -> "서보-스텝 하모닉 · 토크 부스트 휘슬 · 댐퍼 릴리즈"
    ExhaustPreset.SF_STEALTH_GLIDE -> "저자극 딥 앰비언트 서브 · 부드러운 기류 공진"
    ExhaustPreset.SF_HEAVY_GLIDER -> "세 겹의 묵직한 저음 · 감속할 때 밀려오는 기류"
}

fun HighSpeedTaperMode.toKoreanLabel(): String = when (this) {
    HighSpeedTaperMode.GENTLE_PLATEAU -> "완만"
    HighSpeedTaperMode.STANDARD_TAPER -> "표준"
    HighSpeedTaperMode.NONE -> "유지"
}

fun AudioOutputDevice.toDisplayLabel(): String {
    val typeTag = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "BT A2DP"
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> "BLE 스피커"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB-C"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB-C AUX"
        AudioDeviceInfo.TYPE_AUX_LINE -> "AUX"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "유선 AUX"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "유선 헤드셋"
        AudioDeviceInfo.TYPE_LINE_ANALOG -> "아날로그 AUX"
        else -> "외부 출력"
    }
    val name = productName.trim().ifEmpty { typeTag }
    return "$name ($typeTag)"
}

fun routeDiagnosticLine(
    state: RiderDashboardUiState,
): String {
    val routing = state.routingState
    val typeName = audioDeviceTypeDiagnosticName(routing.routedDeviceType)
    val deviceName = routing.routedDeviceName?.trim()?.takeIf { it.isNotEmpty() }
    val devicePart = if (deviceName != null) "$deviceName ($typeName)" else typeName
    val verificationPart = when (routing.verificationState) {
        RouteVerificationState.VERIFIED_EXTERNAL -> "VERIFIED_EXTERNAL"
        RouteVerificationState.PROBING_SILENT -> "PROBING_SILENT"
        RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH ->
            if (routing.blockCause != RouteBlockCause.NONE) {
                "BLOCKED: ${routing.blockCause.name}"
            } else {
                "BLOCKED"
            }
    }
    val gatePart = if (state.effectiveOutputGateOpen) "outputGateOpen=true" else "outputGateOpen=false"
    val mutePart = if (state.isSafetyMuted) {
        val reason = state.effectiveSafetyMuteReason
        if (reason != SafetyMuteReason.NONE) "safetyMuted=true(${reason.name})" else "safetyMuted=true"
    } else {
        "safetyMuted=false"
    }
    return "$devicePart · $verificationPart · $gatePart · $mutePart"
}

fun routeVerificationLabel(
    state: RiderDashboardUiState,
): String = when {
    state.isSafetyMuted -> "출력 차단됨"
    state.selectedMode == RideMode.SIMULATOR && state.allowPhoneSpeakerPreview ->
        "실내 미리듣기(폰 스피커)"
    else -> when (state.routingState.verificationState) {
        RouteVerificationState.PROBING_SILENT -> "무음 경로 확인 중"
        RouteVerificationState.VERIFIED_EXTERNAL -> "외부 스피커 확인됨"
        RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH -> "출력 차단됨"
    }
}

private fun parseSafetyMuteReason(raw: String?): SafetyMuteReason =
    SafetyMuteReason.entries.firstOrNull { it.name == raw } ?: SafetyMuteReason.NONE
