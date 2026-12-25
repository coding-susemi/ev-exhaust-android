package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.avas.core.telemetry.ExhaustPreset
import com.evexhaust.android.R
import com.evexhaust.android.session.RideMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val SHIFT_BAR_MAX_RPM = 8_000f
private const val SHIFT_BAR_CELL_COUNT = 64
private const val SHIFT_BAR_REDLINE_START = 56
private const val VOLUME_STEP = 0.05f
private val BadgeCutShape = CutCornerShape(topEnd = 6.dp, bottomStart = 6.dp, topStart = 2.dp, bottomEnd = 2.dp)

internal fun formatClusterDistanceKm(km: Float): String {
    val safe = if (km.isFinite()) km.coerceAtLeast(0f) else 0f
    return String.format(Locale.US, "%,.1f", safe)
}

internal fun formatClusterMaxSpeed(speedKmh: Float): String {
    val safe = if (speedKmh.isFinite()) speedKmh.coerceAtLeast(0f) else 0f
    return String.format(Locale.US, "%d", safe.roundToInt())
}

internal fun formatClusterDuration(elapsedSeconds: Long): String {
    val safe = elapsedSeconds.coerceAtLeast(0L)
    val hours = safe / 3_600L
    val minutes = (safe % 3_600L) / 60L
    val seconds = safe % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

internal fun resolveClusterSourceLabel(slice: CockpitTelemetrySlice): String = when {
    slice.selectedMode == RideMode.SIMULATOR -> "시뮬레이터"
    slice.bleCscConnected -> "BLE CSC"
    else -> "GPS"
}

internal fun computeShiftBarLitCells(currentRpm: Float, isActive: Boolean): Int {
    if (!isActive || !currentRpm.isFinite()) return 0
    return ((currentRpm.coerceIn(0f, SHIFT_BAR_MAX_RPM) / SHIFT_BAR_MAX_RPM) * SHIFT_BAR_CELL_COUNT)
        .roundToInt()
        .coerceIn(0, SHIFT_BAR_CELL_COUNT)
}

@Composable
internal fun LandscapeClusterScreen(
    state: RiderDashboardUiState,
    telemetryState: State<CockpitTelemetrySlice>,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCockpitExtendedColors.current
    val motionState = rememberCockpitMotionState(telemetryState)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag(DashboardTestTags.LANDSCAPE_CLUSTER_SCREEN)
            .drawBehind {
                drawRect(Color(0xFF060913))
                val gridStep = 38.dp.toPx()
                val gridColor = Color(0xFF1E2933).copy(alpha = 0.52f)
                var x = (size.width % gridStep) / 2f
                while (x < size.width) {
                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += gridStep
                }
                var y = (size.height % gridStep) / 2f
                while (y < size.height) {
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += gridStep
                }
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF0C1928).copy(alpha = 0.62f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.54f),
                        radius = size.maxDimension * 0.48f,
                    ),
                )
            }
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        val compactHeight = maxHeight < 340.dp
        val sideWidth = (maxWidth * 0.252f).coerceIn(170.dp, 224.dp)
        val columnGap = if (maxWidth >= 740.dp) 10.dp else 8.dp
        val slice = telemetryState.value
        val active = slice.isActiveOrStarting

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(if (compactHeight) 4.dp else 6.dp),
        ) {
            ClusterShiftBar(
                currentRpm = slice.currentRpm,
                isActive = active,
                accent = extended.accent,
                compact = compactHeight,
            )
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(columnGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ClusterLeftTripBank(
                    slice = slice,
                    isActive = active,
                    accent = extended.accent,
                    modifier = Modifier.width(sideWidth).fillMaxHeight(),
                )
                ClusterCenterTurbine(
                    telemetryState = telemetryState,
                    motionState = motionState,
                    actions = actions,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                ClusterRightControlBay(
                    state = state,
                    slice = slice,
                    motionState = motionState,
                    actions = actions,
                    compact = compactHeight,
                    modifier = Modifier.width(sideWidth).fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun ClusterShiftBar(
    currentRpm: Float,
    isActive: Boolean,
    accent: Color,
    compact: Boolean,
) {
    val litCount = computeShiftBarLitCells(currentRpm, isActive)
    val scaleLabels = remember { listOf("0", "1k", "2k", "3k", "4k", "5k", "6k", "7k", "8k") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.CLUSTER_SHIFT_BAR),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            scaleLabels.forEachIndexed { index, label ->
                val isRedline = index >= 7
                Text(
                    text = label,
                    color = if (isRedline) Color(0xFFFFBD23) else CockpitColors.TextSecondary,
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals().copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        lineHeight = 1.2.em,
                    ),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 18.dp else 22.dp),
        ) {
            val w = size.width
            val h = size.height
            val slant = (h * 0.34f).coerceAtMost(10.dp.toPx())
            val framePath = Path().apply {
                moveTo(1f, h - 1f)
                lineTo(slant + 1f, 1f)
                lineTo(w - 1f, 1f)
                lineTo(w - slant - 1f, h - 1f)
                close()
            }
            drawPath(
                path = framePath,
                brush = Brush.verticalGradient(listOf(Color(0xFF132334), Color(0xFF040910))),
            )
            drawPath(
                path = framePath,
                color = Color(0xFF5689A2),
                style = Stroke(width = 1.2.dp.toPx()),
            )
            drawLine(
                color = Color.White.copy(alpha = 0.22f),
                start = Offset(slant + 2f, 2f),
                end = Offset(w - 2f, 2f),
                strokeWidth = 0.9.dp.toPx(),
            )
            drawLine(
                color = MainInstruments.brand.copy(alpha = 0.85f),
                start = Offset(2f, h - 2f),
                end = Offset(slant + 1f, 2f),
                strokeWidth = 1.4.dp.toPx(),
            )
            drawLine(
                color = MainInstruments.brand.copy(alpha = 0.85f),
                start = Offset(w - slant - 1f, h - 2f),
                end = Offset(w - 2f, 2f),
                strokeWidth = 1.4.dp.toPx(),
            )

            val padLeft = slant + 3.dp.toPx()
            val padRight = slant + 3.dp.toPx()
            val usableW = (w - padLeft - padRight).coerceAtLeast(1f)
            val step = usableW / SHIFT_BAR_CELL_COUNT
            val cellW = (step * 0.75f).coerceAtLeast(1.5f)
            val cellSlant = h * 0.18f
            val topY = h * 0.16f
            val botY = h * 0.84f

            val redX = padLeft + step * SHIFT_BAR_REDLINE_START
            val redPath = Path().apply {
                moveTo(redX, topY - 1f)
                lineTo(w - 4f, topY - 1f)
                lineTo(w - slant - 3f, botY + 1f)
                lineTo(redX - cellSlant, botY + 1f)
                close()
            }
            drawPath(redPath, Color(0xFFFF7824).copy(alpha = 0.09f))
            drawPath(redPath, Color(0xFFFFBD23).copy(alpha = 0.36f), style = Stroke(width = 0.8.dp.toPx()))

            val brightAccent = lerp(accent, Color.White, 0.28f)
            repeat(SHIFT_BAR_CELL_COUNT) { i ->
                val lit = i < litCount
                val inRedline = i >= SHIFT_BAR_REDLINE_START
                val fill = when {
                    lit && inRedline -> Color(0xFFFF5A36)
                    lit && i >= litCount - 4 && litCount >= 8 -> brightAccent
                    lit -> accent
                    inRedline -> Color(0xFF6B3D1E)
                    else -> Color(0xFF283A4D)
                }
                val x0 = padLeft + i * step
                val cellPath = Path().apply {
                    moveTo(x0, topY)
                    lineTo(x0 + cellW, topY)
                    lineTo(x0 + cellW - cellSlant, botY)
                    lineTo(x0 - cellSlant, botY)
                    close()
                }
                drawPath(cellPath, fill)
            }
        }
    }
}

@Composable
private fun ClusterLeftTripBank(
    slice: CockpitTelemetrySlice,
    isActive: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val cyan = resolveGyroSecondaryColor(accent)
    Column(
        modifier = modifier.testTag(DashboardTestTags.CLUSTER_TRIP_BANK),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = MainInstruments.brand)) { append("EV EXHAUST") }
                withStyle(SpanStyle(color = CockpitColors.TextSecondary)) { append(" // ") }
                withStyle(SpanStyle(color = if (isActive) accent else cyan)) {
                    append(if (isActive) "LIVE" else "STANDBY")
                }
            },
            modifier = Modifier.fillMaxWidth().padding(top = 1.dp),
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Black,
                lineHeight = 1.25.em,
                letterSpacing = 0.01.em,
            ),
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 13.5.sp),
            maxLines = 1,
            softWrap = false,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(CockpitShapes.cutCard)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF102033), Color(0xFF08111C), Color(0xFF050B13)),
                    ),
                )
                .border(
                    width = 1.2.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            Color(0xFF789BB2),
                            Color(0xFF2E4A5E),
                            Color(0xFF48758D),
                            MainInstruments.brand.copy(alpha = 0.72f),
                        ),
                    ),
                    shape = CockpitShapes.cutCard,
                )
                .drawBehind {
                    val stroke = 1.6.dp.toPx()
                    val m = 2.dp.toPx()
                    val bracket = 22.dp.toPx()
                    drawLine(MainInstruments.brand, Offset(10.dp.toPx(), m), Offset(10.dp.toPx() + bracket, m), stroke)
                    drawLine(MainInstruments.brand, Offset(m, 10.dp.toPx()), Offset(m, 10.dp.toPx() + bracket), stroke)
                    drawLine(
                        MainInstruments.brand,
                        Offset(size.width - 10.dp.toPx() - bracket, size.height - m),
                        Offset(size.width - 10.dp.toPx(), size.height - m),
                        stroke,
                    )
                    drawLine(
                        MainInstruments.brand,
                        Offset(size.width - m, size.height - 10.dp.toPx() - bracket),
                        Offset(size.width - m, size.height - 10.dp.toPx()),
                        stroke,
                    )
                    drawLine(
                        cyan.copy(alpha = 0.72f),
                        Offset(14.dp.toPx(), size.height - m),
                        Offset(size.width * 0.68f, size.height - m),
                        1.3.dp.toPx(),
                    )
                    val tickW = 1.1.dp.toPx()
                    repeat(3) { idx ->
                        val topX = size.width - 26.dp.toPx() + idx * 6.dp.toPx()
                        drawLine(
                            MainInstruments.brand.copy(alpha = 0.8f),
                            Offset(topX, m),
                            Offset(topX + 4.dp.toPx(), m + 4.dp.toPx()),
                            tickW,
                        )
                        val botX = 12.dp.toPx() + idx * 6.dp.toPx()
                        drawLine(
                            MainInstruments.steel.copy(alpha = 0.7f),
                            Offset(botX, size.height - m - 4.dp.toPx()),
                            Offset(botX + 4.dp.toPx(), size.height - m),
                            tickW,
                        )
                    }
                }
                .padding(horizontal = 11.dp, vertical = 4.dp),
        ) {
            Column(Modifier.fillMaxSize()) {
                ClusterTripStatRow(
                    label = "ODO",
                    value = formatClusterDistanceKm(slice.odometerKm),
                    unit = "km",
                    valueColor = accent,
                    modifier = Modifier.weight(1f),
                )
                HorizontalDivider(thickness = 1.dp, color = Color(0xFF26394C))
                ClusterTripStatRow(
                    label = "TRIP",
                    value = formatClusterDistanceKm(slice.tripDistanceKm),
                    unit = "km",
                    valueColor = accent,
                    modifier = Modifier.weight(1f),
                )
                HorizontalDivider(thickness = 1.dp, color = Color(0xFF26394C))
                ClusterTripStatRow(
                    label = "MAX",
                    value = formatClusterMaxSpeed(slice.maxSpeedKmh),
                    unit = "km/h",
                    valueColor = CockpitColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                HorizontalDivider(thickness = 1.dp, color = Color(0xFF26394C))
                ClusterTripStatRow(
                    label = "주행 시간",
                    value = formatClusterDuration(slice.rideElapsedSeconds),
                    unit = "",
                    valueColor = CockpitColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ClusterTripStatRow(
    label: String,
    value: String,
    unit: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            color = CockpitColors.TextSecondary,
            style = MaterialTheme.typography.labelMedium.withKoreanPhraseWrap().copy(
                fontWeight = FontWeight.Bold,
                lineHeight = 1.25.em,
            ),
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.5.sp),
            maxLines = 1,
            softWrap = false,
            modifier = if (unit.isEmpty()) Modifier.weight(0.48f) else Modifier.width(42.dp),
        )
        Text(
            text = value,
            color = valueColor,
            style = MaterialTheme.typography.titleMedium.withTabularNumerals().copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.03).em,
                lineHeight = 1.2.em,
            ),
            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 17.sp),
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
        if (unit.isNotEmpty()) {
            Text(
                text = unit,
                color = CockpitColors.TextSecondary,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 1.2.em,
                ),
                autoSize = TextAutoSize.StepBased(minFontSize = 7.5.sp, maxFontSize = 10.5.sp),
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.End,
                modifier = Modifier.width(30.dp),
            )
        }
    }
}

