package com.evexhaust.android.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.OutputBoost
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.SpeedSourceKind
import com.avas.core.telemetry.VolumeMode
import com.avas.core.telemetry.WheelCircumferencePreset
import com.evexhaust.android.audio.AudioRoutingState
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.sensors.BleCscConnectionState
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.storage.CockpitAccentPreset
import com.evexhaust.android.storage.ExhaustPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
class R05DashboardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
    fun capturesMainAndSettingsTabsAt360dpLargeFont() {
        captureFullR05Suite(
            suffix = "360",
            expectedWidthDp = 360,
            expectedHeightDp = 640,
            fontScale = 1.3f,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
    fun capturesMainAndSettingsTabsAt412dp() {
        captureFullR05Suite(
            suffix = "412",
            expectedWidthDp = 412,
            expectedHeightDp = 915,
            fontScale = 1.0f,
        )
    }

    @Test
    fun settingsTabsSwitchBetweenSoundAndRideBle() {
        val harness = mountDashboard(matchedSimulationState(), fontScale = 1.0f)

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON)
            .assertIsDisplayed()
            .performClick()

        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed()
        composeRule.onNodeWithTag(R05_SOUND_TAB).assertIsDisplayed()
        composeRule.onNodeWithTag(R05_RIDE_TAB).assertIsDisplayed()
        composeRule.onNodeWithTag(R05_BOOST).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_CSC_SWITCH).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.HANDLEBAR_REMOTE_SELECTOR).assertDoesNotExist()

        composeRule.onNodeWithTag(R05_RIDE_TAB).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(R05_BOOST).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_CSC_SWITCH)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsOn()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_CONNECTION_STATUS)
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("권한 거부됨")
        composeRule.onNodeWithTag(DashboardTestTags.BLE_PERMISSION_BANNER)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_PERMISSION_REQUEST_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, harness.blePermissionRequests)
        composeRule.onNodeWithTag(DashboardTestTags.HANDLEBAR_REMOTE_SELECTOR)
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithTag(R05_SOUND_TAB).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(R05_BOOST).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_CSC_SWITCH).assertDoesNotExist()

        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(R05_SOUND_TAB).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS).assertIsDisplayed()
    }

    @Test
    fun outputBoostIsExcludedFromMainAndAdjustableOnlyInSettings() {
        val harness = mountDashboard(
            matchedSimulationState(outputBoostMultiplier = OutputBoost.DEFAULT_MULTIPLIER),
            fontScale = 1.0f,
        )

        assertNoBoostExposedOnMain()

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag(R05_BOOST)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_SLIDER)
            .performScrollTo()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(3.5f)) }

        assertEquals(listOf(3.5f), harness.boostChanges)
        assertEquals(3.5f, harness.state.activeOutputBoostMultiplier, 0.001f)

        composeRule.onNodeWithTag(R05_RIDE_TAB).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(R05_BOOST).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_SLIDER).assertDoesNotExist()

        composeRule.onNodeWithTag(R05_SOUND_TAB).performClick().assertIsSelected()
        composeRule.onNodeWithTag(R05_BOOST).assertTextContains("3.5×")
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_SLIDER).assertIsDisplayed()

        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed().performClick()
        assertNoBoostExposedOnMain()
        assertEquals(3.5f, harness.state.activeOutputBoostMultiplier, 0.001f)
    }

    @Test
    fun simulatorRemovesPeakCaptionUnderSliderWhileKeepingControls() {
        val harness = mountDashboard(matchedSimulationState(), fontScale = 1.0f)

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION)
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNode(
            hasText("피크", substring = true) and
                hasAnyAncestor(hasTestTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION)),
            useUnmergedTree = true,
        ).assertDoesNotExist()
        composeRule.onNodeWithText("${SoundPeak.DEFAULT_KMH} 피크", useUnmergedTree = true)
            .assertDoesNotExist()

        for (speed in listOf(0, 25, SoundPeak.DEFAULT_KMH, SoundPeak.CAP_KMH)) {
            composeRule.onNode(
                hasText(speed.toString()) and
                    hasAnyAncestor(hasTestTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION)),
            )
                .performScrollTo()
                .assertIsDisplayed()
        }

        composeRule.onNode(
            hasText("25") and hasAnyAncestor(hasTestTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION)),
        )
            .performScrollTo()
            .performClick()
        assertEquals(25f, harness.simulatorSpeeds.last(), 0.01f)

        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER)
            .performScrollTo()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(42f)) }
        assertTrue(
            "Expected slider update near 42 km/h, got ${harness.simulatorSpeeds}",
            harness.simulatorSpeeds.any { it in 41.5f..42.5f },
        )

        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, harness.takeoffPulses)

        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(listOf(true), harness.tunnelToggles)

        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsOn()
            .performClick()
            .assertIsOff()
        assertEquals(listOf(false), harness.phonePreviewToggles)

        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed().performClick()
        composeRule.onNodeWithText("${SoundPeak.DEFAULT_KMH} 피크").assertIsDisplayed()
    }

    @Test
    fun mainShiftFeelThreeStepsSyncWithActionsAndSettings() {
        val harness = mountDashboard(
            matchedSimulationState(shiftFeelMode = ShiftFeelMode.SPORTY),
            fontScale = 1.0f,
        )

        val expectedLabels = mapOf(
            ShiftFeelMode.SOFT to "부드럽게",
            ShiftFeelMode.SPORTY to "스포티",
            ShiftFeelMode.HARD to "하드",
        )
        expectedLabels.forEach { (mode, label) ->
            val node = composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(mode))
                .assertIsDisplayed()
                .assertTextContains(label)
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue("Main shift $mode hit height must be >= 48dp, got $bounds", bounds.height >= 48.dp)
        }
        composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(ShiftFeelMode.SPORTY)).assertIsSelected()

        for (mode in listOf(ShiftFeelMode.SOFT, ShiftFeelMode.HARD, ShiftFeelMode.SPORTY)) {
            composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(mode))
                .performClick()
                .assertIsSelected()
            assertEquals(mode, harness.state.preferences.shiftFeelMode)
        }
        assertEquals(
            listOf(ShiftFeelMode.SOFT, ShiftFeelMode.HARD, ShiftFeelMode.SPORTY),
            harness.shiftFeelChanges,
        )

        composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(ShiftFeelMode.HARD)).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(ShiftFeelMode.HARD))
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsSelected()

        composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(ShiftFeelMode.SOFT))
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(ShiftFeelMode.SOFT))
            .assertIsDisplayed()
            .assertIsSelected()

        composeRule.onNodeWithTag(DashboardTestTags.MUTE_BUTTON).assertIsDisplayed().performClick()
        assertEquals(1, harness.muteToggles)
        assertTrue(harness.state.telemetry.isUserMuted)

        composeRule.onNodeWithTag(DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH)
            .assertIsDisplayed()
            .assertIsOff()
            .performClick()
            .assertIsOn()
        assertEquals(listOf(true), harness.idleToggles)

        composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON).assertIsDisplayed().performClick()
        assertEquals(1, harness.ignitionToggles)
        assertFalse(harness.state.telemetry.isRunning)
    }

    private fun captureFullR05Suite(
        suffix: String,
        expectedWidthDp: Int,
        expectedHeightDp: Int,
        fontScale: Float,
    ) {
        mountDashboard(matchedSimulationState(), fontScale = fontScale)

        composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT)
            .assertIsDisplayed()
            .assertTextContains("58.7")
        composeRule.onNodeWithTag(DashboardTestTags.GEAR_READOUT)
            .assertIsDisplayed()
            .assertTextContains("G4")
        composeRule.onNodeWithTag(DashboardTestTags.RPM_READOUT)
            .assertIsDisplayed()
            .assertTextContains("2,567 RPM")
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_SLIDER).assertDoesNotExist()
        composeRule.onNodeWithTag(R05_BOOST).assertDoesNotExist()
        capturePng("Main-$suffix.png", expectedWidthDp, expectedHeightDp)

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON)
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed()
        composeRule.onNodeWithTag(R05_SOUND_TAB).assertIsDisplayed()
        composeRule.onNodeWithTag(R05_RIDE_TAB).assertIsDisplayed()
        composeRule.onNodeWithTag(R05_BOOST).assertIsDisplayed()
        capturePng("Settings-Tab1-$suffix.png", expectedWidthDp, expectedHeightDp)

        composeRule.onNodeWithTag(R05_RIDE_TAB)
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_CSC_SWITCH).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_CONNECTION_STATUS)
            .assertIsDisplayed()
            .assertTextContains("권한 거부됨")
        composeRule.onNodeWithTag(DashboardTestTags.BLE_PERMISSION_BANNER).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_PERMISSION_REQUEST_BUTTON)
            .assertIsDisplayed()
            .assertTextContains("권한 요청")
        capturePng("Settings-Tab2-$suffix.png", expectedWidthDp, expectedHeightDp)
    }

    private fun assertNoBoostExposedOnMain() {
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_CARD).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_SLIDER).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_VALUE_TEXT).assertDoesNotExist()
        composeRule.onNodeWithTag(R05_BOOST).assertDoesNotExist()
        OutputBoost.QUICK_PRESETS.forEach { preset ->
            composeRule.onNodeWithTag(DashboardTestTags.outputBoostPresetTag(preset.roundToInt()))
                .assertDoesNotExist()
        }
        val boostTextNodes = composeRule.onAllNodes(
            hasText("부스트", substring = true),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertEquals(
            "Main screen must not display any boost label or control, found ${boostTextNodes.size}",
            0,
            boostTextNodes.size,
        )
        composeRule.onNodeWithTag("preset_selector").assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.VOLUME_SLIDER).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.MUTE_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH).assertIsDisplayed()
    }

    private fun mountDashboard(
        initialState: RiderDashboardUiState,
        fontScale: Float,
    ): DashboardTestHarness {
        val harness = DashboardTestHarness(initialState)
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = fontScale),
                LocalCockpitReducedMotionOverride provides true,
            ) {
                EvExhaustTheme(accentPreset = harness.state.activeAccentPreset) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag(CAPTURE_ROOT_TAG),
                    ) {
                        EvExhaustDashboardScreen(
                            state = harness.state,
                            actions = harness.actions,
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        return harness
    }

    private fun capturePng(
        fileName: String,
        expectedWidthDp: Int,
        expectedHeightDp: Int,
    ) {
        composeRule.waitForIdle()
        val bitmap = composeRule.onNodeWithTag(CAPTURE_ROOT_TAG)
            .captureToImage()
            .asAndroidBitmap()
        assertEquals(
            "$fileName width px at xhdpi (2x)",
            expectedWidthDp * 2,
            bitmap.width,
        )
        assertEquals("$fileName height px at xhdpi (2x)", expectedHeightDp * 2, bitmap.height)
        assertTrue(
            "$fileName must contain non-uniform rendered pixels",
            hasNonUniformPixels(bitmap),
        )
        val outFile = File("build/r05-impl-captures", fileName)
        outFile.parentFile!!.mkdirs()
        FileOutputStream(outFile).use { stream ->
            assertTrue(
                "PNG encode failed for ${outFile.absolutePath}",
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream),
            )
        }
        assertTrue(
            "Expected non-empty PNG at ${outFile.absolutePath}",
            outFile.isFile && outFile.length() > 1_024L,
        )
    }

    private fun hasNonUniformPixels(bitmap: Bitmap): Boolean {
        val first = bitmap.getPixel(0, 0)
        val stepX = (bitmap.width / 12).coerceAtLeast(1)
        val stepY = (bitmap.height / 12).coerceAtLeast(1)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                if (bitmap.getPixel(x, y) != first) return true
                x += stepX
            }
            y += stepY
        }
        return false
    }

    private fun matchedSimulationState(
        shiftFeelMode: ShiftFeelMode = ShiftFeelMode.SPORTY,
        outputBoostMultiplier: Float = OutputBoost.DEFAULT_MULTIPLIER,
    ): RiderDashboardUiState = RiderDashboardUiState(
        selectedMode = RideMode.SIMULATOR,
        telemetry = RideUiTelemetry(
            mode = RideMode.SIMULATOR,
            isRunning = true,
            motionTelemetry = MotionTelemetry.stopped(SpeedSourceKind.SIMULATOR).copy(
                speedMps = 58.7f / 3.6f,
                speedKmh = 58.7f,
                motionState = MotionState.MOVING,
                throttleLoad = 0.62f,
                decelOverrun = 0f,
                isExhaustMotionAudible = true,
                confidence = 1f,
            ),
            currentRpm = 2_567f,
            currentGear = 4,
            isUserMuted = false,
            isExternalRouteAllowed = true,
            isSafetyMuted = false,
            isMasterOutputEnabled = true,
            simulatorTargetKmh = 59f,
            simulatorTunnelStale = false,
        ),
        routingState = AudioRoutingState(
            verificationState = RouteVerificationState.PROBING_SILENT,
        ),
        serviceLifecycleState = ServiceLifecycleState.Running(RideMode.SIMULATOR),
        preferences = ExhaustPreferences(
            preset = ExhaustPreset.SF_EV_TURBINE,
            volumeMode = VolumeMode.DAY,
            userVolume = 0.8f,
            highSpeedTaper = HighSpeedTaperMode.GENTLE_PLATEAU,
            accentPreset = CockpitAccentPreset.NEON_GREEN,
            idleEngineSoundEnabled = false,
            peakSpeedKmh = SoundPeak.DEFAULT_KMH,
            outputBoostMultiplier = outputBoostMultiplier,
            virtualShiftEnabled = true,
            ignitionCeremonyEnabled = true,
            speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
            bleCscEnabled = true,
            wheelCircumferenceMm = WheelCircumferencePreset.DEFAULT_MM,
            handlebarRemoteMode = HandlebarRemoteMode.PRESET_SWITCH,
            shiftFeelMode = shiftFeelMode,
        ),
        allowPhoneSpeakerPreview = true,
        samsungGuideExpanded = false,
        simulatorPanelExpanded = true,
        blePermissionGranted = false,
        blePermissionDenied = true,
        bleConnectionState = BleCscConnectionState.PermissionMissing,
    )

    private class DashboardTestHarness(initialState: RiderDashboardUiState) {
        var state by mutableStateOf(initialState)
        var ignitionToggles = 0
        var muteToggles = 0
        var takeoffPulses = 0
        var blePermissionRequests = 0
        val idleToggles = mutableListOf<Boolean>()
        val boostChanges = mutableListOf<Float>()
        val shiftFeelChanges = mutableListOf<ShiftFeelMode>()
        val simulatorSpeeds = mutableListOf<Float>()
        val tunnelToggles = mutableListOf<Boolean>()
        val phonePreviewToggles = mutableListOf<Boolean>()

        val actions: DashboardActions = DashboardActions(
            onToggleStartStop = {
                ignitionToggles++
                val nextRunning = !state.telemetry.isRunning
                state = state.copy(
                    telemetry = state.telemetry.copy(
                        isRunning = nextRunning,
                        isMasterOutputEnabled = nextRunning && !state.telemetry.isUserMuted,
                    ),
                    serviceLifecycleState = if (nextRunning) {
                        ServiceLifecycleState.Running(state.selectedMode)
                    } else {
                        ServiceLifecycleState.Stopped
                    },
                )
            },
            onSimulatorSpeedChange = { speed ->
                simulatorSpeeds += speed
                state = state.copy(
                    telemetry = state.telemetry.copy(simulatorTargetKmh = speed),
                )
            },
            onSimulatorTakeoffPulse = { takeoffPulses++ },
            onSimulatorTunnelToggle = { stale ->
                tunnelToggles += stale
                state = state.copy(
                    telemetry = state.telemetry.copy(simulatorTunnelStale = stale),
                )
            },
            onTogglePhoneSpeakerPreview = { enabled ->
                phonePreviewToggles += enabled
                state = state.copy(allowPhoneSpeakerPreview = enabled)
            },
            onToggleMute = {
                muteToggles++
                val nextMuted = !state.telemetry.isUserMuted
                state = state.copy(
                    telemetry = state.telemetry.copy(
                        isUserMuted = nextMuted,
                        isMasterOutputEnabled = state.telemetry.isRunning && !nextMuted,
                    ),
                )
            },
            onToggleIdleEngineSound = { enabled ->
                idleToggles += enabled
                state = state.copy(
                    preferences = state.preferences.copy(idleEngineSoundEnabled = enabled),
                )
            },
            onOutputBoostMultiplierChange = { multiplier ->
                boostChanges += multiplier
                state = state.copy(
                    preferences = state.preferences.copy(outputBoostMultiplier = multiplier),
                )
            },
            onShiftFeelModeChange = { mode ->
                shiftFeelChanges += mode
                state = state.copy(
                    preferences = state.preferences.copy(shiftFeelMode = mode),
                )
            },
            onRequestBlePermission = { blePermissionRequests++ },
        )
    }

    private companion object {
        private const val CAPTURE_ROOT_TAG = "r05_capture_root"
        private const val R05_SOUND_TAB = "r05_sound_tab"
        private const val R05_RIDE_TAB = "r05_ride_tab"
        private const val R05_BOOST = "r05_boost"
    }
}
