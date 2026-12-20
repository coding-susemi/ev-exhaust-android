package com.evexhaust.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.storage.ExhaustPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class Nano3CockpitLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun threeBottomControlRowsAreIndependentAlignedAndActionable() {
        var state by mutableStateOf(
            RiderDashboardUiState(
                telemetry = RideUiTelemetry(isRunning = true, isUserMuted = false),
                preferences = ExhaustPreferences(userVolume = 0.8f, idleEngineSoundEnabled = false),
            ),
        )
        var muteClicks = 0
        var idleToggled: Boolean? = null

        composeRule.setContent {
            EvExhaustTheme {
                Box(Modifier.requiredSize(360.dp, 640.dp)) {
                    EvExhaustDashboardScreen(
                        state = state,
                        actions = DashboardActions(
                            onToggleMute = {
                                muteClicks++
                                state = state.copy(
                                    telemetry = state.telemetry.copy(isUserMuted = !state.telemetry.isUserMuted),
                                )
                            },
                            onToggleIdleEngineSound = { enabled ->
                                idleToggled = enabled
                                state = state.copy(
                                    preferences = state.preferences.copy(idleEngineSoundEnabled = enabled),
                                )
                            },
                        ),
                    )
                }
            }
        }

        val volRowNode = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_MUTE_ROW)
        val muteNode = composeRule.onNodeWithTag(DashboardTestTags.MUTE_BUTTON)
            .assert(hasAnyAncestor(hasTestTag(DashboardTestTags.VOLUME_MUTE_ROW)))
        val sliderNode = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_SLIDER)
            .assert(hasAnyAncestor(hasTestTag(DashboardTestTags.VOLUME_MUTE_ROW)))
        val pctNode = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_PERCENT_TEXT)
            .assert(hasAnyAncestor(hasTestTag(DashboardTestTags.VOLUME_MUTE_ROW)))
            .assertTextContains("80%")

        val volRowBounds = volRowNode.getUnclippedBoundsInRoot()
        val muteBounds = muteNode.getUnclippedBoundsInRoot()
        val sliderBounds = sliderNode.getUnclippedBoundsInRoot()
        val pctBounds = pctNode.getUnclippedBoundsInRoot()
        val idleRowNode = composeRule.onNodeWithTag(DashboardTestTags.IDLE_ENGINE_ROW)
        val idleSwitchNode = composeRule.onNodeWithTag(DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH)
            .assert(hasAnyAncestor(hasTestTag(DashboardTestTags.IDLE_ENGINE_ROW)))
        val idleRowBounds = idleRowNode.getUnclippedBoundsInRoot()
        val idleSwitchBounds = idleSwitchNode.getUnclippedBoundsInRoot()

        val muteCenterY = (muteBounds.top.value + muteBounds.bottom.value) / 2f
        val sliderCenterY = (sliderBounds.top.value + sliderBounds.bottom.value) / 2f
        val pctCenterY = (pctBounds.top.value + pctBounds.bottom.value) / 2f
        assertTrue("Mute and slider must share 1 row: $muteBounds vs $sliderBounds", abs(muteCenterY - sliderCenterY) <= 10f)
        assertTrue("Percent and slider must share 1 row: $pctBounds vs $sliderBounds", abs(pctCenterY - sliderCenterY) <= 10f)
        assertTrue("Horizontal order mute -> slider -> pct", muteBounds.right <= sliderBounds.left + 2.dp && sliderBounds.right <= pctBounds.left + 2.dp)
        assertTrue("Idle row sits below volume row: $idleRowBounds vs $volRowBounds", idleRowBounds.top >= volRowBounds.bottom - 1.dp)
        assertTrue("Idle switch inside idle row", idleSwitchBounds.top >= idleRowBounds.top && idleSwitchBounds.bottom <= idleRowBounds.bottom)

        muteNode.performScrollTo().performClick()
        assertEquals(1, muteClicks)
        muteNode.assertTextContains("음소거 해제")

        idleSwitchNode.performScrollTo().performClick()
        assertEquals(true, idleToggled)

        val dockNode = composeRule.onNodeWithTag(DashboardTestTags.RIDER_ACTION_DOCK)
        val startStopNode = composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            .assert(hasAnyAncestor(hasTestTag(DashboardTestTags.RIDER_ACTION_DOCK)))
            .assertIsDisplayed()
            .assertTextContains("주행 정지")
        val dockBounds = dockNode.getUnclippedBoundsInRoot()
        val startStopBounds = startStopNode.getUnclippedBoundsInRoot()
        assertTrue("Start/stop button must be full-width inside dock: $startStopBounds vs $dockBounds", startStopBounds.width >= dockBounds.width - 32.dp)
        assertTrue("Start/stop button height >= 52dp: $startStopBounds", startStopBounds.height >= 52.dp)
        assertTrue("Dock must be single-row height <= 88dp: $dockBounds", dockBounds.height <= 88.dp)

        composeRule.onNode(
            hasTestTag(DashboardTestTags.MUTE_BUTTON) and hasAnyAncestor(hasTestTag(DashboardTestTags.RIDER_ACTION_DOCK)),
        ).assertDoesNotExist()
        composeRule.onNode(
            hasTestTag(DashboardTestTags.CHIME_BUTTON) and hasAnyAncestor(hasTestTag(DashboardTestTags.RIDER_ACTION_DOCK)),
        ).assertDoesNotExist()
    }

    @Test
    fun mutedLargeFontKeepsSingleRowAlignmentAndZeroAudioMeterOverlap() {
        val state = RiderDashboardUiState(
            telemetry = RideUiTelemetry(isRunning = true, isUserMuted = true),
            preferences = ExhaustPreferences(userVolume = 0.75f, idleEngineSoundEnabled = true),
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 1.3f)) {
                EvExhaustTheme {
                    Box(Modifier.requiredSize(360.dp, 640.dp)) {
                        EvExhaustDashboardScreen(state = state, actions = DashboardActions())
                    }
                }
            }
        }

        val muteBounds = composeRule.onNodeWithTag(DashboardTestTags.MUTE_BUTTON).getUnclippedBoundsInRoot()
        val sliderBounds = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_SLIDER).getUnclippedBoundsInRoot()
        val pctBounds = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_PERCENT_TEXT).getUnclippedBoundsInRoot()
        val idleRowBounds = composeRule.onNodeWithTag(DashboardTestTags.IDLE_ENGINE_ROW).getUnclippedBoundsInRoot()
        val volRowBounds = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_MUTE_ROW).getUnclippedBoundsInRoot()

        assertTrue("Mute >= 48dp at 1.3x: $muteBounds", muteBounds.height >= 48.dp)
        assertTrue("Slider remains usable width at 1.3x: $sliderBounds", sliderBounds.width >= 90.dp)
        assertTrue("Mute right <= slider left at 1.3x", muteBounds.right <= sliderBounds.left + 2.dp)
        assertTrue("Slider right <= pct left at 1.3x", sliderBounds.right <= pctBounds.left + 2.dp)
        assertTrue("Volume and idle rows do not overlap at 1.3x", idleRowBounds.top >= volRowBounds.bottom - 1.dp)

        composeRule.onNodeWithTag(DashboardTestTags.AUDIO_OUTPUT_VERTICAL_METER)
            .assertIsDisplayed()
            .assertTextContains("MUTE")
        composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            .assertIsDisplayed()
    }
}