@Composable
private fun ClusterCenterTurbine(
    telemetryState: State<CockpitTelemetrySlice>,
    motionState: CockpitMotionState,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCockpitExtendedColors.current
    val slice = telemetryState.value
    val active = slice.isActiveOrStarting

    val throttleEnabled = slice.throttleResponseEnabled
    val throttleLevel = if (active) {
        computeThrottleMeterLevel(
            peakSpeedKmh = slice.peakSpeedKmh,
            responseCurve = slice.soundResponseCurve,
            speedKmh = slice.speedKmh,
            throttleLoad = slice.throttleLoad,
            currentRpm = slice.currentRpm,
            isRunning = slice.isRunning,
            throttleResponseEnabled = throttleEnabled,
        )
    } else 0f
    val audioLevel = if (active) {
        computeAudioOutputMeterLevel(
            peakSpeedKmh = slice.peakSpeedKmh,
            responseCurve = slice.soundResponseCurve,
            activeVolume = slice.activeVolume,
            isRunning = slice.isRunning,
            isUserMuted = slice.isUserMuted,
            isSafetyMuted = slice.isSafetyMuted,
            speedKmh = slice.speedKmh,
            isIdleEngineSoundAudible = slice.isIdleEngineSoundAudible,
            volumeMode = slice.activeVolumeMode,
        )
    } else 0f

    val throttlePct = (throttleLevel * 100f).roundToInt()
    val audioPct = (audioLevel * 100f).roundToInt()
    val isAudioMuted = slice.isUserMuted || slice.isSafetyMuted
    val audioFooter = if (active && isAudioMuted) "MUTE" else "$audioPct%"

    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        val plateHeight = 34.dp
        val plateWidth = minOf(102.dp, (maxWidth - 20.dp) / 2)
        val meterWidth = 48.dp
        val dialBudgetW = (maxWidth - meterWidth * 2 - 8.dp).coerceAtLeast(148.dp)
        val dialBudgetH = (maxHeight - plateHeight - 6.dp).coerceAtLeast(148.dp)
        val diameter = minOf(dialBudgetW, dialBudgetH, 256.dp)
        val dialCenterY = diameter / 2
        val plateTop = maxHeight - plateHeight
        val hud = GaugeHud(
            diameter = diameter,
            plateOffset = (maxWidth - plateWidth) / 2 - 4.dp,
            plateTop = plateTop - dialCenterY,
            stacked = false,
        )
        val plateFontSize = rememberUnifiedHudFontSize(
            peakSpeedKmh = slice.peakSpeedKmh,
            includeLimit = true,
            plateWidth = plateWidth,
            plateHeight = plateHeight,
            plateLamp = HudTokens.lampSize,
            chipMetrics = null,
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(diameter),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                VerticalMicroMeter(
                    modifier = Modifier.requiredWidth(meterWidth),
                    headerTag = "스로틀",
                    footerTag = if (throttleEnabled) "$throttlePct%" else "OFF",
                    level = if (throttleEnabled) throttleLevel else 0f,
                    activeColor = extended.accent,
                    peakColor = extended.gaugePeak60,
                    meterHeight = diameter,
                    testTag = DashboardTestTags.THROTTLE_VERTICAL_METER,
                    semanticDescription = if (throttleEnabled) {
                        "스로틀 출력 $throttlePct%"
                    } else {
                        "스로틀 반응 꺼짐 (순수 속도 비례)"
                    },
                    compact = true,
                    levelProvider = { if (!active) 0f else if (motionState.reducedMotion) throttleLevel else motionState.throttleSpringLevel },
                    peakLevelProvider = {
                        if (!active || !throttleEnabled) {
                            0f
                        } else if (motionState.reducedMotion) {
                            throttleLevel
                        } else {
                            motionState.throttlePeakLevel
                        }
                    },
                    showPeakHoldCap = active && slice.isRunning && throttleEnabled,
                )
                Box(
                    modifier = Modifier.size(diameter),
                    contentAlignment = Alignment.Center,
                ) {
                    CockpitTelemetryGauge(
                        telemetryState = telemetryState,
                        motionState = motionState,
                        modifier = Modifier.size(diameter),
                        speedDial = false,
                    )
                    ClusterDialCavityAndTipOverlay(
                        telemetryState = telemetryState,
                        motionState = motionState,
                        diameter = diameter,
                        accent = extended.accent,
                    )
                    GaugeTraces(hud, slice.peakSpeedKmh, simulator = false)
                    GaugeCallouts(diameter)
                    GaugeIgnitionDialOverlay(
                        isEngineOn = active,
                        compact = diameter < 220.dp,
                        gaugeSize = diameter,
                        standbyPulseProvider = { if (motionState.reducedMotion) 0.5f else motionState.standbyPulse },
                        onToggleIgnition = actions.onToggleStartStop,
                        centerOnly = false,
                        showStandbyGlyph = false,
                    )
                    SpeedReadout(
                        telemetryState = telemetryState,
                        diameter = diameter,
                        reducedMotion = motionState.reducedMotion,
                        integerSpeed = true,
                        standby = !active,
                    )
                }
                VerticalMicroMeter(
                    modifier = Modifier.requiredWidth(meterWidth),
                    headerTag = "출력",
                    footerTag = audioFooter,
                    level = audioLevel,
                    activeColor = if (isAudioMuted && active) MainInstruments.stopHint else MainInstruments.output,
                    peakColor = extended.gaugePeak60,
                    meterHeight = diameter,
                    testTag = DashboardTestTags.AUDIO_OUTPUT_VERTICAL_METER,
                    semanticDescription = if (isAudioMuted) "배기음 출력 음소거" else "배기음 출력 $audioPct%",
                    compact = true,
                    levelProvider = { if (!active) 0f else if (motionState.reducedMotion) audioLevel else motionState.audioSpringLevel },
                    peakLevelProvider = { if (!active) 0f else if (motionState.reducedMotion) audioLevel else motionState.audioPeakLevel },
                    showPeakHoldCap = active && slice.isRunning && !isAudioMuted,
                )
            }
        }

        GaugePlate(
            peak = slice.peakSpeedKmh,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 4.dp)
                .size(plateWidth, plateHeight),
            lampSize = HudTokens.lampSize,
            fontSize = plateFontSize,
        )
        GaugePlate(
            peak = null,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 4.dp)
                .size(plateWidth, plateHeight),
            lampSize = HudTokens.lampSize,
            fontSize = plateFontSize,
        )
    }
}

