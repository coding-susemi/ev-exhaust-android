package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.VolumeMode
import com.evexhaust.android.R
import com.evexhaust.android.storage.CockpitAccentPreset
import com.evexhaust.android.storage.CockpitThemeMode
import kotlin.math.roundToInt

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
    Column(modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ExhaustPreset.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    pair.forEach { preset ->
                        val selected = presetSlice.activePreset == preset
                        val wide = pair.size == 1
                        val art = when {
                            selected && wide -> R.drawable.cockpit_key_on_wide
                            selected -> R.drawable.cockpit_key_on
                            wide -> R.drawable.cockpit_metal_card_bg_wide
                            else -> R.drawable.cockpit_metal_card_bg
                        }
                        Box(
                            Modifier.weight(1f).height(60.dp)
                                .semantics(mergeDescendants = true) {
                                    this.selected = selected
                                    contentDescription = preset.toKoreanTitle() + ", " + preset.toKoreanCaption()
                                }
                                .clickable(role = Role.RadioButton) { actions.onSelectPreset(preset) }
                                .testTag(DashboardTestTags.presetCardTag(preset)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(painterResource(art), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
                            KeyLabel(preset.toKoreanTitle(), Modifier.padding(horizontal = 23.dp))
                        }
                    }
                }
            }
        }
        VolumeAndMuteRowCard(presetSlice, actions)
        IdleEngineSoundRowCard(presetSlice, actions)
    }
}

@Composable
private fun KeyLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier, color = Color.White, maxLines = 1,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, lineHeight = 1.15.em).withKoreanPhraseWrap(),
        autoSize = TextAutoSize.StepBased(8.sp, 17.sp), textAlign = TextAlign.Center,
    )
}

@Composable
private fun Indicator(on: Boolean) {
    val light = if (on) Color(0xFFFF802B) else Color(0xFF588598)
    Box(
        Modifier.size(32.dp, 18.dp).background(light.copy(alpha = 0.12f), CircleShape)
            .border(1.dp, light, CircleShape).padding(3.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(12.dp).background(light, CircleShape))
    }
}

