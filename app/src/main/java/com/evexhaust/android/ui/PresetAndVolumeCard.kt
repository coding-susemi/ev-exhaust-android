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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    val metalCardPainter = painterResource(id = R.drawable.cockpit_metal_card_bg)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
    ) {
        PresetGridCard(
            presetSlice = presetSlice,
            metalCardPainter = metalCardPainter,
            actions = actions,
        )
        VolumeAndMuteRowCard(
            presetSlice = presetSlice,
            metalCardPainter = metalCardPainter,
            actions = actions,
        )
        IdleEngineSoundRowCard(
            presetSlice = presetSlice,
            metalCardPainter = metalCardPainter,
            actions = actions,
        )
    }
}

@Composable
private fun PresetGridCard(
    presetSlice: PresetAndTuningSlice,
    metalCardPainter: Painter,
    actions: DashboardActions,
) {
    val extended = LocalCockpitExtendedColors.current
    val colors = MaterialTheme.colorScheme
    val night = colors.background.luminance() < 0.5f
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CockpitShapes.cutCard,
        color = if (night) Color(0x9E080E18) else colors.surface.copy(alpha = 0.94f),
        border = BorderStroke(
            width = if (night) 0.75.dp else CockpitSpacing.hairline,
            color = if (night) Color(0xFF1F2B3D) else extended.cutCornerStroke,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "SF / EV 배기음 프리셋",
                    style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                    color = colors.onSurface,
                )
                Text(
                    text = "60 피크 · 80 상한",
                    style = MaterialTheme.typography.labelSmall.withKoreanPhraseWrap().withTabularNumerals(),
                    color = if (night) extended.gaugePeak60 else colors.onSurfaceVariant,
                )
            }

            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ExhaustPreset.entries.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        pair.forEach { preset ->
                            val width = if (pair.size == 1) Modifier.fillMaxWidth() else Modifier.weight(1f)
                            PresetOption(
                                preset = preset,
                                isSelected = presetSlice.activePreset == preset,
                                night = night,
                                metalCardPainter = metalCardPainter,
                                onSelect = { actions.onSelectPreset(preset) },
                                modifier = width.fillMaxHeight().heightIn(min = CockpitSpacing.thumbTargetMin),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PresetOption(
    preset: ExhaustPreset,
    isSelected: Boolean,
    night: Boolean,
    metalCardPainter: Painter,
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
        color = if (isSelected) extended.accentContainer else if (night) Color(0xFF101622) else colors.surfaceContainerHigh,
        border = if (isSelected) {
            BorderStroke(1.5.dp, extended.accent)
        } else {
            BorderStroke(
                width = if (night) 0.75.dp else CockpitSpacing.hairline,
                color = if (night) Color(0xFF233044) else extended.cutCornerStroke,
            )
        },
    ) {
        Box(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
            Image(
                painter = metalCardPainter,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = when {
                    night && isSelected -> 0.44f
                    night -> 0.80f
                    else -> 0.06f
                },
                modifier = Modifier.matchParentSize(),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        if (isSelected && night) {
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colorStops = arrayOf(
                                        0.0f to extended.accent.copy(alpha = 0.22f),
                                        0.50f to extended.accent.copy(alpha = 0.08f),
                                        1.0f to Color.Transparent,
                                    ),
                                ),
                            )
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .drawBehind {
                                if (isSelected && night) {
                                    drawCircle(
                                        color = extended.accent.copy(alpha = 0.48f),
                                        radius = size.minDimension * 1.20f,
                                    )
                                }
                            }
                            .background(
                                color = if (isSelected) extended.accent else extended.hudReticle.copy(alpha = 0.45f),
                                shape = CircleShape,
                            ),
                    )
                    Text(
                        text = preset.toKoreanTitle(),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 13.5.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        ).withKoreanPhraseWrap(),
                        color = if (isSelected) colors.onPrimaryContainer else colors.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = preset.toKoreanCaption(),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                    ).withKoreanPhraseWrap(),
                    color = if (isSelected) colors.onPrimaryContainer.copy(alpha = 0.90f) else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
    metalCardPainter: Painter = painterResource(id = R.drawable.cockpit_metal_card_bg),
) {
    val colors = MaterialTheme.colorScheme
    val extended = LocalCockpitExtendedColors.current
    val night = colors.background.luminance() < 0.5f
    val volume = presetSlice.activeVolume.coerceIn(0f, 1f)
    val muted = presetSlice.isUserMuted
    val cardBorderColor = if (muted) {
        extended.gaugePeak60.copy(alpha = if (night) 0.85f else 0.90f)
    } else {
        lerp(extended.cutCornerStroke, extended.accent, if (night) 0.30f else 0.18f)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.VOLUME_MUTE_ROW),
        shape = CockpitShapes.cutCard,
        color = if (night) Color(0xB80A101A) else colors.surface.copy(alpha = 0.95f),
        border = BorderStroke(
            width = if (muted) 1.4.dp else if (night) 0.75.dp else CockpitSpacing.hairline,
            color = if (night && !muted) lerp(Color(0xFF233044), extended.accent, 0.22f) else cardBorderColor,
        ),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = metalCardPainter,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = if (night) 0.70f else 0.05f,
                modifier = Modifier.matchParentSize(),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CockpitSpacing.md, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = actions.onToggleMute,
                    modifier = Modifier
                        .heightIn(min = CockpitSpacing.controlTargetMin)
                        .widthIn(min = 74.dp)
                        .testTag(DashboardTestTags.MUTE_BUTTON),
                    shape = CockpitShapes.control,
                    border = BorderStroke(
                        width = if (muted) 1.5.dp else CockpitSpacing.hairline,
                        color = if (muted) extended.gaugePeak60 else extended.cutCornerStroke,
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (muted) colors.tertiaryContainer else colors.surfaceContainerHigh,
                        contentColor = if (muted) colors.onTertiaryContainer else colors.onSurface,
                    ),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SpeakerMuteIcon(
                            muted = muted,
                            tint = if (muted) colors.onTertiaryContainer else extended.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (muted) "음소거 해제" else "음소거",
                            style = MaterialTheme.typography.labelMedium.withKoreanPhraseWrap(),
                            maxLines = 2,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                Slider(
                    value = volume,
                    onValueChange = actions.onVolumeChange,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = if (muted) colors.onSurfaceVariant else extended.accent,
                        activeTrackColor = if (muted) colors.onSurfaceVariant.copy(alpha = 0.45f) else extended.accent,
                        inactiveTrackColor = extended.gaugeTrack,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .semantics { contentDescription = "출력 볼륨" }
                        .testTag(DashboardTestTags.VOLUME_SLIDER),
                )

                Text(
                    text = "${(volume * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                    color = if (muted) colors.onSurfaceVariant else colors.onSurface,
                    textAlign = TextAlign.End,
                    modifier = Modifier
                        .widthIn(min = 42.dp)
                        .testTag(DashboardTestTags.VOLUME_PERCENT_TEXT),
                )
            }
        }
    }
}

