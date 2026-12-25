package com.evexhaust.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
    val chipBand = 58.dp
    val blockGap = 10.dp
    val maxDial = 352.dp
    val compactKey = 52.dp
    val fullKey = 58.dp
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
        val full = maxHeight >= 824.dp
        val roomy = maxHeight >= 736.dp
        val gap = if (full) 16.dp else MainInstruments.blockGap
        val bottom = if (full) 16.dp else 0.dp
        val headingHeight = when {
            full -> 32.dp
            roomy -> 24.dp
            maxHeight < 656.dp -> 15.dp
            else -> 20.dp
        }
        val keyHeight = when {
            full -> MainInstruments.fullKey
            roomy -> MainInstruments.compactKey
            else -> CockpitSpacing.controlTargetMin
        }
        // Keep the instrument and all four driving rows accessible with stacked diagnostics.
        val simulator = state.selectedMode == RideMode.SIMULATOR
        val band = when {
            !HudTokens.stack(maxWidth) -> MainInstruments.chipBand
            maxHeight < HudTokens.shortWindow -> HudTokens.shortMin
            else -> HudTokens.stackedMin
        }
        val minHero = MainInstruments.minDial + band +
            (keyHeight + headingHeight) * 4 + gap * 3 + MainInstruments.blockGap
        val minAlert = 64.dp
        val statusHeight = if (full) MainInstruments.fullStatus else MainInstruments.compactStatus
        val regularHeight = CockpitSpacing.controlTargetMin + statusHeight + minHero + bottom +
            MainInstruments.blockGap * (if (alerts) 3 else 2)
        val inlineStatus = maxHeight < regularHeight + if (alerts) minAlert else 0.dp
        val minHeight = if (inlineStatus) regularHeight - statusHeight - MainInstruments.blockGap else regularHeight
        val alertLimit = (maxHeight - minHeight).coerceAtLeast(minAlert)
        val shortWindow = maxHeight < minHeight + if (alerts) minAlert else 0.dp
        val panel = if (shortWindow) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(
            panel.fillMaxSize().padding(bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(MainInstruments.blockGap),
        ) {
            TelemetryStatus(
                telemetryState = telemetryState,
                simulator = simulator,
                full = full,
                inline = inlineStatus,
                onSettings = onSettings,
                onClusterMode = actions.onEnterClusterMode,
            )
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
                actions = actions,
                simulator = if (simulator) state.toModeAndSimulatorSlice() else null,
                meterGutter = CockpitSpacing.lg,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                    PresetAndVolumeCard(
                        presetSlice = controls,
                        actions = actions,
                        keyHeight = keyHeight,
                        mode = state.selectedMode,
                        headingHeight = headingHeight,
                        rowGap = gap,
                    )
                    Column {
                        MainControlHeading("정차 배기음 · 기어 변속 · 스로틀", headingHeight)
                        GaugeControls(controls, actions, keyHeight)
                    }
                }
            }
        }
    }
}
