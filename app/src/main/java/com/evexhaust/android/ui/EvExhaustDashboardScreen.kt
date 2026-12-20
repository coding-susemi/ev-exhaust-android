package com.evexhaust.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.evexhaust.android.session.RideMode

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
                .padding(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            CockpitHeader(state = state)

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
                activeCockpitThemeMode = state.activeCockpitThemeMode,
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
) {
    val extended = LocalCockpitExtendedColors.current
    val night = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(extended.accent, CircleShape),
            )
            Text(
                text = "EV Exhaust",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        Text(
            text = if (state.selectedMode == RideMode.GPS_RIDE) "GPS 실주행" else "실내 시뮬레이터",
            style = MaterialTheme.typography.labelMedium.withKoreanPhraseWrap(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surfaceVariant, CockpitShapes.pill)
                .border(
                    width = CockpitSpacing.hairline,
                    color = extended.accent.copy(alpha = if (night) 0.42f else 0.30f),
                    shape = CockpitShapes.pill,
                )
                .padding(horizontal = CockpitSpacing.sm, vertical = CockpitSpacing.xs),
        )
    }
}
