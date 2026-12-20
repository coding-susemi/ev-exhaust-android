package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.VolumeMode
import com.evexhaust.android.storage.CockpitAccentPreset
import kotlin.math.roundToInt

// The dashboard copy is Korean even when the device's default locale is not.
private val koreanLocale = LocaleList("ko-KR")

internal fun TextStyle.withKoreanPhraseWrap(): TextStyle = copy(
    localeList = koreanLocale,
    lineBreak = LineBreak(
        strategy = LineBreak.Strategy.Balanced,
        strictness = LineBreak.Strictness.Strict,
        wordBreak = LineBreak.WordBreak.Phrase,
    ),
)

@Composable
fun PresetAndVolumeCard(
    state: RiderDashboardUiState,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    PresetAndVolumeCard(state.toPresetAndTuningSlice(), actions, modifier)
}

@Composable
fun PresetAndVolumeCard(
    presetSlice: PresetAndTuningSlice,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    LocalCockpitRecompositionObserver.current?.invoke("PresetAndVolumeCard")
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CockpitShapes.cutCard,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(CockpitSpacing.hairline, LocalCockpitExtendedColors.current.cutCornerStroke),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.lg),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.xs)) {
                Text(
                    text = "SF / EV 배기음 프리셋",
                    style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "60 km/h 부근에서 피크 속도감 · 상한 80 km/h",
                    style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            ) {
                ExhaustPreset.entries.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                    ) {
                        pair.forEach { preset ->
                            val width = if (pair.size == 1) Modifier.fillMaxWidth() else Modifier.weight(1f)
                            PresetOption(
                                preset = preset,
                                isSelected = presetSlice.activePreset == preset,
                                onSelect = { actions.onSelectPreset(preset) },
                                modifier = width.fillMaxHeight().heightIn(min = CockpitSpacing.thumbTargetMin),
                            )
                        }
                    }
                }
            }

            HorizontalDivider(
                thickness = CockpitSpacing.hairline,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            AudioTuning(presetSlice, actions)
            IdleEngineSoundSetting(presetSlice, actions)

            HorizontalDivider(
                thickness = CockpitSpacing.hairline,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            AccentColorSelector(presetSlice, actions)
        }
    }
}

