package com.evexhaust.android.ui

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.avas.core.dsp.sfSpeedProgress
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.VolumeMode
import com.evexhaust.android.R
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val GAUGE_START_ANGLE = 135f
internal const val GAUGE_SWEEP_ANGLE = 270f
internal const val GAUGE_PEAK_PROGRESS = 0.95f

// Ratios relative to the 544px half-width of the extracted bezel.
internal const val BEZEL_OUTER_RIM_RATIO = 0.9325f
internal const val BEZEL_SPEED_TRACK_INNER_RATIO = 0.7625f
internal const val BEZEL_SPEED_TRACK_MID_RATIO = 0.785f
internal const val BEZEL_SPEED_TRACK_OUTER_RATIO = 0.8075f
internal const val BEZEL_PRIMARY_RING_INNER_RATIO = 0.5972f
internal const val BEZEL_PRIMARY_RING_OUTER_RATIO = 0.7625f
internal const val BEZEL_INNER_GYRO_INNER_RATIO = 0.5151f
internal const val BEZEL_INNER_GYRO_MID_RATIO = 0.5525f
internal const val BEZEL_INNER_GYRO_OUTER_RATIO = 0.5972f
internal const val BEZEL_INNER_CAVITY_RATIO = 0.4965f

internal const val TURBINE_VANE_COUNT = 24
internal const val TURBINE_VANE_STEP_DEG = 360f / TURBINE_VANE_COUNT
internal const val TURBINE_OUTER_RING_RATIO = 0.76f
internal const val TURBINE_INNER_RING_RATIO = 0.60f
internal const val TURBINE_VANE_OUTER_RATIO = 0.747f
internal const val TURBINE_VANE_INNER_X_RATIO = 0.012f
internal const val TURBINE_VANE_INNER_Y_RATIO = 0.722f

internal const val GYRO_ORBIT_RING_RATIO = 0.704f
internal const val VERTICAL_METER_SEGMENT_COUNT = 32
internal val MeterWidth = 60.dp
internal const val METER_RAIL_RATIO = 0.65f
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

internal fun cockpitPeakFeelProgress(
    speedKmh: Float,
    peakSpeedKmh: Int = SoundPeak.DEFAULT_KMH,
    responseCurve: SoundResponseCurve = SoundResponseCurve.RESPONSIVE,
): Float = sfSpeedProgress(speedKmh, peakSpeedKmh, responseCurve)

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

internal fun resolveGyroSecondaryColor(accent: Color): Color {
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
    return if (isCyanLike) Color(0xFF3BF5C8) else Color(0xFF29D4FF)
}

internal fun computeThrottleMeterLevel(
    speedKmh: Float,
    throttleLoad: Float,
    currentRpm: Float,
    isRunning: Boolean,
    peakSpeedKmh: Int = SoundPeak.DEFAULT_KMH,
    responseCurve: SoundResponseCurve = SoundResponseCurve.RESPONSIVE,
    throttleResponseEnabled: Boolean = true,
): Float {
    if (!isRunning || !throttleResponseEnabled) return 0f
    val safeThrottle = if (throttleLoad.isFinite()) throttleLoad.coerceIn(0f, 1f) else 0f
    val safeRpm = if (currentRpm.isFinite() && currentRpm > 0f) (currentRpm / 5500f).coerceIn(0f, 1f) else 0f
    val speedProgress = cockpitPeakFeelProgress(speedKmh, peakSpeedKmh, responseCurve)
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
    peakSpeedKmh: Int = SoundPeak.DEFAULT_KMH,
    responseCurve: SoundResponseCurve = SoundResponseCurve.RESPONSIVE,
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
    val dynamicDrive = 0.38f + 0.62f * cockpitPeakFeelProgress(safeSpeed, peakSpeedKmh, responseCurve)
    return (safeVol * modeGain * dynamicDrive).coerceIn(0f, 1f)
}

internal fun activeVerticalMeterSegments(
    level: Float,
    segmentCount: Int = VERTICAL_METER_SEGMENT_COUNT,
): Int {
    if (segmentCount <= 0 || !level.isFinite() || level <= 0.001f) return 0
    return (level.coerceIn(0f, 1f) * segmentCount).roundToInt().coerceIn(1, segmentCount)
}

