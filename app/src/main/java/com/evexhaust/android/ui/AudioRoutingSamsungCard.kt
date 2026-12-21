package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.evexhaust.android.audio.RouteVerificationState

@Composable
fun AudioRoutingSamsungCard(
    slice: AudioRoutingSlice,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    LocalCockpitRecompositionObserver.current?.invoke("AudioRoutingSamsungCard")
    val colors = MaterialTheme.colorScheme
    val extended = LocalCockpitExtendedColors.current
    val (statusContainer, statusContent) = when (slice.routeVerificationState) {
        RouteVerificationState.VERIFIED_EXTERNAL -> colors.secondaryContainer to colors.onSecondaryContainer
        RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH -> colors.errorContainer to colors.onErrorContainer
        RouteVerificationState.PROBING_SILENT -> colors.tertiaryContainer to colors.onTertiaryContainer
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.AUDIO_ROUTING_CARD),
        shape = CockpitShapes.cutCard,
        color = colors.surface,
        border = BorderStroke(CockpitSpacing.hairline, extended.cutCornerStroke),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
        ) {
            Text(
                text = "외부 스피커 오디오 라우팅",
                style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap(),
                color = colors.onSurface,
            )

            Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(statusContainer, CockpitShapes.control)
                        .heightIn(min = CockpitSpacing.controlTargetMin)
                        .padding(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = slice.routeStatusSummary,
                        style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                        color = statusContent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(DashboardTestTags.ROUTING_STATUS_TEXT),
                    )
                }
                if (slice.routeDiagnosticLine.isNotEmpty()) {
                    Text(
                        text = slice.routeDiagnosticLine,
                        style = MaterialTheme.typography.labelSmall.withKoreanPhraseWrap(),
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(DashboardTestTags.ROUTING_DIAGNOSTIC_TEXT),
                    )
                }
                Text(
                    text = "GPS 실주행은 실제 오디오 출력이 외부 스피커(BT A2DP · BLE · USB-C · AUX)로 확인될 때까지 무음으로 유지됩니다.",
                    style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                    color = colors.onSurfaceVariant,
                )
            }

            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            ) {
                OutputDeviceChip(
                    label = "시스템 기본(분리 재생 권장)",
                    selected = slice.preferredDeviceId == null,
                    testTag = DashboardTestTags.OUTPUT_SYSTEM_DEFAULT_CHIP,
                    onClick = { actions.onSelectOutputDevice(null) },
                )

                slice.availableExternalOutputs.forEach { device ->
                    key(device.id) {
                        OutputDeviceChip(
                            label = device.toDisplayLabel(),
                            selected = slice.preferredDeviceId == device.id,
                            testTag = DashboardTestTags.outputDeviceChipTag(device.id),
                            onClick = { actions.onSelectOutputDevice(device.id) },
                        )
                    }
                }

                if (slice.availableExternalOutputs.isEmpty()) {
                    Text(
                        text = "연결된 외부 스피커가 감지되지 않았습니다. 블루투스 스피커 또는 USB-C/AUX 스피커를 먼저 연결하세요.",
                        style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(
                thickness = CockpitSpacing.hairline,
                color = colors.outlineVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "USB-C AUX 젠더 허용",
                        style = MaterialTheme.typography.bodyMedium.withKoreanPhraseWrap(),
                        color = colors.onSurface,
                    )
                    Text(
                        text = "USB-C AUX 젠더를 외부 스피커로 허용 · 기본 켜짐",
                        style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                        color = colors.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = slice.allowUsbHeadsetAsExternal,
                    onCheckedChange = actions.onToggleAllowUsbHeadset,
                    modifier = Modifier
                        .heightIn(min = CockpitSpacing.controlTargetMin)
                        .testTag(DashboardTestTags.USB_HEADSET_TOGGLE_SWITCH)
                        .semantics { contentDescription = "USB-C AUX 젠더 허용" },
                )
            }

            Text(
                text = "연결 순서 팁: USB-C AUX 젠더는 3.5mm 케이블을 젠더에 먼저 꽂은 뒤 휴대폰에 연결해야 소리가 정상 출력됩니다.",
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = colors.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceVariant, CockpitShapes.control)
                    .padding(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.sm)
                    .testTag(DashboardTestTags.AUX_CONNECTION_ORDER_TIP),
            )

            HorizontalDivider(
                thickness = CockpitSpacing.hairline,
                color = colors.outlineVariant,
            )

            SamsungGuideSection(
                expanded = slice.samsungGuideExpanded,
                onToggle = actions.onToggleSamsungGuide,
                onOpenSoundSettings = actions.onOpenSoundSettings,
            )
        }
    }
}

@Composable
fun AudioRoutingSamsungCard(
    state: RiderDashboardUiState,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    AudioRoutingSamsungCard(slice = state.toAudioRoutingSlice(), actions = actions, modifier = modifier)
}

@Composable
private fun OutputDeviceChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = CockpitSpacing.controlTargetMin)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .testTag(testTag),
        shape = CockpitShapes.control,
        color = if (selected) colors.primaryContainer else colors.surfaceVariant,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        border = if (selected) {
            BorderStroke(2.dp, colors.primary)
        } else {
            BorderStroke(CockpitSpacing.hairline, colors.outline)
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Text(
                    text = "지정됨",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun SamsungGuideSection(
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenSoundSettings: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = CockpitSpacing.controlTargetMin)
                .clickable(role = Role.Button, onClick = onToggle)
                .semantics { stateDescription = if (expanded) "펼쳐짐" else "접힘" }
                .testTag(DashboardTestTags.SAMSUNG_GUIDE_TOGGLE),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "삼성 갤럭시 '앱 소리 분리 재생' 3단계 가이드",
                style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (expanded) "접기" else "펼치기",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(DashboardTestTags.SAMSUNG_GUIDE_CONTENT),
                verticalArrangement = Arrangement.spacedBy(CockpitSpacing.xs),
            ) {
                Text(
                    text = "1. 설정 > 소리 및 진동 > 앱 소리 분리 재생을 켭니다.",
                    style = MaterialTheme.typography.bodyMedium.withKoreanPhraseWrap(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "2. 앱 목록에서 'EV Exhaust'를 선택하고 오디오 기기를 외부 블루투스 스피커로 지정합니다.",
                    style = MaterialTheme.typography.bodyMedium.withKoreanPhraseWrap(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "3. 정차 상태에서 외부 스피커를 연결한 뒤 GPS 실주행을 시작합니다. 외부 경로가 확인되기 전까지 GPS 실주행은 무음 상태를 유지합니다.",
                    style = MaterialTheme.typography.bodyMedium.withKoreanPhraseWrap(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "비갤럭시 기기는 USB-C/AUX 유선 스피커 또는 외부 BT 스피커 단일 연결을 권장하며, 출력 확인은 반드시 정차 상태에서 진행하세요.",
                    style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = CockpitSpacing.xs),
                )
                Text(
                    text = "USB-C AUX 젠더 사용 시에는 3.5mm 케이블을 젠더에 먼저 꽂은 뒤 휴대폰에 연결해야 소리가 정상 출력됩니다.",
                    style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        FilledTonalButton(
            onClick = onOpenSoundSettings,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = CockpitSpacing.thumbTargetMin)
                .testTag(DashboardTestTags.OPEN_SOUND_SETTINGS_BUTTON),
            shape = CockpitShapes.control,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        ) {
            Text(
                text = "소리 설정 열기",
                style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
            )
        }
    }
}