@Composable
private fun PresetOption(
    preset: ExhaustPreset,
    isSelected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCockpitExtendedColors.current
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .clip(CockpitShapes.control)
            .semantics(mergeDescendants = true) { selected = isSelected }
            .clickable(role = Role.RadioButton, onClick = onSelect)
            .testTag(DashboardTestTags.presetCardTag(preset)),
        shape = CockpitShapes.control,
        color = if (isSelected) extended.accentContainer else colors.surfaceContainerHigh,
        border = if (isSelected) {
            BorderStroke(2.dp, extended.accent)
        } else {
            BorderStroke(CockpitSpacing.hairline, extended.cutCornerStroke)
        },
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.xs),
        ) {
            Text(
                text = preset.toKoreanTitle(),
                style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                color = if (isSelected) colors.onPrimaryContainer else colors.onSurface,
            )
            Text(
                text = preset.toKoreanCaption(),
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            )
            // Reserve the status line so changing selection never moves the following rows.
            Text(
                text = if (isSelected) "선택됨" else "",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun AudioTuning(
    presetSlice: PresetAndTuningSlice,
    actions: DashboardActions,
) {
    val colors = MaterialTheme.colorScheme
    val volume = presetSlice.activeVolume.coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm)) {
        Text("오디오 조정", style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap(), color = colors.onSurface)
        Text(
            text = "주간·야간은 음량만 바꾸며 화면 테마와는 별개입니다.",
            style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
            color = colors.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            ModeOptionButton(
                label = "주간",
                selected = presetSlice.activeVolumeMode == VolumeMode.DAY,
                testTag = DashboardTestTags.VOLUME_MODE_DAY_BUTTON,
                onClick = { actions.onToggleVolumeMode(VolumeMode.DAY) },
                modifier = Modifier.weight(1f),
            )
            ModeOptionButton(
                label = "야간(-5dB)",
                selected = presetSlice.activeVolumeMode == VolumeMode.NIGHT,
                testTag = DashboardTestTags.VOLUME_MODE_NIGHT_BUTTON,
                onClick = { actions.onToggleVolumeMode(VolumeMode.NIGHT) },
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("출력 볼륨", style = MaterialTheme.typography.bodyMedium.withKoreanPhraseWrap(), color = colors.onSurfaceVariant)
            Text(
                text = "${(volume * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                color = colors.onSurface,
            )
        }
        Slider(
            value = volume,
            onValueChange = actions.onVolumeChange,
            valueRange = 0f..1f,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "출력 볼륨" }
                .testTag(DashboardTestTags.VOLUME_SLIDER),
        )
        Text("고속 감쇠 커브", style = MaterialTheme.typography.bodyMedium.withKoreanPhraseWrap(), color = colors.onSurfaceVariant)
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            HighSpeedTaperMode.entries.forEach { taper ->
                ModeOptionButton(
                    label = taper.toKoreanLabel(),
                    selected = presetSlice.activeHighSpeedTaper == taper,
                    testTag = DashboardTestTags.taperChipTag(taper),
                    onClick = { actions.onHighSpeedTaperChange(taper) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun IdleEngineSoundSetting(
    presetSlice: PresetAndTuningSlice,
    actions: DashboardActions,
) {
    val label = "정차 아이들 엔진음"
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = CockpitSpacing.controlTargetMin),
        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(), color = MaterialTheme.colorScheme.onSurface)
            Text(
                text = "0 km/h 정차 중에도 낮은 공회전 엔진음을 유지합니다",
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = presetSlice.idleEngineSoundEnabled,
            onCheckedChange = actions.onToggleIdleEngineSound,
            modifier = Modifier
                .testTag(DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH)
                .semantics { contentDescription = label },
        )
    }
}

@Composable
private fun AccentColorSelector(
    presetSlice: PresetAndTuningSlice,
    actions: DashboardActions,
) {
    val colors = MaterialTheme.colorScheme
    val darkTheme = colors.background.luminance() < 0.5f
    val custom = CockpitAccentPreset.CUSTOM
    Column(
        modifier = Modifier.fillMaxWidth().testTag(DashboardTestTags.ACCENT_COLOR_SELECTOR).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
    ) {
        Text("강조 컬러", style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap(), color = colors.onSurface)
        Text(
            text = "주행 정지 버튼과 60 km/h 피크 표시의 색은 바뀌지 않습니다.",
            style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
            color = colors.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            CockpitAccentPreset.entries.filterNot { it == custom }.forEach { preset ->
                AccentSwatch(
                    preset = preset,
                    accent = resolveCockpitAccent(darkTheme, preset, null),
                    isSelected = presetSlice.accentPreset == preset,
                    onClick = { actions.onSelectAccentPreset(preset) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        // Give Custom its own row so even narrow screens keep all five touch targets at 48 dp.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AccentSwatch(
                preset = custom,
                accent = resolveCockpitAccent(darkTheme, custom, presetSlice.accentCustomHex),
                isSelected = presetSlice.accentPreset == custom,
                onClick = { actions.onSelectAccentPreset(custom) },
            )
            // The ViewModel normalizes incomplete values to null. Keep only the in-focus draft locally.
            var draft by remember { mutableStateOf<String?>(null) }
            OutlinedTextField(
                value = draft ?: presetSlice.accentCustomHex.orEmpty(),
                onValueChange = { text ->
                    draft = text
                    actions.onSelectAccentCustomHex(text)
                    if (presetSlice.accentPreset != custom) actions.onSelectAccentPreset(custom)
                },
                label = { Text("커스텀") },
                placeholder = { Text("#RRGGBB") },
                singleLine = true,
                shape = CockpitShapes.control,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { if (!it.isFocused) draft = null }
                    .testTag(DashboardTestTags.ACCENT_CUSTOM_HEX_FIELD),
            )
        }
    }
}

@Composable
private fun AccentSwatch(
    preset: CockpitAccentPreset,
    accent: ResolvedCockpitAccent,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = when (preset) {
        CockpitAccentPreset.NEON_GREEN -> "일렉트릭 그린"
        CockpitAccentPreset.CYBER_BLUE -> "사이버 블루"
        CockpitAccentPreset.AMBER_ORANGE -> "앰버 오렌지"
        CockpitAccentPreset.CRIMSON_RED -> "크림슨 레드"
        CockpitAccentPreset.CUSTOM -> "커스텀 컬러"
    }
    val shape = CockpitShapes.control
    Box(
        modifier = modifier
            .sizeIn(minWidth = CockpitSpacing.controlTargetMin, minHeight = CockpitSpacing.controlTargetMin)
            .clip(shape)
            .semantics {
                contentDescription = label
                selected = isSelected
            }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .testTag(DashboardTestTags.accentSwatchTag(preset))
            .then(if (isSelected) Modifier.border(2.dp, accent.accent, shape) else Modifier)
            .padding(CockpitSpacing.xs)
            .background(accent.accent, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (preset == CockpitAccentPreset.CUSTOM) {
            Text("#", style = MaterialTheme.typography.labelLarge, color = accent.onAccent)
        }
    }
}

@Composable
internal fun ModeOptionButton(
    label: String,
    selected: Boolean,
    testTag: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCockpitExtendedColors.current
    Surface(
        modifier = modifier
            .heightIn(min = CockpitSpacing.controlTargetMin)
            .clip(CockpitShapes.control)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .then(if (testTag == null) Modifier else Modifier.testTag(testTag)),
        shape = CockpitShapes.control,
        color = if (selected) extended.accentContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = if (selected) {
            BorderStroke(2.dp, extended.accent)
        } else {
            BorderStroke(CockpitSpacing.hairline, extended.cutCornerStroke)
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CockpitSpacing.sm),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                textAlign = TextAlign.Center,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}