internal fun radialUnit(angleDeg: Float): Offset {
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
    speedDial: Boolean = false,
) {
    val colors = LocalCockpitExtendedColors.current
    val accent = colors.bezelAccent
    val cyan = resolveGyroSecondaryColor(accent)
    val bezel = painterResource(R.drawable.cockpit_gauge_bezel)
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 148.dp, max = 384.dp)
            .testTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS)
            .clearAndSetSemantics {}
            .drawWithCache {
                val half = size.minDimension / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = half * BEZEL_SPEED_TRACK_MID_RATIO
                val band = half * (BEZEL_SPEED_TRACK_OUTER_RATIO - BEZEL_SPEED_TRACK_INNER_RATIO)
                val arcOrigin = center - Offset(radius, radius)
                val arcSize = Size(2f * radius, 2f * radius)
                val arcRect = RectF(arcOrigin.x, arcOrigin.y, center.x + radius, center.y + radius)
                val stroke = Stroke(width = band)
                val glow = createNeonBloomPaint(accent, band * 1.4f, half * 0.065f)
                val orbit = radius * GYRO_ORBIT_RING_RATIO
                val orbitOrigin = center - Offset(orbit, orbit)
                val orbitSize = Size(orbit * 2, orbit * 2)
                val scanner = Stroke(width = half * 0.025f)
                val trail = Brush.sweepGradient(
                    0f to Color.Transparent, 0.15f to cyan.copy(alpha = 0.46f),
                    0.16f to Color.Transparent, 1f to Color.Transparent, center = center,
                )
                val rim = obtainGraphicsLayer()
                rim.record {
                    translate(center.x - half, center.y - half) {
                        with(bezel) { draw(Size(half * 2, half * 2)) }
                    }
                }
                val ticks = buildGaugeRadialTicks()
                val units = ticks.map { radialUnit(it.angleDeg) }
                val peak = center + units[ticks.indexOfFirst { it.isPeakAnchor }] * (half * 0.91f)
                val marker = Path().apply {
                    moveTo(peak.x - half * 0.03f, peak.y - half * 0.03f)
                    lineTo(peak.x + half * 0.03f, peak.y - half * 0.03f)
                    lineTo(peak.x, peak.y + half * 0.03f)
                    close()
                }
                val vanes = List(TURBINE_VANE_COUNT) { turbineVaneEndpoints(center, radius, it * TURBINE_VANE_STEP_DEG) }
                onDrawBehind {
                    val slice = telemetryState.value
                    val active = slice.isActiveOrStarting
                    val reduced = motionState.reducedMotion
                    val ceremony = if (reduced) null else motionState.currentCeremonySample()
                    val progress = when {
                        speedDial -> if (active) (slice.speedKmh / SoundPeak.CAP_KMH).coerceIn(0f, 1f) else 0f
                        !reduced -> motionState.springProgress
                        active -> cockpitPeakFeelProgress(slice.speedKmh, slice.peakSpeedKmh, slice.soundResponseCurve)
                        else -> 0f
                    }
                    val sweep = GAUGE_SWEEP_ANGLE * progress
                    drawLayer(rim)
                    if (!speedDial) drawPath(marker, colors.gaugePeak60)
                    if (sweep > 0f) {
                        glow.alpha = (105 * if (reduced) 1f else motionState.springGlow).roundToInt()
                        drawIntoCanvas { it.nativeCanvas.drawArc(arcRect, GAUGE_START_ANGLE, sweep, false, glow) }
                        // Same 30 degree breaks as the exposed copper track, with a short first and last cell.
                        for (i in 0..9) {
                            val from = max(0f, i * 30f - 14.4f)
                            val to = min(sweep, i * 30f + 14.4f)
                            if (to > from) drawArc(accent, GAUGE_START_ANGLE + from, to - from, false, arcOrigin, arcSize, style = stroke)
                        }
                    }
                    for (i in ticks.indices) {
                        val tick = ticks[i]
                        val ink = when (classifyRadialTickZone(tick, progress)) {
                            GaugeTickZone.PEAK_ZONE -> CockpitNightOledExtendedColors.gaugePeak60
                            GaugeTickZone.ACTIVE -> accent
                            GaugeTickZone.INACTIVE -> continue
                        }
                        val length = if (tick.isMajor) 0.035f else 0.018f
                        drawLine(ink, center + units[i] * (half * 0.814f), center + units[i] * (half * (0.814f + length)), half * 0.007f)
                    }
                    if (active || ceremony != null) {
                        val gyro = if (reduced) turbineVaneRotationOffsetDeg(slice.speedKmh, slice.currentRpm) else -motionState.gyroAngleDeg
                        rotate(gyro, center) {
                            for (i in vanes.indices) {
                                val lit = turbineVaneIsHighlighted(i * TURBINE_VANE_STEP_DEG + gyro, progress)
                                val (outer, inner) = vanes[i]
                                drawLine(cyan.copy(alpha = if (lit) 0.78f else 0.25f), outer, inner, half * 0.006f)
                            }
                        }
                        if (!reduced) rotate(motionState.scannerAngleDeg, center) {
                            drawArc(trail, 0f, 56f, false, orbitOrigin, orbitSize, style = scanner)
                            drawArc(cyan, 55f, 1.5f, false, orbitOrigin, orbitSize, style = scanner)
                        }
                    }
                    if (ceremony != null) {
                        drawCircle(accent.copy(alpha = ceremony.pulseAlpha), half * ceremony.pulseRadiusRatio, center, style = Stroke(2.dp.toPx()))
                    }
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
    meterHeight: Dp,
    testTag: String,
    semanticDescription: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    levelProvider: () -> Float = { level },
    peakLevelProvider: () -> Float = { 0f },
    showPeakHoldCap: Boolean = false,
    onSpeedChange: ((Float) -> Unit)? = null,
) {
    val labelColor = CockpitColors.TextSecondary
    val rail = MainInstruments.steel
    val count = VERTICAL_METER_SEGMENT_COUNT
    val height = meterHeight * METER_RAIL_RATIO
    val width = 28.dp
    val caption = MaterialTheme.typography.labelMedium.copy(lineHeight = 1.35.em, letterSpacing = 0.sp)
    Column(
        modifier = modifier
            .width(MeterWidth)
            .semantics(mergeDescendants = true) { contentDescription = semanticDescription }
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.xs, Alignment.CenterVertically),
    ) {
        val labelHeight = if (compact) 18.dp else 28.dp
        Text(footerTag, modifier = Modifier.fillMaxWidth(0.94f).height(labelHeight), textAlign = TextAlign.Center,
            style = caption.withTabularNumerals().copy(fontWeight = FontWeight.Black, lineHeight = 1.2.em),
            color = if (level > 0f) activeColor else labelColor,
            maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(8.sp, 22.sp))
        Box(
            Modifier.width(CockpitSpacing.controlTargetMin).height(height).testTag("${testTag}_rail")
                .then(if (onSpeedChange == null) Modifier else Modifier.simulatorInput(onSpeedChange, ring = false)),
            contentAlignment = Alignment.Center,
        ) {
            Spacer(Modifier.width(width).height(height).drawWithCache {
                val step = size.height / (count + 1)
                val frame = Stroke(width = 1.dp.toPx())
                val corner = CornerRadius(2.dp.toPx())
                val inset = 4.dp.toPx()
                val cell = Size(size.width - 2 * inset, step * 0.7f)
                val track = Color(0xFF101C27)
                val glow = createNeonBloomPaint(activeColor, cell.width, 3.dp.toPx())
                onDrawBehind {
                    drawRoundRect(track, cornerRadius = corner)
                    drawRoundRect(rail, cornerRadius = corner, style = frame)
                    val lit = activeVerticalMeterSegments(levelProvider(), count)
                    val peak = if (showPeakHoldCap) vuPeakCapSegmentIndex(peakLevelProvider(), count) else null
                    if (lit > 0) drawIntoCanvas {
                        glow.alpha = 85
                        it.nativeCanvas.drawLine(center.x, size.height - step, center.x, size.height - step * lit, glow)
                    }
                    repeat(count) { i ->
                        val y = size.height - step * (i + 1)
                        if (i % 4 == 0) {
                            for (side in -1..1 step 2) {
                                val x = center.x + side * (size.width / 2 + inset)
                                drawLine(rail, Offset(x, y), Offset(x + side * inset, y), 0.8.dp.toPx())
                            }
                        }
                        val color = if (i < lit) activeColor else rail.copy(alpha = 0.32f)
                        drawRect(color, Offset(inset, y - cell.height / 2), cell)
                    }
                    if (peak != null) {
                        val y = size.height - step * (peak + 1)
                        drawLine(peakColor, Offset(-inset, y), Offset(size.width + inset, y), 3.dp.toPx())
                    }
                }
            })
        }
        Text(
            headerTag,
            modifier = Modifier.fillMaxWidth(0.9f).height(labelHeight),
            style = caption.withKoreanPhraseWrap().copy(fontWeight = FontWeight.Bold),
            softWrap = false,
            color = labelColor,
            maxLines = 1,
            textAlign = TextAlign.Center,
            autoSize = TextAutoSize.StepBased(8.sp, 13.sp, 0.25.sp),
        )
    }
}
