package com.evexhaust.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.VolumeMode
import com.evexhaust.android.R
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.storage.CockpitAccentPreset
import kotlin.math.roundToInt

private const val MENU_KEY_CONTENT_FRACTION = 0.8f
internal const val KEY_LEFT_SLOT_CENTER_FRACTION = 0.084f
private const val KEY_RIGHT_CHEVRON_CENTER_FRACTION = 0.893f
private const val KEY_SELECTOR_TITLE_INSET_FRACTION = 0.165f
private val PRESET_MENU_MAX_HEIGHT = 256.dp
private val VolumeLowCyanStart = Color(0xFF28CAE8)
private val VolumeLowCyan = Color(0xFF36E0F6)
private val VolumeMidLime = Color(0xFFBAFF30)
private val VolumeHighAmber = Color(0xFFFF9F1C)
private val VolumePeakRed = Color(0xFFFF4D4F)

internal fun resolveVolumeLevelColor(
    volume: Float,
    muted: Boolean,
    mutedColor: Color,
): Color {
    if (muted) return mutedColor
    val v = if (volume.isFinite()) volume.coerceIn(0f, 1f) else 0f
    return when {
        v <= 0.30f -> lerp(VolumeLowCyanStart, VolumeLowCyan, v / 0.30f)
        v <= 0.60f -> lerp(VolumeLowCyan, VolumeMidLime, (v - 0.30f) / 0.30f)
        v <= 0.82f -> lerp(VolumeMidLime, VolumeHighAmber, (v - 0.60f) / 0.22f)
        else -> lerp(VolumeHighAmber, VolumePeakRed, (v - 0.82f) / 0.18f)
    }
}

internal fun resolveVolumeGlowAlpha(volume: Float, muted: Boolean): Float {
    if (muted) return 0f
    val v = if (volume.isFinite()) volume.coerceIn(0f, 1f) else 0f
    return (0.14f + 0.56f * v).coerceIn(0f, 0.72f)
}

internal class UpwardMenuPositionProvider(
    private val gapPx: Int,
    private val topMarginPx: Int,
    private val sideMarginPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width - sideMarginPx).coerceAtLeast(sideMarginPx)
        val x = anchorBounds.left.coerceIn(sideMarginPx, maxX)
        val aboveY = anchorBounds.top - popupContentSize.height - gapPx
        val belowY = anchorBounds.bottom + gapPx
        val y = if (aboveY >= topMarginPx || anchorBounds.top >= windowSize.height - anchorBounds.bottom) {
            aboveY.coerceAtLeast(topMarginPx)
        } else {
            belowY.coerceAtMost((windowSize.height - popupContentSize.height - topMarginPx).coerceAtLeast(topMarginPx))
        }
        return IntOffset(x, y)
    }
}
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

// Scale only the artwork, not the hit box. The supplied WebPs have different transparent margins.
@Composable
internal fun MetalPlate(drawable: Int, modifier: Modifier, illuminated: Boolean = false) {
    val painter = painterResource(drawable)
    val (horizontalInset, verticalInset) = when (drawable) {
        R.drawable.cockpit_idle_wide -> 21f to 24f
        R.drawable.cockpit_key_on, R.drawable.cockpit_key_on_wide -> 14f to 12f
        R.drawable.cockpit_mute -> 16f to 8f
        else -> 21f to 21f
    }
    Image(
        painter, contentDescription = null,
        modifier = modifier.graphicsLayer {
            val image = painter.intrinsicSize
            scaleX = image.width / (image.width - 2 * horizontalInset)
            scaleY = image.height / (image.height - 2 * verticalInset)
        },
        contentScale = ContentScale.FillBounds,
        colorFilter = if (illuminated) illuminatedKey else null,
    )
}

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
    PresetAndVolumeCard(state.toPresetAndTuningSlice(), actions, modifier, mode = state.selectedMode)
}

