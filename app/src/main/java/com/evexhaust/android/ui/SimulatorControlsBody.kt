package com.evexhaust.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import com.evexhaust.android.session.RideMode
import kotlin.math.roundToInt

@Composable
fun SimulatorControlsBody(
    state: RiderDashboardUiState,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    SimulatorControlsBody(state.toModeAndSimulatorSlice(), actions, modifier)
}

@Composable
fun SimulatorControlsBody(
    modeSlice: ModeAndSimulatorSlice,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    if (modeSlice.selectedMode != RideMode.SIMULATOR) return

    val panelState = if (modeSlice.simulatorPanelExpanded) "펼쳐짐" else "접힘"
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = CockpitSpacing.controlTargetMin)
                .clip(CockpitShapes.control)
                .testTag(DashboardTestTags.SIMULATOR_PANEL_TOGGLE)
                .semantics { stateDescription = panelState }
                .clickable(role = Role.Button, onClick = actions.onToggleSimulatorPanel),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "시뮬레이터",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = panelState,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (modeSlice.simulatorPanelExpanded) {
            ExpandedSimulatorControls(modeSlice, actions)
        }
    }
}

@Composable
private fun ExpandedSimulatorControls(
    modeSlice: ModeAndSimulatorSlice,
    actions: DashboardActions,
) {
    val targetKmh = modeSlice.simulatorTargetKmh.coerceIn(0f, 80f)
    val displayedKmh = targetKmh.roundToInt()
    val speedLabel = "시뮬레이터 목표 속도"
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
                text = speedLabel,
                style = MaterialTheme.typography.bodyMedium.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "$displayedKmh km/h",
                style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            sortedSetOf(0, 25, modeSlice.peakSpeedKmh, 80).forEach { speed ->
                ModeOptionButton(
                    label = speed.toString(),
                    selected = displayedKmh == speed,
                    onClick = { actions.onSimulatorSpeedChange(speed.toFloat()) },
                    modifier = Modifier.weight(1f).semantics { contentDescription = "$speed km/h" },
                )
            }
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            val slider = remember { SliderState(value = targetKmh, trackRange = 0f..80f) }
            slider.value = targetKmh
            Slider(
                state = slider,
                onValueChange = actions.onSimulatorSpeedChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = speedLabel }
                    .testTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER),
            )
            Text(
                text = "${modeSlice.peakSpeedKmh} 피크",
                modifier = Modifier.fillMaxWidth(modeSlice.peakSpeedKmh / 80f),
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.labelSmall,
                color = LocalCockpitExtendedColors.current.gaugePeak60,
            )
        }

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
                contentPadding = PaddingValues(CockpitSpacing.sm),
            ) {
                Text(text = "출발", style = MaterialTheme.typography.labelLarge)
            }

            val tunnelOn = modeSlice.simulatorTunnelStale
            OutlinedButton(
                onClick = { actions.onSimulatorTunnelToggle(!tunnelOn) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = CockpitSpacing.controlTargetMin)
                    .testTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON),
                shape = CockpitShapes.control,
                contentPadding = PaddingValues(CockpitSpacing.sm),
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
                    style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                    textAlign = TextAlign.Center,
                )
            }
        }

        val previewLabel = "폰 스피커로 실내 미리듣기"
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = CockpitSpacing.controlTargetMin),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = previewLabel,
                    style = MaterialTheme.typography.bodyMedium.withKoreanPhraseWrap(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "실내 점검 전용(기본 꺼짐 · GPS 실주행에서는 비활성)",
                    style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = modeSlice.allowPhoneSpeakerPreview,
                onCheckedChange = actions.onTogglePhoneSpeakerPreview,
                modifier = Modifier
                    .testTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH)
                    .semantics { contentDescription = previewLabel },
            )
        }
    }
}
