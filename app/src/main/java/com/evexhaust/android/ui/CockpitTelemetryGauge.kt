package com.evexhaust.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.avas.core.telemetry.VolumeMode
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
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

internal const val GYRO_ORBIT_RING_RATIO = 0.68f
internal const val VERTICAL_METER_SEGMENT_COUNT = 10
private const val OUTER_ARC_SEGMENT_COUNT = 20
private const val IDLE_SPEED_THRESHOLD_KMH = 2.0f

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

internal fun gyroCounterRotationDeg(speedKmh: Float, currentRpm: Float): Float {
    val safeSpeed = if (speedKmh.isFinite() && speedKmh > 0f) speedKmh else 0f
    val safeRpm = if (currentRpm.isFinite() && currentRpm > 0f) currentRpm else 0f
    val raw = (safeSpeed * 1.8f + safeRpm * 0.004f) % 360f
    return if (raw < 0f) raw + 360f else raw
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

internal fun resolveGyroSecondaryColor(accent: Color, night: Boolean): Color {
    val maxC = max(accent.red, max(accent.green, accent.blue))
    val minC = min(accent.red, min(accent.green, accent.blue))
    val delta = maxC - minC
    val hue = when {
        delta < 1e-4f -> 0f
        maxC == accent.red -> 60f * (((accent.green - accent.blue) / delta) % 6f)
        maxC == accent.green -> 60f * (((accent.blue - accent.red) / delta) + 2f)
        else -> 60f * (((accent.red - accent.green) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }

    val isCyanLike = hue in 165f..225f
    return if (night) {
        if (isCyanLike) Color(0xFF3BF5C8) else Color(0xFF29D4FF)
    } else {
        if (isCyanLike) Color(0xFF006B58) else Color(0xFF006A86)
    }
}

internal fun computeThrottleMeterLevel(
    speedKmh: Float,
    throttleLoad: Float,
    currentRpm: Float,
    isRunning: Boolean,
): Float {
    if (!isRunning) return 0f
    val safeThrottle = if (throttleLoad.isFinite()) throttleLoad.coerceIn(0f, 1f) else 0f
    val safeRpm = if (currentRpm.isFinite() && currentRpm > 0f) (currentRpm / 5500f).coerceIn(0f, 1f) else 0f
    val speedProgress = cockpitPeakFeelProgress(speedKmh)
    return max(safeThrottle, max(safeRpm * 0.78f, speedProgress * 0.65f)).coerceIn(0f, 1f)
}

internal fun computeAudioOutputMeterLevel(
    activeVolume: Float,
    isRunning: Boolean,
    isUserMuted: Boolean,
    isSafetyMuted: Boolean,
    speedKmh: Float,
    isIdleEngineSoundAudible: Boolean,
    volumeMode: VolumeMode,
): Float {
    if (!isRunning || isUserMuted || isSafetyMuted) return 0f
    val safeVol = if (activeVolume.isFinite()) activeVolume.coerceIn(0f, 1f) else 0f
    if (safeVol <= 0.001f) return 0f
    val modeGain = if (volumeMode == VolumeMode.NIGHT) 0.78f else 1f
    val safeSpeed = if (speedKmh.isFinite() && speedKmh > 0f) speedKmh else 0f
    if (safeSpeed <= IDLE_SPEED_THRESHOLD_KMH) {
        if (!isIdleEngineSoundAudible) return 0f
        return (safeVol * modeGain * 0.45f).coerceIn(0.12f, 1f)
    }
    val dynamicDrive = 0.38f + 0.62f * cockpitPeakFeelProgress(safeSpeed)
    return (safeVol * modeGain * dynamicDrive).coerceIn(0f, 1f)
}

internal fun activeVerticalMeterSegments(
    level: Float,
    segmentCount: Int = VERTICAL_METER_SEGMENT_COUNT,
): Int {
    if (segmentCount <= 0 || !level.isFinite() || level <= 0.001f) return 0
    return (level.coerceIn(0f, 1f) * segmentCount).roundToInt().coerceIn(1, segmentCount)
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
    val daySegmentGapColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val labelStyle = MaterialTheme.typography.labelSmall.withTabularNumerals()
    val gyroSecondary = resolveGyroSecondaryColor(extended.accent, night)
    val measurer = rememberTextMeasurer()

    // A drawing-only canvas: keep the semantic readouts in the overlaid Text nodes.
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 140.dp, max = 210.dp)
            .testTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS)
            .clearAndSetSemantics {}
            .drawWithCache {
                // Leave side breathing room for the peak legend while keeping the gyro dial prominent.
                val side = 28.dp.toPx()
                val diameter = minOf(size.width - 2 * side, size.height - CockpitSpacing.md.toPx())
                    .coerceAtLeast(0f)
                val radius = diameter / 2f
                val center = Offset(size.width / 2f, size.height * 0.54f)
                val arcTopLeft = Offset(center.x - radius, center.y - radius)
                val arcSize = Size(diameter, diameter)

                val trackStrokeWidth = 10.dp.toPx()
                val trackStroke = Stroke(width = trackStrokeWidth, cap = StrokeCap.Butt)
                val outerBloomStroke = Stroke(width = 26.dp.toPx(), cap = StrokeCap.Butt)
                val midBloomStroke = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Butt)
                val filamentStroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Butt)

                val outerBezelRadius = radius + 9.dp.toPx()
                val outerBezelTopLeft = Offset(center.x - outerBezelRadius, center.y - outerBezelRadius)
                val outerBezelSize = Size(outerBezelRadius * 2f, outerBezelRadius * 2f)
                val outerBezelStroke = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Butt)
                val outerBezelColor = lerp(extended.hudReticle, extended.accent, if (night) 0.34f else 0.20f)
                    .copy(alpha = if (night) 0.58f else 0.52f)

                val sideBracketRadius = radius + 13.5.dp.toPx()
                val sideBracketTopLeft = Offset(center.x - sideBracketRadius, center.y - sideBracketRadius)
                val sideBracketSize = Size(sideBracketRadius * 2f, sideBracketRadius * 2f)
                val sideBracketStroke = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Butt)
                val sideBracketColor = gyroSecondary.copy(alpha = if (night) 0.42f else 0.35f)

                val innerBevelRadius = (radius - 5.5.dp.toPx()).coerceAtLeast(0f)
                val innerBevelTopLeft = Offset(center.x - innerBevelRadius, center.y - innerBevelRadius)
                val innerBevelSize = Size(innerBevelRadius * 2f, innerBevelRadius * 2f)
                val innerBevelStroke = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Butt)
                val innerBevelColor = if (night) Color(0xFF060C16) else extended.hudReticle.copy(alpha = 0.35f)

                val peakStartAngle = GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE * GAUGE_PEAK_PROGRESS
                val peakSweepAngle = GAUGE_SWEEP_ANGLE * (1f - GAUGE_PEAK_PROGRESS)
                val peakGlowStroke = Stroke(width = 18.dp.toPx(), cap = StrokeCap.Butt)
                val peakRimRadius = radius + 6.5.dp.toPx()
                val peakRimTopLeft = Offset(center.x - peakRimRadius, center.y - peakRimRadius)
                val peakRimSize = Size(peakRimRadius * 2f, peakRimRadius * 2f)
                val peakRimStroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Butt)

                val turbineOuterRadius = radius * TURBINE_OUTER_RING_RATIO
                val gyroOrbitRadius = radius * GYRO_ORBIT_RING_RATIO
                val turbineInnerRadius = radius * TURBINE_INNER_RING_RATIO
                val gyroOrbitTopLeft = Offset(center.x - gyroOrbitRadius, center.y - gyroOrbitRadius)
                val gyroOrbitSize = Size(gyroOrbitRadius * 2f, gyroOrbitRadius * 2f)
                val turbineOuterStroke = Stroke(width = 1.25.dp.toPx())
                val turbineDashLen = 3.2.dp.toPx()
                val turbineInnerStroke = Stroke(
                    width = 1.1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(turbineDashLen, turbineDashLen), 0f),
                )
                val gyroOrbitGlowStroke = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Butt)
                val gyroOrbitStroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Butt)
                val crosshairDashEffect = PathEffect.dashPathEffect(
                    floatArrayOf(2.5.dp.toPx(), 2.5.dp.toPx()),
                    0f,
                )

                val turbineOuterRingColor = if (night) {
                    lerp(extended.gaugeTrack, gyroSecondary, 0.42f).copy(alpha = 0.78f)
                } else {
                    gyroSecondary.copy(alpha = 0.56f)
                }
                val turbineInnerRingColor = gyroSecondary.copy(alpha = if (night) 0.58f else 0.50f)
                val gyroOrbitColor = gyroSecondary.copy(alpha = if (night) 0.80f else 0.65f)
                val gyroOrbitGlowColor = gyroSecondary.copy(alpha = if (night) 0.22f else 0.0f)

                val tailAccent = lerp(extended.accentContainer, extended.accent, if (night) 0.35f else 0.48f)
                    .copy(alpha = if (night) 0.55f else 0.62f)
                val leadingAccent = if (night) lerp(extended.accent, Color.White, 0.24f) else extended.accent
                val activeArcBrush = Brush.sweepGradient(
                    colorStops = arrayOf(
                        0.00f to tailAccent,
                        0.26f to extended.accent.copy(alpha = 0.90f),
                        0.52f to extended.accent,
                        0.72f to leadingAccent,
                        0.98f to tailAccent,
                        1.00f to tailAccent,
                    ),
                    center = center,
                )
                val outerBloomColor = extended.accent.copy(alpha = if (night) 0.18f else 0.05f)
                val midBloomColor = extended.accent.copy(alpha = if (night) 0.34f else 0.12f)
                val filamentColor = lerp(extended.accent, Color.White, 0.52f).copy(alpha = 0.80f)
                val segmentGapColor = if (night) Color(0xFF050A14) else daySegmentGapColor
                val segmentGapWidth = 1.6.dp.toPx()
                val segmentUnits = Array(OUTER_ARC_SEGMENT_COUNT - 1) { i ->
                    val frac = (i + 1).toFloat() / OUTER_ARC_SEGMENT_COUNT
                    radialUnit(GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE * frac)
                }

                val ambientGlowRadius = (radius * 1.18f).coerceAtLeast(1f)
                fun buildAmbientBrush(innerAlpha: Float, secondaryAlpha: Float): Brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.00f to gyroSecondary.copy(alpha = secondaryAlpha),
                        0.46f to extended.accent.copy(alpha = innerAlpha),
                        0.78f to extended.accent.copy(alpha = innerAlpha * 0.36f),
                        1.00f to Color.Transparent,
                    ),
                    center = center,
                    radius = ambientGlowRadius,
                )
                val hubBrushIdle = buildAmbientBrush(
                    innerAlpha = if (night) 0.10f else 0.025f,
                    secondaryAlpha = if (night) 0.08f else 0.015f,
                )
                val hubBrushArmed = buildAmbientBrush(
                    innerAlpha = if (night) 0.16f else 0.04f,
                    secondaryAlpha = if (night) 0.12f else 0.02f,
                )
                val hubBrushHigh = buildAmbientBrush(
                    innerAlpha = if (night) 0.22f else 0.06f,
                    secondaryAlpha = if (night) 0.14f else 0.03f,
                )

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
                val tickGlowWidth = 4.8.dp.toPx()
                val inactiveTickColor = if (night) {
                    Color(0xFF394B5C)
                } else {
                    extended.hudReticle.copy(alpha = 0.78f)
                }
                val activeTickGlowColor = extended.accent.copy(alpha = 0.32f)
                val peakTickGlowColor = extended.gaugePeak60.copy(alpha = 0.36f)

                val vaneInactiveWidth = 1.25.dp.toPx()
                val vaneActiveWidth = 1.65.dp.toPx()
                val vaneGlowWidth = 3.8.dp.toPx()
                val vaneInactiveStopped = gyroSecondary.copy(alpha = if (night) 0.34f else 0.34f)
                val vaneInactiveArmed = gyroSecondary.copy(alpha = if (night) 0.52f else 0.46f)
                val vaneActiveColor = extended.accent.copy(alpha = if (night) 0.90f else 0.84f)
                val vaneActiveGlow = extended.accent.copy(alpha = 0.28f)

                val gyroMarkerInner = gyroOrbitRadius - 3.dp.toPx()
                val gyroMarkerOuter = gyroOrbitRadius + 3.dp.toPx()
                val gyroMarkerStroke = 1.2.dp.toPx()

                val tipGlowRadius = 12.dp.toPx()
                val tipCollarRadius = 5.5.dp.toPx()
                val tipCoreRadius = 2.5.dp.toPx()
                val tipNeedleInner = radius - 7.5.dp.toPx()
                val tipNeedleOuter = radius + 9.5.dp.toPx()
                val tipNeedleWidth = 2.dp.toPx()
                val tipGlowColor = extended.accent.copy(alpha = if (night) 0.42f else 0.16f)
                val tipCoreColor = if (night) Color.White else extended.onAccent
                val tipNeedleColor = if (night) Color.White.copy(alpha = 0.94f) else extended.accent
                val standbyHaloRadius = 8.5.dp.toPx()
                val standbyDotRadius = 3.5.dp.toPx()

                val background = obtainGraphicsLayer()
                background.record {
                    val grid = extended.hudGrid.copy(alpha = if (night) 0.18f else 0.24f)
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
                        val axisColor = gyroSecondary.copy(alpha = if (night) 0.30f else 0.28f)
                        val axisStart = outerBezelRadius + 3.dp.toPx()
                        val axisEnd = outerBezelRadius + 10.dp.toPx()
                        drawLine(axisColor, Offset(center.x - axisEnd, center.y), Offset(center.x - axisStart, center.y), hairline)
                        drawLine(axisColor, Offset(center.x + axisStart, center.y), Offset(center.x + axisEnd, center.y), hairline)
                        drawLine(axisColor, Offset(center.x, center.y - axisEnd), Offset(center.x, center.y - axisStart), hairline)

                        drawArc(sideBracketColor, 158f, 44f, false, sideBracketTopLeft, sideBracketSize, style = sideBracketStroke)
                        drawArc(sideBracketColor, -22f, 44f, false, sideBracketTopLeft, sideBracketSize, style = sideBracketStroke)

                        drawArc(outerBezelColor, GAUGE_START_ANGLE, GAUGE_SWEEP_ANGLE, false, outerBezelTopLeft, outerBezelSize, style = outerBezelStroke)
                        drawArc(extended.gaugeTrack, GAUGE_START_ANGLE, GAUGE_SWEEP_ANGLE, false, arcTopLeft, arcSize, style = trackStroke)
                        drawArc(innerBevelColor, GAUGE_START_ANGLE, GAUGE_SWEEP_ANGLE, false, innerBevelTopLeft, innerBevelSize, style = innerBevelStroke)

                        if (night) {
                            drawArc(
                                color = extended.gaugePeak60.copy(alpha = 0.28f),
                                startAngle = peakStartAngle,
                                sweepAngle = peakSweepAngle,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = peakGlowStroke,
                            )
                        }
                        drawArc(
                            color = extended.gaugePeak60.copy(alpha = if (night) 0.66f else 0.70f),
                            startAngle = peakStartAngle,
                            sweepAngle = peakSweepAngle,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = trackStroke,
                        )
                        drawArc(
                            color = extended.gaugePeak60.copy(alpha = 0.96f),
                            startAngle = peakStartAngle,
                            sweepAngle = peakSweepAngle,
                            useCenter = false,
                            topLeft = peakRimTopLeft,
                            size = peakRimSize,
                            style = peakRimStroke,
                        )

                        drawCircle(turbineOuterRingColor, radius = turbineOuterRadius, center = center, style = turbineOuterStroke)
                        drawCircle(turbineInnerRingColor, radius = turbineInnerRadius, center = center, style = turbineInnerStroke)

                        val crossColor = gyroSecondary.copy(alpha = if (night) 0.34f else 0.32f)
                        val crossIn = turbineInnerRadius
                        val crossOut = turbineOuterRadius + 3.dp.toPx()
                        for (deg in floatArrayOf(0f, 90f, 180f, 270f)) {
                            val u = radialUnit(deg)
                            drawLine(
                                color = crossColor,
                                start = center + u * crossIn,
                                end = center + u * crossOut,
                                strokeWidth = hairline,
                                pathEffect = crosshairDashEffect,
                            )
                        }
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
                        drawCircle(brush = hubBrush, radius = ambientGlowRadius, center = center)
                    }

                    drawLayer(background)

                    if (radius > 0f) {
                        val gyroRot = gyroCounterRotationDeg(slice.speedKmh, slice.currentRpm)
                        rotate(degrees = -gyroRot, pivot = center) {
                            for (arcStart in floatArrayOf(20f, 140f, 260f)) {
                                if (night) {
                                    drawArc(gyroOrbitGlowColor, arcStart, 64f, false, gyroOrbitTopLeft, gyroOrbitSize, style = gyroOrbitGlowStroke)
                                }
                                drawArc(gyroOrbitColor, arcStart, 64f, false, gyroOrbitTopLeft, gyroOrbitSize, style = gyroOrbitStroke)
                            }
                            for (m in 0 until 12) {
                                val u = radialUnit(m * 30f)
                                drawLine(
                                    color = gyroOrbitColor.copy(alpha = if (night) 0.72f else 0.58f),
                                    start = center + u * gyroMarkerInner,
                                    end = center + u * gyroMarkerOuter,
                                    strokeWidth = gyroMarkerStroke,
                                )
                            }
                        }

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

                        val segIn = radius - trackStrokeWidth * 0.54f
                        val segOut = radius + trackStrokeWidth * 0.54f
                        for (u in segmentUnits) {
                            drawLine(segmentGapColor, center + u * segIn, center + u * segOut, strokeWidth = segmentGapWidth)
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

@Composable
internal fun VerticalMicroMeter(
    headerTag: String,
    footerTag: String,
    level: Float,
    activeColor: Color,
    peakColor: Color,
    night: Boolean,
    meterHeight: Dp,
    testTag: String,
    semanticDescription: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val extended = LocalCockpitExtendedColors.current
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val activeSegments = activeVerticalMeterSegments(level)
    val barWidth = if (compact) 16.dp else 20.dp
    val colWidth = if (compact) 30.dp else 38.dp

    Column(
        modifier = modifier
            .width(colWidth)
            .semantics(mergeDescendants = true) { contentDescription = semanticDescription }
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = headerTag,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compact) 7.5.sp else 8.5.sp,
                lineHeight = if (compact) 10.sp else 11.sp,
                letterSpacing = 0.04.sp,
            ),
            color = if (activeSegments > 0) activeColor else labelColor,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
        Spacer(
            modifier = Modifier
                .width(barWidth)
                .height((meterHeight - 30.dp).coerceAtLeast(80.dp))
                .drawWithCache {
                    val railColor = extended.hudReticle.copy(alpha = if (night) 0.45f else 0.50f)
                    val trackColor = extended.gaugeTrack.copy(alpha = if (night) 0.85f else 0.72f)
                    val glowColor = activeColor.copy(alpha = if (night) 0.28f else 0.0f)
                    val peakGlowColor = peakColor.copy(alpha = if (night) 0.30f else 0.0f)
                    val corner = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                    val gap = 3.dp.toPx()
                    val insetX = 2.dp.toPx()
                    val segWidth = (size.width - insetX * 2f).coerceAtLeast(2f)
                    val totalGaps = gap * (VERTICAL_METER_SEGMENT_COUNT - 1)
                    val segHeight = ((size.height - totalGaps) / VERTICAL_METER_SEGMENT_COUNT).coerceAtLeast(2f)
                    val railStroke = 1.dp.toPx()

                    onDrawBehind {
                        drawLine(railColor, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = railStroke)
                        drawLine(railColor, Offset(size.width, 0f), Offset(size.width, size.height), strokeWidth = railStroke)

                        for (idx in 0 until VERTICAL_METER_SEGMENT_COUNT) {
                            val fromBottom = idx
                            val topY = size.height - (fromBottom + 1) * segHeight - fromBottom * gap
                            val lit = fromBottom < activeSegments
                            val isTopPeak = fromBottom >= VERTICAL_METER_SEGMENT_COUNT - 2
                            val segTopLeft = Offset(insetX, topY)
                            val segSize = Size(segWidth, segHeight)

                            if (lit) {
                                val segColor = if (isTopPeak) peakColor else activeColor
                                if (night) {
                                    drawRoundRect(
                                        color = if (isTopPeak) peakGlowColor else glowColor,
                                        topLeft = Offset(insetX - 1.5.dp.toPx(), topY - 1.dp.toPx()),
                                        size = Size(segWidth + 3.dp.toPx(), segHeight + 2.dp.toPx()),
                                        cornerRadius = corner,
                                    )
                                }
                                drawRoundRect(
                                    color = segColor,
                                    topLeft = segTopLeft,
                                    size = segSize,
                                    cornerRadius = corner,
                                )
                            } else {
                                drawRoundRect(
                                    color = trackColor,
                                    topLeft = segTopLeft,
                                    size = segSize,
                                    cornerRadius = corner,
                                )
                            }
                        }
                    }
                },
        )
        Text(
            text = footerTag,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compact) 7.5.sp else 8.5.sp,
                lineHeight = if (compact) 10.sp else 11.sp,
            ).withTabularNumerals(),
            color = labelColor,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
    }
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
    val outerGlowStroke = 6.5.dp.toPx()
    val innerGlowStroke = 3.5.dp.toPx()
    val hairline = CockpitSpacing.hairline.toPx()
    val pipSize = 2.5.dp.toPx()
    val outerGlow = accentColor.copy(alpha = 0.14f)
    val innerGlow = accentColor.copy(alpha = 0.28f)

    fun bracket(corner: Offset, dirX: Float, dirY: Float) {
        val hEnd = corner + Offset(dirX * armX, 0f)
        val vEnd = corner + Offset(0f, dirY * armY)
        if (night) {
            drawLine(outerGlow, corner, hEnd, outerGlowStroke, cap = StrokeCap.Square)
            drawLine(outerGlow, corner, vEnd, outerGlowStroke, cap = StrokeCap.Square)
            drawLine(innerGlow, corner, hEnd, innerGlowStroke, cap = StrokeCap.Square)
            drawLine(innerGlow, corner, vEnd, innerGlowStroke, cap = StrokeCap.Square)
        }
        drawLine(accentColor, corner, hEnd, bracketStroke, cap = StrokeCap.Square)
        drawLine(accentColor, corner, vEnd, bracketStroke, cap = StrokeCap.Square)
        drawLine(color, hEnd + Offset(dirX * 3.dp.toPx(), 0f), hEnd + Offset(dirX * (3.dp.toPx() + ext), 0f), hairline)
        drawLine(color, vEnd + Offset(0f, dirY * 3.dp.toPx()), vEnd + Offset(0f, dirY * (3.dp.toPx() + ext)), hairline)
        val pipOffset = Offset(
            x = corner.x + dirX * 4.dp.toPx() - pipSize / 2f,
            y = corner.y + dirY * 4.dp.toPx() - pipSize / 2f,
        )
        drawRect(accentColor.copy(alpha = if (night) 0.78f else 0.55f), topLeft = pipOffset, size = Size(pipSize, pipSize))
    }

    bracket(Offset(inset, inset), 1f, 1f)
    bracket(Offset(size.width - inset, inset), -1f, 1f)
    bracket(Offset(inset, size.height - inset), 1f, -1f)
    bracket(Offset(size.width - inset, size.height - inset), -1f, -1f)
}
