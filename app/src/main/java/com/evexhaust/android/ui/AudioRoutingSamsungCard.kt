package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.evexhaust.android.audio.AudioOutputDevice

@Composable
fun AudioRoutingSamsungCard(
    state: RiderDashboardUiState,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    val routing = state.routingState
    val routedName = routing.routedDeviceName?.trim()?.takeIf { it.isNotEmpty() }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.AUDIO_ROUTING_CARD),
        shape = CockpitShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(CockpitSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
        ) {
            Text(
                text = "외부 스피커 오디오 라우팅",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.xs)) {
                Text(
                    text = buildRoutingStatusSummary(state = state, routedName = routedName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag(DashboardTestTags.ROUTING_STATUS_TEXT),
                )
                Text(
                    text = "GPS 실주행은 실제 오디오 출력이 외부 스피커(BT A2DP · BLE · USB-C · AUX)로 확인될 때까지 무음으로 유지됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm)) {
                OutputDeviceChip(
                    label = "시스템 기본(분리 재생 권장)",
                    selected = routing.preferredDeviceId == null,
                    testTag = DashboardTestTags.OUTPUT_SYSTEM_DEFAULT_CHIP,
                    onClick = { actions.onSelectOutputDevice(null) },
                )

                routing.availableExternalOutputs.forEach { device: AudioOutputDevice ->
                    OutputDeviceChip(
                        label = device.toDisplayLabel(),
                        selected = routing.preferredDeviceId == device.id,
                        testTag = DashboardTestTags.outputDeviceChipTag(device.id),
                        onClick = { actions.onSelectOutputDevice(device.id) },
                    )
                }

                if (routing.availableExternalOutputs.isEmpty()) {
                    Text(
                        text = "연결된 외부 스피커가 감지되지 않았습니다. 블루투스 스피커 또는 USB-C/AUX 스피커를 먼저 연결하세요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(
                thickness = CockpitSpacing.hairline,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "USB-C AUX 젠더 허용",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "DAC 젠더가 헤드셋으로 인식될 때만 켜기 · 기본 꺼짐",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.Switch(
                    checked = state.preferences.allowUsbHeadsetAsExternal,
                    onCheckedChange = actions.onToggleAllowUsbHeadset,
                    modifier = Modifier.testTag(DashboardTestTags.USB_HEADSET_TOGGLE_SWITCH),
                )
            }

            HorizontalDivider(
                thickness = CockpitSpacing.hairline,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            SamsungGuideSection(
                expanded = state.samsungGuideExpanded,
                onToggle = actions.onToggleSamsungGuide,
                onOpenSoundSettings = actions.onOpenSoundSettings,
            )
        }
    }
}

@Composable
private fun OutputDeviceChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = CockpitSpacing.controlTargetMin)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .testTag(testTag),
        shape = CockpitShapes.control,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        border = BorderStroke(
            CockpitSpacing.hairline,
            MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.sm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Text(
                    text = "지정됨",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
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
                .testTag(DashboardTestTags.SAMSUNG_GUIDE_TOGGLE),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "삼성 갤럭시 '앱 소리 분리 재생' 3단계 가이드",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (expanded) "접기" else "펼치기",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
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
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "2. 앱 목록에서 'EV Exhaust'를 선택하고 오디오 기기를 외부 블루투스 스피커로 지정합니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "3. 정차 상태에서 외부 스피커를 연결한 뒤 GPS 실주행을 시작합니다. 외부 경로가 확인되기 전까지 GPS 실주행은 무음 상태를 유지합니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "비갤럭시 기기는 USB-C/AUX 유선 스피커 또는 외부 BT 스피커 단일 연결을 권장하며, 출력 확인은 반드시 정차 상태에서 진행하세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = CockpitSpacing.xs),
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
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
        ) {
            Text(
                text = "소리 설정 열기",
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

private fun buildRoutingStatusSummary(
    state: RiderDashboardUiState,
    routedName: String?,
): String {
    val base = routeVerificationLabel(state)
    return if (routedName != null) "$base · $routedName" else base
}
