package com.evexhaust.android.ui

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.avas.core.telemetry.MotionState
import com.evexhaust.android.R
import com.evexhaust.android.audio.RouteVerificationState
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun TelemetryHeroCard(
    telemetryState: State<CockpitTelemetrySlice>,
    modifier: Modifier = Modifier,
    actions: DashboardActions = DashboardActions(),
    simulator: ModeAndSimulatorSlice? = null,
    meterGutter: Dp = 0.dp,
    controls: @Composable () -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().testTag(DashboardTestTags.TELEMETRY_HERO_CARD),
        verticalArrangement = Arrangement.spacedBy(MainInstruments.blockGap),
    ) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            // The meter rails can use the horizontal screen padding; the dial stays square.
            val span = maxWidth + meterGutter * 2
            val metrics = HudTokens.inlineMetrics(maxWidth)
            val narrow = HudTokens.stack(maxWidth)
            val fullWidth = span >= 400.dp
            val gpsMargin = if (simulator == null && fullWidth) HudTokens.gpsWideMargin else 0.dp
            val stacked = simulator != null && narrow
            val shortStack = stacked && maxHeight < MainInstruments.minDial + HudTokens.stackedMin
            val plateWidth = when {
                simulator == null -> if (fullWidth) HudTokens.maxInlineWidth else HudTokens.narrowPlateWidth
                shortStack -> minOf(HudTokens.shortWidth, (maxWidth - HudTokens.phoneWidth - HudTokens.gap) / 2)
                narrow -> HudTokens.narrowPlateWidth
                else -> minOf(HudTokens.maxInlineWidth, (maxWidth - metrics.keyReserve) / 2)
            }
            val plateHeight = when {
                shortStack -> HudTokens.shortHeight
                stacked -> HudTokens.stackedHeight
                else -> HudTokens.plateHeight
            }
            val reserve = if (stacked) HudTokens.stackedBand else MainInstruments.chipBand
            val dialBudget = maxHeight - if (narrow) HudTokens.stackedBand else reserve
            val diameter = minOf(span - MeterWidth * 2, dialBudget, MainInstruments.maxDial)
                .coerceAtLeast(MainInstruments.minDial)
            val meterWidth = ((span - diameter) / 2).coerceAtMost(MeterWidth)
            val dialBias = if (fullWidth && simulator == null) {
                (maxHeight - reserve - diameter).coerceIn(0.dp, 11.dp)
            } else 0.dp
            val bottom = minOf(reserve, maxHeight - diameter).coerceAtLeast(0.dp)
            val dialBottom = (maxHeight - bottom + dialBias) / 2 + diameter / 2
            val inlinePlateBottom = (CockpitSpacing.controlTargetMin - plateHeight) / 2
            val plateBottom = when {
                shortStack -> CockpitSpacing.controlTargetMin + MainInstruments.blockGap
                stacked -> CockpitSpacing.controlTargetMin + HudTokens.gap
                simulator != null -> inlinePlateBottom
                fullWidth -> HudTokens.gpsWideInset
                else -> minOf(
                    HudTokens.gpsNarrowInset,
                    (maxHeight - dialBottom - plateHeight - HudTokens.traceGap - HudTokens.traceKnee)
                        .coerceAtLeast(inlinePlateBottom),
                )
            }
            val plateTop = maxHeight - plateBottom - plateHeight
            val hud = GaugeHud(
                diameter, (maxWidth - plateWidth) / 2 - gpsMargin,
                plateTop - (maxHeight - bottom + dialBias) / 2, stacked,
            )
            val slice = telemetryState.value
            Box(Modifier.fillMaxSize().padding(top = dialBias, bottom = bottom), contentAlignment = Alignment.Center) {
                GyroHudWithFlankingMeters(
                    telemetryState, hud, diameter < 220.dp, actions, simulator, meterWidth, Modifier.requiredWidth(span),
                )
                GaugeCallouts(diameter)
            }
            val plateLamp = if (simulator != null && !stacked) metrics.lampSize else HudTokens.lampSize
            val chipMetrics = if (stacked) HudTokens.wideMetrics else metrics
            val plateFontSize = rememberUnifiedHudFontSize(
                peakSpeedKmh = slice.peakSpeedKmh,
                includeLimit = true,
                plateWidth = plateWidth,
                plateHeight = plateHeight,
                plateLamp = plateLamp,
                chipMetrics = if (simulator != null && !stacked) chipMetrics else null,
            )
            val chipFontSize = if (simulator != null && stacked) {
                rememberUnifiedHudFontSize(
                    peakSpeedKmh = null,
                    includeLimit = false,
                    plateWidth = 0.dp,
                    plateHeight = HudTokens.plateHeight,
                    plateLamp = chipMetrics.lampSize,
                    chipMetrics = chipMetrics,
                )
            } else {
                plateFontSize
            }
            val plate = Modifier.padding(start = gpsMargin, end = gpsMargin, bottom = plateBottom).size(plateWidth, plateHeight)
            GaugePlate(slice.peakSpeedKmh, Modifier.align(Alignment.BottomStart).then(plate), plateLamp, plateFontSize)
            if (simulator != null) {
                Box(Modifier.align(Alignment.BottomCenter)) {
                    SimulatorChips(
                        simulator.allowPhoneSpeakerPreview,
                        slice.motionState == MotionState.TAKEOFF_ANTICIPATION,
                        actions,
                        chipMetrics,
                        chipFontSize,
                    )
                }
            }
            GaugePlate(null, Modifier.align(Alignment.BottomEnd).then(plate), plateLamp, plateFontSize)
        }
        controls()
    }
}

