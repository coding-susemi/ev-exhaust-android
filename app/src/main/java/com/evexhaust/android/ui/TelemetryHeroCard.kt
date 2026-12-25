package com.evexhaust.android.ui

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
internal fun GaugeCallouts(diameter: Dp) {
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
    val throttleEnabled = slice.throttleResponseEnabled
    val throttleLevel = computeThrottleMeterLevel(
        peakSpeedKmh = slice.peakSpeedKmh,
        responseCurve = slice.soundResponseCurve,
        speedKmh = slice.speedKmh,
        throttleLoad = slice.throttleLoad,
        currentRpm = slice.currentRpm,
        isRunning = slice.isRunning,
        throttleResponseEnabled = throttleEnabled,
    )
    val audioLevel = computeAudioOutputMeterLevel(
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
            footerTag = if (throttleEnabled) "$throttlePct%" else "OFF",
            level = if (throttleEnabled) throttleLevel else 0f,
            activeColor = extended.accent,
            peakColor = extended.gaugePeak60,
            meterHeight = gaugeHeight,
            testTag = DashboardTestTags.THROTTLE_VERTICAL_METER,
            semanticDescription = if (throttleEnabled) {
                "스로틀 RPM 출력 $throttlePct%"
            } else {
                "스로틀 반응 꺼짐 (순수 속도 비례)"
            },
            compact = compact,
            levelProvider = { if (motionState.reducedMotion) throttleLevel else motionState.throttleSpringLevel },
            peakLevelProvider = {
                if (!throttleEnabled) {
                    0f
                } else if (motionState.reducedMotion) {
                    throttleLevel
                } else {
                    motionState.throttlePeakLevel
                }
            },
            showPeakHoldCap = slice.isRunning && throttleEnabled,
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
                SpeedReadout(telemetryState, gaugeHeight, motionState.reducedMotion)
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
internal fun GaugeIgnitionDialOverlay(
    isEngineOn: Boolean,
    compact: Boolean,
    gaugeSize: Dp,
    standbyPulseProvider: () -> Float,
    onToggleIgnition: () -> Unit,
    centerOnly: Boolean,
    showStandbyGlyph: Boolean = true,
) {
    val extended = LocalCockpitExtendedColors.current
    val haptic = LocalHapticFeedback.current
    val ignitionLabel = if (isEngineOn) "시동 끄기" else "시동 켜기"

    val button = Modifier
        .size(if (centerOnly) gaugeSize * 0.50f else gaugeSize)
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
        if (!isEngineOn && showStandbyGlyph) {
            val glyphSize = if (compact) {
                (gaugeSize * 0.27f).coerceIn(48.dp, 60.dp)
            } else {
                (gaugeSize * 0.255f).coerceIn(60.dp, 72.dp)
            }
            val labelGap = 7.dp
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val baseHintSp = when {
                compact -> 8.0f
                gaugeSize < 245.dp -> 8.8f
                else -> 10.0f
            }
            val hintSp = (baseHintSp / fontScale).coerceIn(6.8f, baseHintSp).sp

            IgnitionPowerGlyph(
                tint = extended.bezelAccent,
                pulseProvider = standbyPulseProvider,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(glyphSize)
                    .testTag(DashboardTestTags.IGNITION_POWER_GLYPH),
            )

            Text(
                text = "터치하여 시작",
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = gaugeSize / 2 + glyphSize / 2 + labelGap)
                    .widthIn(max = gaugeSize * 0.42f)
                    .testTag(DashboardTestTags.IGNITION_STANDBY_HINT),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = hintSp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 1.38.em,
                    letterSpacing = 0.02.em,
                ).withKoreanPhraseWrap(),
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 6.5.sp,
                    maxFontSize = hintSp,
                ),
                maxLines = 1,
                softWrap = false,
                color = Color(0xFFC2D7E8).copy(alpha = 0.58f),
                textAlign = TextAlign.Center,
            )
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
            val strokePx = (size.minDimension * 0.092f).coerceIn(3.5.dp.toPx(), 6.5.dp.toPx())
            val pad = strokePx * 1.15f
            val arcRect = RectF(pad, pad, size.width - pad, size.height - pad)
            val arcTopLeft = Offset(pad, pad)
            val arcSize = Size(size.width - pad * 2f, size.height - pad * 2f)
            val cx = size.width / 2f
            val stemTop = pad * 0.35f
            val stemBottom = size.height * 0.50f
            val pivot = Offset(size.width / 2f, size.height / 2f)
            val haloRadius = size.minDimension * 0.72f
            val haloBrush = Brush.radialGradient(
                0f to tint.copy(alpha = 0.38f),
                0.48f to tint.copy(alpha = 0.13f),
                1f to Color.Transparent,
                center = pivot,
                radius = haloRadius,
            )
            val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
            val coreStroke = Stroke(width = strokePx * 0.34f, cap = StrokeCap.Round)
            val coreTint = lerp(tint, Color.White, 0.58f)
            val bloomPaint = createNeonBloomPaint(
                color = tint,
                strokeWidthPx = strokePx * 1.95f,
                blurRadiusPx = (size.minDimension * 0.22f).coerceAtLeast(4.dp.toPx()),
                style = Paint.Style.STROKE,
                cap = Paint.Cap.ROUND,
            )

            onDrawBehind {
                val pulse = pulseProvider().coerceIn(0f, 1f)
                val scaleFactor = 0.97f + 0.05f * pulse
                drawCircle(
                    brush = haloBrush,
                    radius = haloRadius,
                    center = pivot,
                    alpha = 0.63f + 0.37f * pulse,
                )
                scale(scaleFactor, pivot = pivot) {
                    bloomPaint.alpha = ((0.50f + 0.42f * pulse) * 255f).roundToInt().coerceIn(0, 255)
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawArc(arcRect, -52f, 284f, false, bloomPaint)
                        canvas.nativeCanvas.drawLine(cx, stemTop, cx, stemBottom, bloomPaint)
                    }

                    val glyphColor = tint.copy(alpha = 0.90f + 0.10f * pulse)
                    drawArc(
                        color = glyphColor,
                        startAngle = -52f,
                        sweepAngle = 284f,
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

                    val filamentColor = coreTint.copy(alpha = 0.55f + 0.22f * pulse)
                    drawArc(
                        color = filamentColor,
                        startAngle = -52f,
                        sweepAngle = 284f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = coreStroke,
                    )
                    drawLine(
                        color = filamentColor,
                        start = Offset(cx, stemTop),
                        end = Offset(cx, stemBottom),
                        strokeWidth = strokePx * 0.34f,
                        cap = StrokeCap.Round,
                    )
                }
            }
        },
    )
}