@Composable
private fun ClusterDialCavityAndTipOverlay(
    telemetryState: State<CockpitTelemetrySlice>,
    motionState: CockpitMotionState,
    diameter: Dp,
    accent: Color,
) {
    val cyan = resolveGyroSecondaryColor(accent)
    Spacer(
        Modifier
            .size(diameter)
            .drawWithCache {
                val half = size.minDimension / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                val cavityRadius = half * 0.49f
                val cavityBrush = Brush.radialGradient(
                    0f to Color(0xFF0B1727).copy(alpha = 0.72f),
                    0.72f to Color(0xFF050B14).copy(alpha = 0.88f),
                    1f to Color(0xFF03070E).copy(alpha = 0.86f),
                    center = center,
                    radius = cavityRadius,
                )
                val standbyRingRadius = half * 0.555f
                val trackRadius = half * BEZEL_SPEED_TRACK_MID_RATIO
                onDrawBehind {
                    val slice = telemetryState.value
                    val active = slice.isActiveOrStarting
                    drawCircle(brush = cavityBrush, radius = cavityRadius, center = center)
                    if (!active) {
                        drawCircle(
                            color = cyan.copy(alpha = 0.42f),
                            radius = standbyRingRadius,
                            center = center,
                            style = Stroke(width = 3.2.dp.toPx()),
                        )
                        drawCircle(
                            color = cyan.copy(alpha = 0.88f),
                            radius = standbyRingRadius,
                            center = center,
                            style = Stroke(width = 1.4.dp.toPx()),
                        )
                    } else {
                        val progress = if (motionState.reducedMotion) {
                            cockpitPeakFeelProgress(slice.speedKmh, slice.peakSpeedKmh, slice.soundResponseCurve)
                        } else {
                            motionState.springProgress
                        }
                        if (progress > 0.005f) {
                            val angleDeg = GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE * progress
                            val tip = center + radialUnit(angleDeg) * trackRadius
                            drawCircle(accent.copy(alpha = 0.36f), radius = 8.5.dp.toPx(), center = tip)
                            drawCircle(accent, radius = 5.2.dp.toPx(), center = tip)
                            drawCircle(Color.White, radius = 2.9.dp.toPx(), center = tip)
                        }
                    }
                }
            },
    )
}

