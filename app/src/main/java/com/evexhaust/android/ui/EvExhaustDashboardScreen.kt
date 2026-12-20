package com.evexhaust.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.storage.CockpitThemeMode

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun EvExhaustDashboardScreen(
    state: RiderDashboardUiState,
    telemetryState: State<CockpitTelemetrySlice>,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize().semantics { testTagsAsResourceId = true },
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            RiderPrimaryActionDock(dockState = state.toRiderDockSlice(), actions = actions)
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag(DashboardTestTags.SCROLL_CONTAINER)
                .verticalScroll(rememberScrollState())
                .padding(CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.lg),
        ) {
            CockpitHeader(state = state, actions = actions)

            if (state.isGpsPermissionDeniedBannerVisible) {
                GpsPermissionDeniedBanner(actions = actions)
            }

            if (state.notificationPermissionDenied) {
                NotificationPermissionBanner(actions = actions)
            }

            if (state.showSafetyOrRouteBanner) {
                SafetyOrRouteBlockBanner(state = state, actions = actions)
            }

            ServiceOrProviderErrorBanner(state = state)

            TelemetryHeroCard(telemetryState = telemetryState)
            ControlsAndPresetSetupSection(
                presetSlice = state.toPresetAndTuningSlice(),
                modeSlice = state.toModeAndSimulatorSlice(),
                actions = actions,
            )
            AudioRoutingSamsungCard(slice = state.toAudioRoutingSlice(), actions = actions)
        }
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

@Composable
private fun CockpitHeader(
    state: RiderDashboardUiState,
    actions: DashboardActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "EV Exhaust",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = if (state.selectedMode == RideMode.GPS_RIDE) "GPS 실주행" else "실내 시뮬레이터",
                style = MaterialTheme.typography.labelMedium.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceVariant, CockpitShapes.pill)
                    .padding(horizontal = CockpitSpacing.sm, vertical = CockpitSpacing.xs),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup().testTag(DashboardTestTags.THEME_MODE_SELECTOR),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            CockpitThemeMode.entries.forEach { mode ->
                ModeOptionButton(
                    label = mode.toKoreanShortLabel(),
                    selected = state.activeCockpitThemeMode == mode,
                    testTag = DashboardTestTags.themeModeButtonTag(mode),
                    onClick = { actions.onSelectCockpitThemeMode(mode) },
                    modifier = Modifier.weight(if (mode == CockpitThemeMode.SYSTEM) 0.55f else 1f),
                )
            }
        }
    }
}
