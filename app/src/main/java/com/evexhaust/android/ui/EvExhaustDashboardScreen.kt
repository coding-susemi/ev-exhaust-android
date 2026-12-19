package com.evexhaust.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.evexhaust.android.session.RideMode

@Composable
fun EvExhaustDashboardScreen(
    state: RiderDashboardUiState,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = CockpitSpacing.lg, vertical = CockpitSpacing.lg)
                .testTag(DashboardTestTags.SCROLL_CONTAINER),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.lg),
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

            TelemetryHeroCard(state = state)
            ControlsAndPresetSection(state = state, actions = actions)
            AudioRoutingSamsungCard(state = state, actions = actions)
        }
    }
}

@Composable
private fun CockpitHeader(
    state: RiderDashboardUiState,
) {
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
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