@Composable
private fun GaugeCallouts(diameter: Dp) {
    Spacer(Modifier.size(diameter).drawWithCache {
        val steel = MainInstruments.steel
        val unit = size.height / 800f
        onDrawBehind {
            for (side in -1..1 step 2) {
                val knee = center + Offset(side * 304 * unit, -304 * unit)
                val tip = knee + Offset(side * 58 * unit, 0f)
                drawLine(steel, center + Offset(side * 268 * unit, -268 * unit), knee, 2 * unit)
                drawLine(steel, knee, tip, 2 * unit)
                drawCircle(MainInstruments.brand, 5 * unit, tip)
            }
        }
    })
}

@Composable
private fun GyroHudWithFlankingMeters(
    telemetryState: State<CockpitTelemetrySlice>,
    hud: GaugeHud,
    compact: Boolean,
    actions: DashboardActions,
    simulator: ModeAndSimulatorSlice?,
    meterWidth: Dp,
    modifier: Modifier,
) {
    val slice = telemetryState.value
    val gaugeHeight = hud.diameter
    val motionState = rememberCockpitMotionState(telemetryState)
    val extended = LocalCockpitExtendedColors.current
    val gyroSecondary = resolveGyroSecondaryColor(extended.accent)
    val throttleLevel = computeThrottleMeterLevel(
        peakSpeedKmh = slice.peakSpeedKmh,
        speedKmh = slice.speedKmh,
        throttleLoad = slice.throttleLoad,
        currentRpm = slice.currentRpm,
        isRunning = slice.isRunning,
    )
    val audioLevel = computeAudioOutputMeterLevel(
        peakSpeedKmh = slice.peakSpeedKmh,
        activeVolume = slice.activeVolume,
        isRunning = slice.isRunning,
        isUserMuted = slice.isUserMuted,
        isSafetyMuted = slice.isSafetyMuted,
        speedKmh = slice.speedKmh,
        isIdleEngineSoundAudible = slice.isIdleEngineSoundAudible,
        volumeMode = slice.activeVolumeMode,
    )
    val throttlePct = (throttleLevel * 100f).roundToInt()
    val audioPct = (audioLevel * 100f).roundToInt()
    val isAudioMuted = slice.isUserMuted || slice.isSafetyMuted
    val audioFooter = if (isAudioMuted) "MUTE" else "$audioPct%"

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        VerticalMicroMeter(
            modifier = Modifier.requiredWidth(meterWidth),
            onSpeedChange = if (simulator != null) actions.onSimulatorSpeedChange else null,
            headerTag = "스로틀",
            footerTag = "$throttlePct%",
            level = throttleLevel,
            activeColor = extended.accent,
            peakColor = extended.gaugePeak60,
            meterHeight = gaugeHeight,
            testTag = DashboardTestTags.THROTTLE_VERTICAL_METER,
            semanticDescription = "스로틀 RPM 출력 $throttlePct%",
            compact = compact,
            levelProvider = { if (motionState.reducedMotion) throttleLevel else motionState.throttleSpringLevel },
            peakLevelProvider = { if (motionState.reducedMotion) throttleLevel else motionState.throttlePeakLevel },
            showPeakHoldCap = slice.isRunning,
        )
        Box(
            modifier = Modifier.size(gaugeHeight),
            contentAlignment = Alignment.Center,
        ) {
            CockpitTelemetryGauge(
                telemetryState = telemetryState,
                motionState = motionState,
                modifier = Modifier.height(gaugeHeight),
                speedDial = simulator != null,
            )
            GaugeTraces(hud, slice.peakSpeedKmh, simulator != null)
            if (simulator != null) {
                SimulatorRing(simulator.simulatorTargetKmh, actions.onSimulatorSpeedChange, Modifier.matchParentSize())
            }
            GaugeIgnitionDialOverlay(
                isEngineOn = slice.isActiveOrStarting,
                compact = compact,
                gaugeSize = gaugeHeight,
                standbyPulseProvider = { if (motionState.reducedMotion) 0.5f else motionState.standbyPulse },
                onToggleIgnition = actions.onToggleStartStop,
                centerOnly = simulator != null,
            )
            if (slice.isActiveOrStarting) {
                SpeedReadout(telemetryState, gaugeHeight)
            }
        }
        VerticalMicroMeter(
            modifier = Modifier.requiredWidth(meterWidth),
            headerTag = "출력",
            footerTag = audioFooter,
            level = audioLevel,
            activeColor = gyroSecondary,
            peakColor = extended.gaugePeak60,
            meterHeight = gaugeHeight,
            testTag = DashboardTestTags.AUDIO_OUTPUT_VERTICAL_METER,
            semanticDescription = "오디오 출력 레벨 $audioFooter",
            compact = compact,
            levelProvider = { if (motionState.reducedMotion) audioLevel else motionState.audioSpringLevel },
            peakLevelProvider = {
                if (isAudioMuted || !slice.isRunning) {
                    0f
                } else if (motionState.reducedMotion) {
                    audioLevel
                } else {
                    motionState.audioPeakLevel
                }
            },
            showPeakHoldCap = slice.isRunning && !isAudioMuted,
        )
    }
}

