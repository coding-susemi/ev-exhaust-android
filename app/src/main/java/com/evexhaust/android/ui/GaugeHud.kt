package com.evexhaust.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.avas.core.telemetry.SoundPeak
import com.evexhaust.android.R

private val PeakInk = Color(0xFFFFBD23)
private val LimitInk = Color(0xFFF4F8FF)
private val SteelEdge = Color(0xFF718B9A)
internal data class HudRowMetrics(
    val compact: Boolean,
    val gap: Dp,
    val launchWidth: Dp,
    val phoneWidth: Dp,
    val phoneInset: Dp,
    val keySpacing: Dp,
    val switchWidth: Dp,
    val switchHeight: Dp,
    val lampSize: Dp,
) {
    val keyReserve: Dp = launchWidth + phoneWidth + gap * 3
}

internal object HudTokens {
    val cut = CutCornerShape(CockpitSpacing.sm)
    val gap = CockpitSpacing.md
    val launchWidth = 60.dp
    val phoneWidth = 104.dp
    val keyReserve = launchWidth + phoneWidth + gap * 3
    val keySpacing = 5.dp
    val traceGap = 5.dp
    val traceWidth = 1.25.dp
    val contactWidth = 2.5.dp
    val phoneInset = 7.dp
    val lampSize = CockpitSpacing.md
    val lampGap = 2.dp
    val switchWidth = 26.dp
    val switchHeight = CockpitSpacing.lg
    val compactGap = CockpitSpacing.sm
    val compactLaunchWidth = 56.dp
    val compactPhoneWidth = 96.dp
    val compactPhoneInset = 5.dp
    val compactKeySpacing = CockpitSpacing.xs
    val compactSwitchWidth = 22.dp
    val compactSwitchHeight = 14.dp
    val compactLampSize = 10.dp
    val minCompactPlateWidth = 65.dp
    val minWidePlateWidth = 84.dp
    val focusStroke = 2.dp
    val highlightHalfWidth = 11.dp
    val plateHeight = 40.dp
    val stackedHeight = 30.dp
    val shortHeight = 26.dp
    val narrowPlateWidth = 90.dp
    val shortWidth = 86.dp
    val maxInlineWidth = 96.dp
    val gpsNarrowInset = 18.5.dp
    val gpsWideInset = 11.5.dp
    val gpsWideMargin = 1.dp
    val traceKnee = 6.dp
    val stackedMin = CockpitSpacing.controlTargetMin + gap + stackedHeight
    val stackedBand = stackedMin + MainInstruments.blockGap
    val shortMin = stackedMin - MainInstruments.blockGap
    val shortWindow = 540.dp
    val keySize = TextAutoSize.StepBased(8.sp, 14.sp)
    val plateSize = TextAutoSize.StepBased(8.sp, 15.sp)

    val wideMetrics = HudRowMetrics(
        compact = false,
        gap = gap,
        launchWidth = launchWidth,
        phoneWidth = phoneWidth,
        phoneInset = phoneInset,
        keySpacing = keySpacing,
        switchWidth = switchWidth,
        switchHeight = switchHeight,
        lampSize = lampSize,
    )

    val compactMetrics = HudRowMetrics(
        compact = true,
        gap = compactGap,
        launchWidth = compactLaunchWidth,
        phoneWidth = compactPhoneWidth,
        phoneInset = compactPhoneInset,
        keySpacing = compactKeySpacing,
        switchWidth = compactSwitchWidth,
        switchHeight = compactSwitchHeight,
        lampSize = compactLampSize,
    )

    fun inlineMetrics(width: Dp): HudRowMetrics =
        if (width >= wideMetrics.keyReserve + minWidePlateWidth * 2) wideMetrics else compactMetrics

    fun stack(width: Dp) =
        width < compactMetrics.keyReserve + minCompactPlateWidth * 2

    @Composable
    fun label() = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap()
        .copy(fontWeight = FontWeight.Bold, letterSpacing = 0.sp, lineHeight = 1.35.em)
}

private val SteelFace = Brush.verticalGradient(
    0f to Color(0xBE698391), 0.08f to Color(0xA7385262),
    0.48f to Color(0x701A2F3C), 0.53f to Color(0x8008131D),
    0.92f to Color(0x94060D16), 1f to Color(0xB340586A),
)

@Composable
internal fun HudFace(ink: Color, modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.clip(HudTokens.cut).border(CockpitSpacing.hairline, SteelEdge, HudTokens.cut), contentAlignment = Alignment.Center) {
        MetalPlate(R.drawable.cockpit_metal_card_bg, Modifier.matchParentSize())
        Spacer(Modifier.matchParentSize().background(SteelFace).drawBehind {
            val dx = HudTokens.highlightHalfWidth.toPx()
            val y = CockpitSpacing.hairline.toPx()
            drawLine(ink, Offset(center.x - dx, y), Offset(center.x + dx, y), y * 2)
        })
        content()
    }
}

@Composable
internal fun HudLamp(ink: Color, size: Dp = HudTokens.lampSize) {
    Spacer(Modifier.size(size).drawBehind { lamp(center, ink, size) })
}

