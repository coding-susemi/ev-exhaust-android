package com.evexhaust.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.evexhaust.android.R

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
    val clusterActive = state.isClusterMode && !settings
    BackHandler(enabled = settings) { settings = false }
    BackHandler(enabled = clusterActive) { actions.onExitClusterMode() }
    Box(modifier.fillMaxSize().background(Color(0xFF060910)).semantics { testTagsAsResourceId = true }) {
        if (!settings && !clusterActive) {
            Image(
                painterResource(R.drawable.cockpit_bg_carbon), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        }
        Scaffold(containerColor = Color.Transparent) { innerPadding ->
            val content = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 16.dp, vertical = 4.dp)
            when {
                settings -> DashboardSettings(state, actions, content.imePadding()) { settings = false }
                clusterActive -> LandscapeClusterScreen(
                    state = state,
                    telemetryState = telemetryState,
                    actions = actions,
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                )
                else -> MainCockpit(state, telemetryState, actions, content) { settings = true }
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
