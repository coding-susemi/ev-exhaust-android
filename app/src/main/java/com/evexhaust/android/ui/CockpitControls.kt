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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
    val enabled = slice.idleEngineSoundEnabled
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
        targetValue = if (enabled) accent.copy(alpha = 0.78f) else MainInstruments.steel.copy(alpha = 0.35f),
        animationSpec = tween(animDuration),
        label = "idleBorderColor",
    )
    val trackColor by animateColorAsState(
        targetValue = if (enabled) accent.copy(alpha = 0.90f) else Color(0xFF0A111A),
        animationSpec = tween(animDuration),
        label = "idleTrackColor",
    )
    val dotColor by animateColorAsState(
        targetValue = if (enabled) accent else MainInstruments.steel,
        animationSpec = tween(animDuration),
        label = "idleDotColor",
    )
    val labelColor by animateColorAsState(
        targetValue = if (enabled) CockpitColors.TextPrimary else Color(0xFFB4C4D4),
        animationSpec = tween(animDuration),
        label = "idleLabelColor",
    )
    val stateColor by animateColorAsState(
        targetValue = if (enabled) accent else MainInstruments.steel,
        animationSpec = tween(animDuration),
        label = "idleStateColor",
    )
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(keyHeight)
            .testTag(DashboardTestTags.IDLE_ENGINE_ROW),
    ) {
        MetalPlate(R.drawable.cockpit_idle_wide, Modifier.matchParentSize(), illuminated = enabled)
        Box(
            Modifier
                .matchParentSize()
                .clip(CockpitShapes.control)
                .background(
                    if (enabled) {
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
                    width = if (enabled) 1.25.dp else CockpitSpacing.hairline,
                    color = borderColor,
                    shape = CockpitShapes.control,
                ),
        )
        Row(
            Modifier
                .matchParentSize()
                .testTag(DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH)
                .semantics { contentDescription = "정차 배기음" }
                .toggleable(value = enabled, role = Role.Switch) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    actions.onToggleIdleEngineSound(it)
                }
                .padding(horizontal = CockpitSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .drawBehind {
                        if (enabled) {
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
                Spacer(Modifier.size(9.dp).background(dotColor, CircleShape))
            }
            Text(
                text = "정차 배기음",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap().copy(
                    fontWeight = FontWeight.Bold,
                ),
                color = labelColor,
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(10.sp, 16.sp),
            )
            Box(
                Modifier
                    .size(44.dp, 22.dp)
                    .background(trackColor, CockpitShapes.pill)
                    .border(
                        width = if (enabled) 1.2.dp else CockpitSpacing.hairline,
                        color = if (enabled) accent else MainInstruments.steel,
                        shape = CockpitShapes.pill,
                    )
                    .padding(3.dp),
                contentAlignment = if (enabled) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Spacer(
                    Modifier
                        .size(16.dp)
                        .background(if (enabled) extended.onAccent else Color(0xFF9AB0C0), CircleShape),
                )
            }
            Text(
                text = if (enabled) "ON" else "OFF",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    shadow = if (enabled) Shadow(accent.copy(alpha = 0.55f), Offset.Zero, 10f) else null,
                ),
                color = stateColor,
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(10.sp, 14.sp),
            )
        }
    }
}