@Composable
private fun ClusterRightControlBay(
    state: RiderDashboardUiState,
    slice: CockpitTelemetrySlice,
    motionState: CockpitMotionState,
    actions: DashboardActions,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCockpitExtendedColors.current
    val cyan = resolveGyroSecondaryColor(extended.accent)
    val active = slice.isActiveOrStarting
    val isAudioMuted = slice.isUserMuted || slice.isSafetyMuted
    val volumePct = (state.activeVolume.coerceIn(0f, 1f) * 100f).roundToInt()
    val audioLevel = if (active) {
        computeAudioOutputMeterLevel(
            peakSpeedKmh = slice.peakSpeedKmh,
            responseCurve = slice.soundResponseCurve,
            activeVolume = slice.activeVolume,
            isRunning = slice.isRunning,
            isUserMuted = slice.isUserMuted,
            isSafetyMuted = slice.isSafetyMuted,
            speedKmh = slice.speedKmh,
            isIdleEngineSoundAudible = slice.isIdleEngineSoundAudible,
            volumeMode = slice.activeVolumeMode,
        )
    } else 0f

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        ClusterModeSwitchButton(
            label = "일반 모드",
            toLandscape = false,
            onClick = actions.onExitClusterMode,
            testTag = DashboardTestTags.GENERAL_MODE_BUTTON,
            modifier = Modifier.fillMaxWidth(),
        )

        ClusterSourceBadge(
            sourceLabel = resolveClusterSourceLabel(slice),
            isBle = slice.bleCscConnected && slice.selectedMode != RideMode.SIMULATOR,
            isSafetyMuted = slice.isSafetyMuted,
            accent = extended.accent,
            cyan = cyan,
            compact = compact,
        )

        ClusterPresetDropdownKey(
            activePreset = state.activePreset,
            accent = extended.accent,
            onSelectPreset = actions.onSelectPreset,
        )

        ClusterWaveformBay(
            active = active && !isAudioMuted,
            level = if (motionState.reducedMotion) audioLevel else motionState.audioSpringLevel.coerceAtLeast(audioLevel * 0.6f),
            phaseDeg = if (motionState.reducedMotion) 0f else motionState.gyroAngleDeg,
            cyan = cyan,
            compact = compact,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CockpitTogglePlate(
                label = "기어 변속",
                checked = state.isVirtualShiftEnabled,
                testTag = DashboardTestTags.CLUSTER_VIRTUAL_SHIFT_SWITCH,
                onCheckedChange = actions.onVirtualShiftEnabledChange,
                modifier = Modifier.weight(1f),
                height = CockpitSpacing.controlTargetMin,
                compact = true,
                stackedPill = true,
                animLabelPrefix = "clusterShift",
            )
            CockpitTogglePlate(
                label = "스로틀",
                semanticLabel = "스로틀 반응",
                checked = state.isThrottleResponseEnabled,
                testTag = DashboardTestTags.CLUSTER_THROTTLE_RESPONSE_SWITCH,
                onCheckedChange = actions.onThrottleResponseEnabledChange,
                modifier = Modifier.weight(1f),
                height = CockpitSpacing.controlTargetMin,
                compact = true,
                stackedPill = true,
                animLabelPrefix = "clusterThrottle",
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "출력 볼륨",
                    color = CockpitColors.TextSecondary,
                    style = MaterialTheme.typography.labelMedium.withKoreanPhraseWrap().copy(
                        fontWeight = FontWeight.Bold,
                        lineHeight = 1.25.em,
                    ),
                    autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.5.sp),
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = if (isAudioMuted) "음소거" else "$volumePct%",
                    color = if (isAudioMuted) MainInstruments.stopHint else CockpitColors.TextPrimary,
                    style = MaterialTheme.typography.labelLarge.withTabularNumerals().copy(
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 1.25.em,
                    ),
                    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.5.sp),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ClusterVolumeStepKey(
                    isPlus = false,
                    cyan = cyan,
                    onClick = { actions.onVolumeChange((state.activeVolume - VOLUME_STEP).coerceIn(0f, 1f)) },
                    testTag = DashboardTestTags.CLUSTER_VOLUME_DOWN_BUTTON,
                    description = "볼륨 낮추기",
                    modifier = Modifier.weight(1f),
                )
                ClusterMuteKey(
                    muted = isAudioMuted,
                    accent = extended.accent,
                    onClick = actions.onToggleMute,
                    modifier = Modifier.weight(1f),
                )
                ClusterVolumeStepKey(
                    isPlus = true,
                    cyan = cyan,
                    onClick = { actions.onVolumeChange((state.activeVolume + VOLUME_STEP).coerceIn(0f, 1f)) },
                    testTag = DashboardTestTags.CLUSTER_VOLUME_UP_BUTTON,
                    description = "볼륨 높이기",
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ClusterSourceBadge(
    sourceLabel: String,
    isBle: Boolean,
    isSafetyMuted: Boolean,
    accent: Color,
    cyan: Color,
    compact: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (compact) 24.dp else 26.dp)
            .testTag(DashboardTestTags.CLUSTER_SOURCE_BADGE)
            .clip(BadgeCutShape)
            .background(Brush.verticalGradient(listOf(Color(0xFF0F2430), Color(0xFF08141D))))
            .border(
                width = 1.dp,
                brush = Brush.horizontalGradient(listOf(cyan.copy(alpha = 0.68f), Color(0xFF235F73), cyan.copy(alpha = 0.55f))),
                shape = BadgeCutShape,
            )
            .padding(horizontal = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(13.dp)) {
                val u = size.minDimension / 24f
                val stroke = Stroke(width = 2.0f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
                if (isBle) {
                    val path = Path().apply {
                        moveTo(6f * u, 7f * u)
                        lineTo(17f * u, 17f * u)
                        lineTo(12f * u, 22f * u)
                        lineTo(12f * u, 2f * u)
                        lineTo(17f * u, 7f * u)
                        lineTo(6f * u, 17f * u)
                    }
                    drawPath(path, cyan, style = stroke)
                } else {
                    drawCircle(cyan, radius = 4.5f * u, style = stroke)
                    drawCircle(cyan, radius = 9.5f * u, style = Stroke(width = 1.4f * u))
                }
            }
            Text(
                text = sourceLabel,
                color = accent,
                style = MaterialTheme.typography.labelMedium.withKoreanPhraseWrap().copy(
                    fontWeight = FontWeight.Bold,
                    lineHeight = 1.2.em,
                ),
                autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.5.sp),
                maxLines = 1,
                softWrap = false,
            )
        }
        Text(
            text = if (isSafetyMuted) "출력 차단" else "상시 켜짐",
            color = if (isSafetyMuted) MainInstruments.stopHint else Color(0xFFC7D4E5),
            style = MaterialTheme.typography.labelMedium.withKoreanPhraseWrap().copy(
                fontWeight = FontWeight.Bold,
                lineHeight = 1.2.em,
            ),
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.sp),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun ClusterPresetDropdownKey(
    activePreset: ExhaustPreset,
    accent: Color,
    onSelectPreset: (ExhaustPreset) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val presetTitle = activePreset.toKoreanTitle()
    Box(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(CockpitSpacing.controlTargetMin)
                .testTag(DashboardTestTags.CLUSTER_PRESET_BUTTON)
                .clickable(role = Role.Button, onClickLabel = "배기음 프리셋 선택") { expanded = true },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.cockpit_key_on),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 13.dp, end = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Canvas(Modifier.size(16.dp)) {
                    val heights = floatArrayOf(0.28f, 0.62f, 0.96f, 0.56f, 0.24f)
                    val step = size.width / (heights.size + 1)
                    val sw = 1.7.dp.toPx()
                    heights.forEachIndexed { idx, frac ->
                        val x = step * (idx + 1)
                        val half = size.height * frac / 2f
                        drawLine(accent, Offset(x, center.y - half), Offset(x, center.y + half), sw, StrokeCap.Round)
                    }
                }
                Text(
                    text = presetTitle,
                    modifier = Modifier.weight(1f),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap().copy(
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 1.25.em,
                        shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 1.5f), 4f),
                    ),
                    autoSize = TextAutoSize.StepBased(minFontSize = 8.5.sp, maxFontSize = 13.5.sp),
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                )
                Canvas(Modifier.size(13.dp)) {
                    val path = Path().apply {
                        moveTo(size.width * 0.18f, size.height * 0.34f)
                        lineTo(size.width * 0.50f, size.height * 0.68f)
                        lineTo(size.width * 0.82f, size.height * 0.34f)
                    }
                    drawPath(path, Color(0xFFF4F7FB), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = CockpitShapes.cutCard,
            containerColor = CockpitColors.Surface,
            border = BorderStroke(CockpitSpacing.hairline, LocalCockpitExtendedColors.current.cutCornerStroke),
        ) {
            ExhaustPreset.entries.forEach { preset ->
                val selected = preset == activePreset
                DropdownMenuItem(
                    text = {
                        Text(
                            text = preset.toKoreanTitle(),
                            color = if (selected) accent else CockpitColors.TextPrimary,
                            style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap().copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelectPreset(preset)
                    },
                    modifier = Modifier.testTag(DashboardTestTags.presetCardTag(preset)),
                )
            }
        }
    }
}

