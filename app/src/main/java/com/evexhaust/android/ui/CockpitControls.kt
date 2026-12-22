package com.evexhaust.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val bounce = spring<Float>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.90f else 1f,
        animationSpec = bounce,
        label = "settingsGearScale",
    )
    val rotation by animateFloatAsState(
        targetValue = if (isPressed) 24f else 0f,
        animationSpec = bounce,
        label = "settingsGearRotation",
    )
    val highlight by animateColorAsState(
        targetValue = if (isPressed) accent else accent.copy(alpha = 0f),
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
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
    telemetryState: State<CockpitTelemetrySlice>,
    keyHeight: Dp,
) {
    val observer = LocalCockpitRecompositionObserver.current
    SideEffect { observer?.invoke("GaugeControls") }
    val enabled = slice.idleEngineSoundEnabled
    val colors = MaterialTheme.colorScheme
    val ink = if (enabled) colors.primary else MainInstruments.steel
    val haptic = LocalHapticFeedback.current
    Box(Modifier.fillMaxWidth().height(keyHeight).testTag(DashboardTestTags.IDLE_ENGINE_ROW)) {
        MetalPlate(R.drawable.cockpit_idle_wide, Modifier.matchParentSize())
        Row(Modifier.matchParentSize(), verticalAlignment = Alignment.CenterVertically) {
            IgnitionStatus(telemetryState, Modifier.weight(1f))
            Spacer(Modifier.size(CockpitSpacing.hairline, CockpitSpacing.xl).background(MainInstruments.steel))
            Row(
                Modifier.weight(1f).height(keyHeight)
                    .testTag(DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH)
                    .semantics { contentDescription = "정차 아이들" }
                    .toggleable(value = enabled, role = Role.Switch) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        actions.onToggleIdleEngineSound(it)
                    }
                    .padding(horizontal = CockpitSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "IDLE", Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.labelLarge, color = CockpitColors.TextPrimary,
                    maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(9.sp, 15.sp),
                )
                Box(
                    Modifier.size(42.dp, 20.dp).background(if (enabled) ink else colors.surfaceContainerHighest, CockpitShapes.pill)
                        .border(CockpitSpacing.hairline, ink, CockpitShapes.pill).padding(3.dp),
                    contentAlignment = if (enabled) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Spacer(Modifier.size(14.dp).background(if (enabled) colors.onPrimary else CockpitColors.TextPrimary, CircleShape))
                }
                Text(
                    if (enabled) "ON" else "OFF", Modifier.weight(0.8f, fill = false),
                    style = MaterialTheme.typography.labelLarge, color = CockpitColors.TextPrimary,
                    fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                    autoSize = TextAutoSize.StepBased(9.sp, 14.sp),
                )
            }
        }
    }
}

// Only this readout subscribes to the fast state; IDLE is a separate, latched preference.
@Composable
private fun IgnitionStatus(telemetryState: State<CockpitTelemetrySlice>, modifier: Modifier) {
    val telemetry = telemetryState.value
    Row(
        modifier.padding(horizontal = CockpitSpacing.lg),
        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.md, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(
            Modifier.size(10.dp).background(
                if (telemetry.isActiveOrStarting) MaterialTheme.colorScheme.primary else MainInstruments.steel,
                CircleShape,
            ),
        )
        Text(
            when {
                telemetry.isRunning -> "시동 ON"
                telemetry.isActiveOrStarting -> "시동 중"
                else -> "시동 OFF"
            },
            style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap(),
            color = CockpitColors.TextPrimary,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(10.sp, 16.sp),
            softWrap = false,
        )
    }
}
