package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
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
    Surface(
        modifier.fillMaxWidth(), shape = CockpitShapes.cutCard,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val speed = modeSlice.simulatorTargetKmh.coerceIn(0f, 80f).roundToInt()
            SettingsHeading(
                "시뮬레이터",
                Modifier.heightIn(min = 48.dp)
                    .clip(CockpitShapes.control)
                    .testTag(DashboardTestTags.SIMULATOR_PANEL_TOGGLE)
                    .semantics { stateDescription = panelState }
                    .clickable(role = Role.Button, onClick = actions.onToggleSimulatorPanel),
                detail = if (modeSlice.simulatorPanelExpanded) "목표 $speed km/h" else "펼치기",
            )
            if (modeSlice.simulatorPanelExpanded) ExpandedSimulatorControls(modeSlice, actions)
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
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
    ) {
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

        val slider = remember { SliderState(value = targetKmh, trackRange = 0f..80f) }
        slider.value = targetKmh
        val accent = MaterialTheme.colorScheme.primary
        Slider(
            state = slider,
            onValueChange = actions.onSimulatorSpeedChange,
            modifier = Modifier.fillMaxWidth()
                .semantics { contentDescription = speedLabel }
                .testTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER),
            thumb = {
                Canvas(Modifier.size(20.dp)) {
                    drawCircle(accent)
                    drawCircle(CockpitColors.Background, 4.dp.toPx())
                }
            },
            track = {
                Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                    val origin = Offset(0f, center.y)
                    drawLine(MainInstruments.steel, origin, Offset(size.width, center.y), size.height, StrokeCap.Round)
                    drawLine(accent, origin, Offset(size.width * targetKmh / 80f, center.y), size.height, StrokeCap.Round)
                    for (kmh in 10..70 step 10) {
                        drawCircle(
                            if (kmh <= targetKmh) CockpitColors.Background else CockpitColors.TextPrimary,
                            1.25.dp.toPx(), Offset(size.width * kmh / 80f, center.y),
                        )
                    }
                }
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            SettingsKey(
                label = "출발",
                onClick = actions.onSimulatorTakeoffPulse,
                modifier = Modifier.weight(1f).testTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON),
                primary = true,
            )

            val tunnelOn = modeSlice.simulatorTunnelStale
            SettingsKey(
                label = if (tunnelOn) "터널 끊김 해제" else "터널",
                selected = tunnelOn,
                onClick = { actions.onSimulatorTunnelToggle(!tunnelOn) },
                modifier = Modifier.weight(1f).testTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON),
            )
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
                    text = "GPS 실주행에서는 사용 불가",
                    style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SettingsSwitch(
                checked = modeSlice.allowPhoneSpeakerPreview,
                onCheckedChange = actions.onTogglePhoneSpeakerPreview,
                modifier = Modifier
                    .testTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH)
                    .semantics { contentDescription = previewLabel },
            )
        }
    }
}
