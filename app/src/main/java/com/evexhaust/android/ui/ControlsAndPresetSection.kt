package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.evexhaust.android.session.RideMode

@Composable
fun ControlsAndPresetSetupSection(
    presetSlice: PresetAndTuningSlice,
    modeSlice: ModeAndSimulatorSlice,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.lg),
    ) {
        PresetAndVolumeCard(presetSlice, actions)
        ModeAndSimulatorCard(modeSlice.selectedMode, actions) {
            if (modeSlice.selectedMode == RideMode.SIMULATOR) {
                HorizontalDivider(
                    thickness = CockpitSpacing.hairline,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                SimulatorControlsBody(modeSlice, actions)
            }
        }
    }
}

@Composable
fun ControlsAndPresetSection(
    state: RiderDashboardUiState,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.lg),
    ) {
        PrimaryActionDeck(state = state, actions = actions)
        ModeAndSimulatorCard(state = state, actions = actions)
        PresetAndVolumeCard(state = state, actions = actions)
    }
}

@Composable
private fun PrimaryActionDeck(
    state: RiderDashboardUiState,
    actions: DashboardActions,
) {
    val isActive = state.isActiveOrStarting
    Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm)) {
        Button(
            onClick = actions.onToggleStartStop,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = CockpitSpacing.thumbTargetMin)
                .testTag(DashboardTestTags.START_STOP_BUTTON),
            shape = CockpitShapes.control,
            colors = if (isActive) {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                )
            } else {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            },
        ) {
            Text(
                text = if (isActive) "주행 정지" else "주행 시작",
                style = MaterialTheme.typography.titleMedium,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            val isUserMuted = state.telemetry.isUserMuted
            FilledTonalButton(
                onClick = actions.onToggleMute,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = CockpitSpacing.thumbTargetMin)
                    .testTag(DashboardTestTags.MUTE_BUTTON),
                shape = CockpitShapes.control,
                colors = if (isUserMuted) {
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                } else {
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    )
                },
            ) {
                Text(
                    text = if (isUserMuted) "음소거 해제" else "음소거",
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            FilledTonalButton(
                onClick = actions.onTriggerChime,
                enabled = state.isChimeEnabled,
                modifier = Modifier
                    .weight(1.25f)
                    .heightIn(min = CockpitSpacing.thumbTargetMin)
                    .testTag(DashboardTestTags.CHIME_BUTTON),
                shape = CockpitShapes.control,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Text(
                    text = "양해 알림(\"띠-링\")",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun ModeAndSimulatorCard(
    state: RiderDashboardUiState,
    actions: DashboardActions,
) {
    ModeAndSimulatorCard(state.selectedMode, actions) {
        if (state.selectedMode == RideMode.SIMULATOR) {
            HorizontalDivider(
                thickness = CockpitSpacing.hairline,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            SimulatorControlsBody(state = state, actions = actions)
        }
    }
}

@Composable
private fun ModeAndSimulatorCard(
    selectedMode: RideMode,
    actions: DashboardActions,
    simulatorContent: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CockpitShapes.cutCard,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(CockpitSpacing.hairline, LocalCockpitExtendedColors.current.cutCornerStroke),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
        ) {
            Text(
                text = "주행 모드",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Row(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            ) {
                ModeOptionButton(
                    label = "GPS 실주행",
                    selected = selectedMode == RideMode.GPS_RIDE,
                    testTag = DashboardTestTags.MODE_GPS_BUTTON,
                    onClick = { actions.onSelectMode(RideMode.GPS_RIDE) },
                    modifier = Modifier.weight(1f),
                )
                ModeOptionButton(
                    label = "실내 시뮬레이터",
                    selected = selectedMode == RideMode.SIMULATOR,
                    testTag = DashboardTestTags.MODE_SIMULATOR_BUTTON,
                    onClick = { actions.onSelectMode(RideMode.SIMULATOR) },
                    modifier = Modifier.weight(1f),
                )
            }

            simulatorContent()
        }
    }
}