@Composable
fun PresetAndVolumeCard(
    presetSlice: PresetAndTuningSlice,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
    keyHeight: Dp = CockpitSpacing.thumbTargetMin,
    mode: RideMode = RideMode.GPS_RIDE,
    headingHeight: Dp = 32.dp,
    rowGap: Dp = CockpitSpacing.md,
) {
    LocalCockpitRecompositionObserver.current?.invoke("PresetAndVolumeCard")
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(rowGap),
    ) {
        Column {
            MainControlHeading("배기음 프리셋", headingHeight)
            PresetSelector(
                presetSlice.activePreset, ExhaustPreset.entries, actions.onSelectPreset, keyHeight,
                id = "preset", label = "사운드 프리셋",
            ) {
                KeycapLabel(it.toKoreanTitle(), it.toKoreanCaption(), DashboardTestTags.presetCardTag(it), it.badge())
            }
        }
        Column {
            MainControlHeading("주행 모드", headingHeight)
            PresetSelector(
                mode, RideMode.entries, actions.onSelectMode, keyHeight,
                id = "mode", label = "주행 모드",
                mode = mode,
            ) {
                when (it) {
                    RideMode.GPS_RIDE -> KeycapLabel("GPS 실주행", "GPS", DashboardTestTags.MODE_GPS_BUTTON, "GPS")
                    RideMode.SIMULATOR -> KeycapLabel("시뮬레이터", "계기판 조작", DashboardTestTags.MODE_SIMULATOR_BUTTON, "SIM")
                }
            }
        }
        Column {
            MainControlHeading("출력 볼륨", headingHeight)
            VolumeAndMuteRowCard(presetSlice, actions, keyHeight = keyHeight)
        }
    }
}

@Composable
internal fun MainControlHeading(label: String, height: Dp) {
    Row(
        Modifier.fillMaxWidth().height(height).padding(start = CockpitSpacing.xs, bottom = if (height >= 32.dp) 8.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap().copy(lineHeight = 1.35.em),
            softWrap = false,
            color = CockpitColors.TextSecondary, maxLines = 1, autoSize = TextAutoSize.StepBased(8.sp, 14.sp),
        )
        HorizontalDivider(Modifier.weight(1f), thickness = 1.dp, color = LocalCockpitExtendedColors.current.hudReticle)
    }
}

