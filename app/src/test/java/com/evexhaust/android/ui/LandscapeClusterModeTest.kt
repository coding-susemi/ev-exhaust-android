package com.evexhaust.android.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.SpeedSourceKind
import com.evexhaust.android.audio.AudioRoutingState
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.sensors.BleCscConnectionState
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.storage.CockpitAccentPreset
import com.evexhaust.android.storage.ExhaustPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ko-rKR-w800dp-h360dp-xhdpi")
class LandscapeClusterModeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun ridingState(
        accent: CockpitAccentPreset = CockpitAccentPreset.NEON_GREEN,
        isRunning: Boolean = true,
        isClusterMode: Boolean = true,
        volume: Float = 0.8f,
        muted: Boolean = false,
        virtualShiftEnabled: Boolean = true,
        speedKmh: Float = 42f,
        rpm: Float = 3640f,
        gear: Int = 3,
    ): RiderDashboardUiState {
        val motion = if (isRunning) {
            MotionTelemetry.stopped(SpeedSourceKind.GPS_IMU, 1_000_000_000L).copy(
                speedKmh = speedKmh,
                speedMps = speedKmh / 3.6f,
                accelMps2 = 0.8f,
                throttleLoad = 0.62f,
                decelOverrun = 0f,
                motionState = MotionState.MOVING,
                isStale = false,
                isExhaustMotionAudible = true,
            )
        } else {
            MotionTelemetry.stopped(SpeedSourceKind.GPS_IMU, 1_000_000_000L)
        }
        return RiderDashboardUiState(
            selectedMode = RideMode.GPS_RIDE,
            telemetry = RideUiTelemetry(
                mode = RideMode.GPS_RIDE,
                isRunning = isRunning,
                motionTelemetry = motion,
                currentRpm = if (isRunning) rpm else 0f,
                currentGear = if (isRunning) gear else 1,
                isUserMuted = muted,
                isMasterOutputEnabled = isRunning && !muted,
                bleCscConnected = true,
                tripDistanceKm = 18.4f,
                maxSpeedKmh = 54f,
                rideElapsedSeconds = 42L,
            ),
            routingState = AudioRoutingState(
                verificationState = RouteVerificationState.VERIFIED_EXTERNAL,
            ),
            serviceLifecycleState = if (isRunning) ServiceLifecycleState.Running(RideMode.GPS_RIDE) else ServiceLifecycleState.Idle,
            preferences = ExhaustPreferences(
                preset = ExhaustPreset.SF_EV_TURBINE,
                userVolume = volume,
                accentPreset = accent,
                peakSpeedKmh = SoundPeak.DEFAULT_KMH,
                virtualShiftEnabled = virtualShiftEnabled,
            ),
            bleConnectionState = BleCscConnectionState.Connected("AA:BB:CC:DD:EE:FF"),
            isClusterMode = isClusterMode,
            odometerKm = 1284.6f,
        )
    }

    private fun saveCaptureIfRequested(fileName: String, expectedWidth: Int, expectedHeight: Int) {
        compose.waitForIdle()
        val bmp = compose.onNodeWithTag("cluster_root").captureToImage().asAndroidBitmap()
        assertEquals(expectedWidth, bmp.width)
        assertEquals(expectedHeight, bmp.height)
        val rawDir = System.getenv("EV_R08_CLUSTER_CAPTURE_DIR")?.trim().orEmpty()
        if (rawDir.isEmpty()) return
        val dir = File(rawDir).apply { mkdirs() }
        FileOutputStream(File(dir, fileName)).use { out ->
            assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
        }
    }

    private fun assertSingleLineNoClip(parentTag: String, text: String) {
        val node = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag(parentTag)), useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val result = layouts.single()
        assertEquals("$parentTag/$text wrapped to ${result.lineCount} lines", 1, result.lineCount)
        assertTrue(
            "$parentTag/$text overflowed or ellipsized",
            !result.hasVisualOverflow && !result.isLineEllipsized(0),
        )
    }

    @Test
    fun landscapeClusterRendersRidingAndStandbyWithStableControlsAndFourThemes() {
        with(DashboardTestTags) {
        var state by mutableStateOf(ridingState(accent = CockpitAccentPreset.NEON_GREEN, isRunning = true))
        var scale by mutableFloatStateOf(1.0f)
        var exitCount = 0
        var toggleIgnitionCount = 0
        var muteCount = 0
        var shiftToggleCount = 0
        var throttleToggleCount = 0
        var lastVolume = state.preferences.userVolume
        var selectedPreset = state.preferences.preset

        RuntimeEnvironment.setFontScale(1.0f)
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, scale),
                LocalCockpitReducedMotionOverride provides true,
            ) {
                EvExhaustTheme(accentPreset = state.activeAccentPreset) {
                    Box(Modifier.fillMaxSize().testTag("cluster_root")) {
                        EvExhaustDashboardScreen(
                            state = state,
                            actions = DashboardActions(
                                onExitClusterMode = { exitCount += 1 },
                                onToggleStartStop = { toggleIgnitionCount += 1 },
                                onToggleMute = {
                                    muteCount += 1
                                    state = state.copy(telemetry = state.telemetry.copy(isUserMuted = !state.telemetry.isUserMuted))
                                },
                                onVolumeChange = { v ->
                                    lastVolume = v
                                    state = state.copy(preferences = state.preferences.copy(userVolume = v))
                                },
                                onSelectPreset = { p ->
                                    selectedPreset = p
                                    state = state.copy(preferences = state.preferences.copy(preset = p))
                                },
                                onVirtualShiftEnabledChange = { enabled ->
                                    shiftToggleCount += 1
                                    state = state.copy(preferences = state.preferences.copy(virtualShiftEnabled = enabled))
                                },
                                onThrottleResponseEnabledChange = { enabled ->
                                    throttleToggleCount += 1
                                    state = state.copy(preferences = state.preferences.copy(throttleResponseEnabled = enabled))
                                },
                            ),
                        )
                    }
                }
            }
        }

        compose.onNodeWithTag(LANDSCAPE_CLUSTER_SCREEN).assertIsDisplayed()
        compose.onNodeWithTag(CLUSTER_SHIFT_BAR).assertIsDisplayed()
        compose.onNodeWithTag(CLUSTER_TRIP_BANK).assertIsDisplayed()
        compose.onNodeWithTag(THROTTLE_VERTICAL_METER).assertIsDisplayed()
        compose.onNodeWithTag(AUDIO_OUTPUT_VERTICAL_METER).assertIsDisplayed()
        compose.onNodeWithTag("hud_peak").assertIsDisplayed()
        compose.onNodeWithTag("hud_limit").assertIsDisplayed()
        compose.onNodeWithTag(CLUSTER_SOURCE_BADGE).assertIsDisplayed()
        compose.onNodeWithTag(CLUSTER_PRESET_BUTTON).assertIsDisplayed()
        compose.onNodeWithTag(CLUSTER_WAVEFORM_BAY).assertIsDisplayed()
        compose.onNodeWithTag(SPEED_READOUT, useUnmergedTree = true).assertTextContains("42")
        compose.onNodeWithTag(RPM_READOUT, useUnmergedTree = true).assertTextContains("3,640 RPM")
        compose.onNodeWithTag(GEAR_SHIFT_SLOT, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("G3", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("1,284.6", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("18.4", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("54", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("00:42", useUnmergedTree = true).assertIsDisplayed()

        val ridingGeneralBounds = compose.onNodeWithTag(GENERAL_MODE_BUTTON).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("General mode height >= 48dp: $ridingGeneralBounds", ridingGeneralBounds.height >= 48.dp)
        val volDown = compose.onNodeWithTag(CLUSTER_VOLUME_DOWN_BUTTON).assertIsDisplayed().getUnclippedBoundsInRoot()
        val volMute = compose.onNodeWithTag(CLUSTER_MUTE_BUTTON).assertIsDisplayed().getUnclippedBoundsInRoot()
        val volUp = compose.onNodeWithTag(CLUSTER_VOLUME_UP_BUTTON).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Volume buttons >= 48dp", volDown.height >= 48.dp && volMute.height >= 48.dp && volUp.height >= 48.dp)
        assertTrue("Volume button gaps >= 10dp", volMute.left - volDown.right >= 9.5.dp && volUp.left - volMute.right >= 9.5.dp)

        val clusterShiftBounds = compose.onNodeWithTag(CLUSTER_VIRTUAL_SHIFT_SWITCH)
            .assertIsDisplayed()
            .assertIsOn()
            .getUnclippedBoundsInRoot()
        val clusterThrottleBounds = compose.onNodeWithTag(CLUSTER_THROTTLE_RESPONSE_SWITCH)
            .assertIsDisplayed()
            .assertIsOn()
            .getUnclippedBoundsInRoot()
        val waveformBounds = compose.onNodeWithTag(CLUSTER_WAVEFORM_BAY).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Cluster shift switch >= 48dp: $clusterShiftBounds", clusterShiftBounds.height >= 48.dp)
        assertTrue("Cluster throttle switch >= 48dp: $clusterThrottleBounds", clusterThrottleBounds.height >= 48.dp)
        assertTrue(
            "Cluster shift and throttle switches separated >= 8dp: $clusterShiftBounds vs $clusterThrottleBounds",
            clusterThrottleBounds.left - clusterShiftBounds.right >= 8.dp,
        )
        assertTrue("Cluster shift sits cleanly below waveform: $waveformBounds vs $clusterShiftBounds", clusterShiftBounds.top >= waveformBounds.bottom)
        assertTrue("Cluster shift separated from volume buttons >= 8dp: $clusterShiftBounds vs $volDown", volDown.top - clusterShiftBounds.bottom >= 8.dp)
        assertSingleLineNoClip(CLUSTER_VIRTUAL_SHIFT_SWITCH, "기어 변속")
        assertSingleLineNoClip(CLUSTER_THROTTLE_RESPONSE_SWITCH, "스로틀")

        saveCaptureIfRequested("landscape-riding-neon-green-1.0x.png", 1600, 720)

        compose.runOnUiThread {
            scale = 1.3f
        }
        compose.waitForIdle()
        assertSingleLineNoClip(GENERAL_MODE_BUTTON, "일반 모드")
        assertSingleLineNoClip(CLUSTER_PRESET_BUTTON, "SF EV 터빈")
        assertSingleLineNoClip(CLUSTER_VIRTUAL_SHIFT_SWITCH, "기어 변속")
        assertSingleLineNoClip(CLUSTER_THROTTLE_RESPONSE_SWITCH, "스로틀")
        saveCaptureIfRequested("landscape-riding-neon-green-1.3x.png", 1600, 720)

        compose.onNodeWithTag(CLUSTER_THROTTLE_RESPONSE_SWITCH).performClick()
        compose.waitForIdle()
        assertEquals(1, throttleToggleCount)
        compose.onNodeWithTag(CLUSTER_THROTTLE_RESPONSE_SWITCH).assertIsOff().assertTextContains("OFF")
        compose.onNodeWithTag(THROTTLE_VERTICAL_METER).assertTextContains("OFF")
        saveCaptureIfRequested("landscape-riding-throttle-off-1.3x.png", 1600, 720)

        compose.runOnUiThread { scale = 1.0f }
        compose.waitForIdle()
        saveCaptureIfRequested("landscape-riding-throttle-off-1.0x.png", 1600, 720)

        compose.onNodeWithTag(CLUSTER_THROTTLE_RESPONSE_SWITCH).performClick()
        compose.waitForIdle()
        assertEquals(2, throttleToggleCount)
        compose.onNodeWithTag(CLUSTER_THROTTLE_RESPONSE_SWITCH).assertIsOn().assertTextContains("ON")
        compose.runOnUiThread { scale = 1.3f }
        compose.waitForIdle()

        compose.onNodeWithTag(CLUSTER_VIRTUAL_SHIFT_SWITCH).performClick()
        compose.waitForIdle()
        assertEquals(1, shiftToggleCount)
        compose.onNodeWithTag(CLUSTER_VIRTUAL_SHIFT_SWITCH).assertIsOff().assertTextContains("OFF")
        compose.onNodeWithTag(GEAR_READOUT, useUnmergedTree = true).assertIsDisplayed().assertTextContains("직결")
        compose.onNodeWithTag(GEAR_SHIFT_LEDS, useUnmergedTree = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "변속 꺼짐 (직결)"))
        saveCaptureIfRequested("landscape-riding-shift-off-1.3x.png", 1600, 720)

        compose.runOnUiThread { scale = 1.0f }
        compose.waitForIdle()
        saveCaptureIfRequested("landscape-riding-shift-off-1.0x.png", 1600, 720)

        compose.onNodeWithTag(CLUSTER_VIRTUAL_SHIFT_SWITCH).performClick()
        compose.waitForIdle()
        assertEquals(2, shiftToggleCount)
        compose.onNodeWithTag(CLUSTER_VIRTUAL_SHIFT_SWITCH).assertIsOn().assertTextContains("ON")
        compose.onNodeWithTag(GEAR_READOUT, useUnmergedTree = true).assertTextContains("G3")

        compose.runOnUiThread {
            scale = 1.0f
            state = ridingState(accent = CockpitAccentPreset.CYBER_BLUE, isRunning = false)
        }
        compose.waitForIdle()
        compose.onNodeWithTag(SPEED_READOUT, useUnmergedTree = true).assertTextContains("0")
        compose.onNodeWithTag(RPM_READOUT, useUnmergedTree = true).assertTextContains("0 RPM")
        compose.onNodeWithText("G1", useUnmergedTree = true).assertIsDisplayed()
        val standbyGeneralBounds = compose.onNodeWithTag(GENERAL_MODE_BUTTON).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(
            "General mode button must keep fixed coordinates between riding and standby: $ridingGeneralBounds vs $standbyGeneralBounds",
            abs(ridingGeneralBounds.left.value - standbyGeneralBounds.left.value) < 0.5f &&
                abs(ridingGeneralBounds.top.value - standbyGeneralBounds.top.value) < 0.5f &&
                abs(ridingGeneralBounds.right.value - standbyGeneralBounds.right.value) < 0.5f &&
                abs(ridingGeneralBounds.bottom.value - standbyGeneralBounds.bottom.value) < 0.5f,
        )
        saveCaptureIfRequested("landscape-standby-cyber-blue-1.0x.png", 1600, 720)

        compose.runOnUiThread { state = ridingState(accent = CockpitAccentPreset.AMBER_ORANGE, isRunning = true) }
        compose.waitForIdle()
        saveCaptureIfRequested("landscape-riding-amber-orange-1.0x.png", 1600, 720)

        compose.runOnUiThread { state = ridingState(accent = CockpitAccentPreset.CRIMSON_RED, isRunning = true) }
        compose.waitForIdle()
        saveCaptureIfRequested("landscape-riding-crimson-red-1.0x.png", 1600, 720)

        compose.onNodeWithTag(START_STOP_BUTTON).performClick()
        assertEquals(1, toggleIgnitionCount)
        compose.onNodeWithTag(CLUSTER_VOLUME_UP_BUTTON).performClick()
        assertTrue(lastVolume > 0.8f)
        compose.onNodeWithTag(CLUSTER_VOLUME_DOWN_BUTTON).performClick()
        compose.onNodeWithTag(CLUSTER_MUTE_BUTTON).performClick()
        assertEquals(1, muteCount)
        compose.onNodeWithTag(CLUSTER_PRESET_BUTTON).performClick()
        compose.onNodeWithTag(presetCardTag(ExhaustPreset.SF_HYPER_ION)).performClick()
        assertEquals(ExhaustPreset.SF_HYPER_ION, selectedPreset)
        compose.onNodeWithTag(GENERAL_MODE_BUTTON).performClick()
        assertEquals(1, exitCount)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "ko-rKR-w360dp-h800dp-xhdpi")
    fun portraitHomeExposesClusterEntryAndBackHandlerReturnsToGeneralMode() {
        with(DashboardTestTags) {
        var state by mutableStateOf(ridingState(isRunning = true, isClusterMode = false))
        var scale by mutableFloatStateOf(1.0f)

        RuntimeEnvironment.setFontScale(1.0f)
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, scale),
                LocalCockpitReducedMotionOverride provides true,
            ) {
                EvExhaustTheme(accentPreset = state.activeAccentPreset) {
                    Box(Modifier.fillMaxSize().testTag("cluster_root")) {
                        EvExhaustDashboardScreen(
                            state = state,
                            actions = DashboardActions(
                                onEnterClusterMode = { state = state.copy(isClusterMode = true) },
                                onExitClusterMode = { state = state.copy(isClusterMode = false) },
                                onVirtualShiftEnabledChange = { enabled ->
                                    state = state.copy(preferences = state.preferences.copy(virtualShiftEnabled = enabled))
                                },
                                onThrottleResponseEnabledChange = { enabled ->
                                    state = state.copy(preferences = state.preferences.copy(throttleResponseEnabled = enabled))
                                },
                            ),
                        )
                    }
                }
            }
        }

        val entry10 = compose.onNodeWithTag(CLUSTER_MODE_BUTTON).assertIsDisplayed().getUnclippedBoundsInRoot()
        val gear10 = compose.onNodeWithTag(SETTINGS_BUTTON).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Cluster entry button >= 48dp: $entry10", entry10.height >= 48.dp)
        assertTrue("Gap between cluster entry and settings gear >= 10dp: ${gear10.left - entry10.right}", gear10.left - entry10.right >= 9.5.dp)
        saveCaptureIfRequested("portrait-home-riding-1.0x.png", 720, 1600)

        compose.runOnUiThread {
            scale = 1.3f
        }
        compose.waitForIdle()
        assertSingleLineNoClip(CLUSTER_MODE_BUTTON, "계기판 모드")
        assertSingleLineNoClip(IDLE_ENGINE_SOUND_SWITCH, "정차 배기음")
        assertSingleLineNoClip(MAIN_VIRTUAL_SHIFT_SWITCH, "기어 변속")
        assertSingleLineNoClip(MAIN_THROTTLE_RESPONSE_SWITCH, "스로틀")
        saveCaptureIfRequested("portrait-home-riding-1.3x.png", 720, 1600)

        compose.onNodeWithTag(MAIN_THROTTLE_RESPONSE_SWITCH).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(MAIN_THROTTLE_RESPONSE_SWITCH).assertIsOff().assertTextContains("OFF")
        compose.onNodeWithTag(THROTTLE_VERTICAL_METER).assertTextContains("OFF")
        saveCaptureIfRequested("portrait-home-throttle-off-1.3x.png", 720, 1600)

        compose.runOnUiThread { scale = 1.0f }
        compose.waitForIdle()
        saveCaptureIfRequested("portrait-home-throttle-off-1.0x.png", 720, 1600)

        compose.onNodeWithTag(MAIN_THROTTLE_RESPONSE_SWITCH).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(MAIN_THROTTLE_RESPONSE_SWITCH).assertIsOn().assertTextContains("ON")
        compose.runOnUiThread { scale = 1.3f }
        compose.waitForIdle()

        compose.onNodeWithTag(MAIN_VIRTUAL_SHIFT_SWITCH).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(MAIN_VIRTUAL_SHIFT_SWITCH).assertIsOff().assertTextContains("OFF")
        compose.onNodeWithTag(GEAR_READOUT, useUnmergedTree = true).assertTextContains("직결")
        saveCaptureIfRequested("portrait-home-shift-off-1.3x.png", 720, 1600)

        compose.runOnUiThread { scale = 1.0f }
        compose.waitForIdle()
        saveCaptureIfRequested("portrait-home-shift-off-1.0x.png", 720, 1600)

        compose.onNodeWithTag(MAIN_VIRTUAL_SHIFT_SWITCH).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(MAIN_VIRTUAL_SHIFT_SWITCH).assertIsOn().assertTextContains("ON")
        compose.onNodeWithTag(GEAR_READOUT, useUnmergedTree = true).assertTextContains("G3")

        compose.onNodeWithTag(CLUSTER_MODE_BUTTON).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(LANDSCAPE_CLUSTER_SCREEN).assertIsDisplayed()

        compose.runOnUiThread {
            compose.activity.onBackPressedDispatcher.onBackPressed()
        }
        compose.waitForIdle()
        compose.onNodeWithTag(TELEMETRY_HERO_CARD).assertIsDisplayed()
        compose.onNodeWithTag(CLUSTER_MODE_BUTTON).assertIsDisplayed()
        }
    }

    @Test
    fun shiftBarAndTelemetryFormattersHandleBoundariesCleanly() {
        assertEquals(0, computeShiftBarLitCells(3640f, isActive = false))
        assertEquals(0, computeShiftBarLitCells(Float.NaN, isActive = true))
        assertEquals(29, computeShiftBarLitCells(3640f, isActive = true))
        assertEquals(64, computeShiftBarLitCells(9500f, isActive = true))
        assertEquals("0.0", formatClusterDistanceKm(0f))
        assertEquals("1,284.6", formatClusterDistanceKm(1284.6f))
        assertEquals("0.0", formatClusterDistanceKm(Float.NaN))
        assertEquals("54", formatClusterMaxSpeed(54.2f))
        assertEquals("00:00", formatClusterDuration(0L))
        assertEquals("00:42", formatClusterDuration(42L))
        assertEquals("1:02:05", formatClusterDuration(3725L))
    }

    @Test
    @Config(sdk = [35], qualifiers = "ko-rKR-w800dp-h360dp-xhdpi")
    fun landscapeClusterDisplaysSpeedOver100VerbatimWithPeak100GradualCurve() {
        with(DashboardTestTags) {
            val base = ridingState(speedKmh = 108.4f, rpm = 5120f, gear = 4)
            val highSpeed = base.copy(
                preferences = base.preferences.copy(
                    peakSpeedKmh = 100,
                    soundResponseCurve = SoundResponseCurve.GRADUAL,
                    volumeFollowsPeakSpeed = true,
                ),
            )
            compose.setContent {
                EvExhaustTheme {
                    Box(Modifier.fillMaxSize().testTag("cluster_root")) {
                        LandscapeClusterScreen(
                            state = highSpeed,
                            telemetryState = mutableStateOf(highSpeed.toCockpitTelemetrySlice()),
                            actions = DashboardActions(),
                        )
                    }
                }
            }
            compose.waitForIdle()
            compose.onNodeWithTag(SPEED_READOUT, useUnmergedTree = true).assertTextContains("108")
            compose.onNodeWithText("100 피크").assertIsDisplayed()
            compose.onNodeWithText(HudTokens.limitLabel).assertIsDisplayed()
        }
    }
}
