package com.evexhaust.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.evexhaust.android.R

@Composable
internal fun SettingsGear(onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = LocalCockpitExtendedColors.current.accent
    val context = LocalContext.current
    val motionOverride = LocalCockpitReducedMotionOverride.current
    val reducedMotion = remember(context, motionOverride) {
        isReducedMotionEnabled(
            animatorDurationScale = readAnimatorDurationScale(context),
            isRobolectricRuntime = false,
            override = motionOverride,
        )
    }
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val bounce = spring<Float>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) 0.90f else 1f,
        animationSpec = if (reducedMotion) snap() else bounce,
        label = "settingsGearScale",
    )
    val rotation by animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) 24f else 0f,
        animationSpec = if (reducedMotion) snap() else bounce,
        label = "settingsGearRotation",
    )
    val highlight by animateColorAsState(
        targetValue = if (isPressed) accent else accent.copy(alpha = 0f),
        animationSpec = if (reducedMotion) snap() else spring(stiffness = Spring.StiffnessMedium),
        label = "settingsGearHighlight",
    )
    IconButton(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        interactionSource = interactionSource,
        modifier = Modifier.size(48.dp).testTag(DashboardTestTags.SETTINGS_BUTTON)
            .semantics { contentDescription = "설정" }
            .drawBehind {
                val stroke = CockpitSpacing.hairline.toPx()
                drawCircle(highlight, alpha = 0.14f)
                drawCircle(highlight, radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
            },
    ) {
        Canvas(Modifier.size(26.dp).graphicsLayer {
            scaleX = scale
            scaleY = scale
            rotationZ = rotation
        }) {
            val u = size.width / 26f
            drawCircle(ink, 8.5f * u, style = Stroke(3f * u))
            drawCircle(ink, 3f * u, style = Stroke(2f * u))
            repeat(8) {
                rotate(22.5f + it * 45f) {
                    drawLine(ink, Offset(center.x, 4f * u), Offset(center.x, 2f * u), 4f * u, StrokeCap.Square)
                }
            }
        }
    }
}

@Composable
internal fun GaugeControls(
    slice: PresetAndTuningSlice,
    actions: DashboardActions,
    keyHeight: Dp,
) {
    val observer = LocalCockpitRecompositionObserver.current
    SideEffect { observer?.invoke("GaugeControls") }
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.IDLE_ENGINE_ROW),
    ) {
        val stacked = maxWidth < 296.dp
        val compact = maxWidth < 360.dp
        if (stacked) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CockpitTogglePlate(
                        label = "정차 배기음",
                        checked = slice.idleEngineSoundEnabled,
                        testTag = DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH,
                        onCheckedChange = actions.onToggleIdleEngineSound,
                        modifier = Modifier.weight(1f),
                        height = keyHeight,
                        compact = true,
                        stackedPill = true,
                        animLabelPrefix = "idle",
                    )
                    CockpitTogglePlate(
                        label = "기어 변속",
                        checked = slice.virtualShiftEnabled,
                        testTag = DashboardTestTags.MAIN_VIRTUAL_SHIFT_SWITCH,
                        onCheckedChange = actions.onVirtualShiftEnabledChange,
                        modifier = Modifier.weight(1f),
                        height = keyHeight,
                        compact = true,
                        stackedPill = true,
                        animLabelPrefix = "shift",
                    )
                }
                CockpitTogglePlate(
                    label = "스로틀",
                    semanticLabel = "스로틀 반응",
                    checked = slice.throttleResponseEnabled,
                    testTag = DashboardTestTags.MAIN_THROTTLE_RESPONSE_SWITCH,
                    onCheckedChange = actions.onThrottleResponseEnabledChange,
                    modifier = Modifier.fillMaxWidth(),
                    height = keyHeight,
                    compact = false,
                    stackedPill = false,
                    animLabelPrefix = "throttle",
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CockpitTogglePlate(
                    label = "정차 배기음",
                    checked = slice.idleEngineSoundEnabled,
                    testTag = DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH,
                    onCheckedChange = actions.onToggleIdleEngineSound,
                    modifier = Modifier.weight(1f),
                    height = keyHeight,
                    compact = compact,
                    stackedPill = true,
                    animLabelPrefix = "idle",
                )
                CockpitTogglePlate(
                    label = "기어 변속",
                    checked = slice.virtualShiftEnabled,
                    testTag = DashboardTestTags.MAIN_VIRTUAL_SHIFT_SWITCH,
                    onCheckedChange = actions.onVirtualShiftEnabledChange,
                    modifier = Modifier.weight(1f),
                    height = keyHeight,
                    compact = compact,
                    stackedPill = true,
                    animLabelPrefix = "shift",
                )
                CockpitTogglePlate(
                    label = "스로틀",
                    semanticLabel = "스로틀 반응",
                    checked = slice.throttleResponseEnabled,
                    testTag = DashboardTestTags.MAIN_THROTTLE_RESPONSE_SWITCH,
                    onCheckedChange = actions.onThrottleResponseEnabledChange,
                    modifier = Modifier.weight(1f),
                    height = keyHeight,
                    compact = compact,
                    stackedPill = true,
                    animLabelPrefix = "throttle",
                )
            }
        }
    }
}

