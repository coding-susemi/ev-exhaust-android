package com.evexhaust.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
internal fun GaugeControls(slice: PresetAndTuningSlice, actions: DashboardActions, keyHeight: Dp) {
    val observer = LocalCockpitRecompositionObserver.current
    SideEffect { observer?.invoke("GaugeControls") }
    val enabled = slice.idleEngineSoundEnabled
    val ink = if (enabled) LocalCockpitExtendedColors.current.accent else MaterialTheme.colorScheme.onSurfaceVariant
    val haptic = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().testTag(DashboardTestTags.IDLE_ENGINE_ROW),
        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.weight(1f).height(keyHeight)
                .testTag(DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH)
                .semantics { contentDescription = "정차 아이들" }
                .toggleable(value = enabled, role = Role.Switch) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    actions.onToggleIdleEngineSound(it)
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painterResource(R.drawable.cockpit_idle_wide), contentDescription = null,
                contentScale = ContentScale.FillBounds, modifier = Modifier.matchParentSize(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("IDLE", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                Box(
                    Modifier.size(9.dp).border(1.5.dp, ink, CircleShape)
                        .background(ink.copy(alpha = if (enabled) 1f else 0f), CircleShape),
                )
                Text(if (enabled) "ON" else "OFF", style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold, color = ink)
            }
        }
    }
}