@Composable
private fun SpeakerMuteIcon(
    muted: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cone = Path().apply {
            moveTo(w * 0.14f, h * 0.36f)
            lineTo(w * 0.36f, h * 0.36f)
            lineTo(w * 0.62f, h * 0.16f)
            lineTo(w * 0.62f, h * 0.84f)
            lineTo(w * 0.36f, h * 0.64f)
            lineTo(w * 0.14f, h * 0.64f)
            close()
        }
        drawPath(cone, color = tint)
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
        if (muted) {
            drawLine(tint, Offset(w * 0.72f, h * 0.30f), Offset(w * 0.96f, h * 0.70f), strokeWidth = 1.7.dp.toPx(), cap = StrokeCap.Round)
            drawLine(tint, Offset(w * 0.96f, h * 0.30f), Offset(w * 0.72f, h * 0.70f), strokeWidth = 1.7.dp.toPx(), cap = StrokeCap.Round)
        } else {
            drawArc(
                color = tint,
                startAngle = -42f,
                sweepAngle = 84f,
                useCenter = false,
                topLeft = Offset(w * 0.56f, h * 0.24f),
                size = Size(w * 0.34f, h * 0.52f),
                style = stroke,
            )
        }
    }
}

@Composable
internal fun IdleEngineSoundRowCard(
    presetSlice: PresetAndTuningSlice,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
    metalCardPainter: Painter = painterResource(id = R.drawable.cockpit_metal_card_bg),
) {
    val label = "정차 아이들 엔진음"
    val colors = MaterialTheme.colorScheme
    val extended = LocalCockpitExtendedColors.current
    val night = colors.background.luminance() < 0.5f
    val enabled = presetSlice.idleEngineSoundEnabled
    val borderColor = if (enabled) {
        extended.accent.copy(alpha = if (night) 0.72f else 0.78f)
    } else {
        extended.cutCornerStroke
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.IDLE_ENGINE_ROW),
        shape = CockpitShapes.cutCard,
        color = if (night) Color(0xB80A101A) else colors.surface.copy(alpha = 0.95f),
        border = BorderStroke(
            width = if (enabled) 1.15.dp else if (night) 0.75.dp else CockpitSpacing.hairline,
            color = if (night && !enabled) Color(0xFF233044) else borderColor,
        ),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = metalCardPainter,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = if (night) 0.70f else 0.05f,
                modifier = Modifier.matchParentSize(),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .padding(horizontal = CockpitSpacing.md, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                        color = colors.onSurface,
                    )
                    Text(
                        text = if (enabled) "0 km/h 공회전 엔진음 유지 중" else "정차 시 공회전 엔진음 꺼짐",
                        style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                        color = colors.onSurfaceVariant,
                    )
                }
                Text(
                    text = if (enabled) "ON" else "OFF",
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = if (enabled) extended.accent else colors.onSurfaceVariant,
                    modifier = Modifier
                        .background(
                            color = if (enabled) extended.accentContainer else colors.surfaceContainerHigh,
                            shape = CockpitShapes.pill,
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
                Switch(
                    checked = enabled,
                    onCheckedChange = actions.onToggleIdleEngineSound,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = extended.onAccent,
                        checkedTrackColor = extended.accent,
                    ),
                    modifier = Modifier
                        .testTag(DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH)
                        .semantics { contentDescription = label },
                )
            }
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
            FilledTonalButton(
                onClick = actions.onTriggerChime,
                enabled = presetSlice.isChimeEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = CockpitSpacing.controlTargetMin)
                    .testTag(DashboardTestTags.CHIME_BUTTON),
                shape = CockpitShapes.control,
                border = if (presetSlice.isChimeEnabled) outline else null,
                contentPadding = PaddingValues(CockpitSpacing.sm),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                    disabledContainerColor = colors.surfaceVariant,
                    disabledContentColor = colors.onSurfaceVariant,
                ),
            ) {
                Text(
                    text = "양해 알림(\"띠-링\")",
                    style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                    textAlign = TextAlign.Center,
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
