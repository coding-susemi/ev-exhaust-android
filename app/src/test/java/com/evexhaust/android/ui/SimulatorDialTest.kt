package com.evexhaust.android.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import com.evexhaust.android.audio.SafetyAudioState
import com.evexhaust.android.audio.SafetyMuteReason
import com.evexhaust.android.session.RideMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class SimulatorDialTest {
    @get:Rule val compose = createComposeRule()
    private val speeds = mutableListOf<Float>()
    private var ignition = 0
    private val state = mutableStateOf(RiderDashboardUiState(selectedMode = RideMode.SIMULATOR))

    private fun mount(fontScale: Float = 1f) {
        compose.setContent {
            EvExhaustTheme {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                    EvExhaustDashboardScreen(
                        state.value,
                        DashboardActions(
                            onToggleStartStop = { ignition++ },
                            onSelectMode = { state.value = state.value.copy(selectedMode = it) },
                            onSimulatorSpeedChange = {
                                speeds += it
                                state.value = state.value.copy(telemetry = state.value.telemetry.copy(simulatorTargetKmh = it))
                            },
                        ),
                    )
                }
            }
        }
    }

    @Test
    fun compactSafetyBannerKeepsAllFourRowsStationary() {
        state.value = RiderDashboardUiState(safetyState = SafetyAudioState(true, SafetyMuteReason.PHONE_CALL))
        mount(1.3f)
        val rows = listOf("preset_selector", "mode_selector", DashboardTestTags.VOLUME_MUTE_ROW, DashboardTestTags.IDLE_ENGINE_ROW)
        fun bounds() = rows.map { compose.onNodeWithTag(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        val gps = bounds()
        for (choice in listOf(DashboardTestTags.MODE_SIMULATOR_BUTTON, DashboardTestTags.MODE_GPS_BUTTON)) {
            compose.onNodeWithTag("mode_selector").performClick()
            compose.onNodeWithTag(choice).performClick()
            assertEquals(gps, bounds())
            compose.onNodeWithTag(DashboardTestTags.SAFETY_RESUME_BUTTON).assertIsDisplayed()
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h480dp-mdpi")
    fun shortWindowPreservesUnclippedRowPositionsAndAccess() {
        mount(1.3f)
        val rows = listOf("preset_selector", "mode_selector", DashboardTestTags.VOLUME_MUTE_ROW, DashboardTestTags.IDLE_ENGINE_ROW)
        fun tops() = rows.map { compose.onNodeWithTag(it).fetchSemanticsNode().positionInRoot.y }
        val initial = tops()
        for (mode in listOf(RideMode.GPS_RIDE, RideMode.SIMULATOR)) {
            compose.runOnIdle { state.value = state.value.copy(selectedMode = mode) }
            assertEquals(initial, tops())
        }
        rows.forEach { compose.onNodeWithTag(it).performScrollTo().assertIsDisplayed() }
    }

    @Test
    fun compactPeakCaptionAndNeutralGutterDoNotSetSpeed() {
        mount(1.3f)
        val peak = compose.onNodeWithText("60 피크")
        peak.performTouchInput { click(Offset(2f, center.y)) }
        val ring = compose.onNodeWithTag("simulator_speed_ring")
        ring.performTouchInput { click(Offset(4f, center.y)) }
        assertTrue("Unexpected speed from label or gutter: $speeds", speeds.isEmpty())
    }

    @Test
    fun focusedRingSupportsKeyboardAndClampsAtZero() {
        mount()
        val ring = compose.onNodeWithTag("simulator_speed_ring")
        ring.performSemanticsAction(SemanticsActions.RequestFocus)
        ring.assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        ring.assertRangeInfoEquals(ProgressBarRangeInfo(1f, 0f..80f))
        ring.performKeyInput { pressKey(Key.DirectionLeft) }
        ring.performKeyInput { pressKey(Key.DirectionLeft) }
        assertEquals(listOf(1f, 0f), speeds)
    }

    @Test
    fun ringTracksArcWithoutFiringIgnitionAndIgnoresTheBottomGap() {
        mount()
        val ring = compose.onNodeWithTag("simulator_speed_ring").assertIsDisplayed()
        ring.performTouchInput {
            down(center + Offset(-0.55f, 0.55f) * center.x)
            moveTo(center + Offset(-0.78f, 0f) * center.x)
            moveTo(center + Offset(0f, -0.78f) * center.x)
            moveTo(center + Offset(0.78f, 0f) * center.x)
            moveTo(center + Offset(0.55f, 0.55f) * center.x)
            moveTo(center)
            up()
        }
        assertEquals(0f, speeds.first(), 0.01f)
        assertTrue(speeds.any { it in 39.99f..40.01f })
        assertEquals(80f, speeds.last(), 0.01f)
        assertEquals(0, ignition)
        val samples = speeds.toList()
        ring.performTouchInput { click(Offset(center.x, height * 0.9f)) }
        assertEquals(0, ignition)
        ring.performTouchInput { click(center) }
        assertEquals(1, ignition)
        assertEquals(samples, speeds)
    }

    @Test
    fun throttleDragsBothWaysAndGpsDisablesSimulation() {
        mount()
        val throttle = compose.onNodeWithTag("${DashboardTestTags.THROTTLE_VERTICAL_METER}_rail", useUnmergedTree = true)
        throttle.performTouchInput {
            down(Offset(center.x, height - 1f))
            moveTo(Offset(center.x, height.toFloat()))
            moveTo(center)
            moveTo(Offset(center.x, 0f))
            up()
        }
        assertTrue(speeds.first() in 0f..1f)
        assertEquals(0f, speeds[1], 0.01f)
        assertTrue(speeds.any { it in 25f..55f })
        assertEquals(80f, speeds.last(), 0.01f)
        throttle.performTouchInput { swipe(center, Offset(center.x, height.toFloat())) }
        assertEquals(0f, speeds.last(), 0.01f)
        val samples = speeds.toList()
        compose.runOnIdle { state.value = state.value.copy(selectedMode = RideMode.GPS_RIDE) }
        compose.onNodeWithTag("simulator_speed_ring").assertDoesNotExist()
        throttle.performTouchInput { swipe(center, Offset(center.x, height * 0.1f)) }
        assertEquals(samples, speeds)
        assertEquals(0, ignition)
    }

    @Test
    fun accessibleProgressIsClampedAndReflectsTheUpdatedTarget() {
        mount()
        val ring = compose.onNodeWithTag("simulator_speed_ring")
        ring.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(95f)) }
        ring.assertRangeInfoEquals(ProgressBarRangeInfo(80f, 0f..80f))
        ring.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(-1f)) }
        ring.assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..80f))
        assertEquals(listOf(80f, 0f), speeds)
    }
}
