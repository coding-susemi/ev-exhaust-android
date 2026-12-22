package com.evexhaust.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.evexhaust.android.ui.EvExhaustViewModel.Companion.MAX_SIMULATOR_KMH
import kotlin.math.atan2
import kotlin.math.roundToInt

private fun arcFraction(delta: Offset): Float? {
    val degrees = Math.toDegrees(atan2(delta.y, delta.x).toDouble()).toFloat()
    val sweep = (degrees - GAUGE_START_ANGLE + 360f) % 360f
    return if (sweep <= GAUGE_SWEEP_ANGLE) sweep / GAUGE_SWEEP_ANGLE else null
}

@Composable
internal fun Modifier.simulatorInput(
    onSpeedChange: (Float) -> Unit,
    ring: Boolean,
): Modifier {
    val change by rememberUpdatedState(onSpeedChange)
    return pointerInput(ring) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val center = Offset(size.width / 2f, size.height / 2f)
            val outer = center.x - CockpitSpacing.sm.toPx()
            val inner = center.x * 0.48f + CockpitSpacing.sm.toPx()
            fun fraction(point: Offset): Float? {
                val delta = point - center
                if (!ring) return (1f - point.y / size.height).coerceIn(0f, 1f)
                if (delta.getDistance() !in inner..outer) return null
                return arcFraction(delta)
            }
            val start = fraction(down.position) ?: return@awaitEachGesture
            down.consume()
            change(start * MAX_SIMULATOR_KMH)
            while (true) {
                val pointer = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!pointer.pressed || pointer.isConsumed) break
                pointer.consume()
                if (pointer.position != pointer.previousPosition) {
                    fraction(pointer.position)?.let { change(it * MAX_SIMULATOR_KMH) }
                }
            }
        }
    }
}

@Composable
internal fun SimulatorRing(target: Float, onSpeedChange: (Float) -> Unit, modifier: Modifier) {
    val speed = target.coerceIn(0f, MAX_SIMULATOR_KMH)
    val accent = LocalCockpitExtendedColors.current.bezelAccent
    var focused by remember { mutableStateOf(false) }
    fun adjust(requested: Float): Boolean {
        if (!requested.isFinite()) return false
        val next = requested.coerceIn(0f, MAX_SIMULATOR_KMH)
        if (next == speed) return false
        onSpeedChange(next)
        return true
    }
    Canvas(
        modifier.testTag("simulator_speed_ring")
            .semantics {
                contentDescription = "시뮬레이터 목표 속도"
                stateDescription = "${speed.roundToInt()} km/h"
                progressBarRangeInfo = ProgressBarRangeInfo(speed, 0f..MAX_SIMULATOR_KMH)
                setProgress { adjust(it) }
            }
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent {
                val step = when (it.key) {
                    Key.DirectionRight, Key.DirectionUp -> 1f
                    Key.DirectionLeft, Key.DirectionDown -> -1f
                    else -> return@onKeyEvent false
                }
                if (it.type == KeyEventType.KeyDown) adjust(speed + step)
                true
            }
            .focusable()
            .simulatorInput(onSpeedChange, ring = true),
    ) {
        if (focused) drawCircle(Color.White, center.x - 2.dp.toPx(), style = Stroke(2.dp.toPx()))
        val angle = GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE * speed / MAX_SIMULATOR_KMH
        val point = center + radialUnit(angle) * (center.x * BEZEL_SPEED_TRACK_MID_RATIO)
        val radius = 8.dp.toPx()
        drawCircle(
            Brush.radialGradient(listOf(Color.White, accent, Color.Transparent), point, radius * 2),
            radius * 2, point,
        )
        drawCircle(Color.White, radius * 0.72f, point)
    }
}

