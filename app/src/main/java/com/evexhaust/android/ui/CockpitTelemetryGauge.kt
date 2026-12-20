package com.evexhaust.android.ui

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.RectF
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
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
import com.evexhaust.android.R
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

internal const val BEZEL_OUTER_RIM_RATIO = 0.9444f
internal const val BEZEL_SPEED_TRACK_INNER_RATIO = 0.7361f
internal const val BEZEL_SPEED_TRACK_MID_RATIO = 0.7917f
internal const val BEZEL_SPEED_TRACK_OUTER_RATIO = 0.8472f
internal const val BEZEL_PRIMARY_RING_INNER_RATIO = 0.6389f
internal const val BEZEL_PRIMARY_RING_OUTER_RATIO = 0.7361f
internal const val BEZEL_INNER_GYRO_INNER_RATIO = 0.5139f
internal const val BEZEL_INNER_GYRO_MID_RATIO = 0.5764f
internal const val BEZEL_INNER_GYRO_OUTER_RATIO = 0.6389f
internal const val BEZEL_INNER_CAVITY_RATIO = 0.4722f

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

internal fun createNeonBloomPaint(
    color: Color,
    strokeWidthPx: Float,
    blurRadiusPx: Float,
    style: Paint.Style = Paint.Style.STROKE,
    cap: Paint.Cap = Paint.Cap.BUTT,
): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.style = style
    this.strokeWidth = strokeWidthPx
    this.strokeCap = cap
    this.color = color.toArgb()
    this.maskFilter = BlurMaskFilter(blurRadiusPx.coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
}

@Composable
fun CockpitTelemetryGauge(
    telemetryState: State<CockpitTelemetrySlice>,
    modifier: Modifier = Modifier,
) {
    val motionState = rememberCockpitMotionState(telemetryState)
    CockpitTelemetryGauge(
        telemetryState = telemetryState,
        motionState = motionState,
        modifier = modifier,
    )
}

