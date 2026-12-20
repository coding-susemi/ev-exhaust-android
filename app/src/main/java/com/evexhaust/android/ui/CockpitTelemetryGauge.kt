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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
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

internal const val GAUGE_START_ANGLE = 145f
internal const val GAUGE_SWEEP_ANGLE = 250f
private const val PEAK_PROGRESS = 0.95
internal const val GAUGE_PEAK_PROGRESS = 0.95f

internal const val TURBINE_VANE_COUNT = 24
internal const val TURBINE_VANE_STEP_DEG = 360f / TURBINE_VANE_COUNT
internal const val TURBINE_OUTER_RING_RATIO = 0.76f
internal const val TURBINE_INNER_RING_RATIO = 0.60f
internal const val TURBINE_VANE_OUTER_RATIO = 0.744f
internal const val TURBINE_VANE_INNER_X_RATIO = 0.093f
internal const val TURBINE_VANE_INNER_Y_RATIO = 0.605f

internal enum class GaugeTickZone {
    ACTIVE,
    PEAK_ZONE,
    INACTIVE,
}

internal data class GaugeRadialTick(
    val progress: Float,
    val angleDeg: Float,
    val isMajor: Boolean,
    val isPeakZone: Boolean,
    val isPeakAnchor: Boolean = false,
)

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

internal fun buildGaugeRadialTicks(): List<GaugeRadialTick> {
    val ticks = ArrayList<GaugeRadialTick>(23)
    for (index in 0..20) {
        val progress = index * 0.05f
        val isPeakAnchor = index == 19
        val isPeakZone = progress >= GAUGE_PEAK_PROGRESS - 1e-4f
        val isMajor = index % 4 == 0 || isPeakAnchor || index == 20
        ticks.add(
            GaugeRadialTick(
                progress = progress,
                angleDeg = GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE * progress,
                isMajor = isMajor,
                isPeakZone = isPeakZone,
                isPeakAnchor = isPeakAnchor,
            ),
        )
        if (isPeakAnchor) {
            for (subProgress in floatArrayOf(0.967f, 0.983f)) {
                ticks.add(
                    GaugeRadialTick(
                        progress = subProgress,
                        angleDeg = GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE * subProgress,
                        isMajor = false,
                        isPeakZone = true,
                        isPeakAnchor = false,
                    ),
                )
            }
        }
    }
    return ticks
}

internal fun classifyRadialTickZone(
    tick: GaugeRadialTick,
    currentProgress: Float,
): GaugeTickZone {
    val clamped = if (currentProgress.isFinite()) currentProgress.coerceIn(0f, 1f) else 0f
    return when {
        tick.isPeakZone -> GaugeTickZone.PEAK_ZONE
        clamped > 0f && tick.progress <= clamped + 1e-4f -> GaugeTickZone.ACTIVE
        else -> GaugeTickZone.INACTIVE
    }
}

internal fun turbineVaneRotationOffsetDeg(speedKmh: Float, currentRpm: Float): Float {
    val safeSpeed = if (speedKmh.isFinite() && speedKmh > 0f) speedKmh else 0f
    val safeRpm = if (currentRpm.isFinite() && currentRpm > 0f) currentRpm else 0f
    val raw = safeSpeed * 1.2f + safeRpm * 0.002f
    val mod = raw % TURBINE_VANE_STEP_DEG
    return if (mod < 0f) mod + TURBINE_VANE_STEP_DEG else mod
}

internal fun turbineVaneIsHighlighted(
    vaneAngleDeg: Float,
    activeProgress: Float,
): Boolean {
    val clamped = if (activeProgress.isFinite()) activeProgress.coerceIn(0f, 1f) else 0f
    if (clamped <= 0f) return false
    val composeAngle = ((270f + vaneAngleDeg) % 360f + 360f) % 360f
    val arcDelta = ((composeAngle - GAUGE_START_ANGLE) % 360f + 360f) % 360f
    return arcDelta <= GAUGE_SWEEP_ANGLE * clamped
}

internal fun turbineVaneEndpoints(
    center: Offset,
    radius: Float,
    vaneAngleDeg: Float,
): Pair<Offset, Offset> {
    val radians = Math.toRadians(vaneAngleDeg.toDouble())
    val c = cos(radians).toFloat()
    val s = sin(radians).toFloat()
    val outerY = -radius * TURBINE_VANE_OUTER_RATIO
    val innerX = radius * TURBINE_VANE_INNER_X_RATIO
    val innerY = -radius * TURBINE_VANE_INNER_Y_RATIO
    val outer = Offset(
        x = center.x - outerY * s,
        y = center.y + outerY * c,
    )
    val inner = Offset(
        x = center.x + innerX * c - innerY * s,
        y = center.y + innerX * s + innerY * c,
    )
    return outer to inner
}

