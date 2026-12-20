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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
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
import com.evexhaust.android.session.RideMode
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun TelemetryHeroCard(
    telemetryState: State<CockpitTelemetrySlice>,
    modifier: Modifier = Modifier,
    simulator: Boolean = false,
    onToggleIgnition: () -> Unit = {},
) {
    val night = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val compact = LocalWindowInfo.current.containerSize.height < with(LocalDensity.current) { 480.dp.roundToPx() }
    Column(
        modifier.fillMaxWidth().testTag(DashboardTestTags.TELEMETRY_HERO_CARD),
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
    ) {
        TelemetryStatus(telemetryState, simulator)
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            val meterSpace = if (compact) 68.dp else 80.dp
            val diameter = (maxWidth - meterSpace).coerceIn(150.dp, if (compact) 200.dp else 360.dp)
            GyroHudWithFlankingMeters(telemetryState, diameter, compact, night, onToggleIgnition)
            Spacer(Modifier.matchParentSize().drawWithCache {
                val steel = Color(0xFF547587)
                val copper = Color(0xFFFF7622)
                val unit = size.height / 800f
                val reticles = listOf(-305f, 285f).map {
                    Offset(size.width / 2 - 370 * unit, size.height / 2 + it * unit)
                }
                val axes = listOf(Offset(unit, 0f), Offset(0f, unit))
                onDrawBehind {
                    for (reticle in reticles) {
                        drawCircle(steel, 37 * unit, reticle, style = Stroke(3 * unit))
                        for (axis in axes) {
                            drawLine(steel, reticle - axis * 55f, reticle + axis * 55f, 2 * unit)
                            drawLine(copper, reticle - axis * 12f, reticle + axis * 12f, 3 * unit)
                        }
                    }
                    for (sign in -1..1 step 2) {
                        val knee = center + Offset(304 * unit, sign * 304 * unit)
                        drawLine(steel, center + Offset(250 * unit, sign * 250 * unit), knee, 2 * unit)
                        drawLine(steel, knee, knee + Offset(unit * 65, 0f), 2 * unit)
                    }
                }
            })
            val slice = telemetryState.value
            val ink = MaterialTheme.colorScheme.onSurfaceVariant
            val label = MaterialTheme.typography.labelSmall.copy(lineHeight = 1.2.em).withKoreanPhraseWrap()
            Text("G${slice.currentGear.coerceIn(1, 4)}", Modifier.align(Alignment.TopEnd).padding(end = 6.dp).testTag(DashboardTestTags.GEAR_READOUT),
                style = label, color = ink)
            Text("80 상한", Modifier.align(Alignment.BottomEnd).padding(end = 6.dp), style = label, color = ink)
            Text(slice.activePreset.toKoreanTitle(), Modifier.align(Alignment.BottomStart).padding(start = 6.dp)
                .widthIn(max = diameter * 0.39f).testTag(DashboardTestTags.ACTIVE_PRESET_BADGE),
                style = label, color = ink, autoSize = TextAutoSize.StepBased(7.sp, 11.sp), maxLines = 1)
        }
    }
}

@Composable
fun TelemetryHeroCard(
    state: RiderDashboardUiState,
    modifier: Modifier = Modifier,
    onToggleIgnition: () -> Unit = {},
) {
    TelemetryHeroCard(
        telemetryState = rememberUpdatedState(state.toCockpitTelemetrySlice()),
        simulator = state.selectedMode == RideMode.SIMULATOR,
        modifier = modifier,
        onToggleIgnition = onToggleIgnition,
    )
}

