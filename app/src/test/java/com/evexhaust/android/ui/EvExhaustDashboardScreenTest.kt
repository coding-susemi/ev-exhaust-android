package com.evexhaust.android.ui

import android.media.AudioDeviceInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.VolumeMode
import com.evexhaust.android.audio.AudioOutputDevice
import com.evexhaust.android.audio.AudioRoutingState
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.storage.CockpitThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EvExhaustDashboardScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun happySimulatorPresetNightChimeSamsungGuideAndSoundSettingsFlow() {
        var state by mutableStateOf(
            RiderDashboardUiState(
                selectedMode = RideMode.GPS_RIDE,
                telemetry = RideUiTelemetry(
                    mode = RideMode.GPS_RIDE,
                    isRunning = true,
                    motionTelemetry = MotionTelemetry.stopped(),
                    isExternalRouteAllowed = true,
                    isMasterOutputEnabled = true,
                ),
                routingState = AudioRoutingState(
                    availableExternalOutputs = listOf(
                        AudioOutputDevice(11, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "JBL Clip", true),
                    ),
                    routedDeviceId = 11,
                    routedDeviceType = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    routedDeviceName = "JBL Clip",
                    verificationState = RouteVerificationState.VERIFIED_EXTERNAL,
                ),
                samsungGuideExpanded = false,
            ),
        )

        val selectedModes = mutableListOf<RideMode>()
        val sliderValues = mutableListOf<Float>()
        var takeoffCount = 0
        var tunnelToggled: Boolean? = null
        var selectedPreset: ExhaustPreset? = null
        var selectedVolumeMode: VolumeMode? = null
        var selectedTheme: CockpitThemeMode? = null
        var selectedTaper: HighSpeedTaperMode? = null
        var chimeCount = 0
        var soundSettingsCount = 0

        composeRule.setContent {
            EvExhaustTheme {
                EvExhaustDashboardScreen(
                    state = state,
                    actions = DashboardActions(
                        onSelectMode = { mode ->
                            selectedModes += mode
                            state = state.copy(selectedMode = mode)
                        },
                        onSimulatorSpeedChange = { speed ->
                            sliderValues += speed
                            state = state.copy(telemetry = state.telemetry.copy(simulatorTargetKmh = speed))
                        },
                        onSimulatorTakeoffPulse = { takeoffCount++ },
                        onSimulatorTunnelToggle = { stale ->
                            tunnelToggled = stale
                            state = state.copy(telemetry = state.telemetry.copy(simulatorTunnelStale = stale))
                        },
                        onSelectPreset = { preset ->
                            selectedPreset = preset
                            state = state.copy(preferences = state.preferences.copy(preset = preset))
                        },
                        onToggleVolumeMode = { vm ->
                            selectedVolumeMode = vm
                            state = state.copy(preferences = state.preferences.copy(volumeMode = vm))
                        },
                        onSelectCockpitThemeMode = { mode ->
                            selectedTheme = mode
                            state = state.copy(preferences = state.preferences.copy(cockpitThemeMode = mode))
                        },
                        onHighSpeedTaperChange = { taper ->
                            selectedTaper = taper
                            state = state.copy(preferences = state.preferences.copy(highSpeedTaper = taper))
                        },
                        onTriggerChime = { chimeCount++ },
                        onToggleSamsungGuide = {
                            state = state.copy(samsungGuideExpanded = !state.samsungGuideExpanded)
                        },
                        onOpenSoundSettings = { soundSettingsCount++ },
                    ),
                )
            }
        }

        // GPS_RIDE: phone speaker preview switch is strictly absent; stop-muted chime stays enabled on verified route.
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MOTION_STATE_PILL)
            .assertTextContains("정지 음소거")
        composeRule.onNodeWithTag(DashboardTestTags.CHIME_BUTTON)
            .performScrollTo()
            .assertIsEnabled()
            .assertTextContains("양해 알림(\"띠-링\")")
            .performClick()
        assertEquals(1, chimeCount)

        // Switch to Simulator -> preview switch appears OFF by default; move slider & tap controls.
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON)
            .performScrollTo()
            .assertTextContains("실내 시뮬레이터")
            .performClick()
        assertEquals(listOf(RideMode.SIMULATOR), selectedModes)

        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsOff()

        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER)
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(24f)) }
        assertTrue(sliderValues.any { it in 23.5f..24.5f })

        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON)
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON)
            .performScrollTo()
            .performClick()
        assertEquals(1, takeoffCount)
        assertEquals(true, tunnelToggled)

        // Select Mecha Servo Drive preset, Night (-5dB) volume mode, and Standard taper.
        composeRule.onNodeWithTag(DashboardTestTags.presetCardTag(ExhaustPreset.SF_MECHA_SERVO))
            .performScrollTo()
            .assertTextContains("메카 서보 드라이브")
            .performClick()
        assertEquals(ExhaustPreset.SF_MECHA_SERVO, selectedPreset)

        composeRule.onNodeWithTag(DashboardTestTags.presetCardTag(ExhaustPreset.SF_HEAVY_GLIDER))
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("헤비 글라이더")
            .performClick()
        assertEquals(ExhaustPreset.SF_HEAVY_GLIDER, selectedPreset)

        composeRule.onNodeWithTag(DashboardTestTags.VOLUME_MODE_NIGHT_BUTTON)
            .performScrollTo()
            .assertTextContains("야간(-5dB)")
            .performClick()
        assertEquals(VolumeMode.NIGHT, selectedVolumeMode)

        CockpitThemeMode.entries.forEach { mode ->
            val button = composeRule.onNodeWithTag(DashboardTestTags.themeModeButtonTag(mode))
                .assert(hasAnyAncestor(hasTestTag(DashboardTestTags.THEME_MODE_SELECTOR)))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
                .assertTextContains(mode.toKoreanShortLabel())
            assertTrue(button.getUnclippedBoundsInRoot().height >= 48.dp)
        }
        composeRule.onNodeWithTag(DashboardTestTags.themeModeButtonTag(CockpitThemeMode.SYSTEM))
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        assertEquals(CockpitThemeMode.SYSTEM, selectedTheme)
        assertEquals(VolumeMode.NIGHT, state.activeVolumeMode)
        composeRule.onNodeWithTag(DashboardTestTags.VOLUME_MODE_NIGHT_BUTTON).assertIsSelected()

        composeRule.onNodeWithTag(DashboardTestTags.taperChipTag(HighSpeedTaperMode.STANDARD_TAPER))
            .performScrollTo()
            .assertTextContains("표준")
            .performClick()
        assertEquals(HighSpeedTaperMode.STANDARD_TAPER, selectedTaper)

        // Expand Samsung Separate App Sound guide and tap Open Sound Settings.
        composeRule.onNodeWithTag(DashboardTestTags.SAMSUNG_GUIDE_CONTENT).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SAMSUNG_GUIDE_TOGGLE)
            .performScrollTo()
            .assertTextContains("삼성 갤럭시 '앱 소리 분리 재생' 3단계 가이드")
            .performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SAMSUNG_GUIDE_CONTENT)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.OPEN_SOUND_SETTINGS_BUTTON)
            .performScrollTo()
            .assertTextContains("소리 설정 열기")
            .performClick()
        assertEquals(1, soundSettingsCount)
    }

    @Test
    fun sevenPresetsUsePairedRowsAndFullWidthFinalCardAndDispatchInOrder() {
        var state by mutableStateOf(RiderDashboardUiState())
        val selected = mutableListOf<ExhaustPreset>()
        composeRule.setContent {
            EvExhaustTheme {
                EvExhaustDashboardScreen(
                    state,
                    DashboardActions(onSelectPreset = { preset ->
                        selected += preset
                        state = state.copy(preferences = state.preferences.copy(preset = preset))
                    }),
                )
            }
        }
        fun card(preset: ExhaustPreset) = composeRule.onNodeWithTag(DashboardTestTags.presetCardTag(preset))
        val bounds = ExhaustPreset.entries.map { preset ->
            val rect = card(preset).assertTextContains(preset.toKoreanTitle()).getUnclippedBoundsInRoot()
            assertTrue("$preset: $rect", rect.height >= 56.dp)
            rect
        }
        val rows = bounds.chunked(2)
        assertEquals(4, rows.size)
        rows.dropLast(1).forEach { (left, right) ->
            assertEquals(left.top, right.top)
            assertEquals(left.height, right.height)
            assertTrue(left.right < right.left)
        }
        rows.zipWithNext().forEach { (above, below) -> assertTrue(above.first().bottom < below.first().top) }
        val glider = rows.last().single()
        assertEquals(bounds[0].left, glider.left)
        assertEquals(bounds[1].right, glider.right)

        val sequence = listOf(ExhaustPreset.SF_EV_TURBINE, ExhaustPreset.SF_HYPER_ION, ExhaustPreset.SF_CYBER_PULSE)
        card(sequence.last()).performScrollTo()
        sequence.forEach { card(it).performClick() }
        assertEquals(sequence, selected)
        card(sequence.last()).assertIsSelected()
    }

    @Test
    fun allSevenSfPresetsExposeDistinctKoreanLabelsAndCaptions() {
        val titles = ExhaustPreset.entries.map { it.toKoreanTitle() }
        val captions = ExhaustPreset.entries.map { it.toKoreanCaption() }
        assertEquals(7, ExhaustPreset.entries.size)
        assertEquals(titles.size, titles.distinct().size)
        assertEquals(captions.size, captions.distinct().size)
        assertTrue(titles.all { it.isNotBlank() })
        assertTrue(captions.all { it.isNotBlank() })
    }
}
