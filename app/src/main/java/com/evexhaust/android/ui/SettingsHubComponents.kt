package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.SpeakerProfile
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.sensors.BleCscConnectionState
import com.evexhaust.android.session.RideMode
import java.util.Locale
import kotlin.math.roundToInt

private val SettingsGroupShape = CockpitShapes.cutCard
private val SettingsRowShape = CockpitShapes.control
private val SoundTileTint = Color(0xFF38BDF8)
private val OutputTileTint = Color(0xFFF5A623)
private val BleTileTint = Color(0xFF00F392)
private val RoutingTileTint = Color(0xFF60A5FA)
private val SimulatorTileTint = Color(0xFFA78BFA)

internal data class SettingsMenuSpec(
    val page: EvSettingsPage,
    val tag: String,
    val title: String,
    val status: String,
    val statusColor: Color,
    val iconTint: Color,
    val accentDotColor: Color? = null,
)

@Composable
internal fun buildPrimarySettingsRows(state: RiderDashboardUiState): List<SettingsMenuSpec> {
    val accent = LocalCockpitExtendedColors.current.accent
    val shiftLabel = when (state.preferences.shiftFeelMode) {
        ShiftFeelMode.SOFT -> "부드럽게"
        ShiftFeelMode.SPORTY -> "스포티"
        ShiftFeelMode.HARD -> "하드"
    }
    val shiftSummary = if (state.preferences.virtualShiftEnabled) shiftLabel else "직결"
    val soundStatus = if (state.preferences.throttleResponseEnabled) {
        "${state.activePreset.toKoreanTitle()} · $shiftSummary"
    } else {
        "$shiftSummary · 스로틀 OFF"
    }
    val volumePart = if (state.telemetry.isUserMuted) {
        "음소거"
    } else {
        "${(state.activeVolume.coerceIn(0f, 1f) * 100f).roundToInt()}%"
    }
    val outdoorLimited = state.activeOutdoorMaxLoudnessEnabled &&
        state.preferences.speakerProfile == SpeakerProfile.HEADPHONES_HELMET
    val peakSummary = when {
        state.preferences.soundResponseCurve != SoundResponseCurve.RESPONSIVE ->
            "${state.preferences.peakSpeedKmh}·${state.preferences.soundResponseCurve.toKoreanShortTag()}"
        state.preferences.volumeFollowsPeakSpeed ->
            "${state.preferences.peakSpeedKmh}·연동"
        else -> "${state.preferences.peakSpeedKmh}"
    }
    val outputStatus = when {
        outdoorLimited -> String.format(
            Locale.US,
            "%s · %.1f× · 보호",
            volumePart,
            state.activeOutputBoostMultiplier,
        )
        state.activeOutdoorMaxLoudnessEnabled -> String.format(
            Locale.US,
            "%s · %.1f× · 야외",
            volumePart,
            state.activeOutputBoostMultiplier,
        )
        else -> String.format(
            Locale.US,
            "%s · %.1f× · %s",
            volumePart,
            state.activeOutputBoostMultiplier,
            peakSummary,
        )
    }
    val outputStatusColor = when {
        outdoorLimited -> CockpitColors.TelemetryAmber
        state.activeOutdoorMaxLoudnessEnabled -> accent
        else -> MainInstruments.output
    }
    return listOf(
        SettingsMenuSpec(
            EvSettingsPage.SOUND_ENGINE, DashboardTestTags.SETTINGS_ROW_SOUND_ENGINE,
            EvSettingsPage.SOUND_ENGINE.title, soundStatus,
            if (state.preferences.virtualShiftEnabled && state.preferences.throttleResponseEnabled) {
                accent
            } else {
                CockpitColors.TextSecondary
            },
            SoundTileTint,
        ),
        SettingsMenuSpec(
            EvSettingsPage.OUTPUT_TUNING, DashboardTestTags.SETTINGS_ROW_OUTPUT_TUNING,
            EvSettingsPage.OUTPUT_TUNING.title, outputStatus, outputStatusColor, OutputTileTint,
        ),
        SettingsMenuSpec(
            EvSettingsPage.ACCENT_COLOR, DashboardTestTags.SETTINGS_ROW_ACCENT_COLOR,
            EvSettingsPage.ACCENT_COLOR.title, state.activeAccentPreset.toKoreanLabel(),
            CockpitColors.TextSecondary, accent, accent,
        ),
    )
}

@Composable
internal fun buildDeviceSettingsRows(state: RiderDashboardUiState): List<SettingsMenuSpec> {
    val accent = LocalCockpitExtendedColors.current.accent
    val (bleText, bleColor) = resolveBleSummary(state, accent)
    val (routeText, routeColor) = resolveRouteSummary(state, accent)
    val (simText, simColor) = when {
        state.selectedMode == RideMode.SIMULATOR && state.telemetry.simulatorTunnelStale ->
            "터널 끊김" to CockpitColors.TelemetryAmber
        state.selectedMode == RideMode.SIMULATOR -> "활성" to accent
        else -> "GPS 모드" to CockpitColors.TextSecondary
    }
    return listOf(
        SettingsMenuSpec(EvSettingsPage.RIDE_BLE, DashboardTestTags.SETTINGS_ROW_RIDE_BLE, EvSettingsPage.RIDE_BLE.title, bleText, bleColor, BleTileTint),
        SettingsMenuSpec(EvSettingsPage.AUDIO_ROUTING, DashboardTestTags.SETTINGS_ROW_AUDIO_ROUTING, EvSettingsPage.AUDIO_ROUTING.title, routeText, routeColor, RoutingTileTint),
        SettingsMenuSpec(EvSettingsPage.SIMULATOR, DashboardTestTags.SETTINGS_ROW_SIMULATOR, EvSettingsPage.SIMULATOR.title, simText, simColor, SimulatorTileTint),
    )
}

