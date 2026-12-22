package com.evexhaust.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.evexhaust.android.R
import com.evexhaust.android.session.RideMode

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun EvExhaustDashboardScreen(
    state: RiderDashboardUiState,
    telemetryState: State<CockpitTelemetrySlice>,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
    showIntro: Boolean = false,
) {
    LocalCockpitRecompositionObserver.current?.invoke("DashboardShell")
    var settings by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = settings) { settings = false }
    Box(modifier.fillMaxSize().background(Color(0xFF060910)).semantics { testTagsAsResourceId = true }) {
        if (!settings) {
            Image(
                painterResource(R.drawable.cockpit_bg_carbon), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        }
        Scaffold(containerColor = Color.Transparent) { innerPadding ->
            val content = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 16.dp, vertical = 4.dp)
            if (settings) {
                DashboardSettings(state, actions, content.imePadding()) { settings = false }
            } else {
                MainCockpit(state, telemetryState, actions, content) { settings = true }
            }
        }
        if (showIntro) CockpitIntro()
    }
}

@Composable
private fun DashboardSettings(
    state: RiderDashboardUiState,
    actions: DashboardActions,
    modifier: Modifier,
    onClose: () -> Unit,
) {
    var sound by rememberSaveable { mutableStateOf(true) }
    val pages = rememberSaveableStateHolder()
    val compact = compactSettings()
    val tabs: @Composable (Modifier) -> Unit = { tabModifier ->
        Row(tabModifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsKey("사운드", { sound = true }, Modifier.weight(1f).testTag("r05_sound_tab"), selected = sound, role = Role.Tab)
            SettingsKey("주행 · BLE", { sound = false }, Modifier.weight(1f).testTag("r05_ride_tab"), selected = !sound, role = Role.Tab)
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "설정", if (compact) Modifier else Modifier.weight(1f), color = CockpitColors.TextPrimary,
                style = (if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium)
                    .withKoreanPhraseWrap(),
            )
            if (compact) {
                tabs(Modifier.weight(1f))
                IconButton(
                    onClose, Modifier.size(48.dp).testTag(DashboardTestTags.CLOSE_SETTINGS)
                        .semantics { contentDescription = "닫기" },
                ) {
                    Text("×", style = MaterialTheme.typography.headlineMedium, color = CockpitColors.TextPrimary)
                }
            } else TextButton(
                onClick = onClose,
                modifier = Modifier.testTag(DashboardTestTags.CLOSE_SETTINGS).heightIn(min = 48.dp),
            ) {
                Text("닫기", color = CockpitColors.TextSecondary, style = MaterialTheme.typography.labelLarge)
            }
        }
        if (!compact) tabs(Modifier.fillMaxWidth())
        pages.SaveableStateProvider(sound) {
            val scroll = rememberScrollState()
            Column(
                Modifier.weight(1f).drawBehind {
                    if (scroll.maxValue > 0) {
                        val x = size.width + 8.dp.toPx()
                        val track = (size.height - 20.dp.toPx()).coerceAtLeast(0f)
                        val length = track * size.height / (size.height + scroll.maxValue)
                        val y = (track - length) * scroll.value / scroll.maxValue
                        drawLine(MainInstruments.steel, Offset(x, y), Offset(x, y + length), 2.dp.toPx(), StrokeCap.Round)
                        if (scroll.canScrollForward) {
                            val tip = Offset(x, size.height - 5.dp.toPx())
                            for (side in -1..1 step 2) {
                                drawLine(CockpitColors.TextPrimary, tip + Offset(side * 4.dp.toPx(), -4.dp.toPx()), tip, 2.dp.toPx())
                            }
                        }
                    }
                }.verticalScroll(scroll).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (sound) {
                    val compactSound = compact || LocalDensity.current.fontScale > 1.1f
                    if (!compactSound) SettingsSection("출력 조정") { OutputSettings(state, actions) }
                    SoundEngineV2SettingsCard(state.toSoundEngineV2Slice(), actions, compactSound) {
                        OutputSettings(state, actions)
                    }
                    AudioAndColorSettings(state.toPresetAndTuningSlice(), actions)
                } else {
                    ScooterBleAndRemoteCard(state.toScooterConnectionSlice(), actions)
                    if (state.notificationPermissionDenied) NotificationPermissionBanner(actions)
                    val tunnel = state.telemetry.simulatorTunnelStale
                    SettingsKey(
                        if (tunnel) "터널 끊김 해제" else "터널 테스트",
                        onClick = { actions.onSimulatorTunnelToggle(!tunnel) },
                        modifier = Modifier.fillMaxWidth().testTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON),
                        selected = tunnel,
                        enabled = state.selectedMode == RideMode.SIMULATOR,
                        role = Role.Button,
                    )
                    SettingsDisclosure("고급 설정", "삼성 오디오 라우팅 · 안전") {
                        AudioRoutingSamsungCard(state.toAudioRoutingSlice(), actions)
                        DrivingSafetyNoticeCard()
                    }
                }
            }
        }
        OmoCreditSettingsCard()
    }
}

@Composable
fun EvExhaustDashboardScreen(
    state: RiderDashboardUiState,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    EvExhaustDashboardScreen(
        state = state,
        telemetryState = rememberUpdatedState(state.toCockpitTelemetrySlice()),
        actions = actions,
        modifier = modifier,
    )
}
