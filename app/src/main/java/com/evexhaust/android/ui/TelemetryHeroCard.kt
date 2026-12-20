package com.evexhaust.android.ui

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.avas.core.telemetry.MotionState
import com.evexhaust.android.audio.RouteVerificationState
import java.util.Locale
import kotlin.math.roundToInt

private val NightCockpitPanelSurface = Color(0xCC060B14)

@Composable
fun TelemetryHeroCard(
    telemetryState: State<CockpitTelemetrySlice>,
    modifier: Modifier = Modifier,
    onToggleIgnition: () -> Unit = {},
) {
    val extended = LocalCockpitExtendedColors.current
    val night = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val reticle = extended.hudReticle.copy(alpha = if (night) 0.56f else 0.48f)
    val reticleAccent = extended.accent.copy(alpha = if (night) 0.90f else 0.68f)
    val frameStrokeColor = lerp(extended.cutCornerStroke, extended.accent, if (night) 0.48f else 0.28f)
    val compact = LocalConfiguration.current.screenHeightDp < 480
    val largeFont = LocalDensity.current.fontScale > 1.15f
    val gaugeHeight = when {
        compact -> 156.dp
        largeFont -> 186.dp
        else -> 208.dp
    }
    val cardColor = if (night) NightCockpitPanelSurface else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.TELEMETRY_HERO_CARD),
        shape = CockpitShapes.cutCard,
        color = cardColor,
        border = BorderStroke(1.25.dp, frameStrokeColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (night) {
                        drawRect(
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0.0f to extended.accent.copy(alpha = 0.11f),
                                    0.52f to extended.accent.copy(alpha = 0.03f),
                                    1.0f to Color.Transparent,
                                ),
                                center = Offset(size.width / 2f, size.height * 0.48f),
                                radius = maxOf(size.width, size.height) * 0.64f,
                            ),
                        )
                    }
                    drawCockpitReticles(reticle, reticleAccent, night)
                }
                .padding(horizontal = CockpitSpacing.md, vertical = if (compact) CockpitSpacing.sm else CockpitSpacing.md),
            verticalArrangement = Arrangement.spacedBy(if (compact) CockpitSpacing.xs else CockpitSpacing.sm),
        ) {
            TelemetryStatus(telemetryState)
            GyroHudWithFlankingMeters(
                telemetryState = telemetryState,
                gaugeHeight = gaugeHeight,
                compact = compact,
                night = night,
                onToggleIgnition = onToggleIgnition,
            )
            TelemetryMetrics(telemetryState)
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
        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.xs),
    ) {
        VerticalMicroMeter(
            headerTag = "THR",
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
            modifier = Modifier.weight(1f),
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
                night = night,
                gaugeSize = gaugeHeight,
                standbyPulseProvider = { if (motionState.reducedMotion) 0.5f else motionState.standbyPulse },
                onToggleIgnition = onToggleIgnition,
            )
            if (slice.isActiveOrStarting) {
                SpeedReadout(
                    telemetryState = telemetryState,
                    compact = compact,
                    modifier = Modifier
                        .offset(y = if (compact) (-5).dp else (-8).dp)
                        .widthIn(max = if (compact) 70.dp else 84.dp),
                )
            }
        }
        VerticalMicroMeter(
            headerTag = "OUT",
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
    val gyroSecondary = resolveGyroSecondaryColor(extended.accent, night)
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
                    tint = extended.accent,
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
                                color = extended.accent.copy(alpha = 0.65f),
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

@Composable
private fun SpeedReadout(
    telemetryState: State<CockpitTelemetrySlice>,
    compact: Boolean,
    modifier: Modifier,
) {
    val slice = telemetryState.value
    val extended = LocalCockpitExtendedColors.current
    val night = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val formattedSpeed = remember(slice.speedKmh) {
        String.format(Locale.US, "%.1f", slice.speedKmh.coerceAtLeast(0f))
    }
    val display = MaterialTheme.typography.displayLarge.withTabularNumerals()
    val glowShadow = if (night) {
        Shadow(
            color = extended.accent.copy(alpha = 0.58f),
            offset = Offset.Zero,
            blurRadius = 24f,
        )
    } else {
        null
    }
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = formattedSpeed,
            style = display.copy(
                lineHeight = if (compact) (52f / 48f).em else (58f / 54f).em,
                shadow = glowShadow,
            ),
            autoSize = TextAutoSize.StepBased(
                minFontSize = MaterialTheme.typography.labelSmall.fontSize,
                maxFontSize = if (compact) 32.sp else 38.sp,
            ),
            maxLines = 1,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag(DashboardTestTags.SPEED_READOUT),
        )
        Text(
            text = "km/h",
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.08.em),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TelemetryStatus(telemetryState: State<CockpitTelemetrySlice>) {
    val slice = telemetryState.value
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.xs),
    ) {
        MotionStatusPill(
            motionState = slice.motionState,
            isRunning = slice.isRunning,
            isIdleEngineSoundAudible = slice.isIdleEngineSoundAudible,
        )
        RouteStatusChip(
            label = slice.routeStatusLabel,
            verification = slice.routeVerificationState,
            safetyMuted = slice.isSafetyMuted,
            preview = slice.isPhoneSpeakerPreviewActive,
        )
    }
}

