package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.evexhaust.android.audio.SafetyMuteReason
import com.evexhaust.android.service.ServiceErrorReason
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.session.SessionError

@Composable
internal fun GpsPermissionDeniedBanner(
    actions: DashboardActions,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.GPS_PERMISSION_BANNER),
        shape = CockpitShapes.cutCard,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        border = BorderStroke(CockpitSpacing.hairline, LocalCockpitExtendedColors.current.cutCornerStroke),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            Text(
                text = "GPS 위치 권한이 필요합니다",
                style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Text(
                text = "GPS 실주행은 정밀 위치 권한 없이 시작되지 않으며, 실내 시뮬레이터로 자동 전환되지 않습니다.",
                style = MaterialTheme.typography.bodyMedium.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            AdaptiveActionPair { buttonModifier ->
                Button(
                    onClick = actions.onRequestGpsPermission,
                    modifier = buttonModifier
                        .heightIn(min = CockpitSpacing.controlTargetMin)
                        .testTag(DashboardTestTags.GPS_PERMISSION_REQUEST_BUTTON),
                    shape = CockpitShapes.control,
                    contentPadding = PaddingValues(CockpitSpacing.sm),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary,
                    ),
                ) {
                    Text(
                        text = "위치 권한 요청",
                        style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                        textAlign = TextAlign.Center,
                    )
                }
                OutlinedButton(
                    onClick = actions.onSwitchToSimulatorFromBanner,
                    modifier = buttonModifier
                        .heightIn(min = CockpitSpacing.controlTargetMin)
                        .testTag(DashboardTestTags.BANNER_SWITCH_SIMULATOR_BUTTON),
                    shape = CockpitShapes.control,
                    contentPadding = PaddingValues(CockpitSpacing.sm),
                    border = BorderStroke(CockpitSpacing.hairline, MaterialTheme.colorScheme.onTertiaryContainer),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ),
                ) {
                    Text(
                        text = "실내 시뮬레이터",
                        style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
internal fun NotificationPermissionBanner(
    actions: DashboardActions,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.NOTIFICATION_PERMISSION_BANNER),
        shape = CockpitShapes.cutCard,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        border = BorderStroke(CockpitSpacing.hairline, LocalCockpitExtendedColors.current.cutCornerStroke),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            SettingsHeading("상태바 알림 권한이 꺼져 있습니다")
            Text(
                text = "알림 권한이 없어도 계기판을 터치하면 언제든 주행음을 멈출 수 있습니다.",
                style = MaterialTheme.typography.bodyMedium.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            SettingsKey(
                label = "알림 권한 허용",
                onClick = actions.onRequestNotificationPermission,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = CockpitSpacing.controlTargetMin)
                    .testTag(DashboardTestTags.NOTIFICATION_PERMISSION_REQUEST_BUTTON),
            )
        }
    }
}