private fun resolveBleSummary(state: RiderDashboardUiState, accent: Color): Pair<String, Color> {
    if (!state.preferences.bleCscEnabled) return "GPS 기본" to CockpitColors.TextSecondary
    return when {
        !state.blePermissionGranted && state.blePermissionDenied -> "BLE 권한 거부" to CockpitColors.TelemetryAmber
        !state.blePermissionGranted -> "BLE 권한 필요" to CockpitColors.TelemetryAmber
        else -> when (state.bleConnectionState) {
            is BleCscConnectionState.Connected -> "BLE 연결됨" to CockpitColors.VerifiedEmerald
            is BleCscConnectionState.Connecting -> "BLE 연결 중" to accent
            BleCscConnectionState.Scanning -> "BLE 스캔 중" to accent
            BleCscConnectionState.BluetoothDisabled -> "BT 꺼짐" to CockpitColors.TelemetryAmber
            BleCscConnectionState.BluetoothUnavailable -> "BT 불가" to CockpitColors.TelemetryAmber
            is BleCscConnectionState.Error -> "BLE 오류" to CockpitColors.AlertCoral
            BleCscConnectionState.PermissionMissing, BleCscConnectionState.Disconnected ->
                "BLE 대기" to CockpitColors.TextSecondary
        }
    }
}

private fun resolveRouteSummary(state: RiderDashboardUiState, accent: Color): Pair<String, Color> = when {
    state.isSafetyMuted -> "출력 차단" to CockpitColors.AlertCoral
    state.selectedMode == RideMode.SIMULATOR && state.allowPhoneSpeakerPreview -> "폰 출력" to accent
    else -> when (state.routingState.verificationState) {
        RouteVerificationState.VERIFIED_EXTERNAL -> "외부 확인" to CockpitColors.VerifiedEmerald
        RouteVerificationState.PROBING_SILENT -> "경로 확인 중" to CockpitColors.TelemetryAmber
        RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH -> "출력 차단" to CockpitColors.AlertCoral
    }
}

@Composable
internal fun SettingsMenuGroup(
    items: List<SettingsMenuSpec>,
    onSelect: (EvSettingsPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCockpitExtendedColors.current
    val groupGradient = Brush.verticalGradient(
        colors = listOf(
            extended.accent.copy(alpha = 0.06f),
            CockpitColors.SurfaceElevated.copy(alpha = 0.18f),
            Color.Transparent,
        ),
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = SettingsGroupShape,
        color = CockpitColors.Surface,
        contentColor = CockpitColors.TextPrimary,
        border = BorderStroke(CockpitSpacing.hairline, extended.cutCornerStroke.copy(alpha = 0.85f)),
    ) {
        Column(Modifier.fillMaxWidth().background(groupGradient).padding(6.dp)) {
            items.forEachIndexed { index, spec ->
                SettingsMenuRow(spec = spec, onClick = { onSelect(spec.page) })
                if (index < items.lastIndex) {
                    Box(Modifier.fillMaxWidth().height(10.dp), contentAlignment = Alignment.Center) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 56.dp, end = 10.dp),
                            thickness = CockpitSpacing.hairline,
                            color = extended.cutCornerStroke.copy(alpha = 0.35f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsMenuRow(spec: SettingsMenuSpec, onClick: () -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    val stacked = fontScale > 1.15f
    val titleSp = if (stacked) (17.5f / fontScale).coerceIn(11.5f, 14.5f).sp else 14.5.sp
    val statusSp = if (stacked) (15.0f / fontScale).coerceIn(10.0f, 12.0f).sp else 12.sp
    val titleStyle = MaterialTheme.typography.titleSmall.withKoreanPhraseWrap().copy(
        fontSize = titleSp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 1.4.em,
    )
    val statusStyle = MaterialTheme.typography.labelMedium.withTabularNumerals().withKoreanPhraseWrap().copy(
        fontSize = statusSp,
        fontWeight = FontWeight.Medium,
        lineHeight = 1.4.em,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = CockpitSpacing.controlTargetMin)
            .clip(SettingsRowShape)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(spec.tag)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsMenuIconTile(page = spec.page, tint = spec.iconTint)
        if (stacked) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = spec.title,
                    modifier = Modifier.fillMaxWidth(),
                    style = titleStyle,
                    color = CockpitColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
                SettingsStatusLabel(spec = spec, style = statusStyle, align = TextAlign.Start)
            }
        } else {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = spec.title,
                    modifier = Modifier.weight(1f),
                    style = titleStyle,
                    color = CockpitColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(11.sp, 14.5.sp),
                )
                SettingsStatusLabel(spec = spec, style = statusStyle, align = TextAlign.End)
            }
        }
        SettingsChevron(rotation = -90f, tint = CockpitColors.TextMuted)
    }
}

@Composable
private fun SettingsStatusLabel(
    spec: SettingsMenuSpec,
    style: TextStyle,
    align: TextAlign,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        spec.accentDotColor?.let { dot ->
            Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
        }
        Text(
            text = spec.status,
            style = style,
            color = spec.statusColor,
            maxLines = 1,
            softWrap = false,
            textAlign = align,
        )
    }
}