@Composable
private fun GaugeIgnitionDialOverlay(
    isEngineOn: Boolean,
    compact: Boolean,
    gaugeSize: Dp,
    standbyPulseProvider: () -> Float,
    onToggleIgnition: () -> Unit,
    centerOnly: Boolean,
) {
    val extended = LocalCockpitExtendedColors.current
    val haptic = LocalHapticFeedback.current
    val gyroSecondary = resolveGyroSecondaryColor(extended.bezelAccent)
    val ignitionLabel = if (isEngineOn) "시동 끄기" else "시동 켜기"

    val button = Modifier
        .size(if (centerOnly) gaugeSize * 0.48f else gaugeSize)
        .clip(CircleShape)
        .testTag(DashboardTestTags.START_STOP_BUTTON)
        .semantics { contentDescription = ignitionLabel }
        .clickable(
            role = Role.Button,
            onClickLabel = ignitionLabel,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onToggleIgnition()
            },
        )
    Box(
        modifier = if (centerOnly) Modifier.size(gaugeSize) else button,
        contentAlignment = Alignment.Center,
    ) {
        if (centerOnly) Box(button)
        if (!isEngineOn) {
            Column(
                modifier = Modifier
                    .widthIn(max = 86.dp)
                    .padding(horizontal = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .testTag(DashboardTestTags.IGNITION_STATUS_PILL)
                        .background(
                            color = Color(0xD9101926),
                            shape = CockpitShapes.pill,
                        )
                        .border(
                            width = 0.85.dp,
                            color = gyroSecondary.copy(alpha = 0.55f),
                            shape = CockpitShapes.pill,
                        )
                        .padding(horizontal = if (compact) 3.dp else 6.dp, vertical = 1.5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .background(gyroSecondary, CircleShape),
                    )
                    Text(
                        text = "대기 중 · OFF",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.sp,
                            lineHeight = 1.35.em,
                            letterSpacing = 0.em,
                        ).withKoreanPhraseWrap(),
                        autoSize = TextAutoSize.StepBased(minFontSize = 6.5.sp, maxFontSize = 8.5.sp),
                        softWrap = false,
                        maxLines = 1,
                        color = Color(0xFFD2E4F5),
                    )
                }

                IgnitionPowerGlyph(
                    tint = extended.bezelAccent,
                    pulseProvider = standbyPulseProvider,
                    modifier = Modifier.size(if (compact) 24.dp else 30.dp),
                )

                Text(
                    text = "시동 ON",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        shadow = Shadow(extended.bezelAccent.copy(alpha = 0.65f), Offset.Zero, 16f),
                    ).withKoreanPhraseWrap(),
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 11.sp,
                        maxFontSize = if (compact) 14.sp else 17.sp,
                    ),
                    maxLines = 1, softWrap = false,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = "터치하여 시작",
                    style = MaterialTheme.typography.labelSmall.withKoreanPhraseWrap(),
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 7.sp,
                        maxFontSize = if (compact) 8.5.sp else 10.sp,
                    ),
                    maxLines = 1, softWrap = false,
                    color = Color(0xFF9FB8CC),
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            val stopPillTint = MainInstruments.stopHint
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = gaugeSize * 0.075f)
                    .then(if (compact) Modifier.widthIn(max = gaugeSize * 0.65f) else Modifier)
                    .testTag(DashboardTestTags.IGNITION_STOP_HINT_PILL)
                    .height(if (compact) 18.dp else 26.dp)
                    .background(CockpitColors.Background, CockpitShapes.pill)
                    .border(CockpitSpacing.hairline, stopPillTint.copy(alpha = 0.6f), CockpitShapes.pill)
                    .padding(horizontal = if (compact) CockpitSpacing.xs else CockpitSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(if (compact) CockpitSpacing.xs else CockpitSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IgnitionPowerGlyph(
                    tint = stopPillTint,
                    modifier = Modifier.size(if (compact) 10.dp else CockpitSpacing.lg),
                )
                Text(
                    text = if (centerOnly) "중앙 터치 시 정지" else "터치 시 정지",
                    style = MaterialTheme.typography.labelLarge.copy(lineHeight = 1.35.em).withKoreanPhraseWrap(),
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 7.sp,
                        maxFontSize = if (compact) 10.sp else 14.sp,
                    ),
                    maxLines = 1,
                    color = CockpitColors.TextPrimary,
                )
            }
        }
    }
}