@Composable
internal fun CockpitTogglePlate(
    label: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = CockpitSpacing.controlTargetMin,
    compact: Boolean = false,
    stackedPill: Boolean = false,
    semanticLabel: String = label,
    animLabelPrefix: String = testTag,
) {
    val extended = LocalCockpitExtendedColors.current
    val context = LocalContext.current
    val motionOverride = LocalCockpitReducedMotionOverride.current
    val reducedMotion = remember(context, motionOverride) {
        isReducedMotionEnabled(
            animatorDurationScale = readAnimatorDurationScale(context),
            isRobolectricRuntime = false,
            override = motionOverride,
        )
    }
    val accent = extended.accent
    val animDuration = if (reducedMotion) 0 else 220
    val borderColor by animateColorAsState(
        targetValue = if (checked) accent.copy(alpha = 0.78f) else MainInstruments.steel.copy(alpha = 0.35f),
        animationSpec = tween(animDuration),
        label = "${animLabelPrefix}BorderColor",
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) accent.copy(alpha = 0.90f) else Color(0xFF0A111A),
        animationSpec = tween(animDuration),
        label = "${animLabelPrefix}TrackColor",
    )
    val dotColor by animateColorAsState(
        targetValue = if (checked) accent else MainInstruments.steel,
        animationSpec = tween(animDuration),
        label = "${animLabelPrefix}DotColor",
    )
    val labelColor by animateColorAsState(
        targetValue = if (checked) CockpitColors.TextPrimary else Color(0xFFB4C4D4),
        animationSpec = tween(animDuration),
        label = "${animLabelPrefix}LabelColor",
    )
    val stateColor by animateColorAsState(
        targetValue = if (checked) extended.onAccent else Color(0xFF9AB0C0),
        animationSpec = tween(animDuration),
        label = "${animLabelPrefix}StateColor",
    )
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val labelBase = when {
        stackedPill && compact -> 11.4f
        stackedPill -> 12.2f
        compact -> 13.0f
        else -> 14.0f
    }
    val labelMin = if (stackedPill) 7.5f else 9.5f
    val labelSp = (labelBase / fontScale).coerceIn(labelMin, labelBase).sp
    val stateBase = when {
        stackedPill && checked -> 8.5f
        stackedPill -> 8.0f
        checked -> 9.0f
        else -> 8.5f
    }
    val stateSp = (stateBase / fontScale).coerceIn(6.5f, stateBase).sp
    val haptic = LocalHapticFeedback.current
    Box(
        modifier
            .height(height),
    ) {
        val toggleModifier = Modifier
            .matchParentSize()
            .testTag(testTag)
            .semantics { contentDescription = semanticLabel }
            .toggleable(value = checked, role = Role.Switch) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onCheckedChange(it)
            }
        MetalPlate(R.drawable.cockpit_idle_wide, Modifier.matchParentSize(), illuminated = checked)
        Box(
            Modifier
                .matchParentSize()
                .clip(CockpitShapes.control)
                .background(
                    if (checked) {
                        Brush.horizontalGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.16f),
                                accent.copy(alpha = 0.06f),
                                accent.copy(alpha = 0.18f),
                            ),
                        )
                    } else {
                        Brush.horizontalGradient(
                            colors = listOf(Color(0x45060B12), Color(0x35060B12)),
                        )
                    },
                )
                .border(
                    width = if (checked) 1.25.dp else CockpitSpacing.hairline,
                    color = borderColor,
                    shape = CockpitShapes.control,
                ),
        )
        if (stackedPill) {
            val pillHeight = if (height >= 52.dp) 19.dp else 17.dp
            val pillWidth = if (compact) 46.dp else 50.dp
            val knobSize = if (height >= 52.dp) 13.dp else 11.dp
            Column(
                toggleModifier.padding(
                    horizontal = if (compact) 5.dp else 7.dp,
                    vertical = if (height >= 52.dp) 3.dp else 2.dp,
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (height >= 52.dp) 3.dp else 2.dp, Alignment.CenterVertically),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToggleLedIndicator(checked = checked, accent = accent, dotColor = dotColor, haloSize = 10.dp, coreSize = 6.dp)
                    Text(
                        text = remember(label) { AnnotatedString(label) },
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap().copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = labelSp,
                            lineHeight = 1.25.em,
                        ),
                        color = labelColor,
                        maxLines = 1,
                        softWrap = true,
                    )
                }
                ToggleSwitchPill(
                    checked = checked,
                    accent = accent,
                    onAccent = extended.onAccent,
                    trackColor = trackColor,
                    stateColor = stateColor,
                    stateSp = stateSp,
                    pillWidth = pillWidth,
                    pillHeight = pillHeight,
                    knobSize = knobSize,
                )
            }
        } else {
            Row(
                toggleModifier.padding(horizontal = if (compact) 9.dp else 11.dp),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToggleLedIndicator(
                    checked = checked,
                    accent = accent,
                    dotColor = dotColor,
                    haloSize = if (compact) 11.dp else 13.dp,
                    coreSize = if (compact) 7.dp else 8.dp,
                )
                Text(
                    text = label,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap().copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = labelSp,
                        lineHeight = 1.25.em,
                    ),
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false,
                )
                ToggleSwitchPill(
                    checked = checked,
                    accent = accent,
                    onAccent = extended.onAccent,
                    trackColor = trackColor,
                    stateColor = stateColor,
                    stateSp = stateSp,
                    pillWidth = if (compact) 46.dp else 50.dp,
                    pillHeight = 22.dp,
                    knobSize = 15.dp,
                )
            }
        }
    }
}

