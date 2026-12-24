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
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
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
import com.evexhaust.android.storage.CockpitAccentPreset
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
    fun peakEntryRejectsInvalidDraftsUpdatesPreviewAndResets() {
        var state by mutableStateOf(RiderDashboardUiState(selectedMode = RideMode.SIMULATOR))
        composeRule.setContent {
            EvExhaustTheme {
                EvExhaustDashboardScreen(state, DashboardActions(onPeakSpeedChange = {
                    state = state.copy(preferences = state.preferences.copy(peakSpeedKmh = it))
                }))
            }
        }
        with(DashboardTestTags) {
            composeRule.onNodeWithTag(SETTINGS_BUTTON).performClick()
            composeRule.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).performScrollTo().performClick()
            composeRule.onNodeWithTag("r05_peak")
                .performScrollTo()
                .assertIsDisplayed()
                .assertTextContains("피크")
                .assertTextContains("60 km/h")
            composeRule.onNodeWithTag(PEAK_FIELD).assertDoesNotExist()
            composeRule.onNodeWithTag("r05_peak").performClick()
            val field = composeRule.onNodeWithTag(PEAK_FIELD)
            val apply = composeRule.onNodeWithTag(PEAK_APPLY)
            for (invalid in listOf("", "-1", "19", "101", "110", "120", "45.5", "abc", "9999999999")) {
                field.performScrollTo().performTextReplacement(invalid)
                apply.assertIsNotEnabled()
                assertEquals(60, state.preferences.peakSpeedKmh)
            }
            for (peak in listOf(20, 40, 80, 100)) {
                field.performScrollTo().performTextReplacement("$peak")
                apply.performScrollTo().assertIsEnabled().performClick()
                field.assertExists()
                composeRule.onNodeWithTag("r05_peak")
                    .performScrollTo()
                    .assertTextContains("피크")
                    .assertTextContains("$peak km/h")
                composeRule.onNodeWithText("$peak 피크").assertDoesNotExist()
                assertEquals(peak, state.preferences.peakSpeedKmh)
                composeRule.onNodeWithTag(SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
                composeRule.onNodeWithTag(SIMULATOR_SPEED_SLIDER).assertDoesNotExist()
                composeRule.onNodeWithTag(CLOSE_SETTINGS).performClick()
                composeRule.onNodeWithText("$peak 피크").assertIsDisplayed()
                composeRule.onNodeWithTag(SETTINGS_BUTTON).performClick()
                composeRule.onNodeWithTag(SETTINGS_ROW_OUTPUT_TUNING).performScrollTo().performClick()
                composeRule.onNodeWithTag("r05_peak").performScrollTo().performClick()
            }
            composeRule.onNodeWithTag(PEAK_RESET).performScrollTo().performClick()
            field.assertExists()
            composeRule.onNodeWithTag("r05_peak")
                .performScrollTo()
                .assertTextContains("피크")
                .assertTextContains("60 km/h")
            composeRule.onNodeWithText("60 피크").assertDoesNotExist()
            assertEquals(60, state.preferences.peakSpeedKmh)
            composeRule.onNodeWithTag(CLOSE_SETTINGS).performClick()
            composeRule.onNodeWithText("60 피크").assertIsDisplayed()
        }
    }

    @Test
    fun happySimulatorPresetNightSamsungGuideAndSoundSettingsFlow() {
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
        var selectedAccent: CockpitAccentPreset? = null
        var selectedTaper: HighSpeedTaperMode? = null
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
                        onSelectAccentPreset = { accent ->
                            selectedAccent = accent
                            state = state.copy(preferences = state.preferences.copy(accentPreset = accent))
                        },
                        onHighSpeedTaperChange = { taper ->
                            selectedTaper = taper
                            state = state.copy(preferences = state.preferences.copy(highSpeedTaper = taper))
                        },
                        onToggleSamsungGuide = {
                            state = state.copy(samsungGuideExpanded = !state.samsungGuideExpanded)
                        },
                        onOpenSoundSettings = { soundSettingsCount++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
        composeRule.onNodeWithTag("simulator_speed_ring").assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MOTION_STATE_PILL)
            .assertTextContains("정지 음소거")
        composeRule.onNodeWithTag("chime_button").assertDoesNotExist()
        composeRule.onNodeWithText("양해 알림", substring = true).assertDoesNotExist()

        // Settings has no mode section or simulator inputs; tunnel test on Ride tab is disabled in GPS mode.
        composeRule.onNodeWithTag("mode_menu").assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag("r05_sound_tab").assertDoesNotExist()
        composeRule.onNodeWithTag("r05_ride_tab").assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_SIMULATOR).performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON)
            .performScrollTo()
            .assertIsNotEnabled()
        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).performClick()

        // Switch to Simulator via Main mode_selector -> mode_menu metallic rows.
        composeRule.onNodeWithTag("mode_selector")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("GPS 실주행")
            .performClick()
        composeRule.onNodeWithTag("mode_menu").assertIsDisplayed()
        val gpsModeNode = composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON)
        val simModeNode = composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON)
        val gpsBounds = gpsModeNode
            .assertIsSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertTextContains("GPS 실주행")
            .assertTextContains("GPS")
            .getUnclippedBoundsInRoot()
        val simBounds = simModeNode
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertTextContains("시뮬레이터")
            .assertTextContains("SIM")
            .getUnclippedBoundsInRoot()
        assertTrue("GPS mode row height: $gpsBounds", gpsBounds.height >= 56.dp)
        assertTrue("SIM mode row height: $simBounds", simBounds.height >= 56.dp)
        assertEquals(gpsBounds.left, simBounds.left)
        assertEquals(gpsBounds.right, simBounds.right)
        assertTrue("Mode rows should stack vertically: gps=$gpsBounds sim=$simBounds", gpsBounds.bottom < simBounds.top)
        simModeNode.performScrollTo().performClick()
        composeRule.onNodeWithTag("mode_menu").assertDoesNotExist()
        assertEquals(listOf(RideMode.SIMULATOR), selectedModes)
        composeRule.onNodeWithTag("mode_selector")
            .performScrollTo()
            .assertTextContains("시뮬레이터")

        // Simulator controls appear only on Main: speed ring, takeoff button, and phone preview switch (OFF by default).
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsOff()

        composeRule.onNodeWithTag("simulator_speed_ring")
            .performScrollTo()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(24f)) }
        assertTrue(sliderValues.any { it in 23.5f..24.5f })

        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, takeoffCount)

        // Select Mecha Servo Drive preset, Night (-5dB) volume mode, and Standard taper.
        composeRule.onNodeWithTag("preset_selector").performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.presetCardTag(ExhaustPreset.SF_MECHA_SERVO))
            .performScrollTo()
            .assertTextContains("메카 서보 드라이브")
            .performClick()
        assertEquals(ExhaustPreset.SF_MECHA_SERVO, selectedPreset)

        composeRule.onNodeWithTag("preset_selector")
            .performScrollTo()
            .assertTextContains("메카 서보 드라이브")
            .performClick()
        composeRule.onNodeWithTag(DashboardTestTags.presetCardTag(ExhaustPreset.SF_HEAVY_GLIDER))
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("헤비 글라이더")
            .performClick()
        assertEquals(ExhaustPreset.SF_HEAVY_GLIDER, selectedPreset)

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.VOLUME_MODE_NIGHT_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.ACCENT_COLOR_SELECTOR).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_OUTPUT_TUNING).performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.VOLUME_MODE_NIGHT_BUTTON)
            .performScrollTo()
            .assertTextContains("야간(-5dB)")
            .performClick()
        assertEquals(VolumeMode.NIGHT, selectedVolumeMode)
        composeRule.onNodeWithTag(DashboardTestTags.taperChipTag(HighSpeedTaperMode.STANDARD_TAPER))
            .performScrollTo()
            .assertTextContains("표준")
            .performClick()
        assertEquals(HighSpeedTaperMode.STANDARD_TAPER, selectedTaper)
        composeRule.onNodeWithTag(DashboardTestTags.VOLUME_MODE_NIGHT_BUTTON).assertIsSelected()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BACK_BUTTON).performClick()

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_ACCENT_COLOR).performScrollTo().performClick()
        composeRule.onNodeWithTag("theme_mode_selector").assertDoesNotExist()
        composeRule.onNodeWithTag("accent_custom_hex_field").assertDoesNotExist()
        composeRule.onNodeWithTag("accent_swatch_custom").assertDoesNotExist()
        composeRule.onNodeWithText("커스텀").assertDoesNotExist()
        composeRule.onNodeWithText("#RRGGBB").assertDoesNotExist()
        assertEquals(4, CockpitAccentPreset.entries.size)
        CockpitAccentPreset.entries.forEach { accent ->
            val button = composeRule.onNodeWithTag(DashboardTestTags.accentSwatchTag(accent))
                .performScrollTo()
                .assert(hasAnyAncestor(hasTestTag(DashboardTestTags.ACCENT_COLOR_SELECTOR)))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            assertTrue(button.getUnclippedBoundsInRoot().height >= 48.dp)
            button.performClick().assertIsSelected()
            assertEquals(accent, selectedAccent)
            assertEquals(VolumeMode.NIGHT, state.activeVolumeMode)
        }
        composeRule.onNodeWithTag(DashboardTestTags.accentSwatchTag(CockpitAccentPreset.CYBER_BLUE))
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        assertEquals(CockpitAccentPreset.CYBER_BLUE, selectedAccent)
        assertEquals(VolumeMode.NIGHT, state.activeVolumeMode)
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BACK_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_ACCENT_COLOR)
            .performScrollTo()
            .assertTextContains("사이버 블루")
        composeRule.onNodeWithTag(DashboardTestTags.ACCENT_COLOR_SELECTOR).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.VOLUME_MODE_NIGHT_BUTTON).assertDoesNotExist()

        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_SIMULATOR).performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTextContains("터널 테스트")
            .performClick()
        assertEquals(true, tunnelToggled)
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON)
            .performScrollTo()
            .assertIsSelected()
            .assertTextContains("터널 끊김 해제")
        composeRule.onNodeWithTag(DashboardTestTags.SAMSUNG_GUIDE_TOGGLE).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BACK_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_AUDIO_ROUTING).performScrollTo().performClick()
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
    fun sevenPresetsUseFullWidthMenuKeysAndCloseAfterEverySelection() {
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
        val selector = composeRule.onNodeWithTag("preset_selector")
        composeRule.onNodeWithTag("preset_menu").assertDoesNotExist()
        selector.assertIsDisplayed().performClick()
        val bounds = ExhaustPreset.entries.map { preset ->
            val rect = card(preset).assertTextContains(preset.toKoreanTitle())
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
                .getUnclippedBoundsInRoot()
            assertTrue("$preset: $rect", rect.height >= 56.dp)
            rect
        }
        assertEquals(7, bounds.size)
        bounds.zipWithNext().forEach { (above, below) ->
            assertEquals(above.left, below.left)
            assertEquals(above.right, below.right)
            assertTrue(above.bottom < below.top)
        }
        val sequence = ExhaustPreset.entries
        sequence.forEach {
            card(it).performScrollTo().assertIsDisplayed().performClick()
            composeRule.onNodeWithTag("preset_menu").assertDoesNotExist()
            selector.assertTextContains(it.toKoreanTitle()).performClick()
            card(it).assertIsSelected()
        }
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

    @Test
    fun outputBoostSettingDefaultsTo2xAndSupportsQuickButtonsSliderAndRoutingDiagnostics() {
        var state by mutableStateOf(
            RiderDashboardUiState(
                routingState = AudioRoutingState(
                    routedDeviceId = 88,
                    routedDeviceType = AudioDeviceInfo.TYPE_USB_HEADSET,
                    routedDeviceName = "USB-C AUX DAC",
                    verificationState = RouteVerificationState.VERIFIED_EXTERNAL,
                ),
                audioOutputGateOpen = true,
            ),
        )
        val changed = mutableListOf<Float>()
        composeRule.setContent {
            EvExhaustTheme {
                EvExhaustDashboardScreen(
                    state = state,
                    actions = DashboardActions(
                        onOutputBoostMultiplierChange = { value ->
                            changed += value
                            state = state.copy(preferences = state.preferences.copy(outputBoostMultiplier = value))
                        },
                    ),
                )
            }
        }
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_OUTPUT_TUNING)
            .performScrollTo()
            .assertTextContains("2.0×", substring = true)
            .performClick()
        composeRule.onNodeWithTag("r05_boost")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("부스트")
            .assertTextContains("2.0×")
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_CARD).assertDoesNotExist()
        composeRule.onNodeWithTag("r05_boost").performClick()
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_CARD)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_VALUE_TEXT)
            .assertTextContains("2.0× 부스트 (+6.0dB)")
        composeRule.onNodeWithTag(DashboardTestTags.outputBoostPresetTag(2))
            .assertIsSelected()

        composeRule.onNodeWithTag(DashboardTestTags.outputBoostPresetTag(5))
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_VALUE_TEXT)
            .assertTextContains("5.0× 부스트 (+14.0dB)")
        composeRule.onNodeWithTag("r05_boost")
            .performScrollTo()
            .assertTextContains("5.0×")

        composeRule.onNodeWithTag(DashboardTestTags.outputBoostPresetTag(1))
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_VALUE_TEXT)
            .assertTextContains("1.0× 일반")
        composeRule.onNodeWithTag("r05_boost")
            .performScrollTo()
            .assertTextContains("1.0×")

        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_SLIDER)
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(3.5f)) }
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_VALUE_TEXT)
            .assertTextContains("3.5× 부스트 (+10.9dB)")
        composeRule.onNodeWithTag("r05_boost")
            .performScrollTo()
            .assertTextContains("3.5×")
        assertEquals(listOf(5.0f, 1.0f, 3.5f), changed)

        composeRule.onNodeWithTag("r05_peak").performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_CARD).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.PEAK_FIELD).assertExists()
        composeRule.onNodeWithTag("r05_peak").performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.PEAK_FIELD).assertDoesNotExist()

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BACK_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_OUTPUT_TUNING)
            .performScrollTo()
            .assertTextContains("3.5×", substring = true)
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_AUDIO_ROUTING).performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.ROUTING_DIAGNOSTIC_TEXT).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.ROUTING_STATUS_TEXT).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("경로 진단").performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.ROUTING_DIAGNOSTIC_TEXT)
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("USB_HEADSET", substring = true)
            .assertTextContains("VERIFIED_EXTERNAL", substring = true)
            .assertTextContains("outputGateOpen=true", substring = true)
    }

    @Test
    fun usbAuxConnectionOrderTipIsShownUnderToggleAndInSamsungGuide() {
        var state by mutableStateOf(RiderDashboardUiState(samsungGuideExpanded = false))
        composeRule.setContent {
            EvExhaustTheme {
                EvExhaustDashboardScreen(
                    state = state,
                    actions = DashboardActions(
                        onToggleSamsungGuide = {
                            state = state.copy(samsungGuideExpanded = !state.samsungGuideExpanded)
                        },
                    ),
                )
            }
        }

        val expectedTip = "연결 순서 팁: USB-C AUX 젠더는 3.5mm 케이블을 젠더에 먼저 꽂은 뒤 휴대폰에 연결해야 소리가 정상 출력됩니다."
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_AUDIO_ROUTING).performScrollTo().performClick()

        composeRule.onNodeWithTag(DashboardTestTags.AUX_CONNECTION_ORDER_TIP)
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains(expectedTip)

        val toggleBounds = composeRule.onNodeWithTag(DashboardTestTags.USB_HEADSET_TOGGLE_SWITCH)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        val tipBounds = composeRule.onNodeWithTag(DashboardTestTags.AUX_CONNECTION_ORDER_TIP)
            .getUnclippedBoundsInRoot()

        assertTrue(
            "AUX tip should sit below USB-C AUX toggle: toggle=$toggleBounds tip=$tipBounds",
            tipBounds.top >= toggleBounds.bottom,
        )

        composeRule.onNodeWithTag(DashboardTestTags.SAMSUNG_GUIDE_TOGGLE)
            .performScrollTo()
            .performClick()

        composeRule.onNode(
            hasText("3.5mm 케이블을 젠더에 먼저 꽂은 뒤 휴대폰에 연결해야", substring = true) and
                hasAnyAncestor(hasTestTag(DashboardTestTags.SAMSUNG_GUIDE_CONTENT)),
        )
            .performScrollTo()
            .assertIsDisplayed()
    }
}
