package com.evexhaust.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.evexhaust.android.R
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.SessionError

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
    val carbonPainter = painterResource(id = R.drawable.cockpit_bg_carbon)

    Box(
        modifier = modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true },
    ) {
        Image(
            painter = carbonPainter,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        Scaffold(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color(0x2E02050C), 0.45f to Color(0x0D040812), 1f to Color(0x3D02050C),
                ),
            ),
            containerColor = Color.Transparent,
        ) { innerPadding ->
            val content = Modifier.fillMaxSize().padding(innerPadding)
                .padding(horizontal = CockpitSpacing.sm, vertical = CockpitSpacing.xs)
            if (settings) {
                Column(content.imePadding()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "설정", Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge.withKoreanPhraseWrap(),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        TextButton(
                            onClick = { settings = false },
                            modifier = Modifier.testTag(DashboardTestTags.CLOSE_SETTINGS).heightIn(min = 48.dp),
                        ) { Text("닫기", style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap()) }
                    }
                    Column(
                        Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = CockpitSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
                    ) {
                        PeakSpeedSetting(state.preferences.peakSpeedKmh, actions.onPeakSpeedChange)
                        OutputBoostSettingCard(state.activeOutputBoostMultiplier, actions.onOutputBoostMultiplierChange)
                        SoundEngineV2SettingsCard(state.toSoundEngineV2Slice(), actions)
                        ScooterBleAndRemoteCard(state.toScooterConnectionSlice(), actions)
                        ModeAndSimulatorSection(state.toModeAndSimulatorSlice(), actions)
                        SecondaryAudioAndStyleCard(state.toPresetAndTuningSlice(), actions)
                        AudioRoutingSamsungCard(state.toAudioRoutingSlice(), actions)
                        if (state.notificationPermissionDenied) NotificationPermissionBanner(actions)
                        DrivingSafetyNoticeCard()
                        OmoCreditSettingsCard()
                    }
                }
            } else {
                BoxWithConstraints(content) {
                    val alerts = state.showSafetyOrRouteBanner || state.isGpsPermissionDeniedBannerVisible ||
                        state.serviceLifecycleState is ServiceLifecycleState.Error ||
                        state.telemetry.sessionError != SessionError.NONE
                    // Reserve the 150dp dial, header, keycaps and gaps even with large text.
                    val cockpitMinHeight = 480.dp
                    val minAlertHeight = 136.dp
                    val alertLimit = (maxHeight - cockpitMinHeight).coerceAtLeast(minAlertHeight)
                    val shortWindow = maxHeight < cockpitMinHeight + if (alerts) minAlertHeight else 0.dp
                    val keyHeight = if (alerts) CockpitSpacing.thumbTargetMin else
                        ((maxHeight - 540.dp) / 3).coerceIn(CockpitSpacing.thumbTargetMin, 88.dp)
                    val panel = if (shortWindow) Modifier.verticalScroll(rememberScrollState()) else Modifier
                    Column(
                        panel.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(if (shortWindow) CockpitSpacing.xs else CockpitSpacing.sm),
                    ) {
                        TelemetryStatus(telemetryState, state.selectedMode == RideMode.SIMULATOR) { settings = true }
                        // Bound exceptional diagnostics independently so ignition and mute stay reachable.
                        if (alerts) Column(
                            Modifier.heightIn(max = alertLimit)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                        ) {
                            if (state.showSafetyOrRouteBanner) {
                                SafetyOrRouteBlockBanner(state, actions, compact = alertLimit < 260.dp)
                            }
                            if (state.isGpsPermissionDeniedBannerVisible) GpsPermissionDeniedBanner(actions)
                            ServiceOrProviderErrorBanner(state)
                        }
                        val controls = state.toPresetAndTuningSlice()
                        TelemetryHeroCard(
                            telemetryState,
                            modifier = if (shortWindow) {
                                Modifier.heightIn(max = 150.dp + CockpitSpacing.md + CockpitSpacing.thumbTargetMin)
                            } else Modifier.weight(1f),
                            onToggleIgnition = actions.onToggleStartStop,
                        ) {
                            GaugeControls(controls, actions, keyHeight)
                        }
                        PresetAndVolumeCard(controls, actions, keyHeight = keyHeight)
                    }
                }
            }
        }
        if (showIntro) CockpitIntro()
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
