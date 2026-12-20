package com.evexhaust.android.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.evexhaust.android.session.RideUiTelemetry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CockpitRecompositionIsolationTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun telemetryAt50HzUpdatesSpeedWithoutRecomposingSetupOrDock() {
        val counts = mutableMapOf<String, Int>()
        val observed = listOf("PresetAndVolumeCard", "GaugeControls")
        val shell = RiderDashboardUiState(telemetry = RideUiTelemetry(isRunning = true))
        val telemetryState = mutableStateOf(CockpitTelemetrySlice(isRunning = true))
        composeRule.setContent {
            CompositionLocalProvider(LocalCockpitRecompositionObserver provides { tag ->
                counts[tag] = (counts[tag] ?: 0) + 1
            }) {
                EvExhaustTheme {
                    val actions = remember { DashboardActions() }
                    EvExhaustDashboardScreen(shell, telemetryState, actions)
                }
            }
        }
        val speed = composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT)
        speed.assertTextContains("0.0")
        composeRule.runOnIdle {
            assertTrue("Missing observer: $counts", counts.keys.containsAll(observed))
            assertTrue("Settings must be closed", "AudioRoutingSamsungCard" !in counts)
            counts.clear()
        }

        composeRule.mainClock.autoAdvance = false
        for (tick in 1..120) {
            composeRule.runOnUiThread {
                telemetryState.value = telemetryState.value.copy(
                    speedKmh = tick * 0.5f,
                    currentRpm = 800f + tick * 30f,
                    throttleLoad = tick / 120f,
                )
            }
            composeRule.mainClock.advanceTimeBy(20L, ignoreFrameDuration = true)
            composeRule.waitForIdle()
        }
        composeRule.mainClock.autoAdvance = true
        speed.assertTextContains(String.format(Locale.US, "%.1f", 60f))
        composeRule.onNodeWithTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS).assertExists()
        composeRule.onNodeWithTag(DashboardTestTags.RIDER_ACTION_DOCK).assertDoesNotExist()
        composeRule.runOnIdle {
            (observed + "AudioRoutingSamsungCard").forEach { tag ->
                val count = counts[tag] ?: 0
                println("$tag post-initial recompositions=$count")
                assertTrue("$tag recomposed $count times", count <= 1)
            }
        }
    }
}