private data class KeycapLabel(val title: String, val caption: String, val testTag: String, val badge: String)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun <T> PresetSelector(
    active: T,
    choices: List<T>,
    onSelect: (T) -> Unit,
    keyHeight: Dp,
    id: String,
    label: String,
    mode: RideMode? = null,
    describe: (T) -> KeycapLabel,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val extended = LocalCockpitExtendedColors.current
    val density = LocalDensity.current
    val positionProvider = remember(density) {
        with(density) {
            UpwardMenuPositionProvider(
                gapPx = 6.dp.roundToPx(),
                topMarginPx = 12.dp.roundToPx(),
                sideMarginPx = 8.dp.roundToPx(),
            )
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val selectorWidth = maxWidth
        val activeTitle = describe(active).title
        PresetKeycap(
            title = activeTitle,
            mode = mode,
            modifier = Modifier
                .testTag("${id}_selector")
                .semantics {
                    contentDescription = "$label, $activeTitle"
                    stateDescription = if (expanded) "펼쳐짐" else "접힘"
                }
                .clickable(role = Role.Button) { expanded = !expanded },
            selector = true,
            expanded = expanded,
            keyHeight = keyHeight,
            slotIconTag = "${id}_slot_icon",
        )
        if (expanded) {
            val scrollState = rememberScrollState()
            val scrollable = choices.size > 4
            Popup(
                popupPositionProvider = positionProvider,
                onDismissRequest = { expanded = false },
                properties = PopupProperties(focusable = true),
            ) {
                Surface(
                    modifier = Modifier.width(selectorWidth),
                    shape = CockpitShapes.cutCard,
                    color = colors.surface,
                    border = BorderStroke(CockpitSpacing.hairline, extended.accent.copy(alpha = 0.48f)),
                    shadowElevation = 12.dp,
                ) {
                    Box(Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (scrollable) Modifier.heightIn(max = PRESET_MENU_MAX_HEIGHT) else Modifier)
                                .verticalScroll(scrollState)
                                .padding(
                                    start = CockpitSpacing.sm,
                                    end = if (scrollable) 14.dp else CockpitSpacing.sm,
                                    top = 6.dp,
                                    bottom = 6.dp,
                                )
                                .semantics { testTagsAsResourceId = true }
                                .testTag("${id}_menu")
                                .selectableGroup(),
                            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                        ) {
                            choices.forEach { preset ->
                                val isActive = preset == active
                                val item = describe(preset)
                                PresetKeycap(
                                    title = item.title,
                                    tag = item.badge,
                                    modifier = Modifier
                                        .testTag(item.testTag)
                                        .semantics {
                                            contentDescription = "${item.title}, ${item.caption}"
                                        }
                                        .selectable(selected = isActive, role = Role.RadioButton) {
                                            if (expanded) {
                                                expanded = false
                                                onSelect(preset)
                                            }
                                        },
                                    selected = isActive,
                                    keyHeight = CockpitSpacing.thumbTargetMin,
                                )
                            }
                        }
                        if (scrollable && scrollState.canScrollBackward) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .height(16.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(colors.surface.copy(alpha = 0.92f), Color.Transparent),
                                        ),
                                    ),
                            )
                        }
                        if (scrollable && scrollState.canScrollForward) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(24.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(Color.Transparent, colors.surface.copy(alpha = 0.95f)),
                                        ),
                                    ),
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                Canvas(Modifier.padding(bottom = 4.dp).size(12.dp, 6.dp)) {
                                    drawPath(
                                        Path().apply {
                                            moveTo(0f, 0f)
                                            lineTo(center.x, size.height)
                                            lineTo(size.width, 0f)
                                        },
                                        color = extended.accent.copy(alpha = 0.85f),
                                        style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                                    )
                                }
                            }
                        }
                        if (scrollable && scrollState.maxValue > 0) {
                            Canvas(
                                modifier = Modifier
                                    .matchParentSize()
                                    .padding(vertical = 8.dp),
                            ) {
                                val trackX = size.width - 5.dp.toPx()
                                val trackWidth = 2.5.dp.toPx()
                                val trackHeight = size.height
                                val totalContent = trackHeight + scrollState.maxValue.toFloat()
                                val thumbHeight = (trackHeight * (trackHeight / totalContent)).coerceIn(24.dp.toPx(), trackHeight)
                                val thumbY = if (scrollState.maxValue > 0) {
                                    (trackHeight - thumbHeight) * (scrollState.value.toFloat() / scrollState.maxValue.toFloat())
                                } else 0f
                                drawRoundRect(
                                    color = MainInstruments.steel.copy(alpha = 0.30f),
                                    topLeft = Offset(trackX - trackWidth / 2f, 0f),
                                    size = Size(trackWidth, trackHeight),
                                    cornerRadius = CornerRadius(trackWidth),
                                )
                                drawRoundRect(
                                    color = extended.accent.copy(alpha = 0.78f),
                                    topLeft = Offset(trackX - trackWidth / 2f, thumbY),
                                    size = Size(trackWidth, thumbHeight),
                                    cornerRadius = CornerRadius(trackWidth),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun ExhaustPreset.badge() = when (this) {
    ExhaustPreset.SF_EV_TURBINE -> "TURBINE"
    ExhaustPreset.SF_HYPER_ION -> "ION"
    ExhaustPreset.SF_CYBER_PULSE -> "PULSE"
    ExhaustPreset.SF_ORBITAL_WARP -> "WARP"
    ExhaustPreset.SF_MECHA_SERVO -> "SERVO"
    ExhaustPreset.SF_STEALTH_GLIDE -> "GLIDE"
    ExhaustPreset.SF_HEAVY_GLIDER -> "HEAVY"
}

@Composable
private fun PresetKeycap(
    title: String,
    modifier: Modifier,
    tag: String = "",
    mode: RideMode? = null,
    selector: Boolean = false,
    expanded: Boolean = false,
    selected: Boolean = false,
    keyHeight: Dp = CockpitSpacing.thumbTargetMin,
    slotIconTag: String? = null,
) {
    val led = CockpitNightOledColorScheme.primary
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxWidth().height(keyHeight),
        contentAlignment = Alignment.Center,
    ) {
        MetalPlate(
            if (selector || selected) R.drawable.cockpit_key_on_wide else R.drawable.cockpit_metal_card_bg_wide,
            Modifier.matchParentSize(), illuminated = selected,
        )
        if (selector) {
            BoxWithConstraints(Modifier.matchParentSize()) {
                val iconSize = if (keyHeight <= 52.dp) 22.dp else CockpitSpacing.xl
                val chevronWidth = 14.dp
                val chevronHeight = 7.dp
                Canvas(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = maxWidth * KEY_LEFT_SLOT_CENTER_FRACTION - iconSize / 2)
                        .size(iconSize)
                        .then(if (slotIconTag != null) Modifier.testTag(slotIconTag) else Modifier),
                ) {
                    val stroke = 2.dp.toPx()
                    val radius = size.minDimension * 0.36f
                    when (mode) {
                        RideMode.GPS_RIDE -> {
                            drawCircle(led, radius, style = Stroke(stroke))
                            drawCircle(led, stroke)
                            repeat(4) {
                                rotate(90f * it) {
                                    drawLine(led, Offset(center.x, 0f), Offset(center.x, size.height * 0.24f), stroke)
                                }
                            }
                        }
                        RideMode.SIMULATOR -> {
                            drawArc(led, GAUGE_START_ANGLE, GAUGE_SWEEP_ANGLE, false,
                                center - Offset(radius, radius), Size(radius * 2, radius * 2), style = Stroke(stroke))
                            drawLine(led, center, center + Offset(radius, -radius) * 0.55f, stroke, StrokeCap.Round)
                            drawCircle(led, stroke)
                        }
                        null -> repeat(5) { i ->
                            val x = center.x + (i - 2) * size.width / 5f
                            val half = size.height * when (i) { 2 -> 0.4f; 1, 3 -> 0.22f; else -> 0.09f }
                            drawLine(led, Offset(x, center.y - half), Offset(x, center.y + half), stroke, StrokeCap.Round)
                        }
                    }
                }
                Text(
                    text = title,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(horizontal = maxWidth * KEY_SELECTOR_TITLE_INSET_FRACTION),
                    color = colors.onSurface,
                    style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap().copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center,
                    autoSize = TextAutoSize.StepBased(10.sp, 18.sp),
                    softWrap = false,
                    maxLines = 1,
                )
                Canvas(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = maxWidth * KEY_RIGHT_CHEVRON_CENTER_FRACTION - chevronWidth / 2)
                        .size(chevronWidth, chevronHeight),
                ) {
                    rotate(if (expanded) 180f else 0f) {
                        drawPath(
                            Path().apply { moveTo(0f, 0f); lineTo(center.x, size.height); lineTo(size.width, 0f) },
                            CockpitColors.TextPrimary, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round),
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(MENU_KEY_CONTENT_FRACTION),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    color = colors.onSurface,
                    style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap().copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Start,
                    autoSize = TextAutoSize.StepBased(10.sp, 16.sp),
                    softWrap = false,
                    maxLines = 1,
                )
                Text(
                    text = tag,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) led else colors.onSurfaceVariant,
                    softWrap = false, autoSize = TextAutoSize.StepBased(8.sp, 11.sp),
                    maxLines = 1,
                )
            }
        }
    }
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
    keyHeight: Dp = CockpitSpacing.thumbTargetMin,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val motionOverride = LocalCockpitReducedMotionOverride.current
    val reducedMotion = remember(context, motionOverride) {
        isReducedMotionEnabled(
            animatorDurationScale = readAnimatorDurationScale(context),
            isRobolectricRuntime = false,
            override = motionOverride,
        )
    }
    val volume = presetSlice.activeVolume.coerceIn(0f, 1f)
    val muted = presetSlice.isUserMuted
    val targetFill = resolveVolumeLevelColor(volume, muted, colors.onSurfaceVariant)
    val animatedFill by animateColorAsState(
        targetValue = targetFill,
        animationSpec = if (reducedMotion || muted) snap() else tween(durationMillis = 220),
        label = "volumeLevelColor",
    )
    val fill = if (muted) colors.onSurfaceVariant else animatedFill
    val glowAlpha = resolveVolumeGlowAlpha(volume, muted)
    val percentColor = if (muted) {
        colors.onSurfaceVariant
    } else {
        lerp(CockpitColors.TextPrimary, fill, 0.42f)
    }
    Row(
        modifier.fillMaxWidth().height(keyHeight).testTag(DashboardTestTags.VOLUME_MUTE_ROW),
        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(if (keyHeight > CockpitSpacing.thumbTargetMin) 76.dp else 68.dp, keyHeight)
                .testTag(DashboardTestTags.MUTE_BUTTON)
                .semantics { contentDescription = if (muted) "음소거 해제" else "음소거" }
                .clickable(role = Role.Button, onClick = actions.onToggleMute),
            contentAlignment = Alignment.Center,
        ) {
            MetalPlate(R.drawable.cockpit_mute, Modifier.matchParentSize())
            SpeakerIcon(muted)
        }
        Box(Modifier.weight(1f).height(keyHeight), contentAlignment = Alignment.Center) {
            MetalPlate(R.drawable.cockpit_metal_card_bg_wide, Modifier.matchParentSize())
            Row(
                Modifier.fillMaxWidth().padding(horizontal = CockpitSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VolumeRail(volume, actions.onVolumeChange, fill, glowAlpha, muted, Modifier.weight(1f))
                Text(
                    text = "${(volume * 100f).roundToInt()}%",
                    modifier = Modifier.width(CockpitSpacing.thumbTargetMin).testTag(DashboardTestTags.VOLUME_PERCENT_TEXT),
                    style = MaterialTheme.typography.titleMedium.withTabularNumerals().copy(
                        fontWeight = FontWeight.Bold,
                        shadow = if (!muted && volume >= 0.55f) {
                            Shadow(fill.copy(alpha = glowAlpha * 0.65f), Offset.Zero, 10f)
                        } else null,
                    ),
                    color = percentColor,
                    autoSize = TextAutoSize.StepBased(10.sp, 17.sp),
                    softWrap = false,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun VolumeRail(
    volume: Float,
    onChange: (Float) -> Unit,
    fill: Color,
    glowAlpha: Float,
    muted: Boolean,
    modifier: Modifier,
) {
    val rail = MainInstruments.steel
    val pointer = if (muted) MainInstruments.steel else lerp(fill, Color.White, 0.25f)
    Box(modifier, contentAlignment = Alignment.Center) {
        val sliderState = remember { SliderState(value = volume) }
        sliderState.value = volume
        Slider(
            state = sliderState, onValueChange = onChange,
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
                    val top = Offset(0f, center.y - 3 * unit)
                    val filledWidth = size.width * volume
                    drawRoundRect(rail.copy(alpha = 0.65f), top, Size(size.width, 6 * unit), CornerRadius(unit))
                    if (filledWidth > 0.5f) {
                        if (!muted && glowAlpha > 0f) {
                            drawRoundRect(
                                color = fill.copy(alpha = glowAlpha * 0.34f),
                                topLeft = Offset(0f, center.y - 6 * unit),
                                size = Size(filledWidth, 12 * unit),
                                cornerRadius = CornerRadius(4 * unit),
                            )
                            drawRoundRect(
                                color = fill.copy(alpha = glowAlpha * 0.48f),
                                topLeft = Offset(0f, center.y - 4.2f * unit),
                                size = Size(filledWidth, 8.4f * unit),
                                cornerRadius = CornerRadius(2.5f * unit),
                            )
                        }
                        val fillBrush = if (muted) {
                            Brush.horizontalGradient(listOf(fill, fill), startX = 0f, endX = filledWidth)
                        } else {
                            Brush.horizontalGradient(
                                colors = listOf(lerp(VolumeLowCyan, fill, 0.35f), fill),
                                startX = 0f,
                                endX = filledWidth,
                            )
                        }
                        drawRoundRect(fillBrush, top, Size(filledWidth, 6 * unit), CornerRadius(unit))
                    }
                }
            },
        )
    }
}

@Composable
internal fun AudioAndColorSettings(slice: PresetAndTuningSlice, actions: DashboardActions) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val mode = when (slice.activeVolumeMode) {
        VolumeMode.DAY -> "주간"
        VolumeMode.NIGHT -> "야간(-5dB)"
    }
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm)) {
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("audio_color_summary")
                .clip(CockpitShapes.cutCard)
                .semantics { stateDescription = if (expanded) "펼쳐짐" else "접힘" }
                .clickable(role = Role.Button) { expanded = !expanded },
            shape = CockpitShapes.cutCard,
            color = colors.surface,
            border = BorderStroke(CockpitSpacing.hairline, colors.outlineVariant),
        ) {
            Column(
                Modifier.padding(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SettingsHeading("오디오 · 컬러") {
                    Text(if (expanded) "접기" else "펼치기", style = MaterialTheme.typography.labelMedium.withKoreanPhraseWrap(),
                        color = CockpitColors.TextSecondary)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("볼륨 모드", style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap())
                    Text(mode, style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(), color = MainInstruments.output)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("강조색", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap())
                    Box(Modifier.size(12.dp).background(colors.primary, CockpitShapes.pill))
                    Text(slice.accentPreset.toKoreanLabel(), style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap())
                }
            }
        }
        if (expanded) SecondaryAudioAndStyleCard(slice, actions)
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
                .padding(horizontal = CockpitSpacing.md, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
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
    Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm)) {
        SettingsHeading("오디오 조정")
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
        SettingsHeading("고속 감쇠 커브")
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
    Column(
        modifier = Modifier.fillMaxWidth().testTag(DashboardTestTags.ACCENT_COLOR_SELECTOR).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
    ) {
        SettingsHeading("강조 컬러", detail = presetSlice.accentPreset.toKoreanLabel())
        Text(
            text = "정지 안내와 피크 표시의 색은 바뀌지 않습니다.",
            style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
            color = colors.onSurfaceVariant,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = CockpitSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            CockpitAccentPreset.entries.forEach { preset ->
                AccentSwatch(
                    preset = preset,
                    accent = resolveCockpitAccent(preset),
                    isSelected = presetSlice.accentPreset == preset,
                    onClick = { actions.onSelectAccentPreset(preset) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private fun CockpitAccentPreset.toKoreanLabel(): String = when (this) {
    CockpitAccentPreset.NEON_GREEN -> "일렉트릭 그린"
    CockpitAccentPreset.CYBER_BLUE -> "사이버 블루"
    CockpitAccentPreset.AMBER_ORANGE -> "앰버 오렌지"
    CockpitAccentPreset.CRIMSON_RED -> "크림슨 레드"
}

@Composable
private fun AccentSwatch(
    preset: CockpitAccentPreset,
    accent: ResolvedCockpitAccent,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = preset.toKoreanLabel()
    val colors = MaterialTheme.colorScheme
    val shape = CockpitShapes.control
    val borderWidth = if (isSelected) 2.dp else CockpitSpacing.hairline
    val borderColor = if (isSelected) accent.accent else colors.outlineVariant
    Box(
        modifier = modifier
            .heightIn(min = 52.dp)
            .sizeIn(minWidth = CockpitSpacing.controlTargetMin, minHeight = CockpitSpacing.controlTargetMin)
            .clip(shape)
            .semantics {
                contentDescription = label
                selected = isSelected
            }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .testTag(DashboardTestTags.accentSwatchTag(preset))
            .border(borderWidth, borderColor, shape)
            .padding(CockpitSpacing.xs)
            .background(accent.accent, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (isSelected) {
            Canvas(modifier = Modifier.size(18.dp)) {
                val check = Path().apply {
                    moveTo(size.width * 0.16f, size.height * 0.52f)
                    lineTo(size.width * 0.42f, size.height * 0.78f)
                    lineTo(size.width * 0.86f, size.height * 0.24f)
                }
                drawPath(
                    path = check,
                    color = accent.onAccent,
                    style = Stroke(
                        width = 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }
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
    SettingsKey(
        label = label,
        onClick = onClick,
        modifier = if (testTag == null) modifier else modifier.testTag(testTag),
        selected = selected,
    )
}