private fun radialUnit(angleDeg: Float): Offset {
    val radians = Math.toRadians(angleDeg.toDouble())
    return Offset(cos(radians).toFloat(), sin(radians).toFloat())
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

                val trackStrokeWidth = 10.dp.toPx()
                val trackStroke = Stroke(width = trackStrokeWidth, cap = StrokeCap.Butt)
                val outerBloomStroke = Stroke(width = 24.dp.toPx(), cap = StrokeCap.Butt)
                val midBloomStroke = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Butt)
                val filamentStroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Butt)

                val outerBezelRadius = radius + 9.5.dp.toPx()
                val outerBezelTopLeft = Offset(center.x - outerBezelRadius, center.y - outerBezelRadius)
                val outerBezelSize = Size(outerBezelRadius * 2f, outerBezelRadius * 2f)
                val outerBezelStroke = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Butt)
                val outerBezelColor = lerp(extended.hudReticle, extended.accent, if (night) 0.30f else 0.20f)
                    .copy(alpha = if (night) 0.55f else 0.52f)

                val innerBevelRadius = (radius - 5.5.dp.toPx()).coerceAtLeast(0f)
                val innerBevelTopLeft = Offset(center.x - innerBevelRadius, center.y - innerBevelRadius)
                val innerBevelSize = Size(innerBevelRadius * 2f, innerBevelRadius * 2f)
                val innerBevelStroke = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Butt)
                val innerBevelColor = if (night) Color(0xFF0A1016) else extended.hudReticle.copy(alpha = 0.35f)

                val peakStartAngle = GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE * GAUGE_PEAK_PROGRESS
                val peakSweepAngle = GAUGE_SWEEP_ANGLE * (1f - GAUGE_PEAK_PROGRESS)
                val peakGlowStroke = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Butt)
                val peakRimRadius = radius + 6.5.dp.toPx()
                val peakRimTopLeft = Offset(center.x - peakRimRadius, center.y - peakRimRadius)
                val peakRimSize = Size(peakRimRadius * 2f, peakRimRadius * 2f)
                val peakRimStroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Butt)

                val turbineOuterRadius = radius * TURBINE_OUTER_RING_RATIO
                val turbineInnerRadius = radius * TURBINE_INNER_RING_RATIO
                val turbineOuterStroke = Stroke(width = 1.25.dp.toPx())
                val turbineDashLen = 3.5.dp.toPx()
                val turbineInnerStroke = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(turbineDashLen, turbineDashLen), 0f),
                )
                val turbineOuterRingColor = if (night) {
                    lerp(extended.gaugeTrack, extended.accent, 0.30f).copy(alpha = 0.72f)
                } else {
                    extended.hudReticle.copy(alpha = 0.60f)
                }
                val turbineInnerRingColor = extended.accent.copy(alpha = if (night) 0.50f else 0.48f)

                val tailAccent = lerp(extended.accentContainer, extended.accent, if (night) 0.35f else 0.48f)
                    .copy(alpha = if (night) 0.50f else 0.60f)
                val leadingAccent = if (night) lerp(extended.accent, Color.White, 0.20f) else extended.accent
                val activeArcBrush = Brush.sweepGradient(
                    colorStops = arrayOf(
                        0.00f to tailAccent,
                        0.26f to extended.accent.copy(alpha = 0.88f),
                        0.52f to extended.accent,
                        0.72f to leadingAccent,
                        0.98f to tailAccent,
                        1.00f to tailAccent,
                    ),
                    center = center,
                )
                val outerBloomColor = extended.accent.copy(alpha = if (night) 0.14f else 0.06f)
                val midBloomColor = extended.accent.copy(alpha = if (night) 0.30f else 0.14f)
                val filamentColor = lerp(extended.accent, Color.White, 0.48f).copy(alpha = 0.76f)

                val hubGlowRadius = (radius * 0.74f).coerceAtLeast(1f)
                fun buildHubBrush(innerAlpha: Float): Brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.00f to extended.accent.copy(alpha = innerAlpha),
                        0.52f to extended.accent.copy(alpha = innerAlpha * 0.34f),
                        1.00f to Color.Transparent,
                    ),
                    center = center,
                    radius = hubGlowRadius,
                )
                val hubBrushIdle = buildHubBrush(if (night) 0.11f else 0.04f)
                val hubBrushArmed = buildHubBrush(if (night) 0.17f else 0.06f)
                val hubBrushHigh = buildHubBrush(if (night) 0.25f else 0.09f)

                val radialTicks = buildGaugeRadialTicks()
                val tickUnits = Array(radialTicks.size) { i -> radialUnit(radialTicks[i].angleDeg) }
                val minorTickInner = radius - 5.5.dp.toPx()
                val minorTickOuter = radius + 8.dp.toPx()
                val majorTickInner = radius - 7.5.dp.toPx()
                val majorTickOuter = radius + 11.dp.toPx()
                val peakTickInner = radius - 9.dp.toPx()
                val peakTickOuter = radius + 13.dp.toPx()
                val minorTickWidth = 1.5.dp.toPx()
                val majorTickWidth = 2.25.dp.toPx()
                val peakTickWidth = 3.dp.toPx()
                val tickGlowWidth = 4.5.dp.toPx()
                val inactiveTickColor = if (night) {
                    Color(0xFF394856)
                } else {
                    extended.hudReticle.copy(alpha = 0.78f)
                }
                val activeTickGlowColor = extended.accent.copy(alpha = 0.28f)
                val peakTickGlowColor = extended.gaugePeak60.copy(alpha = 0.32f)

                val vaneInactiveWidth = 1.35.dp.toPx()
                val vaneActiveWidth = 1.65.dp.toPx()
                val vaneGlowWidth = 3.6.dp.toPx()
                val vaneInactiveStopped = extended.accent.copy(alpha = if (night) 0.36f else 0.38f)
                val vaneInactiveArmed = extended.accent.copy(alpha = if (night) 0.52f else 0.48f)
                val vaneActiveColor = extended.accent.copy(alpha = if (night) 0.88f else 0.84f)
                val vaneActiveGlow = extended.accent.copy(alpha = 0.26f)

                val tipGlowRadius = 11.dp.toPx()
                val tipCollarRadius = 5.5.dp.toPx()
                val tipCoreRadius = 2.5.dp.toPx()
                val tipNeedleInner = radius - 7.dp.toPx()
                val tipNeedleOuter = radius + 9.5.dp.toPx()
                val tipNeedleWidth = 2.dp.toPx()
                val tipGlowColor = extended.accent.copy(alpha = if (night) 0.36f else 0.18f)
                val tipCoreColor = if (night) Color.White else extended.onAccent
                val tipNeedleColor = if (night) Color.White.copy(alpha = 0.92f) else extended.accent
                val standbyHaloRadius = 8.dp.toPx()
                val standbyDotRadius = 3.5.dp.toPx()

                val background = obtainGraphicsLayer()
                background.record {
                    val grid = extended.hudGrid.copy(alpha = if (night) 0.20f else 0.28f)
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
                    if (radius > 0f) {
                        val axisColor = extended.hudReticle.copy(alpha = if (night) 0.26f else 0.28f)
                        val axisStart = outerBezelRadius + 4.dp.toPx()
                        val axisEnd = outerBezelRadius + 12.dp.toPx()
                        drawLine(axisColor, Offset(center.x - axisEnd, center.y), Offset(center.x - axisStart, center.y), hairline)
                        drawLine(axisColor, Offset(center.x + axisStart, center.y), Offset(center.x + axisEnd, center.y), hairline)
                        drawLine(axisColor, Offset(center.x, center.y - axisEnd), Offset(center.x, center.y - axisStart), hairline)

                        drawArc(outerBezelColor, GAUGE_START_ANGLE, GAUGE_SWEEP_ANGLE, false, outerBezelTopLeft, outerBezelSize, style = outerBezelStroke)
                        drawArc(extended.gaugeTrack, GAUGE_START_ANGLE, GAUGE_SWEEP_ANGLE, false, arcTopLeft, arcSize, style = trackStroke)
                        drawArc(innerBevelColor, GAUGE_START_ANGLE, GAUGE_SWEEP_ANGLE, false, innerBevelTopLeft, innerBevelSize, style = innerBevelStroke)

                        if (night) {
                            drawArc(
                                color = extended.gaugePeak60.copy(alpha = 0.24f),
                                startAngle = peakStartAngle,
                                sweepAngle = peakSweepAngle,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = peakGlowStroke,
                            )
                        }
                        drawArc(
                            color = extended.gaugePeak60.copy(alpha = if (night) 0.62f else 0.68f),
                            startAngle = peakStartAngle,
                            sweepAngle = peakSweepAngle,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = trackStroke,
                        )
                        drawArc(
                            color = extended.gaugePeak60.copy(alpha = 0.94f),
                            startAngle = peakStartAngle,
                            sweepAngle = peakSweepAngle,
                            useCenter = false,
                            topLeft = peakRimTopLeft,
                            size = peakRimSize,
                            style = peakRimStroke,
                        )

                        drawCircle(turbineOuterRingColor, radius = turbineOuterRadius, center = center, style = turbineOuterStroke)
                        drawCircle(turbineInnerRingColor, radius = turbineInnerRadius, center = center, style = turbineInnerStroke)
                    }
                }

                val start = radialUnit(GAUGE_START_ANGLE)
                val peak = radialUnit(peakStartAngle)
                val cap = radialUnit(GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE)
                val peakTip = center + peak * peakTickOuter
                val zeroLabel = measurer.measure("0", labelStyle)
                val peakLabel = measurer.measure("60 피크", labelStyle)
                val capLabel = measurer.measure("80 상한", labelStyle)
                val foreground = obtainGraphicsLayer()
                foreground.record {
                    val gap = CockpitSpacing.xs.toPx()
                    val endY = center.y + cap.y * peakTickOuter + gap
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
                    val slice = telemetryState.value
                    val progress = cockpitPeakFeelProgress(slice.speedKmh)
                    val sweep = GAUGE_SWEEP_ANGLE * progress
                    val armedOrAudible = slice.isRunning && (progress > 0f || slice.isIdleEngineSoundAudible)

                    if (radius > 0f) {
                        val hubBrush = when {
                            progress >= 0.45f -> hubBrushHigh
                            armedOrAudible -> hubBrushArmed
                            else -> hubBrushIdle
                        }
                        drawCircle(brush = hubBrush, radius = hubGlowRadius, center = center)
                    }

                    drawLayer(background)

                    if (radius > 0f) {
                        val vaneRotation = turbineVaneRotationOffsetDeg(slice.speedKmh, slice.currentRpm)
                        val baseVaneColor = if (armedOrAudible) vaneInactiveArmed else vaneInactiveStopped
                        for (i in 0 until TURBINE_VANE_COUNT) {
                            val angleDeg = i * TURBINE_VANE_STEP_DEG + vaneRotation
                            val (outerPt, innerPt) = turbineVaneEndpoints(center, radius, angleDeg)
                            val highlighted = turbineVaneIsHighlighted(angleDeg, progress)
                            if (highlighted) {
                                if (night) {
                                    drawLine(vaneActiveGlow, outerPt, innerPt, strokeWidth = vaneGlowWidth, cap = StrokeCap.Round)
                                }
                                drawLine(vaneActiveColor, outerPt, innerPt, strokeWidth = vaneActiveWidth, cap = StrokeCap.Round)
                            } else {
                                drawLine(baseVaneColor, outerPt, innerPt, strokeWidth = vaneInactiveWidth, cap = StrokeCap.Round)
                            }
                        }

                        if (sweep > 0f) {
                            rotate(degrees = GAUGE_START_ANGLE, pivot = center) {
                                drawArc(outerBloomColor, 0f, sweep, false, arcTopLeft, arcSize, style = outerBloomStroke)
                                drawArc(midBloomColor, 0f, sweep, false, arcTopLeft, arcSize, style = midBloomStroke)
                                drawArc(activeArcBrush, 0f, sweep, false, arcTopLeft, arcSize, style = trackStroke)
                                if (night) {
                                    drawArc(filamentColor, 0f, sweep, false, arcTopLeft, arcSize, style = filamentStroke)
                                }
                            }
                        }

                        for (i in radialTicks.indices) {
                            val tick = radialTicks[i]
                            val unit = tickUnits[i]
                            val innerDist = when {
                                tick.isPeakAnchor -> peakTickInner
                                tick.isMajor -> majorTickInner
                                else -> minorTickInner
                            }
                            val outerDist = when {
                                tick.isPeakAnchor -> peakTickOuter
                                tick.isMajor -> majorTickOuter
                                else -> minorTickOuter
                            }
                            val strokeWidth = when {
                                tick.isPeakAnchor -> peakTickWidth
                                tick.isMajor -> majorTickWidth
                                else -> minorTickWidth
                            }
                            val pStart = center + unit * innerDist
                            val pEnd = center + unit * outerDist
                            when (classifyRadialTickZone(tick, progress)) {
                                GaugeTickZone.PEAK_ZONE -> {
                                    if (night && (tick.isPeakAnchor || progress >= tick.progress)) {
                                        drawLine(peakTickGlowColor, pStart, pEnd, strokeWidth = tickGlowWidth)
                                    }
                                    val peakAlpha = if (tick.isPeakAnchor || progress >= tick.progress) 1f else 0.86f
                                    drawLine(extended.gaugePeak60.copy(alpha = peakAlpha), pStart, pEnd, strokeWidth = strokeWidth)
                                }
                                GaugeTickZone.ACTIVE -> {
                                    if (night) {
                                        drawLine(activeTickGlowColor, pStart, pEnd, strokeWidth = tickGlowWidth)
                                    }
                                    drawLine(extended.accent, pStart, pEnd, strokeWidth = strokeWidth)
                                }
                                GaugeTickZone.INACTIVE -> {
                                    drawLine(inactiveTickColor, pStart, pEnd, strokeWidth = strokeWidth)
                                }
                            }
                        }

                        if (sweep > 0f) {
                            val tipUnit = radialUnit(GAUGE_START_ANGLE + sweep)
                            val tipCenter = center + tipUnit * radius
                            drawCircle(tipGlowColor, radius = tipGlowRadius, center = tipCenter)
                            drawLine(
                                color = tipNeedleColor,
                                start = center + tipUnit * tipNeedleInner,
                                end = center + tipUnit * tipNeedleOuter,
                                strokeWidth = tipNeedleWidth,
                                cap = StrokeCap.Round,
                            )
                            drawCircle(extended.accent, radius = tipCollarRadius, center = tipCenter)
                            drawCircle(tipCoreColor, radius = tipCoreRadius, center = tipCenter)
                        } else if (armedOrAudible) {
                            val standbyPos = center + start * radius
                            drawCircle(tipGlowColor, radius = standbyHaloRadius, center = standbyPos)
                            drawCircle(extended.accent, radius = standbyDotRadius, center = standbyPos)
                            drawCircle(tipCoreColor, radius = standbyDotRadius * 0.45f, center = standbyPos)
                        }
                    }

                    drawLayer(foreground)
                }
            },
    )
}