@Composable
private fun ClusterWaveformBay(
    active: Boolean,
    level: Float,
    phaseDeg: Float,
    cyan: Color,
    compact: Boolean,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (compact) 22.dp else 28.dp)
            .testTag(DashboardTestTags.CLUSTER_WAVEFORM_BAY),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.cockpit_metal_card_bg),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 11.dp, vertical = if (compact) 4.dp else 5.dp)
                .background(Color(0xFF050B13).copy(alpha = 0.76f)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize().padding(horizontal = 3.dp, vertical = 2.dp)) {
                val barCount = 46
                val step = size.width / barCount
                val sw = (step * 0.56f).coerceIn(1.5f, 3.dp.toPx())
                val midY = size.height / 2f
                val maxHalf = (size.height * 0.46f).coerceAtLeast(2f)
                val amp = if (active) level.coerceIn(0.18f, 1f) else 0f
                val phaseRad = phaseDeg * 0.045f
                repeat(barCount) { i ->
                    val x = step * (i + 0.5f)
                    val envelope = sin(i * 0.19f + phaseRad).let { it * it }
                    val harmonic = abs(cos(i * 0.76f + phaseRad * 1.3f))
                    val halfH = if (active) {
                        (1.5f + maxHalf * amp * (0.18f + 0.82f * harmonic * (0.25f + 0.75f * envelope)))
                            .coerceAtMost(maxHalf)
                    } else {
                        1.2f
                    }
                    drawLine(
                        color = if (active) cyan else cyan.copy(alpha = 0.55f),
                        start = Offset(x, midY - halfH),
                        end = Offset(x, midY + halfH),
                        strokeWidth = sw,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

@Composable
private fun ClusterVolumeStepKey(
    isPlus: Boolean,
    cyan: Color,
    onClick: () -> Unit,
    testTag: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(CockpitSpacing.controlTargetMin)
            .testTag(testTag)
            .semantics { contentDescription = description },
        shape = CockpitShapes.control,
        color = Color.Transparent,
        border = BorderStroke(
            width = 1.3.dp,
            brush = Brush.linearGradient(
                listOf(cyan.copy(alpha = 0.75f), Color(0xFF3C6178), MainInstruments.brand.copy(alpha = 0.68f)),
            ),
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF132638), Color(0xFF091420), Color(0xFF050B12))))
                .drawBehind {
                    drawLine(cyan.copy(alpha = 0.35f), Offset(6.dp.toPx(), 1.5.dp.toPx()), Offset(size.width - 10.dp.toPx(), 1.5.dp.toPx()), 1.2.dp.toPx())
                    drawLine(cyan.copy(alpha = 0.42f), Offset(10.dp.toPx(), size.height - 1.5.dp.toPx()), Offset(size.width - 6.dp.toPx(), size.height - 1.5.dp.toPx()), 1.2.dp.toPx())
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(18.dp)) {
                val sw = 2.1.dp.toPx()
                val ink = CockpitColors.TextPrimary
                drawLine(ink, Offset(size.width * 0.16f, center.y), Offset(size.width * 0.84f, center.y), sw, StrokeCap.Round)
                if (isPlus) {
                    drawLine(ink, Offset(center.x, size.height * 0.16f), Offset(center.x, size.height * 0.84f), sw, StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
private fun ClusterMuteKey(
    muted: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = if (muted) MainInstruments.stopHint else accent
    Box(
        modifier = modifier
            .height(CockpitSpacing.controlTargetMin)
            .testTag(DashboardTestTags.CLUSTER_MUTE_BUTTON)
            .semantics { contentDescription = if (muted) "음소거 해제" else "음소거" }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.cockpit_mute),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )
        Canvas(Modifier.size(20.dp)) {
            val u = size.minDimension / 24f
            val sw = 2.0f * u
            val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val body = Path().apply {
                moveTo(3f * u, 9f * u)
                lineTo(7f * u, 9f * u)
                lineTo(12f * u, 5f * u)
                lineTo(12f * u, 19f * u)
                lineTo(7f * u, 15f * u)
                lineTo(3f * u, 15f * u)
                close()
            }
            drawPath(body, tint, style = stroke)
            if (muted) {
                drawLine(tint, Offset(15.5f * u, 9f * u), Offset(21f * u, 15f * u), sw, StrokeCap.Round)
                drawLine(tint, Offset(21f * u, 9f * u), Offset(15.5f * u, 15f * u), sw, StrokeCap.Round)
            } else {
                val wave1 = Path().apply {
                    moveTo(15.5f * u, 9f * u)
                    quadraticTo(18.5f * u, 12f * u, 15.5f * u, 15f * u)
                }
                val wave2 = Path().apply {
                    moveTo(18.5f * u, 6f * u)
                    quadraticTo(23f * u, 12f * u, 18.5f * u, 18f * u)
                }
                drawPath(wave1, tint, style = stroke)
                drawPath(wave2, tint, style = stroke)
            }
        }
    }
}
