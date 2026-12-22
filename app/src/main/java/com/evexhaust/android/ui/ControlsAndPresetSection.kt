package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.avas.core.telemetry.OutputBoost
import com.avas.core.telemetry.SoundPeak
import com.evexhaust.android.BuildConfig
import com.evexhaust.android.session.RideMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

@Composable
internal fun PeakSpeedSetting(savedKmh: Int, onApply: (Int) -> Unit) {
    val range = SoundPeak.rangeKmh
    val focus = LocalFocusManager.current
    var draft by rememberSaveable(savedKmh) { mutableStateOf(savedKmh.toString()) }
    val speed = draft.toIntOrNull()?.takeIf { it in range && draft.all(Char::isDigit) }
    fun applySpeed(value: Int) {
        focus.clearFocus()
        draft = value.toString()
        onApply(value)
    }
    Surface(
        shape = CockpitShapes.cutCard,
        border = BorderStroke(CockpitSpacing.hairline, LocalCockpitExtendedColors.current.cutCornerStroke),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            SettingsHeading("주행음 피크 속도")
            Text(
                "이 속도에서 주행음의 높이와 계기판이 95%에 도달합니다. 실제 속도와 토크는 바뀌지 않습니다.",
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("${range.first}~${range.last} km/h") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = speed == null,
                    singleLine = true,
                    shape = CockpitShapes.control,
                    modifier = Modifier.weight(1f).testTag(DashboardTestTags.PEAK_FIELD),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsKey(
                    "적용", onClick = { speed?.let(::applySpeed) },
                    enabled = speed != null && speed != savedKmh,
                    modifier = Modifier.weight(1f).testTag(DashboardTestTags.PEAK_APPLY),
                )
                SettingsKey(
                    "초기화", onClick = { applySpeed(SoundPeak.DEFAULT_KMH) },
                    modifier = Modifier.weight(1f).testTag(DashboardTestTags.PEAK_RESET),
                )
            }
            if (speed == null) Text(
                "${range.first}~${range.last} km/h 사이의 정수를 입력하세요.",
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
internal fun AdaptiveActionPair(
    modifier: Modifier = Modifier,
    content: @Composable (buttonModifier: Modifier) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth < 320.dp || LocalDensity.current.fontScale > 1.1f) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            ) {
                content(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            ) {
                content(Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
internal fun OutputSettings(state: RiderDashboardUiState, actions: DashboardActions) {
    var editor by rememberSaveable { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsKey(
                "부스트", { editor = if (editor == "boost") null else "boost" },
                Modifier.weight(1f).testTag("r05_boost"), selected = editor == "boost",
                value = String.format(Locale.US, "%.1f×", state.activeOutputBoostMultiplier),
            )
            SettingsKey(
                "피크", { editor = if (editor == "peak") null else "peak" },
                Modifier.weight(1f).testTag("r05_peak"), selected = editor == "peak",
                value = "${state.preferences.peakSpeedKmh} km/h",
            )
        }
        when (editor) {
            "boost" -> OutputBoostSettingCard(state.activeOutputBoostMultiplier, actions.onOutputBoostMultiplierChange)
            "peak" -> PeakSpeedSetting(state.preferences.peakSpeedKmh, actions.onPeakSpeedChange)
        }
    }
}

@Composable
internal fun RideModeSection(
    selectedMode: RideMode,
    actions: DashboardActions,
) {
    SettingsSection("주행 모드") {
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeOptionButton(
                label = "GPS 실주행",
                selected = selectedMode == RideMode.GPS_RIDE,
                testTag = DashboardTestTags.MODE_GPS_BUTTON,
                onClick = { actions.onSelectMode(RideMode.GPS_RIDE) },
                modifier = Modifier.weight(1f),
            )
            ModeOptionButton(
                label = "실내 시뮬레이터",
                selected = selectedMode == RideMode.SIMULATOR,
                testTag = DashboardTestTags.MODE_SIMULATOR_BUTTON,
                onClick = { actions.onSelectMode(RideMode.SIMULATOR) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun OutputBoostSettingCard(
    multiplier: Float,
    onMultiplierChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clamped = OutputBoost.sanitize(multiplier)
    val colors = MaterialTheme.colorScheme
    val extended = LocalCockpitExtendedColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.OUTPUT_BOOST_CARD),
        shape = CockpitShapes.cutCard,
        color = colors.surface,
        border = BorderStroke(CockpitSpacing.hairline, extended.cutCornerStroke),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            SettingsHeading("출력 부스트")
            Text(
                text = formatOutputBoostReadout(clamped),
                style = MaterialTheme.typography.labelLarge.withTabularNumerals().withKoreanPhraseWrap(),
                color = if (clamped > OutputBoost.MIN_MULTIPLIER + 0.01f) extended.accent else colors.onSurfaceVariant,
                modifier = Modifier.testTag(DashboardTestTags.OUTPUT_BOOST_VALUE_TEXT),
            )
            val boostSliderState = remember {
                SliderState(
                    value = clamped,
                    steps = 7,
                    trackRange = OutputBoost.MIN_MULTIPLIER..OutputBoost.MAX_MULTIPLIER,
                )
            }
            boostSliderState.value = clamped
            Slider(
                state = boostSliderState,
                onValueChange = { onMultiplierChange(OutputBoost.snapToStep(it)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = CockpitSpacing.controlTargetMin)
                    .testTag(DashboardTestTags.OUTPUT_BOOST_SLIDER)
                    .semantics { contentDescription = "출력 부스트 배율" },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.xs),
            ) {
                OutputBoost.QUICK_PRESETS.forEach { preset ->
                    val presetInt = preset.roundToInt()
                    ModeOptionButton(
                        label = "${presetInt}×",
                        selected = abs(clamped - preset) < 0.05f,
                        testTag = DashboardTestTags.outputBoostPresetTag(presetInt),
                        onClick = { onMultiplierChange(preset) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Text(
                text = "외부 스피커 음량을 1.0×~5.0×로 조절하며 소프트 리미터로 찢어짐을 막습니다.",
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = colors.onSurfaceVariant,
            )
        }
    }
}

internal fun formatOutputBoostReadout(multiplier: Float): String {
    val clamped = OutputBoost.sanitize(multiplier)
    if (clamped <= OutputBoost.MIN_MULTIPLIER + 0.01f) {
        return "1.0× 일반"
    }
    val gainDb = 20.0 * log10(clamped.toDouble())
    return String.format(Locale.US, "%.1f× 부스트 (+%.1fdB)", clamped, gainDb)
}

@Composable
internal fun DrivingSafetyNoticeCard(
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.DRIVING_SAFETY_NOTICE_CARD),
        shape = CockpitShapes.cutCard,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(CockpitSpacing.hairline, LocalCockpitExtendedColors.current.cutCornerStroke),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.xs),
        ) {
            SettingsHeading("운전 안전 안내")
            Text(
                text = "운전 중 화면 조작 금지 · 실제 배기음 보조 시뮬레이터",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold).withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.tertiary,
            )
            Text(
                text = "모든 설정 변경은 반드시 정차 상태에서 조작하세요. GPS 속도는 기기 내 계산 전용이며 외부 서버로 전송되지 않습니다.",
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "EV Exhaust v${BuildConfig.VERSION_NAME} · 완전 오프라인",
                style = MaterialTheme.typography.labelSmall.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