private val InstrumentDigits = FontFamily(Font(R.font.instrument_digits))

private val GearSlotTop = Color(0xFF102033)
private val GearSlotMid = Color(0xFF07101C)
private val GearSlotBottom = Color(0xFF040911)
private val GearSlotSteelRim = Color(0xFF5D859F)
private val GearLedInactive = Color(0xFF1B2E3E)
private val GearLedInactiveRim = Color(0xFF5C7E96)

@Composable
internal fun HybridGearShiftSlot(
    currentGear: Int,
    diameter: Dp,
    accent: Color,
    reducedMotion: Boolean,
    virtualShiftEnabled: Boolean = true,
) {
    val gear = currentGear.coerceIn(1, 4)
    val slotState = if (virtualShiftEnabled) gear else 0
    val frameWidth = (diameter * 0.225f).coerceIn(50.dp, 64.dp)
    val frameHeight = (diameter * 0.082f).coerceIn(19.dp, 24.dp)
    val ledsHeight = (diameter * 0.028f).coerceIn(6.5.dp, 8.dp)
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val gearFontSp = (frameHeight.value * 0.66f / fontScale).coerceIn(9.5f, 15f).sp
    val directFontSp = (frameHeight.value * 0.56f / fontScale).coerceIn(8.5f, 13f).sp

    var previousGear by remember { mutableIntStateOf(gear) }
    val shiftFlash = remember { Animatable(0f) }
    LaunchedEffect(gear, virtualShiftEnabled, reducedMotion) {
        val gearChanged = gear != previousGear
        previousGear = gear
        when {
            !virtualShiftEnabled || reducedMotion -> if (shiftFlash.value != 0f) shiftFlash.snapTo(0f)
            gearChanged -> {
                shiftFlash.snapTo(1f)
                shiftFlash.animateTo(0f, animationSpec = tween(260, easing = FastOutSlowInEasing))
            }
            shiftFlash.value > 0f -> {
                shiftFlash.animateTo(0f, animationSpec = tween(160, easing = FastOutSlowInEasing))
            }
        }
    }
    val flash = if (virtualShiftEnabled) shiftFlash.value else 0f

    val ledAlphas = listOf(1, 2, 3, 4).map { index ->
        animateFloatAsState(
            targetValue = if (virtualShiftEnabled && index <= gear) 1f else 0f,
            animationSpec = tween(durationMillis = if (reducedMotion) 0 else 160),
            label = "gearLed$index",
        ).value
    }

    Column(
        modifier = Modifier.testTag(DashboardTestTags.GEAR_SHIFT_SLOT),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (diameter < 220.dp) 2.dp else 2.5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(frameWidth, frameHeight)
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val cut = (h * 0.25f).coerceIn(3.5.dp.toPx(), 5.5.dp.toPx())
                    val strokePx = 1.35.dp.toPx()
                    val halfStroke = strokePx / 2f
                    val outerPath = Path().apply {
                        moveTo(halfStroke + cut, halfStroke)
                        lineTo(w - halfStroke - cut, halfStroke)
                        lineTo(w - halfStroke, halfStroke + cut)
                        lineTo(w - halfStroke, h - halfStroke - cut)
                        lineTo(w - halfStroke - cut, h - halfStroke)
                        lineTo(halfStroke + cut, h - halfStroke)
                        lineTo(halfStroke, h - halfStroke - cut)
                        lineTo(halfStroke, halfStroke + cut)
                        close()
                    }
                    val bodyBrush = Brush.verticalGradient(
                        0f to GearSlotTop,
                        0.5f to GearSlotMid,
                        1f to GearSlotBottom,
                    )
                    onDrawBehind {
                        drawPath(outerPath, bodyBrush)
                        if (virtualShiftEnabled) {
                            drawPath(outerPath, accent.copy(alpha = 0.14f + 0.24f * flash))
                        }
                        val rimColor = if (virtualShiftEnabled) {
                            lerp(GearSlotSteelRim, accent, 0.58f + 0.42f * flash)
                        } else {
                            GearSlotSteelRim.copy(alpha = 0.72f)
                        }
                        drawPath(
                            outerPath,
                            color = rimColor,
                            style = Stroke(width = strokePx, join = StrokeJoin.Miter),
                        )
                        drawLine(
                            color = Color.White.copy(
                                alpha = if (virtualShiftEnabled) 0.26f + 0.18f * flash else 0.14f,
                            ),
                            start = Offset(cut + strokePx, strokePx * 1.35f),
                            end = Offset(w - cut - strokePx, strokePx * 1.35f),
                            strokeWidth = strokePx * 0.8f,
                        )
                        drawLine(
                            color = if (virtualShiftEnabled) {
                                accent.copy(alpha = 0.65f + 0.35f * flash)
                            } else {
                                GearSlotSteelRim.copy(alpha = 0.55f)
                            },
                            start = Offset(cut + strokePx, h - strokePx * 1.35f),
                            end = Offset(w - cut - strokePx, h - strokePx * 1.35f),
                            strokeWidth = strokePx,
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = slotState,
                modifier = Modifier.fillMaxWidth().clipToBounds(),
                transitionSpec = {
                    if (reducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else if (initialState > 0 && targetState > 0) {
                        val dir = if (targetState > initialState) 1 else -1
                        (slideInVertically(tween(180, easing = FastOutSlowInEasing)) { dir * it / 2 } +
                            fadeIn(tween(160)) +
                            scaleIn(tween(180), initialScale = 0.86f)) togetherWith
                            (slideOutVertically(tween(150, easing = FastOutSlowInEasing)) { -dir * it / 2 } +
                                fadeOut(tween(120)))
                    } else {
                        fadeIn(tween(150)) togetherWith fadeOut(tween(120))
                    }
                },
                contentAlignment = Alignment.Center,
                label = "gearShiftDigit",
            ) { displayedState ->
                val isDirect = displayedState == 0
                Text(
                    text = if (isDirect) "직결" else "G$displayedState",
                    modifier = Modifier.fillMaxWidth().then(
                        if (displayedState == slotState) {
                            Modifier.testTag(DashboardTestTags.GEAR_READOUT)
                        } else {
                            Modifier
                        },
                    ),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium.withTabularNumerals().copy(
                        fontWeight = if (isDirect) FontWeight.Bold else FontWeight.Black,
                        fontSize = if (isDirect) directFontSp else gearFontSp,
                        lineHeight = 1.12.em,
                        shadow = if (isDirect) {
                            null
                        } else {
                            Shadow(
                                color = accent.copy(alpha = 0.42f + 0.30f * flash),
                                offset = Offset.Zero,
                                blurRadius = 6f,
                            )
                        },
                    ),
                    color = if (isDirect) Color(0xFF9AB0C0) else lerp(accent, Color.White, 0.15f + 0.30f * flash),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Canvas(
            modifier = Modifier
                .width(frameWidth)
                .height(ledsHeight)
                .testTag(DashboardTestTags.GEAR_SHIFT_LEDS)
                .semantics {
                    stateDescription = if (virtualShiftEnabled) "G$gear / 4단" else "변속 꺼짐 (직결)"
                },
        ) {
            val radius = (size.height * 0.38f).coerceIn(1.9.dp.toPx(), 2.6.dp.toPx())
            val pitch = (radius * 3.4f).coerceAtMost((size.width - radius * 3.5f) / 3f)
            val totalSpan = pitch * 3f
            val startX = center.x - totalSpan / 2f
            val rimStroke = (0.85.dp.toPx()).coerceAtLeast(1f)
            for (idx in 0 until 4) {
                val dotCenter = Offset(startX + idx * pitch, center.y)
                val lit = ledAlphas[idx].coerceIn(0f, 1f)
                if (lit > 0.05f) {
                    val isLeading = idx + 1 == gear
                    val glowRadius = radius * (if (isLeading) 2.5f + 0.7f * flash else 1.9f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accent.copy(alpha = (if (isLeading) 0.65f + 0.30f * flash else 0.42f) * lit),
                                Color.Transparent,
                            ),
                            center = dotCenter,
                            radius = glowRadius,
                        ),
                        radius = glowRadius,
                        center = dotCenter,
                    )
                }
                drawCircle(
                    color = lerp(GearLedInactive, accent, lit),
                    radius = radius,
                    center = dotCenter,
                )
                if (lit < 0.5f) {
                    drawCircle(
                        color = GearLedInactiveRim,
                        radius = radius,
                        center = dotCenter,
                        style = Stroke(width = rimStroke),
                    )
                }
            }
        }
    }
}

@Composable
internal fun SpeedReadout(
    telemetryState: State<CockpitTelemetrySlice>,
    diameter: Dp,
    reducedMotion: Boolean = false,
    integerSpeed: Boolean = false,
    standby: Boolean = false,
) {
    val slice = telemetryState.value
    val displayedSpeed = if (standby) 0f else slice.speedKmh.coerceAtLeast(0f)
    val speed = remember(displayedSpeed, integerSpeed) {
        if (integerSpeed) {
            String.format(Locale.US, "%d", displayedSpeed.roundToInt())
        } else {
            String.format(Locale.US, "%.1f", displayedSpeed)
        }
    }
    val rpm = if (standby) 0 else if (slice.currentRpm.isFinite()) slice.currentRpm.roundToInt().coerceAtLeast(0) else 0
    val rpmText = remember(rpm) { String.format(Locale.US, "%,d RPM", rpm) }
    val gear = if (standby) 1 else slice.currentGear
    val extended = LocalCockpitExtendedColors.current
    val cyan = resolveGyroSecondaryColor(extended.bezelAccent)
    val width = diameter * 0.41f
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HybridGearShiftSlot(
            currentGear = gear,
            diameter = diameter,
            accent = extended.accent,
            reducedMotion = reducedMotion,
            virtualShiftEnabled = slice.virtualShiftEnabled,
        )
        Spacer(Modifier.height(if (diameter < 220.dp) 1.5.dp else 2.5.dp))
        Text(
            text = speed,
            style = MaterialTheme.typography.displayLarge.withTabularNumerals().copy(
                fontFamily = InstrumentDigits, fontWeight = FontWeight.Normal, letterSpacing = 0.em, lineHeight = 1.1.em,
            ),
            autoSize = TextAutoSize.StepBased(10.sp, 64.sp),
            textAlign = TextAlign.Center, maxLines = 1, softWrap = false, color = CockpitColors.TextPrimary,
            modifier = Modifier.size(width, diameter * 0.195f).testTag(DashboardTestTags.SPEED_READOUT),
        )
        Text(
            "km/h", color = CockpitColors.TextSecondary,
            softWrap = false,
            style = MaterialTheme.typography.titleMedium.copy(lineHeight = 1.1.em),
            autoSize = TextAutoSize.StepBased(5.sp, 15.sp), modifier = Modifier.height(diameter * 0.052f), maxLines = 1,
        )
        Spacer(
            Modifier
                .size(diameter * 0.24f, if (diameter < 220.dp) 3.dp else 4.dp)
                .drawWithCache {
                    val brush = Brush.horizontalGradient(
                        0f to Color.Transparent,
                        0.28f to cyan.copy(alpha = 0.72f),
                        0.50f to extended.accent.copy(alpha = 0.88f),
                        0.72f to cyan.copy(alpha = 0.72f),
                        1f to Color.Transparent,
                    )
                    val arcPath = Path().apply {
                        moveTo(size.width * 0.06f, size.height * 0.35f)
                        quadraticTo(size.width * 0.50f, size.height * 0.92f, size.width * 0.94f, size.height * 0.35f)
                    }
                    val stroke = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round)
                    onDrawBehind {
                        drawPath(path = arcPath, brush = brush, style = stroke)
                    }
                },
        )
        Text(
            rpmText, Modifier.size(diameter * 0.36f, diameter * 0.064f).testTag(DashboardTestTags.RPM_READOUT),
            color = if (standby) Color(0xFF58DCFF) else MainInstruments.output,
            style = MaterialTheme.typography.titleMedium.withTabularNumerals().copy(
                fontWeight = FontWeight.Bold, lineHeight = 1.1.em,
            ),
            autoSize = TextAutoSize.StepBased(5.sp, 16.sp), maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun ClusterModeSwitchButton(
    label: String,
    toLandscape: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    compactIconOnly: Boolean = false,
) {
    val extended = LocalCockpitExtendedColors.current
    val fillBrush = Brush.verticalGradient(
        colors = listOf(
            lerp(extended.accent, Color.White, 0.16f),
            extended.accent,
            lerp(extended.accent, Color(0xFF060913), 0.14f),
        ),
    )
    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.85f),
            lerp(extended.accent, Color.White, 0.35f),
        ),
    )
    val contentColor = Color(0xFF060913)
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(CockpitSpacing.controlTargetMin)
            .then(if (compactIconOnly) Modifier.width(CockpitSpacing.controlTargetMin) else Modifier)
            .testTag(testTag)
            .semantics { contentDescription = label },
        shape = CockpitShapes.control,
        color = Color.Transparent,
        border = BorderStroke(1.3.dp, rimBrush),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(fillBrush)
                .padding(horizontal = if (compactIconOnly) 0.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compactIconOnly) 0.dp else 5.dp, Alignment.CenterHorizontally),
        ) {
            OrientationSwitchIcon(
                toLandscape = toLandscape,
                tint = contentColor,
                modifier = Modifier.size(if (compactIconOnly) 22.dp else 17.dp),
            )
            if (!compactIconOnly) {
                Text(
                    text = label,
                    color = contentColor,
                    style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap().copy(
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.02).em,
                        lineHeight = 1.25.em,
                    ),
                    autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 14.sp),
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun OrientationSwitchIcon(
    toLandscape: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val u = size.minDimension / 24f
        val stroke = Stroke(width = 2.0f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val topArc = Path().apply {
            moveTo(3f * u, 10.5f * u)
            lineTo(3f * u, 7.5f * u)
            quadraticTo(3f * u, 3f * u, 7.5f * u, 3f * u)
            lineTo(11f * u, 3f * u)
        }
        drawPath(topArc, tint, style = stroke)
        val topArrow = Path().apply {
            moveTo(8.5f * u, 1.2f * u)
            lineTo(11f * u, 3f * u)
            lineTo(8.5f * u, 5.2f * u)
        }
        drawPath(topArrow, tint, style = stroke)
        val botArc = Path().apply {
            moveTo(21f * u, 13.5f * u)
            lineTo(21f * u, 16.5f * u)
            quadraticTo(21f * u, 21f * u, 16.5f * u, 21f * u)
            lineTo(13f * u, 21f * u)
        }
        drawPath(botArc, tint, style = stroke)
        val botArrow = Path().apply {
            moveTo(15.5f * u, 18.8f * u)
            lineTo(13f * u, 21f * u)
            lineTo(15.5f * u, 22.8f * u)
        }
        drawPath(botArrow, tint, style = stroke)
        if (toLandscape) {
            drawRect(
                color = tint,
                topLeft = Offset(5.5f * u, 8.5f * u),
                size = Size(13f * u, 7f * u),
                style = stroke,
            )
            drawLine(tint, Offset(15.5f * u, 11f * u), Offset(15.5f * u, 13f * u), 1.8f * u, StrokeCap.Round)
        } else {
            drawRect(
                color = tint,
                topLeft = Offset(8.5f * u, 5.5f * u),
                size = Size(7f * u, 13f * u),
                style = stroke,
            )
            drawLine(tint, Offset(11f * u, 15.5f * u), Offset(13f * u, 15.5f * u), 1.8f * u, StrokeCap.Round)
        }
    }
}

@Composable
internal fun TelemetryStatus(
    telemetryState: State<CockpitTelemetrySlice>,
    simulator: Boolean,
    full: Boolean = false,
    inline: Boolean = false,
    onClusterMode: () -> Unit = {},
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
    if (!inline) Row(
        Modifier.fillMaxWidth().padding(start = CockpitSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val mode = if (simulator) "SIM" else "GPS"
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = MainInstruments.brand)) { append("EV EXHAUST") }
                withStyle(SpanStyle(color = CockpitColors.TextSecondary, fontSize = 0.8.em)) { append(" // ") }
                withStyle(SpanStyle(fontSize = if (full) 0.85.em else 1.em)) {
                    append(if (slice.isRunning) "LIVE" else mode)
                }
            },
            modifier = Modifier.weight(1f), color = CockpitColors.TextPrimary,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black, lineHeight = 1.15.em),
            autoSize = TextAutoSize.StepBased(9.sp, if (full) 22.sp else 18.sp), maxLines = 1, softWrap = false,
        )
        ClusterModeSwitchButton(
            label = "계기판 모드",
            toLandscape = true,
            onClick = onClusterMode,
            testTag = DashboardTestTags.CLUSTER_MODE_BUTTON,
            modifier = Modifier.width(114.dp),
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
        if (inline) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ClusterModeSwitchButton(
                    label = "계기판 모드",
                    toLandscape = true,
                    onClick = onClusterMode,
                    testTag = DashboardTestTags.CLUSTER_MODE_BUTTON,
                    compactIconOnly = true,
                )
                SettingsGear(onSettings)
            }
        }
    }
}