@Composable
internal fun GaugePlate(
    peak: Int?,
    modifier: Modifier,
    lampSize: Dp = HudTokens.lampSize,
) {
    val ink = if (peak == null) LimitInk else PeakInk
    val text = if (peak == null) "${SoundPeak.CAP_KMH} 상한" else "$peak 피크"
    HudFace(ink, modifier.testTag(if (peak == null) "hud_limit" else "hud_peak")) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = CockpitSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(HudTokens.lampGap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HudLamp(ink, lampSize)
            Text(
                text, color = ink, maxLines = 1, softWrap = false,
                modifier = Modifier.weight(1f, fill = false),
                style = HudTokens.label().withTabularNumerals(),
                autoSize = HudTokens.plateSize,
            )
        }
    }
}

internal data class GaugeHud(
    val diameter: Dp,
    val plateOffset: Dp,
    val plateTop: Dp,
    val stacked: Boolean,
)

private fun peakContactDegrees(peakSpeedKmh: Int, simulator: Boolean): Float {
    val progress = if (simulator) peakSpeedKmh.toFloat() / SoundPeak.CAP_KMH else GAUGE_PEAK_PROGRESS
    return GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE * progress
}

private fun DrawScope.lamp(point: Offset, ink: Color, lampSize: Dp = HudTokens.lampSize) {
    val glow = (lampSize * (2f / 3f)).toPx()
    drawCircle(Brush.radialGradient(listOf(ink, Color.Transparent), point, glow), glow, point, alpha = 0.65f)
    drawCircle(ink, lampSize.toPx() / 4, point)
}

@Composable
internal fun GaugeTraces(hud: GaugeHud, peak: Int, simulator: Boolean) {
    Spacer(Modifier.size(hud.diameter).drawWithCache {
        val radius = size.minDimension / 2
        val origin = Offset(size.width / 2, size.height / 2)
        val peakAngle = peakContactDegrees(peak, simulator)
        val limitAngle = GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE
        val outer = radius + HudTokens.traceGap.toPx()
        val rim = Rect(origin, outer)
        val peakUnit = radialUnit(peakAngle)
        val limitUnit = radialUnit(limitAngle)
        val peakLamp = origin + peakUnit * (radius * 0.917f)
        val bypassHint = simulator && hud.diameter in 220.dp..260.dp
        val limitRatio = when {
            bypassHint -> 0.853f
            hud.stacked -> 0.98f
            else -> 0.917f
        }
        val limitLamp = origin + limitUnit * (radius * limitRatio)
        val top = origin.y + hud.plateTop.toPx()
        val kneeY = top - HudTokens.traceKnee.toPx()
        val exit = if (bypassHint) 137f else 134f
        val left = origin.x - hud.plateOffset.toPx()
        val right = origin.x + hud.plateOffset.toPx()
        val amber = Path().apply {
            moveTo(peakLamp.x, peakLamp.y)
            if (peakAngle < 270f) {
                arcTo(rim, peakAngle, exit - peakAngle, false)
            } else if (bypassHint) {
                // A's narrow stop-hint bypass, normalized to the 240 px reference radius.
                val unit = radius / 240f
                val lower = 274f * unit
                val join = origin + radialUnit(36f) * lower
                if (peakAngle < 372f) {
                    arcTo(rim, peakAngle, 372f - peakAngle, false)
                    val control = origin + Offset(247f, 110f) * unit
                    quadraticTo(control.x, control.y, join.x, join.y)
                } else {
                    val outerPoint = origin + peakUnit * outer
                    lineTo(outerPoint.x, outerPoint.y)
                    lineTo(join.x, join.y)
                }
                arcTo(Rect(origin, lower), 36f, exit - 36f, false)
            } else {
                arcTo(rim, peakAngle, 360f + exit - peakAngle, false)
            }
            lineTo(left, kneeY)
            lineTo(left, top)
        }
        val white = Path().apply {
            moveTo(limitLamp.x, limitLamp.y)
            if (bypassHint) {
                val unit = radius / 240f
                val shoulder = origin.x + 179f * unit
                lineTo(shoulder, limitLamp.y)
                lineTo(right, minOf(kneeY, origin.y + 210f * unit))
            } else {
                lineTo(right, minOf(kneeY, origin.y + hud.plateOffset.toPx()))
            }
            lineTo(right, top)
        }
        val wire = Stroke(HudTokens.traceWidth.toPx())
        val sleeve = Stroke(HudTokens.contactWidth.toPx())
        val base = Stroke(sleeve.width + 2 * CockpitSpacing.hairline.toPx())
        val peakStart = origin + peakUnit * (radius * if (simulator) 0.865f else 0.795f)
        val limitStart = origin + limitUnit * (radius * 0.795f)
        val limitEnd = if (bypassHint) limitLamp else origin + limitUnit * (radius * 0.917f)
        onDrawBehind {
            drawPath(amber, CockpitColors.Background, style = base)
            drawPath(amber, SteelEdge.copy(alpha = 0.55f), style = sleeve)
            drawPath(amber, PeakInk, style = wire)
            drawPath(white, CockpitColors.Background, style = base)
            drawPath(white, SteelEdge.copy(alpha = 0.55f), style = sleeve)
            drawPath(white, LimitInk, style = wire)
            drawLine(PeakInk, peakStart, peakLamp, sleeve.width)
            drawLine(LimitInk, limitStart, limitEnd, sleeve.width)
            lamp(peakLamp, PeakInk)
            lamp(limitLamp, LimitInk)
        }
    })
}
