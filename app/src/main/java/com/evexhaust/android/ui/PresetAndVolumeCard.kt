package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.DropdownMenu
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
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
import kotlin.math.roundToInt

// The wide key's built-in status light occupies the outer tenth of the artwork.
private const val MENU_KEY_CONTENT_FRACTION = 0.8f
// Remap the key's copper highlights to lime without painting its transparent corners.
private val illuminatedKey = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            0.7f, 0f, 0.3f, 0f, 0f,
            1f, 0f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)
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
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
    ) {
        PresetSelector(presetSlice.activePreset, actions.onSelectPreset)
        VolumeAndMuteRowCard(presetSlice, actions)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PresetSelector(active: ExhaustPreset, onSelect: (ExhaustPreset) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val selectorWidth = maxWidth
        PresetKeycap(
            preset = active,
            modifier = Modifier
                .testTag("preset_selector")
                .semantics {
                    contentDescription = "사운드 프리셋, ${active.toKoreanTitle()}"
                    stateDescription = if (expanded) "펼쳐짐" else "접힘"
                }
                .clickable(role = Role.Button) { expanded = !expanded },
            selector = true,
            expanded = expanded,
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.width(selectorWidth),
            shape = CockpitShapes.cutCard,
            containerColor = colors.surface,
            border = BorderStroke(CockpitSpacing.hairline, colors.outline),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CockpitSpacing.sm)
                    .semantics { testTagsAsResourceId = true }
                    .testTag("preset_menu")
                    .selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            ) {
                ExhaustPreset.entries.forEach { preset ->
                    val isActive = preset == active
                    PresetKeycap(
                        preset = preset,
                        modifier = Modifier
                            .testTag(DashboardTestTags.presetCardTag(preset))
                            .semantics {
                                contentDescription = "${preset.toKoreanTitle()}, ${preset.toKoreanCaption()}"
                            }
                            .selectable(selected = isActive, role = Role.RadioButton) {
                                if (expanded) {
                                    expanded = false
                                    onSelect(preset)
                                }
                            },
                        selected = isActive,
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetKeycap(
    preset: ExhaustPreset,
    modifier: Modifier = Modifier,
    selector: Boolean = false,
    expanded: Boolean = false,
    selected: Boolean = false,
) {
    val led = CockpitNightOledColorScheme.primary
    val colors = MaterialTheme.colorScheme
    val tag = when (preset) {
        ExhaustPreset.SF_EV_TURBINE -> "TURBINE"
        ExhaustPreset.SF_HYPER_ION -> "ION"
        ExhaustPreset.SF_CYBER_PULSE -> "PULSE"
        ExhaustPreset.SF_ORBITAL_WARP -> "WARP"
        ExhaustPreset.SF_MECHA_SERVO -> "SERVO"
        ExhaustPreset.SF_STEALTH_GLIDE -> "GLIDE"
        ExhaustPreset.SF_HEAVY_GLIDER -> "HEAVY"
    }
    Box(
        modifier.fillMaxWidth().height(CockpitSpacing.thumbTargetMin),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(if (selected) R.drawable.cockpit_key_on_wide else R.drawable.cockpit_metal_card_bg_wide),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.FillBounds,
            colorFilter = if (selected) illuminatedKey else null,
        )
        Row(
            modifier = if (selector) {
                Modifier.fillMaxWidth().padding(horizontal = CockpitSpacing.xl)
            } else {
                Modifier.fillMaxWidth(MENU_KEY_CONTENT_FRACTION)
            },
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selector) {
                Box(Modifier.size(CockpitSpacing.lg).background(colors.primaryContainer, CircleShape)
                    .padding(CockpitSpacing.xs).background(led, CircleShape))
            }
            Text(
                text = preset.toKoreanTitle(),
                modifier = Modifier.weight(1f),
                color = colors.onSurface,
                style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap(),
                autoSize = TextAutoSize.StepBased(11.sp, 16.sp),
                maxLines = 1,
            )
            Text(
                text = tag,
                style = MaterialTheme.typography.labelSmall,
                color = if (selector || selected) led else colors.onSurfaceVariant,
                maxLines = 1,
            )
            if (selector) {
                Canvas(Modifier.size(CockpitSpacing.lg, CockpitSpacing.sm)) {
                    rotate(if (expanded) 180f else 0f) {
                        drawPath(Path().apply {
                            lineTo(size.width, 0f)
                            lineTo(center.x, size.height)
                            close()
                        }, led)
                    }
                }
            }
        }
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
private fun SpeakerIcon(muted: Boolean) {
    val ink = if (muted) MaterialTheme.colorScheme.error else CockpitNightOledColorScheme.primary
    Canvas(Modifier.size(CockpitSpacing.xl)) {
        val unit = size.minDimension / 24f
        fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
        val speaker = Path().apply {
            moveTo(unit, 8 * unit)
            lineTo(6 * unit, 8 * unit)
            lineTo(12 * unit, 3 * unit)
            lineTo(12 * unit, 21 * unit)
            lineTo(6 * unit, 16 * unit)
            lineTo(unit, 16 * unit)
            close()
        }
        drawPath(speaker, ink)
        if (muted) {
            drawLine(ink, point(16f, 9f), point(22f, 15f), 2 * unit, StrokeCap.Round)
            drawLine(ink, point(16f, 15f), point(22f, 9f), 2 * unit, StrokeCap.Round)
        } else {
            val waves = Stroke(width = 2 * unit, cap = StrokeCap.Round)
            for (radius in listOf(6f, 10f)) {
                drawArc(
                    color = ink,
                    startAngle = -48f,
                    sweepAngle = 96f,
                    useCenter = false,
                    topLeft = point(12 - radius, 12 - radius),
                    size = Size(2 * radius * unit, 2 * radius * unit),
                    style = waves,
                )
            }
        }
    }
}

@Composable
internal fun VolumeAndMuteRowCard(
    presetSlice: PresetAndTuningSlice,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val volume = presetSlice.activeVolume.coerceIn(0f, 1f)
    val muted = presetSlice.isUserMuted
    val rail = colors.outline
    val fill = if (muted) colors.onSurfaceVariant else resolveGyroSecondaryColor(LocalCockpitExtendedColors.current.accent)
    val pointer = colors.tertiary
    Row(
        modifier.fillMaxWidth().height(CockpitSpacing.thumbTargetMin).testTag(DashboardTestTags.VOLUME_MUTE_ROW),
        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(CockpitSpacing.thumbTargetMin)
                .testTag(DashboardTestTags.MUTE_BUTTON)
                .semantics { contentDescription = if (muted) "음소거 해제" else "음소거" }
                .clickable(role = Role.Button, onClick = actions.onToggleMute),
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(R.drawable.cockpit_mute), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
            SpeakerIcon(muted)
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            val sliderState = remember { SliderState(value = volume) }
            sliderState.value = volume
            Slider(
                state = sliderState, onValueChange = actions.onVolumeChange,
                modifier = Modifier.fillMaxWidth().height(CockpitSpacing.controlTargetMin).semantics { contentDescription = "출력 볼륨" }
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
        }
        Text(
            text = "${(volume * 100f).roundToInt()}%",
            modifier = Modifier.width(CockpitSpacing.thumbTargetMin).testTag(DashboardTestTags.VOLUME_PERCENT_TEXT),
            style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
            color = colors.onSurface,
            autoSize = TextAutoSize.StepBased(11.sp, 15.sp),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
internal fun ChimeButton(
    slice: PresetAndTuningSlice,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .fillMaxWidth()
            .height(CockpitSpacing.thumbTargetMin)
            .testTag(DashboardTestTags.CHIME_BUTTON)
            .clickable(enabled = slice.isChimeEnabled, role = Role.Button, onClick = actions.onTriggerChime),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.cockpit_metal_card_bg),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.FillBounds,
            alpha = if (slice.isChimeEnabled) 1f else 0.45f,
        )
        Text(
            text = "양해 알림(\"띠-링\")",
            modifier = Modifier.padding(horizontal = CockpitSpacing.md),
            style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
            color = if (slice.isChimeEnabled) colors.onSurface else colors.onSurfaceVariant,
            autoSize = TextAutoSize.StepBased(11.sp, 15.sp),
            maxLines = 1,
        )
    }
}

@Composable
internal fun SecondaryAudioAndStyleCard(
    presetSlice: PresetAndTuningSlice,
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
            AccentColorSelector(presetSlice = presetSlice, actions = actions)

            HorizontalDivider(thickness = CockpitSpacing.hairline, color = colors.outlineVariant)

            AudioTuningOptions(presetSlice = presetSlice, actions = actions)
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
    val custom = CockpitAccentPreset.CUSTOM
    Column(
        modifier = Modifier.fillMaxWidth().testTag(DashboardTestTags.ACCENT_COLOR_SELECTOR).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
    ) {
        Text("강조 컬러", style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap(), color = colors.onSurface)
        Text(
            text = "정지 안내와 60 km/h 피크 표시의 색은 바뀌지 않습니다.",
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
                    accent = resolveCockpitAccent(preset, null),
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
                accent = resolveCockpitAccent(custom, presetSlice.accentCustomHex),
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
