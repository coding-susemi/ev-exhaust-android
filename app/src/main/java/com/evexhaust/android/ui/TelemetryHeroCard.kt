package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.avas.core.telemetry.MotionState
import com.evexhaust.android.audio.RouteVerificationState
import java.util.Locale
import kotlin.math.roundToInt

private val NightCockpitPanelSurface = Color(0xFF050912)

@Composable
fun TelemetryHeroCard(
    telemetryState: State<CockpitTelemetrySlice>,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCockpitExtendedColors.current
    val night = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val reticle = extended.hudReticle.copy(alpha = if (night) 0.54f else 0.46f)
    val reticleAccent = extended.accent.copy(alpha = if (night) 0.86f else 0.65f)
    val frameStrokeColor = lerp(extended.cutCornerStroke, extended.accent, if (night) 0.44f else 0.24f)
    val compact = LocalConfiguration.current.screenHeightDp < 480
    val gaugeHeight = if (compact) 140.dp else 178.dp
    val cardColor = if (night) NightCockpitPanelSurface else MaterialTheme.colorScheme.surfaceContainerHigh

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
                                    0.0f to extended.accent.copy(alpha = 0.08f),
                                    0.55f to extended.accent.copy(alpha = 0.025f),
                                    1.0f to Color.Transparent,
                                ),
                                center = Offset(size.width / 2f, size.height * 0.48f),
                                radius = maxOf(size.width, size.height) * 0.62f,
                            ),
                        )
                    }
                    drawCockpitReticles(reticle, reticleAccent, night)
                }
                .padding(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.md),
            verticalArrangement = Arrangement.spacedBy(if (compact) CockpitSpacing.xs else CockpitSpacing.sm),
        ) {
            TelemetryStatus(telemetryState)
            GyroHudWithFlankingMeters(
                telemetryState = telemetryState,
                gaugeHeight = gaugeHeight,
                compact = compact,
                night = night,
            )
            TelemetryMetrics(telemetryState)
        }
    }
}

@Composable
fun TelemetryHeroCard(
    state: RiderDashboardUiState,
    modifier: Modifier = Modifier,
) {
    TelemetryHeroCard(
        telemetryState = rememberUpdatedState(state.toCockpitTelemetrySlice()),
        modifier = modifier,
    )
}

@Composable
private fun GyroHudWithFlankingMeters(
    telemetryState: State<CockpitTelemetrySlice>,
    gaugeHeight: Dp,
    compact: Boolean,
    night: Boolean,
) {
    val slice = telemetryState.value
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
    val audioFooter = if (slice.isUserMuted || slice.isSafetyMuted) "MUTE" else "$audioPct%"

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
        )
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            CockpitTelemetryGauge(
                telemetryState = telemetryState,
                modifier = Modifier.height(gaugeHeight),
            )
            SpeedReadout(
                telemetryState = telemetryState,
                compact = compact,
                modifier = Modifier
                    .offset(y = if (compact) 4.dp else 6.dp)
                    .widthIn(max = if (compact) 72.dp else 98.dp),
            )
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
        )
    }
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
            color = extended.accent.copy(alpha = 0.52f),
            offset = Offset.Zero,
            blurRadius = 22f,
        )
    } else {
        null
    }
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = formattedSpeed,
            style = display.copy(
                lineHeight = if (compact) (56f / 52f).em else (64f / 60f).em,
                shadow = glowShadow,
            ),
            autoSize = TextAutoSize.StepBased(
                minFontSize = MaterialTheme.typography.labelSmall.fontSize,
                maxFontSize = if (compact) 36.sp else 48.sp,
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