internal fun DrawScope.drawCockpitReticles(
    color: Color,
    accentColor: Color = color,
    night: Boolean = true,
) {
    val inset = CockpitSpacing.sm.toPx()
    val armX = 16.dp.toPx()
    val armY = 14.dp.toPx()
    val ext = 6.dp.toPx()
    val bracketStroke = 1.75.dp.toPx()
    val glowStroke = 4.dp.toPx()
    val hairline = CockpitSpacing.hairline.toPx()
    val pipSize = 2.5.dp.toPx()
    val bracketGlow = accentColor.copy(alpha = 0.24f)

    fun bracket(corner: Offset, dirX: Float, dirY: Float) {
        val hEnd = corner + Offset(dirX * armX, 0f)
        val vEnd = corner + Offset(0f, dirY * armY)
        if (night) {
            drawLine(bracketGlow, corner, hEnd, glowStroke, cap = StrokeCap.Square)
            drawLine(bracketGlow, corner, vEnd, glowStroke, cap = StrokeCap.Square)
        }
        drawLine(accentColor, corner, hEnd, bracketStroke, cap = StrokeCap.Square)
        drawLine(accentColor, corner, vEnd, bracketStroke, cap = StrokeCap.Square)
        drawLine(color, hEnd + Offset(dirX * 3.dp.toPx(), 0f), hEnd + Offset(dirX * (3.dp.toPx() + ext), 0f), hairline)
        drawLine(color, vEnd + Offset(0f, dirY * 3.dp.toPx()), vEnd + Offset(0f, dirY * (3.dp.toPx() + ext)), hairline)
        val pipOffset = Offset(
            x = corner.x + dirX * 4.dp.toPx() - pipSize / 2f,
            y = corner.y + dirY * 4.dp.toPx() - pipSize / 2f,
        )
        drawRect(accentColor.copy(alpha = if (night) 0.72f else 0.55f), topLeft = pipOffset, size = Size(pipSize, pipSize))
    }

    bracket(Offset(inset, inset), 1f, 1f)
    bracket(Offset(size.width - inset, inset), -1f, 1f)
    bracket(Offset(inset, size.height - inset), 1f, -1f)
    bracket(Offset(size.width - inset, size.height - inset), -1f, -1f)
}
