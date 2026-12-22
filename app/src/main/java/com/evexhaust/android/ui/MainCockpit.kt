package com.evexhaust.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.SessionError

internal object MainInstruments {
    val brand = Color(0xFFFF7824)
    val output = Color(0xFF35E2F4)
    val steel = Color(0xFF718491)
    val stopHint = Color(0xFFFF8E92)
    val minDial = 150.dp
    val maxDial = 352.dp
    val compactKey = 52.dp
    val fullKey = 60.dp
    val compactStatus = 32.dp
    val fullStatus = 38.dp
}

@Composable
internal fun MainCockpit(
    state: RiderDashboardUiState,
    telemetryState: State<CockpitTelemetrySlice>,
    actions: DashboardActions,
    modifier: Modifier,
    onSettings: () -> Unit,
) {
    BoxWithConstraints(modifier) {
        val alerts = state.showSafetyOrRouteBanner || state.isGpsPermissionDeniedBannerVisible ||
            state.serviceLifecycleState is ServiceLifecycleState.Error || state.telemetry.sessionError != SessionError.NONE
        val full = !alerts && maxHeight >= 736.dp
        val gap = if (alerts) CockpitSpacing.sm else CockpitSpacing.md
        val keyHeight = when {
            full -> MainInstruments.fullKey
            alerts || maxHeight < 592.dp -> CockpitSpacing.controlTargetMin
            else -> MainInstruments.compactKey
        }
        // Keep the instrument and all four driving rows accessible with stacked diagnostics.
        val minHero = MainInstruments.minDial + keyHeight * 4 + gap * 3
        val minHeight = CockpitSpacing.controlTargetMin + MainInstruments.compactStatus +
            minHero + CockpitSpacing.xs * 3
        val minAlert = 96.dp
        val alertLimit = (maxHeight - minHeight).coerceAtLeast(minAlert)
        val shortWindow = maxHeight < minHeight + if (alerts) minAlert else 0.dp
        val panel = if (shortWindow) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(
            panel.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.xs),
        ) {
            TelemetryStatus(telemetryState, state.selectedMode == RideMode.SIMULATOR, full, onSettings)
            if (alerts) {
                Column(
                    Modifier.heightIn(max = alertLimit).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                ) {
                    if (state.showSafetyOrRouteBanner) {
                        SafetyOrRouteBlockBanner(state, actions, compact = alertLimit < 260.dp)
                    }
                    if (state.isGpsPermissionDeniedBannerVisible) GpsPermissionDeniedBanner(actions)
                    ServiceOrProviderErrorBanner(state)
                }
            }
            val controls = state.toPresetAndTuningSlice()
            TelemetryHeroCard(
                telemetryState = telemetryState,
                modifier = if (shortWindow) Modifier.heightIn(max = minHero) else Modifier.weight(1f),
                onToggleIgnition = actions.onToggleStartStop,
                meterGutter = CockpitSpacing.lg,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(if (full) 20.dp else gap)) {
                    PresetAndVolumeCard(
                        presetSlice = controls,
                        actions = actions,
                        keyHeight = keyHeight,
                        sound = state.toSoundEngineV2Slice(),
                        showHeadings = full,
                        rowGap = gap,
                    )
                    GaugeControls(
                        controls, actions, telemetryState,
                        keyHeight = if (full) 62.dp else keyHeight,
                    )
                }
            }
        }
    }
}
