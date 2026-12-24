package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.avas.core.telemetry.OutputBoost
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import com.evexhaust.android.BuildConfig
import com.evexhaust.android.R
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

@Composable
internal fun PeakSpeedSetting(
    savedKmh: Int,
    responseCurve: SoundResponseCurve,
    volumeFollowsPeakSpeed: Boolean,
    onApply: (Int) -> Unit,
    onSelectResponseCurve: (SoundResponseCurve) -> Unit,
    onToggleVolumeFollowsPeakSpeed: (Boolean) -> Unit,
) {
    val range = SoundPeak.rangeKmh
    val focus = LocalFocusManager.current
    val extended = LocalCockpitExtendedColors.current
    var draft by rememberSaveable(savedKmh) { mutableStateOf(savedKmh.toString()) }
    val speed = draft.toIntOrNull()?.takeIf { it in range && draft.all(Char::isDigit) }
    fun applySpeed(value: Int) {
        focus.clearFocus()
        draft = value.toString()
        onApply(value)
    }
    Surface(
        shape = CockpitShapes.cutCard,
        border = BorderStroke(CockpitSpacing.hairline, extended.cutCornerStroke),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
        ) {
            SettingsHeading("주행음 피크 속도")
            Text(
                "이 속도에서 주행음의 높이와 계기판이 95%에 도달합니다. 실제 속도와 토크는 바뀌지 않습니다.",
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap().copy(lineHeight = 1.45.em),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            ) {
                SoundPeak.QUICK_PRESETS.forEach { preset ->
                    PeakChoiceButton(
                        label = "$preset",
                        selected = savedKmh == preset,
                        onClick = { applySpeed(preset) },
                        tabularNumerals = true,
                        description = "$preset km/h 빠른 선택",
                        modifier = Modifier.weight(1f).testTag(DashboardTestTags.peakQuickPresetTag(preset)),
                    )
                }
            }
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap().copy(lineHeight = 1.45.em),
                color = MaterialTheme.colorScheme.error,
            )

            HorizontalDivider(color = extended.cutCornerStroke.copy(alpha = 0.45f))

            SettingsHeading("소리 변화 속도")
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .testTag(DashboardTestTags.SOUND_RESPONSE_CURVE_SELECTOR),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            ) {
                SoundResponseCurve.entries.forEach { curve ->
                    PeakChoiceButton(
                        label = curve.toKoreanLabel(),
                        selected = responseCurve == curve,
                        onClick = { onSelectResponseCurve(curve) },
                        tabularNumerals = false,
                        modifier = Modifier.weight(1f).testTag(DashboardTestTags.soundResponseCurveTag(curve)),
                    )
                }
            }
            Text(
                text = responseCurve.toKoreanDescription(),
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap().copy(lineHeight = 1.45.em),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(DashboardTestTags.SOUND_RESPONSE_CURVE_CAPTION),
            )

            HorizontalDivider(color = extended.cutCornerStroke.copy(alpha = 0.45f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = CockpitSpacing.controlTargetMin)
                    .testTag(DashboardTestTags.VOLUME_FOLLOWS_PEAK_SWITCH)
                    .toggleable(
                        value = volumeFollowsPeakSpeed,
                        role = Role.Switch,
                        onValueChange = onToggleVolumeFollowsPeakSpeed,
                    ),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                ) {
                    Text(
                        text = "음량도 피크 속도에 연동",
                        style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap().copy(lineHeight = 1.4.em),
                        color = CockpitColors.TextPrimary,
                    )
                    Text(
                        text = if (volumeFollowsPeakSpeed) {
                            "켜짐: $savedKmh km/h 피크 속도까지 음량이 점진 상승해요."
                        } else {
                            "꺼짐: 25 km/h에서 최대 음량에 도달해요."
                        },
                        style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap().copy(lineHeight = 1.45.em),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SettingsSwitch(checked = volumeFollowsPeakSpeed, onCheckedChange = null)
            }
        }
    }
}

@Composable
private fun PeakChoiceButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tabularNumerals: Boolean,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val baseStyle = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap().copy(
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        lineHeight = 1.35.em,
    )
    Surface(
        modifier = modifier
            .clip(CockpitShapes.control)
            .semantics {
                this.selected = selected
                if (description != null) contentDescription = description
            }
            .clickable(role = Role.RadioButton, onClick = onClick),
        shape = CockpitShapes.control,
        color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
        contentColor = if (selected) colors.primary else CockpitColors.TextPrimary,
        border = BorderStroke(1.dp, if (selected) colors.primary else MainInstruments.steel),
    ) {
        Box(
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = if (tabularNumerals) baseStyle.withTabularNumerals() else baseStyle,
                autoSize = TextAutoSize.StepBased(10.sp, 15.sp),
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
            )
        }
    }
}

internal fun SoundResponseCurve.toKoreanLabel(): String = when (this) {
    SoundResponseCurve.RESPONSIVE -> "빠르게"
    SoundResponseCurve.BALANCED -> "균형"
    SoundResponseCurve.GRADUAL -> "완만하게"
}

internal fun SoundResponseCurve.toKoreanShortTag(): String = when (this) {
    SoundResponseCurve.RESPONSIVE -> "빠르게"
    SoundResponseCurve.BALANCED -> "균형"
    SoundResponseCurve.GRADUAL -> "완만"
}

private fun SoundResponseCurve.toKoreanDescription(): String = when (this) {
    SoundResponseCurve.RESPONSIVE -> "출발 직후부터 경쾌하게 소리가 빠르게 올라가요."
    SoundResponseCurve.BALANCED -> "속도에 비례해 소리가 일정하고 자연스럽게 올라가요."
    SoundResponseCurve.GRADUAL -> "저·중속에서는 차분하게, 고속으로 갈수록 여유롭게 고조돼요."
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            "peak" -> PeakSpeedSetting(
                savedKmh = state.preferences.peakSpeedKmh,
                responseCurve = state.preferences.soundResponseCurve,
                volumeFollowsPeakSpeed = state.preferences.volumeFollowsPeakSpeed,
                onApply = actions.onPeakSpeedChange,
                onSelectResponseCurve = actions.onSoundResponseCurveChange,
                onToggleVolumeFollowsPeakSpeed = actions.onVolumeFollowsPeakSpeedChange,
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
                .padding(horizontal = 12.dp, vertical = 10.dp),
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
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.xs),
        ) {
            SettingsHeading("운전 안전 안내")
            Text(
                text = "운전 중 화면 조작 금지 · 실제 배기음 보조 시뮬레이터",
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold).withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.tertiary,
            )
            Text(
                text = "모든 설정 변경은 반드시 정차 상태에서 조작하세요. GPS 속도는 기기 내 계산 전용이며 외부 서버로 전송되지 않습니다.",
                style = MaterialTheme.typography.bodyLarge.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "${stringResource(R.string.app_name)} v${BuildConfig.VERSION_NAME} · 완전 오프라인",
                style = MaterialTheme.typography.labelSmall.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
