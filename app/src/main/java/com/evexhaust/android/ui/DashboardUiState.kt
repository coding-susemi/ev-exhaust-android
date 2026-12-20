package com.evexhaust.android.ui

import android.media.AudioDeviceInfo
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.VolumeMode
import com.evexhaust.android.audio.AudioOutputDevice
import com.evexhaust.android.audio.AudioRoutingState
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.audio.SafetyAudioState
import com.evexhaust.android.audio.SafetyMuteReason
import com.evexhaust.android.service.ServiceErrorReason
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.session.SessionError
import com.evexhaust.android.storage.ExhaustPreferences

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
    val samsungGuideExpanded: Boolean = true,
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

    val isChimeEnabled: Boolean
        get() = isRunning &&
            !telemetry.isUserMuted &&
            !isSafetyMuted &&
            isRouteVerifiedForCurrentMode &&
            telemetry.isExternalRouteAllowed &&
            telemetry.sessionError == SessionError.NONE

    val activePreset: ExhaustPreset
        get() = preferences.preset

    val activeVolumeMode: VolumeMode
        get() = preferences.volumeMode

    val activeVolume: Float
        get() = preferences.userVolume

    val activeHighSpeedTaper: HighSpeedTaperMode
        get() = preferences.highSpeedTaper
}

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
    val onTriggerChime: () -> Unit = {},
    val onToggleMute: () -> Unit = {},
    val onRequestResume: () -> Unit = {},
    val onSelectOutputDevice: (Int?) -> Unit = {},
    val onOpenSoundSettings: () -> Unit = {},
    val onToggleSamsungGuide: () -> Unit = {},
    val onSwitchToSimulatorFromBanner: () -> Unit = {},
)

object DashboardTestTags {
    const val SCROLL_CONTAINER = "dashboard_scroll_container"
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
    const val CHIME_BUTTON = "chime_button"

    const val MODE_GPS_BUTTON = "mode_gps_button"
    const val MODE_SIMULATOR_BUTTON = "mode_simulator_button"
    const val SIMULATOR_CONTROLS_SECTION = "simulator_controls_section"
    const val SIMULATOR_SPEED_SLIDER = "simulator_speed_slider"
    const val SIMULATOR_TAKEOFF_BUTTON = "simulator_takeoff_button"
    const val SIMULATOR_TUNNEL_BUTTON = "simulator_tunnel_button"
    const val PHONE_SPEAKER_PREVIEW_SWITCH = "phone_speaker_preview_switch"
    const val USB_HEADSET_TOGGLE_SWITCH = "usb_headset_toggle_switch"

    const val VOLUME_MODE_DAY_BUTTON = "volume_mode_day_button"
    const val VOLUME_MODE_NIGHT_BUTTON = "volume_mode_night_button"
    const val VOLUME_SLIDER = "volume_slider"

    const val AUDIO_ROUTING_CARD = "audio_routing_card"
    const val ROUTING_STATUS_TEXT = "routing_status_text"
    const val OUTPUT_SYSTEM_DEFAULT_CHIP = "output_system_default_chip"
    const val SAMSUNG_GUIDE_TOGGLE = "samsung_guide_toggle"
    const val SAMSUNG_GUIDE_CONTENT = "samsung_guide_content"
    const val OPEN_SOUND_SETTINGS_BUTTON = "open_sound_settings_button"

    fun presetCardTag(preset: ExhaustPreset): String = "preset_${preset.name}"
    fun taperChipTag(mode: HighSpeedTaperMode): String = "taper_${mode.name}"
    fun outputDeviceChipTag(deviceId: Int): String = "output_device_$deviceId"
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
        else -> "외부 출력"
    }
    val name = productName.trim().ifEmpty { typeTag }
    return "$name ($typeTag)"
}

fun routeVerificationLabel(
    state: RiderDashboardUiState,
): String = when {
    state.selectedMode == RideMode.SIMULATOR && state.allowPhoneSpeakerPreview ->
        "실내 미리듣기(폰 스피커)"
    state.isSafetyMuted -> "출력 차단됨"
    else -> when (state.routingState.verificationState) {
        RouteVerificationState.PROBING_SILENT -> "무음 경로 확인 중"
        RouteVerificationState.VERIFIED_EXTERNAL -> "외부 스피커 확인됨"
        RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH -> "출력 차단됨"
    }
}

private fun parseSafetyMuteReason(raw: String?): SafetyMuteReason =
    SafetyMuteReason.entries.firstOrNull { it.name == raw } ?: SafetyMuteReason.NONE