@Composable
private fun GyroHudWithFlankingMeters(
    telemetryState: State<CockpitTelemetrySlice>,
    gaugeHeight: Dp,
    compact: Boolean,
    night: Boolean,
    onToggleIgnition: () -> Unit,
) {
    val slice = telemetryState.value
    val motionState = rememberCockpitMotionState(telemetryState)
    val extended = LocalCockpitExtendedColors.current
    val gyroSecondary = resolveGyroSecondaryColor(extended.accent, night)
    val throttleLevel = computeThrottleMeterLevel(
        speedKmh = slice.speedKmh,
        throttleLoad = slice.throttleLoad,
        currentRpm = slice.currentRpm,
        isRunning = slice.isRunning,
    )
    val audioLevel = computeAudioOutputMeterLevel(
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
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        VerticalMicroMeter(
            headerTag = "THROTTLE",
            footerTag = "$throttlePct%",
            level = throttleLevel,
            activeColor = extended.accent,
            peakColor = extended.gaugePeak60,
            night = night,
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
            )
            GaugeIgnitionDialOverlay(
                isEngineOn = slice.isActiveOrStarting,
                compact = compact,
                night = true,
                gaugeSize = gaugeHeight,
                standbyPulseProvider = { if (motionState.reducedMotion) 0.5f else motionState.standbyPulse },
                onToggleIgnition = onToggleIgnition,
            )
            if (slice.isActiveOrStarting) {
                SpeedReadout(telemetryState, gaugeHeight)
            }
        }
        VerticalMicroMeter(
            headerTag = "AUDIO\nOUTPUT",
            footerTag = audioFooter,
            level = audioLevel,
            activeColor = gyroSecondary,
            peakColor = extended.accent,
            night = night,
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
    night: Boolean,
    gaugeSize: Dp,
    standbyPulseProvider: () -> Float,
    onToggleIgnition: () -> Unit,
) {
    val extended = LocalCockpitExtendedColors.current
    val colors = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val gyroSecondary = resolveGyroSecondaryColor(extended.bezelAccent, night)
    val ignitionLabel = if (isEngineOn) "시동 끄기" else "시동 켜기"

    Box(
        modifier = Modifier
            .size(gaugeSize)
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
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!isEngineOn) {
            Column(
                modifier = Modifier
                    .widthIn(max = if (compact) 72.dp else 86.dp)
                    .padding(horizontal = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .testTag(DashboardTestTags.IGNITION_STATUS_PILL)
                        .background(
                            color = if (night) Color(0xD9101926) else colors.surfaceContainerHighest,
                            shape = CockpitShapes.pill,
                        )
                        .border(
                            width = 0.85.dp,
                            color = gyroSecondary.copy(alpha = if (night) 0.55f else 0.45f),
                            shape = CockpitShapes.pill,
                        )
                        .padding(horizontal = 6.dp, vertical = 1.5.dp),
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
                            lineHeight = 10.sp,
                        ).withKoreanPhraseWrap(),
                        autoSize = TextAutoSize.StepBased(minFontSize = 6.5.sp, maxFontSize = 8.5.sp),
                        maxLines = 1,
                        color = if (night) Color(0xFFD2E4F5) else colors.onSurfaceVariant,
                    )
                }

                IgnitionPowerGlyph(
                    tint = extended.bezelAccent,
                    glow = night,
                    pulseProvider = standbyPulseProvider,
                    modifier = Modifier.size(if (compact) 24.dp else 30.dp),
                )

                Text(
                    text = "시동 ON",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        shadow = if (night) {
                            Shadow(
                                color = extended.bezelAccent.copy(alpha = 0.65f),
                                offset = Offset.Zero,
                                blurRadius = 16f,
                            )
                        } else {
                            null
                        },
                    ).withKoreanPhraseWrap(),
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 11.sp,
                        maxFontSize = if (compact) 14.sp else 17.sp,
                    ),
                    maxLines = 1,
                    color = if (night) Color.White else colors.primary,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = "터치하여 시작",
                    style = MaterialTheme.typography.labelSmall.withKoreanPhraseWrap(),
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 7.sp,
                        maxFontSize = if (compact) 8.5.sp else 10.sp,
                    ),
                    maxLines = 1,
                    color = if (night) Color(0xFF9FB8CC) else colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            val stopPillBg = if (night) Color(0xE00A101B) else Color(0xF0EDF2F7)
            val stopPillBorder = if (night) {
                lerp(extended.stopContainer, extended.accent, 0.25f).copy(alpha = 0.72f)
            } else {
                extended.stopContainer.copy(alpha = 0.65f)
            }
            val stopPillTint = if (night) Color(0xFFFF8E92) else extended.stopContainer
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (compact) 8.dp else 13.dp)
                    .testTag(DashboardTestTags.IGNITION_STOP_HINT_PILL)
                    .background(stopPillBg, CockpitShapes.pill)
                    .border(width = 0.9.dp, color = stopPillBorder, shape = CockpitShapes.pill)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IgnitionPowerGlyph(
                    tint = stopPillTint,
                    glow = night,
                    modifier = Modifier.size(if (compact) 9.dp else 11.dp),
                )
                Text(
                    text = "터치 시 정지",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                    ).withKoreanPhraseWrap(),
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 7.sp,
                        maxFontSize = if (compact) 8.5.sp else 9.5.sp,
                    ),
                    maxLines = 1,
                    color = if (night) Color(0xFFE6EDF5) else colors.onSurface,
                )
            }
        }
    }
}