@Composable
internal fun CockpitTelemetryGauge(
    telemetryState: State<CockpitTelemetrySlice>,
    motionState: CockpitMotionState,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCockpitExtendedColors.current
    val night = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val daySegmentGapColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val labelStyle = MaterialTheme.typography.labelSmall.withTabularNumerals()
    val gyroSecondary = resolveGyroSecondaryColor(extended.accent, night)
    val bezelPainter = painterResource(id = R.drawable.cockpit_gauge_bezel)
    val measurer = rememberTextMeasurer()

    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 148.dp, max = 236.dp)
            .testTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS)
            .clearAndSetSemantics {}
            .drawWithCache {
                val sideMargin = 10.dp.toPx()
                val bezelDiameter = minOf(size.width - 2f * sideMargin, size.height - 2.dp.toPx())
                    .coerceAtLeast(0f)
                val bezelHalf = bezelDiameter / 2f
                val center = Offset(size.width / 2f, size.height / 2f)

                val radius = bezelHalf * BEZEL_SPEED_TRACK_MID_RATIO
                val arcTopLeft = Offset(center.x - radius, center.y - radius)
                val arcSize = Size(radius * 2f, radius * 2f)
                val arcRectF = RectF(
                    center.x - radius,
                    center.y - radius,
                    center.x + radius,
                    center.y + radius,
                )

                val outerRimRadius = bezelHalf * BEZEL_OUTER_RIM_RATIO
                val outerRimRectF = RectF(
                    center.x - outerRimRadius,
                    center.y - outerRimRadius,
                    center.x + outerRimRadius,
                    center.y + outerRimRadius,
                )

                val innerCavityRadius = bezelHalf * BEZEL_INNER_CAVITY_RATIO
                val trackBandWidth = (BEZEL_SPEED_TRACK_OUTER_RATIO - BEZEL_SPEED_TRACK_INNER_RATIO) * bezelHalf
                val trackStrokeWidth = (trackBandWidth * 0.88f).coerceIn(6.5.dp.toPx(), 11.5.dp.toPx())
                val trackStroke = Stroke(width = trackStrokeWidth, cap = StrokeCap.Butt)
                val filamentStroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Butt)

                val peakStartAngle = GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE * GAUGE_PEAK_PROGRESS
                val peakSweepAngle = GAUGE_SWEEP_ANGLE * (1f - GAUGE_PEAK_PROGRESS)
                val peakRimRadius = bezelHalf * (BEZEL_SPEED_TRACK_OUTER_RATIO + 0.015f)
                val peakRimTopLeft = Offset(center.x - peakRimRadius, center.y - peakRimRadius)
                val peakRimSize = Size(peakRimRadius * 2f, peakRimRadius * 2f)
                val peakRimStroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Butt)

                val turbineOuterRadius = radius * TURBINE_OUTER_RING_RATIO
                val gyroOrbitRadius = radius * GYRO_ORBIT_RING_RATIO
                val turbineInnerRadius = radius * TURBINE_INNER_RING_RATIO
                val gyroOrbitTopLeft = Offset(center.x - gyroOrbitRadius, center.y - gyroOrbitRadius)
                val gyroOrbitSize = Size(gyroOrbitRadius * 2f, gyroOrbitRadius * 2f)
                val gyroOrbitRectF = RectF(
                    center.x - gyroOrbitRadius,
                    center.y - gyroOrbitRadius,
                    center.x + gyroOrbitRadius,
                    center.y + gyroOrbitRadius,
                )
                val turbineOuterStroke = Stroke(width = 1.1.dp.toPx())
                val turbineDashLen = 3.dp.toPx()
                val turbineInnerStroke = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(turbineDashLen, turbineDashLen), 0f),
                )
                val gyroOrbitStroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Butt)
                val crosshairDashEffect = PathEffect.dashPathEffect(
                    floatArrayOf(2.4.dp.toPx(), 2.4.dp.toPx()),
                    0f,
                )

                val turbineOuterRingColor = if (night) {
                    lerp(extended.gaugeTrack, gyroSecondary, 0.45f).copy(alpha = 0.72f)
                } else {
                    gyroSecondary.copy(alpha = 0.56f)
                }
                val turbineInnerRingColor = gyroSecondary.copy(alpha = if (night) 0.54f else 0.48f)
                val gyroOrbitColor = gyroSecondary.copy(alpha = if (night) 0.86f else 0.68f)

                val tailAccent = lerp(extended.accentContainer, extended.accent, if (night) 0.36f else 0.50f)
                    .copy(alpha = if (night) 0.60f else 0.68f)
                val leadingAccent = if (night) lerp(extended.accent, Color.White, 0.28f) else extended.accent
                val activeArcBrush = Brush.sweepGradient(
                    colorStops = arrayOf(
                        0.00f to tailAccent,
                        0.26f to extended.accent.copy(alpha = 0.92f),
                        0.52f to extended.accent,
                        0.74f to leadingAccent,
                        0.98f to tailAccent,
                        1.00f to tailAccent,
                    ),
                    center = center,
                )
                val filamentColor = lerp(extended.accent, Color.White, 0.58f).copy(alpha = 0.88f)
                val segmentGapColor = if (night) Color(0xFF060A12) else daySegmentGapColor
                val segmentGapWidth = 1.6.dp.toPx()
                val segmentUnits = Array(OUTER_ARC_SEGMENT_COUNT - 1) { i ->
                    val frac = (i + 1).toFloat() / OUTER_ARC_SEGMENT_COUNT
                    radialUnit(GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE * frac)
                }

                val outerHaloOnPaint = createNeonBloomPaint(
                    color = extended.accent.copy(alpha = if (night) 0.42f else 0.16f),
                    strokeWidthPx = 6.dp.toPx(),
                    blurRadiusPx = 14.dp.toPx(),
                )
                val outerHaloHighPaint = createNeonBloomPaint(
                    color = extended.accent.copy(alpha = if (night) 0.58f else 0.22f),
                    strokeWidthPx = 8.dp.toPx(),
                    blurRadiusPx = 16.dp.toPx(),
                )
                val outerHaloStandbyPaint = createNeonBloomPaint(
                    color = lerp(gyroSecondary, extended.accent, 0.35f).copy(alpha = if (night) 0.28f else 0.12f),
                    strokeWidthPx = 4.dp.toPx(),
                    blurRadiusPx = 11.dp.toPx(),
                )
                val innerCavityStandbyBloom = createNeonBloomPaint(
                    color = extended.accent.copy(alpha = if (night) 0.32f else 0.14f),
                    strokeWidthPx = 2.5.dp.toPx(),
                    blurRadiusPx = 8.dp.toPx(),
                )
                val arcWideBloomPaint = createNeonBloomPaint(
                    color = extended.accent.copy(alpha = if (night) 0.54f else 0.18f),
                    strokeWidthPx = trackStrokeWidth * 1.9f,
                    blurRadiusPx = 14.dp.toPx(),
                )
                val arcTightBloomPaint = createNeonBloomPaint(
                    color = lerp(extended.accent, Color.White, 0.22f).copy(alpha = if (night) 0.76f else 0.28f),
                    strokeWidthPx = trackStrokeWidth * 1.15f,
                    blurRadiusPx = 5.5.dp.toPx(),
                )
                val peakBloomPaint = createNeonBloomPaint(
                    color = extended.gaugePeak60.copy(alpha = if (night) 0.62f else 0.24f),
                    strokeWidthPx = trackStrokeWidth * 1.45f,
                    blurRadiusPx = 9.5.dp.toPx(),
                )
                val gyroBloomPaint = createNeonBloomPaint(
                    color = gyroSecondary.copy(alpha = if (night) 0.58f else 0.20f),
                    strokeWidthPx = 3.5.dp.toPx(),
                    blurRadiusPx = 5.dp.toPx(),
                )
                val tipBloomPaint = createNeonBloomPaint(
                    color = lerp(extended.accent, Color.White, 0.30f).copy(alpha = if (night) 0.88f else 0.34f),
                    strokeWidthPx = 0f,
                    blurRadiusPx = 10.dp.toPx(),
                    style = Paint.Style.FILL,
                )
                val ceremonyPulseBloomPaint = createNeonBloomPaint(
                    color = lerp(extended.accent, Color.White, 0.35f).copy(alpha = if (night) 0.90f else 0.45f),
                    strokeWidthPx = 4.5.dp.toPx(),
                    blurRadiusPx = 12.dp.toPx(),
                    style = Paint.Style.STROKE,
                )
                val scannerBeamBloomPaint = createNeonBloomPaint(
                    color = lerp(gyroSecondary, extended.accent, 0.45f).copy(alpha = if (night) 0.72f else 0.32f),
                    strokeWidthPx = 2.6.dp.toPx(),
                    blurRadiusPx = 6.dp.toPx(),
                    style = Paint.Style.STROKE,
                    cap = Paint.Cap.ROUND,
                )
                val scannerGrooveStroke = Stroke(
                    width = ((BEZEL_INNER_GYRO_OUTER_RATIO - BEZEL_INNER_GYRO_INNER_RATIO) * bezelHalf * 0.72f).coerceAtLeast(3.dp.toPx()),
                    cap = StrokeCap.Butt,
                )
                val scannerMidRadius = bezelHalf * BEZEL_INNER_GYRO_MID_RATIO
                val scannerTopLeft = Offset(center.x - scannerMidRadius, center.y - scannerMidRadius)
                val scannerSize = Size(scannerMidRadius * 2f, scannerMidRadius * 2f)
                val scannerTrailBrush = Brush.sweepGradient(
                    colorStops = arrayOf(
                        0.00f to Color.Transparent,
                        0.09f to gyroSecondary.copy(alpha = if (night) 0.16f else 0.10f),
                        0.15f to lerp(gyroSecondary, extended.accent, 0.50f).copy(alpha = if (night) 0.38f else 0.22f),
                        0.165f to Color.Transparent,
                        1.00f to Color.Transparent,
                    ),
                    center = center,
                )

                val dayDialFaceBrush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.00f to Color(0xFFFAFBFD),
                        0.78f to Color(0xFFEDF2F7),
                        1.00f to Color(0xFFD5E0EC),
                    ),
                    center = center,
                    radius = innerCavityRadius.coerceAtLeast(1f),
                )
                val glassSheenBrush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0.00f to Color.White.copy(alpha = if (night) 0.10f else 0.16f),
                        0.32f to Color.White.copy(alpha = if (night) 0.03f else 0.05f),
                        0.60f to Color.Transparent,
                        1.00f to Color.Transparent,
                    ),
                    start = Offset(center.x - outerRimRadius * 0.85f, center.y - outerRimRadius * 0.90f),
                    end = Offset(center.x + outerRimRadius * 0.40f, center.y + outerRimRadius * 0.35f),
                )

                val ambientGlowRadius = (outerRimRadius * 1.16f).coerceAtLeast(1f)
                fun buildAmbientBrush(innerAlpha: Float, secondaryAlpha: Float): Brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.00f to gyroSecondary.copy(alpha = secondaryAlpha),
                        0.52f to extended.accent.copy(alpha = innerAlpha),
                        0.82f to extended.accent.copy(alpha = innerAlpha * 0.38f),
                        1.00f to Color.Transparent,
                    ),
                    center = center,
                    radius = ambientGlowRadius,
                )
                val hubBrushOff = buildAmbientBrush(
                    innerAlpha = if (night) 0.09f else 0.02f,
                    secondaryAlpha = if (night) 0.07f else 0.01f,
                )
                val hubBrushArmed = buildAmbientBrush(
                    innerAlpha = if (night) 0.18f else 0.045f,
                    secondaryAlpha = if (night) 0.12f else 0.02f,
                )
                val hubBrushHigh = buildAmbientBrush(
                    innerAlpha = if (night) 0.28f else 0.07f,
                    secondaryAlpha = if (night) 0.16f else 0.03f,
                )

                val radialTicks = buildGaugeRadialTicks()
                val tickUnits = Array(radialTicks.size) { i -> radialUnit(radialTicks[i].angleDeg) }
                val minorTickInner = bezelHalf * (BEZEL_SPEED_TRACK_INNER_RATIO - 0.01f)
                val minorTickOuter = bezelHalf * (BEZEL_SPEED_TRACK_OUTER_RATIO + 0.015f)
                val majorTickInner = bezelHalf * (BEZEL_SPEED_TRACK_INNER_RATIO - 0.025f)
                val majorTickOuter = bezelHalf * (BEZEL_SPEED_TRACK_OUTER_RATIO + 0.035f)
                val peakTickInner = bezelHalf * (BEZEL_SPEED_TRACK_INNER_RATIO - 0.03f)
                val peakTickOuter = bezelHalf * (BEZEL_SPEED_TRACK_OUTER_RATIO + 0.05f)
                val minorTickWidth = 1.4.dp.toPx()
                val majorTickWidth = 2.1.dp.toPx()
                val peakTickWidth = 2.8.dp.toPx()
                val tickGlowWidth = 4.4.dp.toPx()
                val inactiveTickColor = if (night) {
                    Color(0xFF4C5E70)
                } else {
                    extended.hudReticle.copy(alpha = 0.80f)
                }
                val activeTickGlowColor = extended.accent.copy(alpha = 0.36f)
                val peakTickGlowColor = extended.gaugePeak60.copy(alpha = 0.42f)

                val vaneInactiveWidth = 1.15.dp.toPx()
                val vaneActiveWidth = 1.55.dp.toPx()
                val vaneGlowWidth = 3.6.dp.toPx()
                val vaneInactiveStopped = gyroSecondary.copy(alpha = if (night) 0.26f else 0.28f)
                val vaneInactiveArmed = gyroSecondary.copy(alpha = if (night) 0.48f else 0.44f)
                val vaneActiveColor = extended.accent.copy(alpha = if (night) 0.92f else 0.84f)
                val vaneActiveGlow = extended.accent.copy(alpha = 0.30f)

                val gyroMarkerInner = gyroOrbitRadius - 2.6.dp.toPx()
                val gyroMarkerOuter = gyroOrbitRadius + 2.6.dp.toPx()
                val gyroMarkerStroke = 1.15.dp.toPx()

                val tipGlowRadius = 9.dp.toPx()
                val tipCollarRadius = 5.2.dp.toPx()
                val tipCoreRadius = 2.4.dp.toPx()
                val tipNeedleInner = bezelHalf * BEZEL_SPEED_TRACK_INNER_RATIO
                val tipNeedleOuter = bezelHalf * (BEZEL_SPEED_TRACK_OUTER_RATIO + 0.035f)
                val tipNeedleWidth = 2.dp.toPx()
                val tipCoreColor = if (night) Color.White else extended.onAccent
                val tipNeedleColor = if (night) Color.White.copy(alpha = 0.95f) else extended.accent
                val standbyDotRadius = 3.2.dp.toPx()

                val staticBezelLayer = obtainGraphicsLayer()
                staticBezelLayer.record {
                    if (bezelDiameter > 0f) {
                        translate(left = center.x - bezelHalf, top = center.y - bezelHalf) {
                            with(bezelPainter) {
                                draw(size = Size(bezelDiameter, bezelDiameter))
                            }
                        }

                        drawArc(
                            color = if (night) Color(0x99050912) else Color(0xB81E2A38),
                            startAngle = GAUGE_START_ANGLE,
                            sweepAngle = GAUGE_SWEEP_ANGLE,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = trackStroke,
                        )

                        drawArc(
                            color = extended.gaugePeak60.copy(alpha = if (night) 0.68f else 0.78f),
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

                        val crossColor = gyroSecondary.copy(alpha = if (night) 0.34f else 0.36f)
                        val hairline = CockpitSpacing.hairline.toPx()
                        val crossIn = turbineInnerRadius
                        val crossOut = turbineOuterRadius + 2.dp.toPx()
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

                        if (!night) {
                            drawCircle(
                                brush = dayDialFaceBrush,
                                radius = innerCavityRadius,
                                center = center,
                            )
                            drawCircle(
                                color = Color(0xFF475A6E),
                                radius = innerCavityRadius,
                                center = center,
                                style = Stroke(width = 1.25.dp.toPx()),
                            )
                        }
                    }
                }

                val startUnit = radialUnit(GAUGE_START_ANGLE)
                val peakUnit = radialUnit(peakStartAngle)
                val capUnit = radialUnit(GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE)
                val zeroLabel = measurer.measure("0", labelStyle)
                val peakLabel = measurer.measure("60 피크", labelStyle)
                val capLabel = measurer.measure("80 상한", labelStyle)
                val foregroundLegendLayer = obtainGraphicsLayer()
                foregroundLegendLayer.record {
                    if (bezelDiameter > 0f) {
                        val gap = 3.dp.toPx()
                        val peakEdgeX = center.x + peakUnit.x * outerRimRadius + gap
                        val availRight = (size.width - peakEdgeX).coerceAtLeast(16.dp.toPx())
                        val labelScale = minOf(1f, availRight / peakLabel.size.width).coerceIn(0.68f, 1f)
                        fun legend(layout: TextLayoutResult, color: Color, origin: Offset) {
                            val clampedX = origin.x.coerceIn(0f, (size.width - layout.size.width * labelScale).coerceAtLeast(0f))
                            val clampedY = origin.y.coerceIn(0f, (size.height - layout.size.height * labelScale).coerceAtLeast(0f))
                            scale(labelScale, pivot = Offset(clampedX, clampedY)) {
                                drawText(layout, color, topLeft = Offset(clampedX, clampedY))
                            }
                        }
                        val peakPos = Offset(
                            x = center.x + peakUnit.x * outerRimRadius + gap,
                            y = center.y + peakUnit.y * outerRimRadius - peakLabel.size.height * labelScale * 0.7f,
                        )
                        val zeroPos = Offset(
                            x = center.x + startUnit.x * outerRimRadius - zeroLabel.size.width * labelScale - gap,
                            y = center.y + startUnit.y * outerRimRadius - zeroLabel.size.height * labelScale * 0.25f,
                        )
                        val capPos = Offset(
                            x = center.x + capUnit.x * outerRimRadius + gap,
                            y = center.y + capUnit.y * outerRimRadius - capLabel.size.height * labelScale * 0.25f,
                        )
                        legend(peakLabel, extended.gaugePeak60, peakPos)
                        legend(zeroLabel, labelColor, zeroPos)
                        legend(capLabel, labelColor, capPos)
                    }
                }

                onDrawBehind {
                    val slice = telemetryState.value
                    val isEngineOn = slice.isActiveOrStarting
                    val reducedMotion = motionState.reducedMotion
                    val ceremonySample = if (reducedMotion) null else motionState.currentCeremonySample()
                    val progress = if (reducedMotion) {
                        if (isEngineOn) cockpitPeakFeelProgress(slice.speedKmh) else 0f
                    } else {
                        motionState.springProgress
                    }.coerceIn(0f, 1f)
                    val sweep = GAUGE_SWEEP_ANGLE * progress
                    val armedOrAudible = isEngineOn && (progress > 0f || slice.isIdleEngineSoundAudible || slice.isRunning)
                    val standbyPulse = if (reducedMotion) 0.5f else motionState.standbyPulse
                    val glowStrength = if (reducedMotion) {
                        if (!isEngineOn) 0f else if (progress >= 0.45f) 1f else 0.55f
                    } else {
                        motionState.springGlow
                    }

                    if (bezelDiameter > 0f) {
                        val hubBrush = when {
                            !isEngineOn && ceremonySample == null -> hubBrushOff
                            glowStrength >= 0.72f || progress >= 0.45f -> hubBrushHigh
                            else -> hubBrushArmed
                        }
                        drawCircle(brush = hubBrush, radius = ambientGlowRadius, center = center)

                        drawIntoCanvas { canvas ->
                            val haloPaint = when {
                                !isEngineOn && ceremonySample == null -> {
                                    outerHaloStandbyPaint.alpha = ((if (night) 0.18f + 0.22f * standbyPulse else 0.08f + 0.08f * standbyPulse) * 255f).roundToInt()
                                    outerHaloStandbyPaint
                                }
                                glowStrength >= 0.72f || progress >= 0.45f -> outerHaloHighPaint
                                else -> outerHaloOnPaint
                            }
                            canvas.nativeCanvas.drawArc(outerRimRectF, 0f, 360f, false, haloPaint)
                        }
                    }

                    drawLayer(staticBezelLayer)

                    if (bezelDiameter > 0f) {
                        val gyroRot = if (reducedMotion) {
                            if (isEngineOn) gyroCounterRotationDeg(slice.speedKmh, slice.currentRpm) else 0f
                        } else {
                            motionState.gyroAngleDeg
                        }
                        rotate(degrees = -gyroRot, pivot = center) {
                            drawIntoCanvas { canvas ->
                                if (night && (isEngineOn || ceremonySample != null)) {
                                    for (arcStart in floatArrayOf(20f, 140f, 260f)) {
                                        canvas.nativeCanvas.drawArc(gyroOrbitRectF, arcStart, 64f, false, gyroBloomPaint)
                                    }
                                }
                            }
                            val orbitDrawColor = if (isEngineOn || ceremonySample != null) {
                                gyroOrbitColor
                            } else {
                                gyroOrbitColor.copy(alpha = if (night) 0.26f + 0.16f * standbyPulse else 0.30f)
                            }
                            for (arcStart in floatArrayOf(20f, 140f, 260f)) {
                                drawArc(orbitDrawColor, arcStart, 64f, false, gyroOrbitTopLeft, gyroOrbitSize, style = gyroOrbitStroke)
                            }
                            for (m in 0 until 12) {
                                val u = radialUnit(m * 30f)
                                drawLine(
                                    color = orbitDrawColor.copy(alpha = orbitDrawColor.alpha * 0.85f),
                                    start = center + u * gyroMarkerInner,
                                    end = center + u * gyroMarkerOuter,
                                    strokeWidth = gyroMarkerStroke,
                                )
                            }
                        }

                        if (!reducedMotion && (isEngineOn || ceremonySample != null)) {
                            val scannerAngle = motionState.scannerAngleDeg
                            rotate(degrees = scannerAngle, pivot = center) {
                                drawArc(
                                    brush = scannerTrailBrush,
                                    startAngle = 0f,
                                    sweepAngle = 56f,
                                    useCenter = false,
                                    topLeft = scannerTopLeft,
                                    size = scannerSize,
                                    style = scannerGrooveStroke,
                                )
                                val leadUnit = radialUnit(56f)
                                val beamIn = center + leadUnit * (bezelHalf * BEZEL_INNER_GYRO_INNER_RATIO)
                                val beamOut = center + leadUnit * (bezelHalf * BEZEL_INNER_GYRO_OUTER_RATIO)
                                drawIntoCanvas { canvas ->
                                    canvas.nativeCanvas.drawLine(beamIn.x, beamIn.y, beamOut.x, beamOut.y, scannerBeamBloomPaint)
                                }
                                drawLine(
                                    color = lerp(gyroSecondary, Color.White, 0.35f).copy(alpha = if (night) 0.82f else 0.52f),
                                    start = beamIn,
                                    end = beamOut,
                                    strokeWidth = 1.4.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                            }
                        }

                        val vaneRotation = if (reducedMotion) {
                            if (isEngineOn) turbineVaneRotationOffsetDeg(slice.speedKmh, slice.currentRpm) else 0f
                        } else {
                            (motionState.gyroAngleDeg * 0.35f) % TURBINE_VANE_STEP_DEG
                        }
                        val baseVaneColor = if (armedOrAudible || ceremonySample != null) vaneInactiveArmed else vaneInactiveStopped
                        for (i in 0 until TURBINE_VANE_COUNT) {
                            val angleDeg = i * TURBINE_VANE_STEP_DEG + vaneRotation
                            val (outerPt, innerPt) = turbineVaneEndpoints(center, radius, angleDeg)
                            val highlighted = (isEngineOn || ceremonySample != null) && turbineVaneIsHighlighted(angleDeg, progress)
                            if (highlighted) {
                                if (night) {
                                    drawLine(vaneActiveGlow, outerPt, innerPt, strokeWidth = vaneGlowWidth, cap = StrokeCap.Round)
                                }
                                drawLine(vaneActiveColor, outerPt, innerPt, strokeWidth = vaneActiveWidth, cap = StrokeCap.Round)
                            } else {
                                drawLine(baseVaneColor, outerPt, innerPt, strokeWidth = vaneInactiveWidth, cap = StrokeCap.Round)
                            }
                        }

                        if (!isEngineOn) {
                            val standbyGlowAlpha = if (night) 0.20f + 0.28f * standbyPulse else 0.10f + 0.10f * standbyPulse
                            innerCavityStandbyBloom.alpha = (standbyGlowAlpha * 255f).roundToInt().coerceIn(0, 255)
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.drawCircle(
                                    center.x,
                                    center.y,
                                    innerCavityRadius,
                                    innerCavityStandbyBloom,
                                )
                            }
                            drawCircle(
                                color = lerp(gyroSecondary, extended.accent, 0.45f).copy(
                                    alpha = if (night) 0.34f + 0.30f * standbyPulse else 0.36f,
                                ),
                                radius = innerCavityRadius,
                                center = center,
                                style = Stroke(width = 1.25.dp.toPx()),
                            )
                        }

                        if (ceremonySample != null && ceremonySample.pulseAlpha > 0.01f) {
                            val waveRadius = bezelHalf * ceremonySample.pulseRadiusRatio
                            val waveAlpha = ceremonySample.pulseAlpha * (if (night) 0.92f else 0.55f)
                            ceremonyPulseBloomPaint.alpha = (waveAlpha * 255f).roundToInt().coerceIn(0, 255)
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.drawCircle(center.x, center.y, waveRadius, ceremonyPulseBloomPaint)
                            }
                            drawCircle(
                                color = lerp(extended.accent, Color.White, 0.40f).copy(alpha = waveAlpha),
                                radius = waveRadius,
                                center = center,
                                style = Stroke(width = 2.dp.toPx()),
                            )
                        }

                        drawIntoCanvas { canvas ->
                            if (night || isEngineOn) {
                                canvas.nativeCanvas.drawArc(arcRectF, peakStartAngle, peakSweepAngle, false, peakBloomPaint)
                            }
                            if (sweep > 0f) {
                                canvas.nativeCanvas.drawArc(arcRectF, GAUGE_START_ANGLE, sweep, false, arcWideBloomPaint)
                                canvas.nativeCanvas.drawArc(arcRectF, GAUGE_START_ANGLE, sweep, false, arcTightBloomPaint)
                            }
                        }

                        if (sweep > 0f) {
                            rotate(degrees = GAUGE_START_ANGLE, pivot = center) {
                                drawArc(activeArcBrush, 0f, sweep, false, arcTopLeft, arcSize, style = trackStroke)
                                if (night) {
                                    drawArc(filamentColor, 0f, sweep, false, arcTopLeft, arcSize, style = filamentStroke)
                                }
                            }
                        }

                        val segIn = radius - trackStrokeWidth * 0.56f
                        val segOut = radius + trackStrokeWidth * 0.56f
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
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.drawCircle(tipCenter.x, tipCenter.y, tipGlowRadius, tipBloomPaint)
                            }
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
                            val standbyPos = center + startUnit * radius
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.drawCircle(standbyPos.x, standbyPos.y, tipGlowRadius * 0.78f, tipBloomPaint)
                            }
                            drawCircle(extended.accent, radius = standbyDotRadius, center = standbyPos)
                            drawCircle(tipCoreColor, radius = standbyDotRadius * 0.45f, center = standbyPos)
                        }

                        drawCircle(
                            brush = glassSheenBrush,
                            radius = outerRimRadius * 0.96f,
                            center = center,
                        )
                    }

                    drawLayer(foregroundLegendLayer)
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
    levelProvider: () -> Float = { level },
    peakLevelProvider: () -> Float = { 0f },
    showPeakHoldCap: Boolean = false,
) {
    val extended = LocalCockpitExtendedColors.current
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val activeSegments = activeVerticalMeterSegments(level)
    val barWidth = if (compact) 16.dp else 20.dp
    val colWidth = if (compact) 32.dp else 40.dp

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
                .height((meterHeight - 32.dp).coerceAtLeast(88.dp))
                .drawWithCache {
                    val railColor = extended.hudReticle.copy(alpha = if (night) 0.50f else 0.52f)
                    val trackColor = extended.gaugeTrack.copy(alpha = if (night) 0.85f else 0.72f)
                    val cornerPx = 1.5.dp.toPx()
                    val corner = CornerRadius(cornerPx, cornerPx)
                    val gap = 3.dp.toPx()
                    val insetX = 2.dp.toPx()
                    val segWidth = (size.width - insetX * 2f).coerceAtLeast(2f)
                    val totalGaps = gap * (VERTICAL_METER_SEGMENT_COUNT - 1)
                    val segHeight = ((size.height - totalGaps) / VERTICAL_METER_SEGMENT_COUNT).coerceAtLeast(2f)
                    val railStroke = 1.dp.toPx()
                    val peakCapHeight = (segHeight * 0.42f).coerceIn(2.dp.toPx(), segHeight)
                    val peakCapColor = if (night) lerp(peakColor, Color.White, 0.55f) else peakColor

                    val segBloomPaint = createNeonBloomPaint(
                        color = activeColor.copy(alpha = if (night) 0.65f else 0.20f),
                        strokeWidthPx = 0f,
                        blurRadiusPx = 5.5.dp.toPx(),
                        style = Paint.Style.FILL,
                    )
                    val peakBloomPaint = createNeonBloomPaint(
                        color = peakColor.copy(alpha = if (night) 0.70f else 0.22f),
                        strokeWidthPx = 0f,
                        blurRadiusPx = 5.5.dp.toPx(),
                        style = Paint.Style.FILL,
                    )
                    val peakCapBloomPaint = createNeonBloomPaint(
                        color = peakCapColor.copy(alpha = if (night) 0.88f else 0.30f),
                        strokeWidthPx = 0f,
                        blurRadiusPx = 6.dp.toPx(),
                        style = Paint.Style.FILL,
                    )

                    onDrawBehind {
                        drawLine(railColor, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = railStroke)
                        drawLine(railColor, Offset(size.width, 0f), Offset(size.width, size.height), strokeWidth = railStroke)

                        val liveSegments = activeVerticalMeterSegments(levelProvider())
                        val peakCapIdx = if (showPeakHoldCap) vuPeakCapSegmentIndex(peakLevelProvider()) else null

                        for (idx in 0 until VERTICAL_METER_SEGMENT_COUNT) {
                            val fromBottom = idx
                            val topY = size.height - (fromBottom + 1) * segHeight - fromBottom * gap
                            val lit = fromBottom < liveSegments
                            val isTopPeak = fromBottom >= VERTICAL_METER_SEGMENT_COUNT - 2
                            val segTopLeft = Offset(insetX, topY)
                            val segSize = Size(segWidth, segHeight)

                            if (lit) {
                                val segColor = if (isTopPeak) peakColor else activeColor
                                if (night) {
                                    drawIntoCanvas { canvas ->
                                        canvas.nativeCanvas.drawRoundRect(
                                            insetX,
                                            topY,
                                            insetX + segWidth,
                                            topY + segHeight,
                                            cornerPx,
                                            cornerPx,
                                            if (isTopPeak) peakBloomPaint else segBloomPaint,
                                        )
                                    }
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

                            if (peakCapIdx != null && fromBottom == peakCapIdx) {
                                if (night) {
                                    drawIntoCanvas { canvas ->
                                        canvas.nativeCanvas.drawRoundRect(
                                            insetX,
                                            topY,
                                            insetX + segWidth,
                                            topY + peakCapHeight,
                                            cornerPx,
                                            cornerPx,
                                            peakCapBloomPaint,
                                        )
                                    }
                                }
                                drawRoundRect(
                                    color = peakCapColor,
                                    topLeft = Offset(insetX, topY),
                                    size = Size(segWidth, peakCapHeight),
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
    val hairline = CockpitSpacing.hairline.toPx()
    val pipSize = 2.5.dp.toPx()
    val glowPaint = if (night) {
        createNeonBloomPaint(
            color = accentColor.copy(alpha = 0.55f),
            strokeWidthPx = 3.dp.toPx(),
            blurRadiusPx = 6.dp.toPx(),
            style = Paint.Style.STROKE,
            cap = Paint.Cap.SQUARE,
        )
    } else {
        null
    }

    fun bracket(corner: Offset, dirX: Float, dirY: Float) {
        val hEnd = corner + Offset(dirX * armX, 0f)
        val vEnd = corner + Offset(0f, dirY * armY)
        if (glowPaint != null) {
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawLine(corner.x, corner.y, hEnd.x, hEnd.y, glowPaint)
                canvas.nativeCanvas.drawLine(corner.x, corner.y, vEnd.x, vEnd.y, glowPaint)
            }
        }
        drawLine(accentColor, corner, hEnd, bracketStroke, cap = StrokeCap.Square)
        drawLine(accentColor, corner, vEnd, bracketStroke, cap = StrokeCap.Square)
        drawLine(color, hEnd + Offset(dirX * 3.dp.toPx(), 0f), hEnd + Offset(dirX * (3.dp.toPx() + ext), 0f), hairline)
        drawLine(color, vEnd + Offset(0f, dirY * 3.dp.toPx()), vEnd + Offset(0f, dirY * (3.dp.toPx() + ext)), hairline)
        val pipOffset = Offset(
            x = corner.x + dirX * 4.dp.toPx() - pipSize / 2f,
            y = corner.y + dirY * 4.dp.toPx() - pipSize / 2f,
        )
        drawRect(accentColor.copy(alpha = if (night) 0.82f else 0.58f), topLeft = pipOffset, size = Size(pipSize, pipSize))
    }

    bracket(Offset(inset, inset), 1f, 1f)
    bracket(Offset(size.width - inset, inset), -1f, 1f)
    bracket(Offset(inset, size.height - inset), 1f, -1f)
    bracket(Offset(size.width - inset, size.height - inset), -1f, -1f)
}
