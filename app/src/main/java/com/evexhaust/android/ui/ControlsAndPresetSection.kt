package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