@Composable
private fun IgnitionPowerGlyph(
    tint: Color,
    glow: Boolean,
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
            val bloomPaint = if (glow) {
                createNeonBloomPaint(
                    color = tint,
                    strokeWidthPx = strokePx * 1.85f,
                    blurRadiusPx = (size.minDimension * 0.24f).coerceAtLeast(3.dp.toPx()),
                    style = Paint.Style.STROKE,
                    cap = Paint.Cap.ROUND,
                )
            } else {
                null
            }

            onDrawBehind {
                val pulse = pulseProvider().coerceIn(0f, 1f)
                val scaleFactor = 0.96f + 0.06f * pulse
                scale(scaleFactor, pivot = pivot) {
                    if (bloomPaint != null) {
                        bloomPaint.alpha = ((0.46f + 0.48f * pulse) * 255f).roundToInt().coerceIn(0, 255)
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawArc(arcRect, -54f, 288f, false, bloomPaint)
                            canvas.nativeCanvas.drawLine(cx, stemTop, cx, stemBottom, bloomPaint)
                        }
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
    val cyan = Color(0xFF35E2F4)
    val secondary = Color(0xFFAAC0CF)
    val width = diameter * 0.375f
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = speed,
            style = MaterialTheme.typography.displayLarge.withTabularNumerals().copy(
                fontFamily = InstrumentDigits, fontWeight = FontWeight.Normal, letterSpacing = 0.em, lineHeight = 1.1.em,
                shadow = Shadow(Color(0x883FCDE9), Offset.Zero, 32f),
            ),
            autoSize = TextAutoSize.StepBased(18.sp, 68.sp),
            textAlign = TextAlign.Center, maxLines = 1, color = Color.White,
            modifier = Modifier.size(width, diameter * 0.19f).testTag(DashboardTestTags.SPEED_READOUT),
        )
        Text("km/h", color = secondary, style = MaterialTheme.typography.titleMedium.copy(lineHeight = 1.em),
            autoSize = TextAutoSize.StepBased(8.sp, 16.sp), modifier = Modifier.height(diameter * 0.075f), maxLines = 1)
        Spacer(Modifier.size(diameter * 0.32f, 0.8.dp).background(Color(0xFF415E70)))
        Row(Modifier.width(diameter * 0.35f).height(diameter * 0.06f), verticalAlignment = Alignment.CenterVertically) {
            val label = MaterialTheme.typography.labelSmall.copy(lineHeight = 1.1.em).withKoreanPhraseWrap()
            Text("60 피크 ·", Modifier.weight(0.42f), color = Color(0xFFFF8A35), style = label,
                autoSize = TextAutoSize.StepBased(5.sp, 11.sp), maxLines = 1, textAlign = TextAlign.Center)
            Text(rpmText, Modifier.weight(0.58f).testTag(DashboardTestTags.RPM_READOUT), color = cyan, style = label,
                autoSize = TextAutoSize.StepBased(5.sp, 11.sp), maxLines = 1, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun TelemetryStatus(telemetryState: State<CockpitTelemetrySlice>, simulator: Boolean) {
    val slice = telemetryState.value
    val colors = MaterialTheme.colorScheme
    val night = colors.background.luminance() < 0.5f
    val cyan = if (night) Color(0xFF34DDF2) else Color(0xFF00596B)
    val motion = if (slice.isIdleEngineSoundAudible && slice.motionState == MotionState.STOPPED_MUTED) {
        "정차 아이들"
    } else slice.motionState.toKoreanLabel()
    val blocked = slice.isSafetyMuted || (slice.routeVerificationState == RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH && !slice.isPhoneSpeakerPreviewActive)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val brand = if (night) Color(0xFFFF7824) else Color(0xFF963D00)
        val mode = if (simulator) "SIM" else "GPS"
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = brand)) { append("EV EXHAUST") }
                withStyle(SpanStyle(color = Color(0xFF587D90))) { append(" // ") }
                append(if (slice.isRunning) "LIVE" else mode)
            },
            modifier = Modifier.weight(1f), color = colors.onBackground,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black, lineHeight = 1.15.em),
            autoSize = TextAutoSize.StepBased(8.sp, 18.sp), maxLines = 1,
        )
        val shape = RoundedCornerShape(4.dp)
        @Composable fun Chip(text: String, alert: Boolean, tag: String, modifier: Modifier) {
            val ink = if (alert) colors.error else cyan
            Text(
                text, modifier.testTag(tag).background(ink.copy(alpha = 0.10f), shape)
                    .border(1.dp, ink.copy(alpha = 0.44f), shape).padding(horizontal = 5.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelMedium.withKoreanPhraseWrap().copy(lineHeight = 1.2.em),
                color = ink, textAlign = TextAlign.Center, autoSize = TextAutoSize.StepBased(7.sp, 12.sp), maxLines = 1,
            )
        }
        Chip(motion, slice.motionState == MotionState.STALE_FALLBACK, DashboardTestTags.MOTION_STATE_PILL, Modifier.fillMaxWidth(0.19f))
        Chip(slice.routeStatusLabel, blocked, DashboardTestTags.ROUTE_STATUS_CHIP,
            Modifier.fillMaxWidth(if (slice.isPhoneSpeakerPreviewActive) 0.43f else 0.36f))
    }
}