@Composable
private fun MotionStatusPill(
    motionState: MotionState,
    isRunning: Boolean,
    isIdleEngineSoundAudible: Boolean,
) {
    val showIdle = isIdleEngineSoundAudible && motionState == MotionState.STOPPED_MUTED
    val (containerColor, contentColor, dotColor) = when {
        !isRunning -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        motionState == MotionState.STALE_FALLBACK -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            MaterialTheme.colorScheme.error,
        )
        showIdle || motionState == MotionState.MOVING || motionState == MotionState.TAKEOFF_ANTICIPATION -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            MaterialTheme.colorScheme.primary,
        )
        else -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurface,
            MaterialTheme.colorScheme.secondary,
        )
    }

    StatusPill(
        label = if (showIdle) "정차 아이들" else motionState.toKoreanLabel(),
        containerColor = containerColor,
        contentColor = contentColor,
        dotColor = dotColor,
        testTag = DashboardTestTags.MOTION_STATE_PILL,
    )
}

@Composable
private fun RouteStatusChip(
    label: String,
    verification: RouteVerificationState,
    safetyMuted: Boolean,
    preview: Boolean,
) {
    val (containerColor, contentColor, dotColor) = when {
        safetyMuted || verification == RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            MaterialTheme.colorScheme.error,
        )
        preview -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            MaterialTheme.colorScheme.primary,
        )
        verification == RouteVerificationState.VERIFIED_EXTERNAL -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            MaterialTheme.colorScheme.secondary,
        )
        else -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            MaterialTheme.colorScheme.tertiary,
        )
    }

    StatusPill(
        label = label,
        containerColor = containerColor,
        contentColor = contentColor,
        dotColor = dotColor,
        testTag = DashboardTestTags.ROUTE_STATUS_CHIP,
    )
}

@Composable
private fun StatusPill(
    label: String,
    containerColor: Color,
    contentColor: Color,
    dotColor: Color,
    testTag: String,
) {
    Surface(
        shape = CockpitShapes.pill,
        color = containerColor,
        modifier = Modifier
            .semantics(mergeDescendants = true) {}
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.xs),
        ) {
            Box(
                modifier = Modifier
                    .size(CockpitSpacing.sm)
                    .background(color = dotColor, shape = CircleShape),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.withKoreanPhraseWrap(),
                color = contentColor,
            )
        }
    }
}

@Composable
private fun TelemetryMetrics(telemetryState: State<CockpitTelemetrySlice>) {
    val slice = telemetryState.value
    val rpm = if (slice.currentRpm.isFinite()) slice.currentRpm.roundToInt().coerceAtLeast(0) else 0
    val rpmText = remember(rpm) { String.format(Locale.US, "%,d RPM", rpm) }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val stackPreset = LocalDensity.current.fontScale > 1f
    val preset = slice.activePreset.toKoreanTitle()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
    ) {
        Column(modifier = if (stackPreset) Modifier.weight(1f) else Modifier) {
            Text("MOTOR", style = type.labelSmall, color = colors.onSurfaceVariant)
            Text(
                text = rpmText,
                style = type.headlineMedium.copy(fontSize = 20.sp, lineHeight = 26.sp).withTabularNumerals(),
                color = colors.onSurface,
                modifier = Modifier.testTag(DashboardTestTags.RPM_READOUT),
            )
        }
        if (!stackPreset) ActivePresetBadge(preset, Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text("GEAR", style = type.labelSmall, color = colors.onSurfaceVariant)
            Text(
                text = "G${slice.currentGear.coerceIn(1, 4)}",
                style = type.titleLarge.withTabularNumerals(),
                color = colors.primary,
                modifier = Modifier.testTag(DashboardTestTags.GEAR_READOUT),
            )
        }
    }
    if (stackPreset) ActivePresetBadge(preset, Modifier.fillMaxWidth())
}

@Composable
private fun ActivePresetBadge(title: String, modifier: Modifier) {
    val extended = LocalCockpitExtendedColors.current
    val night = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "LIVE SYNTH",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.withKoreanPhraseWrap(),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .testTag(DashboardTestTags.ACTIVE_PRESET_BADGE)
                .background(MaterialTheme.colorScheme.primaryContainer, CockpitShapes.control)
                .border(
                    width = 1.dp,
                    color = extended.accent.copy(alpha = if (night) 0.65f else 0.42f),
                    shape = CockpitShapes.control,
                )
                .padding(horizontal = CockpitSpacing.sm, vertical = CockpitSpacing.xs),
        )
    }
}