@Composable
private fun IgnitionPowerGlyph(
    tint: Color,
    modifier: Modifier = Modifier,
    pulseProvider: () -> Float = { 0.5f },
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val strokePx = (size.minDimension * 0.125f).coerceAtLeast(1.4.dp.toPx())
            val pad = strokePx * 1.4f
            val arcRect = RectF(pad, pad, size.width - pad, size.height - pad)
            val arcTopLeft = Offset(pad, pad)
            val arcSize = Size(size.width - pad * 2f, size.height - pad * 2f)
            val cx = size.width / 2f
            val stemTop = pad * 0.45f
            val stemBottom = size.height * 0.48f
            val pivot = Offset(size.width / 2f, size.height / 2f)
            val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
        val bloomPaint = createNeonBloomPaint(
            color = tint,
            strokeWidthPx = strokePx * 1.85f,
            blurRadiusPx = (size.minDimension * 0.24f).coerceAtLeast(3.dp.toPx()),
            style = Paint.Style.STROKE,
            cap = Paint.Cap.ROUND,
        )

            onDrawBehind {
                val pulse = pulseProvider().coerceIn(0f, 1f)
                val scaleFactor = 0.96f + 0.06f * pulse
                scale(scaleFactor, pivot = pivot) {
                bloomPaint.alpha = ((0.46f + 0.48f * pulse) * 255f).roundToInt().coerceIn(0, 255)
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawArc(arcRect, -54f, 288f, false, bloomPaint)
                    canvas.nativeCanvas.drawLine(cx, stemTop, cx, stemBottom, bloomPaint)
                    }

                    val glyphColor = tint.copy(alpha = 0.82f + 0.18f * pulse)
                    drawArc(
                        color = glyphColor,
                        startAngle = -54f,
                        sweepAngle = 288f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = stroke,
                    )
                    drawLine(
                        color = glyphColor,
                        start = Offset(cx, stemTop),
                        end = Offset(cx, stemBottom),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round,
                    )
                }
            }
        },
    )
}