@Composable
internal fun SafetyOrRouteBlockBanner(
    state: RiderDashboardUiState,
    actions: DashboardActions,
    compact: Boolean,
) {
    val extended = LocalCockpitExtendedColors.current
    val colors = MaterialTheme.colorScheme
    val (title, body) = when (state.effectiveSafetyMuteReason) {
        SafetyMuteReason.BT_DISCONNECTED -> Pair(
            "외부 스피커 연결 끊김 · 안전 음소거",
            if (compact) "스피커를 다시 연결한 뒤 경로를 확인하세요."
            else "외부 스피커 연결이 끊겨 주행음이 차단되었습니다. 스피커를 다시 연결한 뒤 아래 버튼으로 경로를 재확인하세요.",
        )
        SafetyMuteReason.PHONE_CALL -> Pair(
            "통화 감지 · 안전 음소거 유지 중",
            if (compact) "통화 후 안전을 확인하고 직접 다시 켜세요."
            else "통화 중에는 주행음이 차단되며 통화가 끝나도 자동으로 다시 켜지지 않습니다. 안전을 확인한 뒤 직접 다시 켜세요.",
        )
        SafetyMuteReason.UNVERIFIED_OR_MISMATCHED_ROUTE,
        SafetyMuteReason.NONE -> Pair(
            "외부 스피커 경로 미확인 · 출력 차단",
            if (compact) "외부 스피커를 연결한 뒤 경로를 확인하세요."
            else "현재 오디오 경로가 외부 스피커로 확인되지 않아 주행음이 차단되었습니다. 외부 스피커 연결 또는 앱 소리 분리 재생 설정 후 경로를 재확인하세요.",
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.SAFETY_ROUTE_BANNER),
        shape = CockpitShapes.cutCard,
        color = colors.errorContainer,
        border = BorderStroke(CockpitSpacing.hairline, extended.cutCornerStroke),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (compact) CockpitSpacing.sm else CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(if (compact) CockpitSpacing.xs else CockpitSpacing.sm),
        ) {
            @Composable fun Resume(modifier: Modifier) = Button(
                onClick = actions.onRequestResume,
                modifier = modifier
                    .heightIn(min = if (compact) CockpitSpacing.controlTargetMin else CockpitSpacing.thumbTargetMin)
                    .testTag(DashboardTestTags.SAFETY_RESUME_BUTTON),
                shape = CockpitShapes.control,
                contentPadding = if (compact) PaddingValues(horizontal = 4.dp) else PaddingValues(CockpitSpacing.sm),
                colors = ButtonDefaults.buttonColors(
                    containerColor = extended.resumeContainer,
                    contentColor = extended.resumeContent,
                ),
            ) {
                Text(
                    text = "다시 켜기(경로 재확인)",
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(8.sp, 15.sp),
                    style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                    textAlign = TextAlign.Center,
                )
            }
            if (compact) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title, Modifier.weight(1f), color = colors.onErrorContainer,
                        style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                    )
                    Resume(Modifier.width(136.dp))
                }
            } else {
                Text(title, style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap(), color = colors.onErrorContainer)
            }
            Text(
                text = body,
                style = (if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium)
                    .withKoreanPhraseWrap(),
                color = colors.onErrorContainer,
            )
            if (!compact) Resume(Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun ServiceOrProviderErrorBanner(
    state: RiderDashboardUiState,
) {
    val errorText = when {
        state.telemetry.sessionError == SessionError.GPS_PROVIDER_DISABLED ->
            "GPS 위치 서비스가 꺼져 있습니다. 기기 위치 설정을 켠 뒤 다시 시도하세요."
        state.telemetry.sessionError == SessionError.GPS_PROVIDER_UNAVAILABLE ->
            "이 기기에서 GPS 위치 공급자를 사용할 수 없습니다."
        state.serviceLifecycleState is ServiceLifecycleState.Error &&
            state.serviceLifecycleState.reason != ServiceErrorReason.LOCATION_PERMISSION_MISSING ->
            when (state.serviceLifecycleState.reason) {
                ServiceErrorReason.GPS_PROVIDER_DISABLED ->
                    "GPS 위치 서비스가 꺼져 있어 주행을 시작하지 못했습니다."
                ServiceErrorReason.GPS_PROVIDER_UNAVAILABLE ->
                    "GPS 위치 공급자를 사용할 수 없습니다."
                ServiceErrorReason.FOREGROUND_START_NOT_ALLOWED ->
                    "백그라운드 제한으로 포그라운드 서비스를 시작하지 못했습니다. 앱 화면에서 다시 시도하세요."
                else -> "주행 서비스 시작 중 오류가 발생했습니다. 다시 시도하세요."
            }
        else -> null
    } ?: return

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.SERVICE_ERROR_BANNER),
        shape = CockpitShapes.cutCard,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        border = BorderStroke(CockpitSpacing.hairline, LocalCockpitExtendedColors.current.cutCornerStroke),
    ) {
        Text(
            text = errorText,
            style = MaterialTheme.typography.bodyMedium.withKoreanPhraseWrap(),
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(CockpitSpacing.lg),
        )
    }
}