@Composable
internal fun SimulatorChips(
    preview: Boolean,
    takingOff: Boolean,
    actions: DashboardActions,
    metrics: HudRowMetrics = HudTokens.wideMetrics,
    fontSize: TextUnit = HudTokens.maxRowFontSize,
) {
    val colors = MaterialTheme.colorScheme
    val label = HudTokens.chipLabel(fontSize)
    val indication = LocalIndication.current
    val launchSource = remember { MutableInteractionSource() }
    val phoneSource = remember { MutableInteractionSource() }
    val launchPressed by launchSource.collectIsPressedAsState()
    val phonePressed by phoneSource.collectIsPressedAsState()
    val launchLampInk = if (launchPressed) Color.White else if (takingOff) colors.primary else colors.primary.copy(alpha = 0.82f)
    val launchAccent = colors.primary
    val routeAccent = if (preview) colors.primary else MainInstruments.output
    var launchFocus by remember { mutableStateOf(false) }
    var phoneFocus by remember { mutableStateOf(false) }
    fun face(source: MutableInteractionSource, focused: Boolean, tag: String) =
        Modifier.fillMaxWidth().height(HudTokens.plateHeight).testTag(tag).clip(HudTokens.cut)
            .then(if (focused) Modifier.border(HudTokens.focusStroke, Color.White, HudTokens.cut) else Modifier)
            .indication(source, indication)
    Row(horizontalArrangement = Arrangement.spacedBy(metrics.gap)) {
        Box(
            Modifier.width(metrics.launchWidth).height(CockpitSpacing.controlTargetMin)
                .testTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON)
                .onFocusChanged { launchFocus = it.isFocused }
                .semantics {
                    contentDescription = "출발 펀치"
                    stateDescription = if (takingOff) "출발 중" else "대기"
                }.clickable(launchSource, indication = null, role = Role.Button, onClick = actions.onSimulatorTakeoffPulse),
            contentAlignment = Alignment.Center,
        ) {
            HudFace(
                ink = launchLampInk,
                modifier = face(launchSource, launchFocus, "hud_launch_face"),
                style = HudFaceStyle.CONTROL,
                accent = launchAccent,
                active = takingOff,
                pressed = launchPressed,
            ) {
                Row(
                    Modifier.padding(horizontal = metrics.keySpacing),
                    horizontalArrangement = Arrangement.spacedBy(HudTokens.lampGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HudLamp(launchLampInk, metrics.lampSize)
                    Text(
                        HudTokens.launchAnnotated,
                        Modifier.weight(1f, fill = false),
                        style = label,
                        color = if (launchPressed) Color.White else colors.primary,
                        maxLines = 1,
                        softWrap = true,
                    )
                }
            }
        }
        Box(
            Modifier.width(metrics.phoneWidth).height(CockpitSpacing.controlTargetMin)
                .testTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH)
                .onFocusChanged { phoneFocus = it.isFocused }
                .semantics { contentDescription = "폰 스피커로 실내 미리듣기" }
                .toggleable(preview, phoneSource, indication = null, role = Role.Switch, onValueChange = actions.onTogglePhoneSpeakerPreview),
            contentAlignment = Alignment.Center,
        ) {
            HudFace(
                ink = if (phonePressed) Color.White else routeAccent,
                modifier = face(phoneSource, phoneFocus, "hud_phone_face"),
                style = HudFaceStyle.CONTROL,
                accent = routeAccent,
                active = preview,
                pressed = phonePressed,
            ) {
                Row(Modifier.padding(horizontal = metrics.phoneInset), Arrangement.spacedBy(metrics.phoneSwitchGap), Alignment.CenterVertically) {
                    Text(
                        HudTokens.phoneAnnotated,
                        Modifier.weight(1f),
                        style = label,
                        color = CockpitColors.TextPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = true,
                    )
                    HudNeonSwitch(
                        checked = preview,
                        accent = colors.primary,
                        pressed = phonePressed,
                        width = metrics.switchWidth,
                        height = metrics.switchHeight,
                    )
                }
            }
        }
    }
}
