package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.avas.core.telemetry.MotionState
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.session.RideMode
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun TelemetryHeroCard(
    state: RiderDashboardUiState,
    modifier: Modifier = Modifier,
) {
    val speedKmh = state.telemetry.motionTelemetry.speedKmh.coerceAtLeast(0f)
    val formattedSpeed = String.format(Locale.US, "%.1f", speedKmh)
    val rpmText = String.format(Locale.US, "%,d RPM", state.telemetry.currentRpm.roundToInt().coerceAtLeast(0))
    val gearText = "G${state.telemetry.currentGear.coerceIn(1, 4)}"
    val motionState = state.telemetry.motionTelemetry.motionState

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.TELEMETRY_HERO_CARD),
        shape = CockpitShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(CockpitSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CockpitSpacing.lg),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MotionStatusPill(
                    motionState = motionState,
                    isRunning = state.isRunning,
                )
                RouteStatusChip(state = state)
            }

            Spacer(modifier = Modifier.height(CockpitSpacing.lg))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.Start,
            ) {
                Text(
                    text = formattedSpeed,
                    style = MaterialTheme.typography.displayLarge.withTabularNumerals(),
                    color = if (state.isRunning && !state.isSafetyMuted && !state.telemetry.isUserMuted) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.testTag(DashboardTestTags.SPEED_READOUT),
                )
                Text(
                    text = " km/h",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = CockpitSpacing.sm),
                )
            }

            Spacer(modifier = Modifier.height(CockpitSpacing.md))
            HorizontalDivider(
                thickness = CockpitSpacing.hairline,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Spacer(modifier = Modifier.height(CockpitSpacing.md))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MetricCell(
                    label = "엔진 회전수",
                    value = rpmText,
                    tag = DashboardTestTags.RPM_READOUT,
                )
                MetricCell(
                    label = "가상 기어",
                    value = gearText,
                    tag = DashboardTestTags.GEAR_READOUT,
                    alignment = Alignment.End,
                )
            }
        }
    }
}

@Composable
private fun MotionStatusPill(
    motionState: MotionState,
    isRunning: Boolean,
) {
    val (containerColor, contentColor, dotColor) = when {
        !isRunning -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            CockpitColors.TextMuted,
        )
        motionState == MotionState.STALE_FALLBACK -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            MaterialTheme.colorScheme.error,
        )
        motionState == MotionState.MOVING || motionState == MotionState.TAKEOFF_ANTICIPATION -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            MaterialTheme.colorScheme.primary,
        )
        else -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurface,
            MaterialTheme.colorScheme.secondary,
        )
    }

    StatusPill(
        label = motionState.toKoreanLabel(),
        containerColor = containerColor,
        contentColor = contentColor,
        dotColor = dotColor,
        testTag = DashboardTestTags.MOTION_STATE_PILL,
    )
}

@Composable
private fun RouteStatusChip(
    state: RiderDashboardUiState,
) {
    val (containerColor, contentColor, dotColor) = when {
        state.selectedMode == RideMode.SIMULATOR && state.allowPhoneSpeakerPreview && !state.isSafetyMuted -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            MaterialTheme.colorScheme.primary,
        )
        state.isSafetyMuted ||
            state.routingState.verificationState == RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            MaterialTheme.colorScheme.error,
        )
        state.routingState.verificationState == RouteVerificationState.VERIFIED_EXTERNAL -> Triple(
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
        label = routeVerificationLabel(state),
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
                    .size(8.dp)
                    .background(color = dotColor, shape = CircleShape),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
            )
        }
    }
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    tag: String,
    alignment: Alignment.Horizontal = Alignment.Start,
) {
    Column(horizontalAlignment = alignment) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium.withTabularNumerals(),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag(tag),
        )
    }
}
