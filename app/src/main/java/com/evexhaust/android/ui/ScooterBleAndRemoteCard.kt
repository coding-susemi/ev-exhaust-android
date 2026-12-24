package com.evexhaust.android.ui

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.WheelCircumferencePreset
import com.evexhaust.android.sensors.BleCscConnectionState

@Composable
internal fun ScooterBleAndRemoteCard(slice: ScooterConnectionSlice, actions: DashboardActions) {
    LocalCockpitRecompositionObserver.current?.invoke("ScooterBleAndRemoteCard")
    Column(
        modifier = Modifier.fillMaxWidth().testTag(DashboardTestTags.SCOOTER_CONNECTION_CARD),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SettingsSection("킥보드 · BLE") {
            BleWheelSensor(slice, actions)
            if (!compactSettings()) HorizontalDivider(thickness = CockpitSpacing.hairline, color = MaterialTheme.colorScheme.outlineVariant)
            WheelCircumferenceSetting(slice.wheelCircumferenceMm, actions.onWheelCircumferenceMmChange)
        }
        SettingsSection("핸들바 리모컨") {
            if (!compactSettings()) Text(
                "미디어 버튼으로 제어할 기능을 선택하세요.",
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                "끄면 음악 앱에서 미디어 버튼을 사용해요.",
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BleWheelSensor(slice: ScooterConnectionSlice, actions: DashboardActions) {
    val stopScan by rememberUpdatedState(actions.onStopBleScan)
    DisposableEffect(Unit) {
        // Leaving the ride tab must not leave discovery running.
        onDispose { stopScan() }
    }
    SettingsSwitchRow(
        label = "BLE 휠 속도 센서",
        caption = "GPS 주행 시 저장한 센서 연결",
        checked = slice.bleCscEnabled,
        tag = DashboardTestTags.BLE_CSC_SWITCH,
        onChange = actions.onBleCscEnabledChange,
    )
    if (slice.bleCscEnabled) {
        val state = slice.bleConnectionState
        val connected = state is BleCscConnectionState.Connected
        val available = slice.blePermissionGranted && !connected && state !is BleCscConnectionState.Connecting
        val colors = MaterialTheme.colorScheme
        val warning = !slice.blePermissionGranted || state is BleCscConnectionState.Error ||
            state == BleCscConnectionState.BluetoothDisabled || state == BleCscConnectionState.BluetoothUnavailable
        val statusColor = when {
            warning -> colors.tertiary
            connected || slice.isScanning -> LocalCockpitExtendedColors.current.accent
            else -> colors.onSurfaceVariant
        }
        Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.xs)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (warning) Canvas(Modifier.size(CockpitSpacing.lg)) {
                    val unit = size.minDimension / 16f
                    drawCircle(statusColor, 7f * unit, style = Stroke(1.5f * unit))
                    drawLine(
                        statusColor, Offset(center.x, 4f * unit), Offset(center.x, 9f * unit),
                        strokeWidth = 2f * unit, cap = StrokeCap.Round,
                    )
                    drawCircle(statusColor, unit, Offset(center.x, 12f * unit))
                }
                Text(
                    slice.statusLabel(),
                    modifier = Modifier.testTag(DashboardTestTags.BLE_CONNECTION_STATUS),
                    style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                    color = statusColor,
                )
            }
            if (!slice.blePermissionGranted) {
                val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "근처 기기" else "위치"
                Text(
                    "센서 연결에 $permission 권한이 필요해요.",
                    modifier = Modifier.testTag(DashboardTestTags.BLE_PERMISSION_BANNER),
                    style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                    color = colors.onSurface,
                )
            }
        }
        if (!slice.blePermissionGranted) {
            SettingsKey(
                label = "권한 요청",
                onClick = actions.onRequestBlePermission,
                modifier = Modifier.fillMaxWidth().padding(top = CockpitSpacing.xs)
                    .testTag(DashboardTestTags.BLE_PERMISSION_REQUEST_BUTTON),
                primary = true,
            )
        } else if (available) {
            val scanning = slice.isScanning
            SettingsKey(
                label = if (scanning) "스캔 중지" else "센서 스캔",
                onClick = if (scanning) actions.onStopBleScan else actions.onStartBleScan,
                modifier = Modifier.fillMaxWidth().padding(top = CockpitSpacing.xs)
                    .testTag(if (scanning) DashboardTestTags.BLE_STOP_SCAN_BUTTON else DashboardTestTags.BLE_SCAN_BUTTON),
                primary = !scanning,
            )
            slice.bleScanCandidates.forEach { candidate ->
                if (candidate.address != slice.bleCscDeviceAddress) key(candidate.address) {
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(min = CockpitSpacing.controlTargetMin)
                            .clip(CockpitShapes.control)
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(2f)) {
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
            SettingsKey(
                label = "연결 해제",
                onClick = actions.onDisconnectBleDevice,
                modifier = Modifier.weight(1f).testTag(DashboardTestTags.BLE_DISCONNECT_BUTTON),
            )
        }
    }
}

private fun ScooterConnectionSlice.statusLabel(): String = when {
    !blePermissionGranted && blePermissionDenied -> "권한 거부됨"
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

private fun WheelCircumferencePreset.wheelLabel(): String = when (this) {
    WheelCircumferencePreset.SCOOTER_8_IN -> "8″"
    WheelCircumferencePreset.SCOOTER_8_5_IN -> "8.5″"
    WheelCircumferencePreset.SCOOTER_10_IN -> "10″"
    WheelCircumferencePreset.SCOOTER_11_IN -> "11″"
    WheelCircumferencePreset.BIKE_700C -> "자전거"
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
    val preset = WheelCircumferencePreset.fromMmOrNull(savedMm)
    SettingsDisclosure(
        label = "바퀴 둘레",
        summary = if (preset != null) "${preset.wheelLabel()} · $savedMm mm" else "$savedMm mm",
        modifier = Modifier.testTag(DashboardTestTags.SCOOTER_PANEL_TOGGLE),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            WheelCircumferencePreset.entries.chunked(3).forEach { row ->
                SettingsChoiceRow(
                    choices = row,
                    selected = preset,
                    label = WheelCircumferencePreset::wheelLabel,
                    tag = DashboardTestTags::wheelPresetTag,
                    onSelect = { apply(it.circumferenceMm) },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(2f).testTag(DashboardTestTags.WHEEL_FIELD),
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
                SettingsKey(
                    label = "적용",
                    onClick = { mm?.let(::apply) },
                    enabled = mm != null,
                    modifier = Modifier.weight(1f).testTag(DashboardTestTags.WHEEL_APPLY),
                )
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
    }
}