@Composable
private fun ToggleLedIndicator(
    checked: Boolean,
    accent: Color,
    dotColor: Color,
    haloSize: Dp,
    coreSize: Dp,
) {
    Box(
        modifier = Modifier
            .size(haloSize)
            .drawBehind {
                if (checked) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = 0.65f), Color.Transparent),
                            center = center,
                            radius = size.minDimension * 0.78f,
                        ),
                        radius = size.minDimension * 0.78f,
                        center = center,
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Spacer(Modifier.size(coreSize).background(dotColor, CircleShape))
    }
}

@Composable
private fun ToggleSwitchPill(
    checked: Boolean,
    accent: Color,
    onAccent: Color,
    trackColor: Color,
    stateColor: Color,
    stateSp: androidx.compose.ui.unit.TextUnit,
    pillWidth: Dp,
    pillHeight: Dp,
    knobSize: Dp,
) {
    Box(
        Modifier
            .size(pillWidth, pillHeight)
            .background(trackColor, CockpitShapes.pill)
            .border(
                width = if (checked) 1.2.dp else CockpitSpacing.hairline,
                color = if (checked) accent else MainInstruments.steel,
                shape = CockpitShapes.pill,
            )
            .padding(horizontal = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (checked) {
                Text(
                    text = "ON",
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = stateSp,
                        lineHeight = 1.1.em,
                    ),
                    color = stateColor,
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(
                    Modifier
                        .size(knobSize)
                        .background(onAccent, CircleShape),
                )
            } else {
                Spacer(
                    Modifier
                        .size(knobSize)
                        .background(Color(0xFF9AB0C0), CircleShape),
                )
                Text(
                    text = "OFF",
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = stateSp,
                        lineHeight = 1.1.em,
                    ),
                    color = stateColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
