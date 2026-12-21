package com.evexhaust.android.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.WheelCircumferencePreset
import com.evexhaust.android.sensors.BleCscConnectionState

@Composable
internal fun ScooterBleAndRemoteCard(slice: ScooterConnectionSlice, actions: DashboardActions) {
    LocalCockpitRecompositionObserver.current?.invoke("ScooterBleAndRemoteCard")
    var expanded by rememberSaveable { mutableStateOf(false) }
    V2SettingsSurface(DashboardTestTags.SCOOTER_CONNECTION_CARD) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = CockpitSpacing.controlTargetMin)
                .testTag(DashboardTestTags.SCOOTER_PANEL_TOGGLE)
                .semantics { stateDescription = if (expanded) "펼쳐짐" else "접힘" }
                .clickable(role = Role.Button) { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "스쿠터 연결 · 리모컨",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap(),
            )
            Text(
                if (expanded) "−" else "+",
                style = MaterialTheme.typography.titleLarge.withKoreanPhraseWrap(),
                color = LocalCockpitExtendedColors.current.accent,
            )
        }
        if (expanded) {
            val colors = MaterialTheme.colorScheme
            BleWheelSensor(slice, actions)
            HorizontalDivider(thickness = CockpitSpacing.hairline, color = colors.outlineVariant)
            WheelCircumferenceSetting(slice.wheelCircumferenceMm, actions.onWheelCircumferenceMmChange)
            HorizontalDivider(thickness = CockpitSpacing.hairline, color = colors.outlineVariant)
            Text("핸들바 리모컨", style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap())
            SettingsChoiceRow(
                choices = listOf(HandlebarRemoteMode.PRESET_SWITCH, HandlebarRemoteMode.MANUAL_SHIFT, HandlebarRemoteMode.OFF),
                selected = slice.handlebarRemoteMode,
                label = {
                    when (it) {
                        HandlebarRemoteMode.PRESET_SWITCH -> "프리셋 전환"
                        HandlebarRemoteMode.MANUAL_SHIFT -> "수동 변속"
                        HandlebarRemoteMode.OFF -> "끄기"
                    }
                },
                tag = DashboardTestTags::handlebarRemoteTag,
                onSelect = actions.onHandlebarRemoteModeChange,
                modifier = Modifier.testTag(DashboardTestTags.HANDLEBAR_REMOTE_SELECTOR),
            )
            Text(
                "끄기를 선택하면 음악 앱이 즉시 미디어 버튼을 사용해요.",
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BleWheelSensor(slice: ScooterConnectionSlice, actions: DashboardActions) {
    val stopScan by rememberUpdatedState(actions.onStopBleScan)
    DisposableEffect(Unit) {
        // Leaving Settings or folding this panel must not leave discovery running.
        onDispose { stopScan() }
    }
    SettingsSwitchRow(
        label = "BLE 휠 속도 센서",
        caption = "GPS 주행 시 저장한 센서에 연결해요.",
        checked = slice.bleCscEnabled,
        tag = DashboardTestTags.BLE_CSC_SWITCH,
        onChange = actions.onBleCscEnabledChange,
    )
    if (slice.bleCscEnabled) {
        val state = slice.bleConnectionState
        val connected = state is BleCscConnectionState.Connected
        val available = slice.blePermissionGranted && !connected && state !is BleCscConnectionState.Connecting
        val colors = MaterialTheme.colorScheme
        val statusColor = when {
            !slice.blePermissionGranted || state is BleCscConnectionState.Error -> colors.tertiary
            connected || slice.isScanning -> LocalCockpitExtendedColors.current.accent
            else -> colors.onSurfaceVariant
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                slice.statusLabel(),
                modifier = Modifier.testTag(DashboardTestTags.BLE_CONNECTION_STATUS)
                    .background(statusColor.copy(alpha = 0.14f), CockpitShapes.pill)
                    .padding(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.xs),
                style = MaterialTheme.typography.labelMedium.withKoreanPhraseWrap(),
                color = statusColor,
            )
            if (available) {
                val scanning = slice.isScanning
                OutlinedButton(
                    onClick = if (scanning) actions.onStopBleScan else actions.onStartBleScan,
                    modifier = Modifier.heightIn(min = CockpitSpacing.controlTargetMin)
                        .testTag(if (scanning) DashboardTestTags.BLE_STOP_SCAN_BUTTON else DashboardTestTags.BLE_SCAN_BUTTON),
                    shape = CockpitShapes.control,
                ) {
                    Text(
                        if (scanning) "스캔 중지" else "센서 스캔",
                        style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                        color = LocalCockpitExtendedColors.current.accent,
                    )
                }
            }
        }
        if (!slice.blePermissionGranted) {
            val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "근처 기기" else "위치"
            Text(
                if (slice.blePermissionDenied) "권한이 거부됐어요. 앱 설정에서 $permission 권한을 허용하세요."
                else "센서를 찾으려면 $permission 권한이 필요해요.",
                modifier = Modifier.testTag(DashboardTestTags.BLE_PERMISSION_BANNER),
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = colors.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = actions.onRequestBlePermission,
                modifier = Modifier.fillMaxWidth().heightIn(min = CockpitSpacing.controlTargetMin)
                    .testTag(DashboardTestTags.BLE_PERMISSION_REQUEST_BUTTON),
                shape = CockpitShapes.control,
            ) {
                Text(
                    "권한 요청",
                    style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                    color = LocalCockpitExtendedColors.current.accent,
                )
            }
        }
        if (available) {
            slice.bleScanCandidates.forEach { candidate ->
                if (candidate.address != slice.bleCscDeviceAddress) key(candidate.address) {
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(min = CockpitSpacing.controlTargetMin)
                            .testTag(DashboardTestTags.bleCandidateTag(candidate.address))
                            .clickable(role = Role.Button, onClickLabel = "센서 선택") {
                                actions.onSelectBleDevice(candidate.address, candidate.name)
                            }.padding(CockpitSpacing.sm),
                    ) {
                        Text(
                            candidate.name ?: "이름 없는 센서",
                            style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                            color = LocalCockpitExtendedColors.current.accent,
                        )
                        Text(
                            "${candidate.address} · ${candidate.rssi} dBm",
                            style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    slice.bleCscDeviceAddress?.let { address ->
        AdaptiveActionPair { buttonModifier ->
            Column(buttonModifier, verticalArrangement = Arrangement.Center) {
                Text(
                    slice.bleCscDeviceName ?: "저장한 센서",
                    modifier = Modifier.testTag(DashboardTestTags.BLE_SAVED_DEVICE),
                    style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                )
                Text(
                    address,
                    style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = actions.onDisconnectBleDevice,
                modifier = buttonModifier.heightIn(min = CockpitSpacing.controlTargetMin)
                    .testTag(DashboardTestTags.BLE_DISCONNECT_BUTTON),
                shape = CockpitShapes.control,
            ) {
                Text("연결 해제", style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap())
            }
        }
    }
}

private fun ScooterConnectionSlice.statusLabel(): String = when {
    !blePermissionGranted -> "권한 필요"
    else -> when (bleConnectionState) {
        is BleCscConnectionState.Connected -> "연결됨"
        is BleCscConnectionState.Connecting -> "연결 중"
        BleCscConnectionState.Scanning -> "스캔 중"
        BleCscConnectionState.BluetoothDisabled -> "블루투스 꺼짐"
        BleCscConnectionState.BluetoothUnavailable -> "블루투스 사용 불가"
        is BleCscConnectionState.Error -> "연결 오류"
        // The adapter keeps its last failure until the next scan, even after a permission grant.
        BleCscConnectionState.PermissionMissing, BleCscConnectionState.Disconnected -> "대기 중"
    }
}

@Composable
private fun WheelCircumferenceSetting(savedMm: Int, onApply: (Int) -> Unit) {
    val focus = LocalFocusManager.current
    var draft by rememberSaveable(savedMm) { mutableStateOf(savedMm.toString()) }
    val range = WheelCircumferencePreset.MIN_MM..WheelCircumferencePreset.MAX_MM
    val mm = draft.toIntOrNull()?.takeIf { it in range && draft.all(Char::isDigit) }
    fun apply(value: Int) {
        focus.clearFocus()
        draft = value.toString()
        onApply(value)
    }
    Text("바퀴 둘레", style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap())
    SettingsChoiceRow(
        choices = WheelCircumferencePreset.entries,
        selected = WheelCircumferencePreset.fromMmOrNull(savedMm),
        label = {
            when (it) {
                WheelCircumferencePreset.SCOOTER_8_IN -> "8\""
                WheelCircumferencePreset.SCOOTER_8_5_IN -> "8.5\""
                WheelCircumferencePreset.SCOOTER_10_IN -> "10\""
                WheelCircumferencePreset.SCOOTER_11_IN -> "11\""
                WheelCircumferencePreset.BIKE_700C -> "자전거"
            }
        },
        tag = DashboardTestTags::wheelPresetTag,
        onSelect = { apply(it.circumferenceMm) },
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.weight(1f).testTag(DashboardTestTags.WHEEL_FIELD),
            label = {
                Text(
                    "${range.first}~${range.last} mm",
                    style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                )
            },
            singleLine = true,
            isError = mm == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = CockpitShapes.control,
        )
        TextButton(
            onClick = { mm?.let(::apply) },
            enabled = mm != null,
            modifier = Modifier.heightIn(min = CockpitSpacing.controlTargetMin).testTag(DashboardTestTags.WHEEL_APPLY),
        ) {
            Text("적용", style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap())
        }
    }
    if (mm == null) {
        Text(
            "${range.first}~${range.last} mm 사이의 정수를 입력하세요.",
            modifier = Modifier.testTag(DashboardTestTags.WHEEL_ERROR),
            style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
            color = MaterialTheme.colorScheme.error,
        )
    }
}
