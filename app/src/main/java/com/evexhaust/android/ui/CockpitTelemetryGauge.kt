package com.evexhaust.android.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

private const val START_ANGLE = 145f
private const val SWEEP_ANGLE = 250f
private const val PEAK_PROGRESS = 0.95

internal fun cockpitPeakFeelProgress(speedKmh: Float): Float = when {
    !speedKmh.isFinite() || speedKmh <= 0f -> 0f
    speedKmh >= 80f -> 1f
    speedKmh <= 60f -> {
        val u = (speedKmh / 60f).toDouble()
        (PEAK_PROGRESS * (1.0 - (1.0 - u).pow(1.45))).toFloat()
    }
    else -> {
        val u = ((speedKmh - 60f) / 20f).toDouble()
        (PEAK_PROGRESS + 0.05 * (1.0 - (1.0 - u).pow(1.5))).toFloat()
    }
}

@Composable
fun CockpitTelemetryGauge(
    telemetryState: State<CockpitTelemetrySlice>,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCockpitExtendedColors.current
    val night = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = MaterialTheme.typography.labelSmall.withTabularNumerals()
    val measurer = rememberTextMeasurer()

    // A drawing-only canvas: keep the semantic readouts in the overlaid Text nodes.
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 140.dp, max = 210.dp)
            .testTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS)
            .clearAndSetSemantics {}
            .drawWithCache {
                // Leave room on both sides for the peak legend, even on a narrow phone.
                val side = (CockpitSpacing.xl * 2).toPx()
                val diameter = minOf(size.width - 2 * side, size.height - CockpitSpacing.lg.toPx())
                    .coerceAtLeast(0f)
                val radius = diameter / 2f
                val center = Offset(size.width / 2f, size.height * 0.56f)
                val arcTopLeft = Offset(center.x - radius, center.y - radius)
                val arcSize = Size(diameter, diameter)
                val trackStroke = Stroke(width = 14.dp.toPx())
                val outerGlow = Stroke(width = 24.dp.toPx())
                val innerGlow = Stroke(width = 18.dp.toPx())
                val outerColor = extended.accent.copy(alpha = if (night) 0.16f else 0.08f)
                val innerColor = extended.accent.copy(alpha = if (night) 0.32f else 0.16f)

                val background = obtainGraphicsLayer()
                background.record {
                    val grid = extended.hudGrid.copy(alpha = if (night) 0.18f else 0.28f)
                    val pitch = CockpitSpacing.lg.toPx()
                    val hairline = CockpitSpacing.hairline.toPx()
                    var x = center.x % pitch
                    while (x < size.width) {
                        drawLine(grid, Offset(x, 0f), Offset(x, size.height), hairline)
                        x += pitch
                    }
                    var y = center.y % pitch
                    while (y < size.height) {
                        drawLine(grid, Offset(0f, y), Offset(size.width, y), hairline)
                        y += pitch
                    }
                    drawArc(extended.gaugeTrack, START_ANGLE, SWEEP_ANGLE, false, arcTopLeft, arcSize, style = trackStroke)
                }

                fun radial(angle: Float): Offset {
                    val radians = Math.toRadians(angle.toDouble())
                    return Offset(cos(radians).toFloat(), sin(radians).toFloat())
                }
                val start = radial(START_ANGLE)
                val peak = radial(START_ANGLE + SWEEP_ANGLE * PEAK_PROGRESS.toFloat())
                val cap = radial(START_ANGLE + SWEEP_ANGLE)
                val peakTip = center + peak * (radius + 13.dp.toPx())
                val tickInner = radius - 11.dp.toPx()
                val tickOuter = radius + 13.dp.toPx()
                val zeroLabel = measurer.measure("0", labelStyle)
                val peakLabel = measurer.measure("60 피크", labelStyle)
                val capLabel = measurer.measure("80 상한", labelStyle)
                val foreground = obtainGraphicsLayer()
                foreground.record {
                    val gap = CockpitSpacing.xs.toPx()
                    val tickWidth = 3.dp.toPx()
                    val endY = center.y + cap.y * tickOuter + gap
                    drawLine(labelColor, center + start * tickInner, center + start * tickOuter, tickWidth)
                    drawLine(labelColor, center + cap * tickInner, center + cap * tickOuter, tickWidth)
                    drawLine(extended.gaugePeak60, center + peak * tickInner, peakTip, tickWidth)
                    val labelWidth = size.width - peakTip.x - gap
                    val labelScale = minOf(1f, labelWidth / peakLabel.size.width, (size.height - endY) / capLabel.size.height)
                        .coerceAtLeast(0f)
                    fun legend(layout: TextLayoutResult, color: Color, origin: Offset) {
                        scale(labelScale, pivot = origin) { drawText(layout, color, topLeft = origin) }
                    }
                    legend(peakLabel, extended.gaugePeak60, Offset(peakTip.x + gap, peakTip.y - peakLabel.size.height * labelScale))
                    legend(zeroLabel, labelColor, Offset(center.x + start.x * radius - zeroLabel.size.width * labelScale / 2, endY))
                    legend(capLabel, labelColor, Offset(center.x + cap.x * radius - capLabel.size.width * labelScale / 2, endY))
                }

                onDrawBehind {
                    val sweep = SWEEP_ANGLE * cockpitPeakFeelProgress(telemetryState.value.speedKmh)
                    drawLayer(background)
                    if (sweep > 0f) {
                        drawArc(outerColor, START_ANGLE, sweep, false, arcTopLeft, arcSize, style = outerGlow)
                        drawArc(innerColor, START_ANGLE, sweep, false, arcTopLeft, arcSize, style = innerGlow)
                        drawArc(extended.accent, START_ANGLE, sweep, false, arcTopLeft, arcSize, style = trackStroke)
                    }
                    drawLayer(foreground)
                }
            },
    )
}

internal fun DrawScope.drawCockpitReticles(color: Color) {
    val inset = CockpitSpacing.sm.toPx()
    val stroke = CockpitSpacing.hairline.toPx()
    fun bracket(corner: Offset, dx: Float, dy: Float) {
        drawLine(color, corner, corner + Offset(dx, 0f), stroke)
        drawLine(color, corner, corner + Offset(0f, dy), stroke)
    }
    bracket(Offset(inset, inset), inset, inset)
    bracket(Offset(size.width - inset, inset), -inset, inset)
    bracket(Offset(inset, size.height - inset), inset, -inset)
    bracket(Offset(size.width - inset, size.height - inset), -inset, -inset)
}