@Composable
internal fun VolumeAndMuteRowCard(
    presetSlice: PresetAndTuningSlice,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val night = colors.background.luminance() < 0.5f
    val volume = presetSlice.activeVolume.coerceIn(0f, 1f)
    val muted = presetSlice.isUserMuted
    val rail = if (night) Color(0xFF648A9D) else Color(0xFF354D60)
    val fill = if (muted) rail else resolveGyroSecondaryColor(LocalCockpitExtendedColors.current.accent, night)
    val pointer = if (night) Color(0xFFFF8329) else Color(0xFFA84300)
    Row(
        modifier.fillMaxWidth().testTag(DashboardTestTags.VOLUME_MUTE_ROW),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(114.dp).height(56.dp).testTag(DashboardTestTags.MUTE_BUTTON)
                .clickable(role = Role.Button, onClick = actions.onToggleMute),
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(R.drawable.cockpit_mute), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Indicator(muted)
                KeyLabel(if (muted) "음소거 해제" else "음소거")
            }
        }
        Box(Modifier.weight(1f).height(56.dp), contentAlignment = Alignment.Center) {
            val sliderState = remember { SliderState(value = volume) }
            sliderState.value = volume
            Slider(
                state = sliderState, onValueChange = actions.onVolumeChange,
                modifier = Modifier.fillMaxWidth().height(48.dp).semantics { contentDescription = "출력 볼륨" }
                    .testTag(DashboardTestTags.VOLUME_SLIDER),
                thumb = {
                    Canvas(Modifier.size(9.dp, 24.dp)) {
                        drawLine(pointer, Offset(center.x, 0f), Offset(center.x, size.height), 1.6.dp.toPx())
                        val arrow = Path().apply { lineTo(size.width, 0f); lineTo(center.x, 4.dp.toPx()); close() }
                        drawPath(arrow, pointer)
                        rotate(180f) { drawPath(arrow, pointer) }
                    }
                },
                track = {
                    Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                        val unit = 1.dp.toPx()
                        repeat(25) { i ->
                            val x = size.width * i / 24f
                            val tick = if (i % 4 == 0) 4 * unit else 2 * unit
                            for (side in -1..1 step 2) {
                                val y = center.y + side * 8 * unit
                                drawLine(rail, Offset(x, y), Offset(x, y + side * tick), unit)
                            }
                        }
                        val top = Offset(0f, center.y - 5 * unit)
                        drawRoundRect(rail, top, Size(size.width, 10 * unit), CornerRadius(2 * unit), style = Stroke(unit))
                        drawRoundRect(fill, top + Offset(1.5f * unit, 1.5f * unit),
                            Size((size.width - 3 * unit).coerceAtLeast(0f) * volume, 7 * unit), CornerRadius(unit))
                    }
                },
            )
            Text("AUDIO VOLUME", Modifier.align(Alignment.BottomCenter), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall, autoSize = TextAutoSize.StepBased(7.sp, 10.sp), maxLines = 1)
        }
        Text("${(volume * 100f).roundToInt()}%", Modifier.width(44.dp).testTag(DashboardTestTags.VOLUME_PERCENT_TEXT),
            style = MaterialTheme.typography.labelLarge.withTabularNumerals(), color = colors.onSurface,
            autoSize = TextAutoSize.StepBased(9.sp, 15.sp), textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
internal fun IdleEngineSoundRowCard(
    presetSlice: PresetAndTuningSlice,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    val enabled = presetSlice.idleEngineSoundEnabled
    Box(modifier.fillMaxWidth().height(56.dp).testTag(DashboardTestTags.IDLE_ENGINE_ROW)) {
        Image(painterResource(R.drawable.cockpit_idle_wide), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
        Row(
            Modifier.matchParentSize().testTag(DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH)
                .semantics { contentDescription = "정차 아이들 엔진음" }
                .toggleable(enabled, role = Role.Switch, onValueChange = actions.onToggleIdleEngineSound),
            horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Indicator(enabled)
            KeyLabel(if (enabled) "정차 아이들 ON" else "정차 아이들 OFF")
        }
    }
}

@Composable
internal fun SecondaryAudioAndStyleCard(
    presetSlice: PresetAndTuningSlice,
    activeCockpitThemeMode: CockpitThemeMode,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = LocalCockpitExtendedColors.current
    val outline = BorderStroke(CockpitSpacing.hairline, extended.cutCornerStroke)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CockpitShapes.cutCard,
        color = colors.surface,
        border = outline,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
        ) {
            Box(
                Modifier.fillMaxWidth().height(56.dp).testTag(DashboardTestTags.CHIME_BUTTON)
                    .clickable(enabled = presetSlice.isChimeEnabled, role = Role.Button, onClick = actions.onTriggerChime),
                contentAlignment = Alignment.Center,
            ) {
                Image(painterResource(R.drawable.cockpit_metal_card_bg_wide), null, Modifier.matchParentSize(),
                    contentScale = ContentScale.FillBounds, alpha = if (presetSlice.isChimeEnabled) 1f else 0.45f)
                Text(
                    text = "양해 알림(\"띠-링\")",
                    style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                    color = if (presetSlice.isChimeEnabled) Color.White else colors.onSurfaceVariant,
                )
            }

            HorizontalDivider(thickness = CockpitSpacing.hairline, color = colors.outlineVariant)

            AudioTuningOptions(presetSlice = presetSlice, actions = actions)

            HorizontalDivider(thickness = CockpitSpacing.hairline, color = colors.outlineVariant)

            Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm)) {
                Text(
                    text = "화면 테마",
                    style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap(),
                    color = colors.onSurface,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup()
                        .testTag(DashboardTestTags.THEME_MODE_SELECTOR),
                    horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                ) {
                    CockpitThemeMode.entries.forEach { mode ->
                        ModeOptionButton(
                            label = mode.toKoreanShortLabel(),
                            selected = activeCockpitThemeMode == mode,
                            testTag = DashboardTestTags.themeModeButtonTag(mode),
                            onClick = { actions.onSelectCockpitThemeMode(mode) },
                            modifier = Modifier.weight(if (mode == CockpitThemeMode.SYSTEM) 0.55f else 1f),
                        )
                    }
                }
            }

            HorizontalDivider(thickness = CockpitSpacing.hairline, color = colors.outlineVariant)

            AccentColorSelector(presetSlice = presetSlice, actions = actions)
        }
    }
}

@Composable
private fun AudioTuningOptions(
    presetSlice: PresetAndTuningSlice,
    actions: DashboardActions,
) {
    val colors = MaterialTheme.colorScheme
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
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    Box(
        modifier = modifier
            .heightIn(min = CockpitSpacing.controlTargetMin)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .then(if (testTag == null) Modifier else Modifier.testTag(testTag)),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(if (selected) R.drawable.cockpit_key_on else R.drawable.cockpit_metal_card_bg),
            null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
        KeyLabel(label, Modifier.fillMaxWidth(0.75f))
    }
}