private val InstrumentDigits = FontFamily(Font(R.font.instrument_digits))

@Composable
private fun SpeedReadout(telemetryState: State<CockpitTelemetrySlice>, diameter: Dp) {
    val slice = telemetryState.value
    val speed = remember(slice.speedKmh) { String.format(Locale.US, "%.1f", slice.speedKmh.coerceAtLeast(0f)) }
    val rpm = if (slice.currentRpm.isFinite()) slice.currentRpm.roundToInt().coerceAtLeast(0) else 0
    val rpmText = remember(rpm) { String.format(Locale.US, "%,d RPM", rpm) }
    val extended = LocalCockpitExtendedColors.current
    val width = diameter * 0.41f
    val gearHeight = (diameter * 0.09f).coerceIn(18.dp, 24.dp)
    val gearFont = with(LocalDensity.current) { (gearHeight * 0.65f).toSp() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(gearHeight * 2, gearHeight)
                .background(extended.accentContainer, CockpitShapes.control)
                .border(CockpitSpacing.hairline, extended.accent.copy(alpha = 0.5f), CockpitShapes.control),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "G${slice.currentGear.coerceIn(1, 4)}", Modifier.fillMaxSize().testTag(DashboardTestTags.GEAR_READOUT),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium.withTabularNumerals().copy(
                    fontWeight = FontWeight.Black, fontSize = gearFont, lineHeight = 1.4.em,
                ),
                color = extended.accent, maxLines = 1, softWrap = false,
            )
        }
        Text(
            text = speed,
            style = MaterialTheme.typography.displayLarge.withTabularNumerals().copy(
                fontFamily = InstrumentDigits, fontWeight = FontWeight.Normal, letterSpacing = 0.em, lineHeight = 1.1.em,
            ),
            autoSize = TextAutoSize.StepBased(10.sp, 64.sp),
            textAlign = TextAlign.Center, maxLines = 1, softWrap = false, color = CockpitColors.TextPrimary,
            modifier = Modifier.size(width, diameter * 0.22f).testTag(DashboardTestTags.SPEED_READOUT),
        )
        Text(
            "km/h", color = CockpitColors.TextSecondary,
            softWrap = false,
            style = MaterialTheme.typography.titleMedium.copy(lineHeight = 1.1.em),
            autoSize = TextAutoSize.StepBased(5.sp, 15.sp), modifier = Modifier.height(diameter * 0.065f), maxLines = 1,
        )
        Text(
            rpmText, Modifier.size(diameter * 0.34f, diameter * 0.07f).testTag(DashboardTestTags.RPM_READOUT),
            color = MainInstruments.output, style = MaterialTheme.typography.titleMedium.withTabularNumerals().copy(
                fontWeight = FontWeight.Bold, lineHeight = 1.1.em,
            ),
            autoSize = TextAutoSize.StepBased(5.sp, 16.sp), maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun TelemetryStatus(
    telemetryState: State<CockpitTelemetrySlice>,
    simulator: Boolean,
    full: Boolean = false,
    inline: Boolean = false,
    onSettings: () -> Unit,
) {
    val slice = telemetryState.value
    val colors = MaterialTheme.colorScheme
    val motion = when {
        slice.isIdleEngineSoundAudible && slice.motionState == MotionState.STOPPED_MUTED -> "정차 아이들"
        simulator && slice.motionState == MotionState.MOVING -> "시뮬 중"
        else -> slice.motionState.toKoreanLabel()
    }
    val blocked = slice.isSafetyMuted || (slice.routeVerificationState == RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH && !slice.isPhoneSpeakerPreviewActive)
    if (!inline) Row(Modifier.fillMaxWidth().padding(start = CockpitSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
        val mode = if (simulator) "SIM" else "GPS"
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = MainInstruments.brand)) { append("EV EXHAUST") }
                withStyle(SpanStyle(color = CockpitColors.TextSecondary, fontSize = 0.8.em)) { append("  //  ") }
                withStyle(SpanStyle(fontSize = if (full) 0.85.em else 1.em)) {
                    append(if (slice.isRunning) "LIVE" else mode)
                }
            },
            modifier = Modifier.weight(1f), color = CockpitColors.TextPrimary,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black, lineHeight = 1.15.em),
            autoSize = TextAutoSize.StepBased(12.sp, if (full) 24.sp else 20.sp), maxLines = 1, softWrap = false,
        )
        SettingsGear(onSettings)
    }
    Row(
        Modifier.fillMaxWidth().height(when {
            inline -> CockpitSpacing.controlTargetMin
            full -> MainInstruments.fullStatus
            else -> MainInstruments.compactStatus
        }),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
    ) {
        @Composable fun Chip(text: String, alert: Boolean, tag: String, modifier: Modifier, showDot: Boolean) {
            val ink = if (alert) MainInstruments.stopHint else MainInstruments.output
            Row(
                modifier.height(if (full) MainInstruments.fullStatus else MainInstruments.compactStatus)
                    .background(colors.surface, CockpitShapes.control)
                    .background(ink.copy(alpha = 0.06f), CockpitShapes.control)
                    .border(CockpitSpacing.hairline, ink.copy(alpha = 0.32f), CockpitShapes.control)
                    .padding(horizontal = CockpitSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm, Alignment.CenterHorizontally),
            ) {
                if (showDot) {
                    Spacer(Modifier.size(CockpitSpacing.sm).background(if (alert) ink else colors.primary, CircleShape))
                }
                Text(
                    text, Modifier.testTag(tag),
                    style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap().copy(lineHeight = 1.35.em),
                    color = if (showDot && !alert) CockpitColors.TextPrimary else ink,
                    textAlign = TextAlign.Center, autoSize = TextAutoSize.StepBased(6.sp, 14.sp),
                    maxLines = 1, softWrap = false,
                )
            }
        }
        Chip(motion, slice.motionState == MotionState.STALE_FALLBACK, DashboardTestTags.MOTION_STATE_PILL, Modifier.weight(0.31f), true)
        Chip(slice.routeStatusLabel, blocked, DashboardTestTags.ROUTE_STATUS_CHIP, Modifier.weight(0.69f), false)
        if (inline) SettingsGear(onSettings)
    }
}
