package com.evexhaust.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import java.util.Locale

@Composable
internal fun SimulatorControlsBody(
    state: RiderDashboardUiState,
    actions: DashboardActions,
) {
    val targetKmh = state.telemetry.simulatorTargetKmh.coerceIn(0f, EvExhaustViewModel.MAX_SIMULATOR_KMH)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION),
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "시뮬레이터 목표 속도",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = String.format(Locale.US, "%.0f km/h", targetKmh),
                style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Slider(
            value = targetKmh,
            onValueChange = actions.onSimulatorSpeedChange,
            valueRange = 0f..EvExhaustViewModel.MAX_SIMULATOR_KMH,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            FilledTonalButton(
                onClick = actions.onSimulatorTakeoffPulse,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = CockpitSpacing.controlTargetMin)
                    .testTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON),
                shape = CockpitShapes.control,
            ) {
                Text(text = "출발", style = MaterialTheme.typography.labelLarge)
            }

            val tunnelOn = state.telemetry.simulatorTunnelStale
            OutlinedButton(
                onClick = { actions.onSimulatorTunnelToggle(!tunnelOn) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = CockpitSpacing.controlTargetMin)
                    .testTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON),
                shape = CockpitShapes.control,
                colors = if (tunnelOn) {
                    ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                } else {
                    ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                },
            ) {
                Text(
                    text = if (tunnelOn) "터널 끊김 해제" else "터널",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = CockpitSpacing.xs),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "폰 스피커로 실내 미리듣기",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "실내 점검 전용(기본 꺼짐 · GPS 실주행에서는 비활성)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.allowPhoneSpeakerPreview,
                onCheckedChange = actions.onTogglePhoneSpeakerPreview,
                modifier = Modifier.testTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH),
            )
        }
    }
}
