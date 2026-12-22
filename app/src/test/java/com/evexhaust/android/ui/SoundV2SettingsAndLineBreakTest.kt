package com.evexhaust.android.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.WheelCircumferencePreset
import com.evexhaust.android.sensors.BleCscConnectionState
import com.evexhaust.android.sensors.BleCscDeviceCandidate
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class SoundV2SettingsAndLineBreakTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var measurer: TextMeasurer

    private fun dashboard(
        shell: RiderDashboardUiState = RiderDashboardUiState(),
        actions: DashboardActions = DashboardActions(),
        telemetry: State<CockpitTelemetrySlice> = mutableStateOf(shell.toCockpitTelemetrySlice()),
        observe: (String) -> Unit = {},
    ) {
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f, fontScale = 1.3f),
                LocalCockpitRecompositionObserver provides observe,
            ) {
                measurer = rememberTextMeasurer()
                EvExhaustTheme { EvExhaustDashboardScreen(shell, telemetry, actions) }
            }
        }
    }

    private fun node(tag: String) = compose.onNodeWithTag(tag)

    private fun openSettings() = with(DashboardTestTags) {
        node(SOUND_ENGINE_V2_CARD).assertDoesNotExist()
        node(SCOOTER_CONNECTION_CARD).assertDoesNotExist()
        node(SETTINGS_BUTTON).performClick()
        node("r05_sound_tab").assertIsDisplayed().assertIsSelected()
        node("r05_ride_tab").assertIsDisplayed()
        node(SCOOTER_CONNECTION_CARD).assertDoesNotExist()
        node(BLE_CSC_SWITCH).assertDoesNotExist()
        node(MODE_GPS_BUTTON).assertDoesNotExist()
        node(MODE_SIMULATOR_BUTTON).assertDoesNotExist()
        node(SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()
        node(SOUND_ENGINE_V2_CARD).performScrollTo().assertIsDisplayed()
    }

    private fun openRideTab() = with(DashboardTestTags) {
        node("r05_ride_tab").performClick()
        node("r05_ride_tab").assertIsSelected()
        node(SOUND_ENGINE_V2_CARD).assertDoesNotExist()
        node(MODE_GPS_BUTTON).assertDoesNotExist()
        node(MODE_SIMULATOR_BUTTON).assertDoesNotExist()
        node(SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()
        node(SCOOTER_CONNECTION_CARD).performScrollTo().assertIsDisplayed()
        node(BLE_CSC_SWITCH).performScrollTo().assertIsDisplayed()
        node(WHEEL_FIELD).assertDoesNotExist()
    }

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(results)) }
        return results.single()
    }

    private fun TextLayoutResult.assertFits() {
        val input = layoutInput
        val label = input.text.text
        // Semantics may return an intrinsic-width node backed by a full-parent-width paragraph.
        // Verify actual line extents AND check overflow when laid out in exactly the node's space.
        val fitted = measurer.measure(
            text = input.text,
            style = input.style,
            constraints = Constraints.fixed(size.width, size.height),
            overflow = input.overflow,
            softWrap = input.softWrap,
            maxLines = input.maxLines,
        )
        assertFalse("$label overflow in $size", fitted.hasVisualOverflow)
        assertFalse("$label clipped vertically", didOverflowHeight)
        assertEquals(label, lineCount, fitted.lineCount)
        for (line in 0 until lineCount) {
            assertFalse("$label ellipsized", isLineEllipsized(line))
            val left = getLineLeft(line)
            val right = getLineRight(line)
            assertTrue("$label line $left..$right wider than $size", right - left <= size.width)
            assertEquals(label, getLineEnd(line), fitted.getLineEnd(line))
        }
    }

    private fun checkCard(tag: String) {
        val rect = node(tag).getUnclippedBoundsInRoot()
        assertTrue("$tag outside screen: $rect", rect.left >= 0.dp && rect.right <= 360.dp)
        val descendant = hasAnyAncestor(hasTestTag(tag))
        val texts = compose.onAllNodes(
            descendant and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
            useUnmergedTree = true,
        )
        var korean = 0
        for (index in texts.fetchSemanticsNodes().indices) {
            val layout = texts[index].layout()
            val text = layout.layoutInput.text.text
            layout.assertFits()
            if (text.none { it in '가'..'힣' }) continue
            korean++
            assertEquals(text, LineBreak.WordBreak.Phrase, layout.layoutInput.style.lineBreak.wordBreak)
            val bounds = texts[index].getUnclippedBoundsInRoot()
            assertTrue("$text clipped: $bounds in $rect", bounds.left >= rect.left && bounds.right <= rect.right &&
                bounds.top >= rect.top && bounds.bottom <= rect.bottom)
            for (line in 0 until layout.lineCount) {
                val start = layout.getLineStart(line)
                val end = layout.getLineEnd(line, visibleEnd = true)
                val part = text.substring(start, end).trim()
                assertFalse("Mid-word split in $text before $part",
                    start > 0 && text[start - 1] in '가'..'힣' && text[start] in '가'..'힣')
                assertFalse("Orphan in $text: $part", part.count { it in '가'..'힣' } == 1 && layout.lineCount > 1)
            }
        }
        assertTrue("No Korean controls checked for $tag: $korean", korean >= 10)
        val controls = compose.onAllNodes(descendant and hasClickAction())
        for (index in controls.fetchSemanticsNodes().indices) {
            val bounds = controls[index].getUnclippedBoundsInRoot()
            assertTrue("Small target: $bounds", bounds.width >= 48.dp && bounds.height >= 48.dp)
        }
    }

    @Test
    fun largeTextCardsKeepWholePhrasesAndScrollToBottomCredit() {
        val candidate = BleCscDeviceCandidate("AA:BB:CC:DD:EE:02", "스쿠터 센서", -48)
        dashboard(
            RiderDashboardUiState(
                preferences = ExhaustPreferences(
                    bleCscEnabled = true,
                    bleCscDeviceAddress = "AA:BB:CC:DD:EE:01",
                    bleCscDeviceName = "앞바퀴 센서",
                ),
                blePermissionGranted = true,
                bleScanCandidates = listOf(candidate),
                bleConnectionState = BleCscConnectionState.Scanning,
            ),
        )
        openSettings()
        with(DashboardTestTags) {
            val soundCreditBounds = node(SETTINGS_OMO_CREDIT_CARD)
                .assertIsDisplayed()
                .assertTextContains(OMO_CREDIT_TITLE)
                .getUnclippedBoundsInRoot()
            assertTrue(
                "Credit outside screen: $soundCreditBounds",
                soundCreditBounds.left >= 0.dp && soundCreditBounds.right <= 360.dp && soundCreditBounds.bottom <= 640.dp,
            )
            node(SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
            node(SIMULATOR_SPEED_SLIDER).assertDoesNotExist()
            node(PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
            val boostSummary = node("r05_boost")
                .performScrollTo()
                .assertIsDisplayed()
                .assertTextContains("부스트")
                .assertTextContains("2.0×")
                .getUnclippedBoundsInRoot()
            val peakSummary = node("r05_peak")
                .performScrollTo()
                .assertIsDisplayed()
                .assertTextContains("피크")
                .assertTextContains("60 km/h")
                .getUnclippedBoundsInRoot()
            assertEquals("Boost/peak summary widths: $boostSummary vs $peakSummary", boostSummary.width, peakSummary.width)
            assertEquals(boostSummary.top, peakSummary.top)
            assertEquals(boostSummary.bottom, peakSummary.bottom)
            assertTrue("Boost/peak gap: $boostSummary vs $peakSummary", peakSummary.left >= boostSummary.right + 8.dp)
            assertTrue("Boost/peak height: $boostSummary vs $peakSummary", boostSummary.height >= 48.dp && peakSummary.height >= 48.dp)

            node(OUTPUT_BOOST_CARD).assertDoesNotExist()
            node(PEAK_FIELD).assertDoesNotExist()
            node(IGNITION_CEREMONY_SWITCH).assertDoesNotExist()
            node(SPEAKER_PROFILE_SELECTOR).assertDoesNotExist()
            node(ACCENT_COLOR_SELECTOR).assertDoesNotExist()

            node("r05_boost").performScrollTo().performClick()
            node(OUTPUT_BOOST_CARD).performScrollTo().assertIsDisplayed()
            node(PEAK_FIELD).assertDoesNotExist()
            compose.onNodeWithText("세부 조정").performScrollTo().performClick()
            node(IGNITION_CEREMONY_SWITCH).performScrollTo().assertIsDisplayed()
            node(SPEAKER_PROFILE_SELECTOR).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("오디오 · 컬러").performScrollTo().performClick()
            node(ACCENT_COLOR_SELECTOR).performScrollTo().assertIsDisplayed()

            checkCard(SOUND_ENGINE_V2_CARD)
            val boostOrdered = listOf(
                "r05_boost", OUTPUT_BOOST_CARD, shiftFeelTag(ShiftFeelMode.SPORTY),
                IGNITION_CEREMONY_SWITCH, SPEAKER_PROFILE_SELECTOR, ACCENT_COLOR_SELECTOR,
            ).map { node(it).getUnclippedBoundsInRoot() }
            boostOrdered.zipWithNext().forEach { (a, b) -> assertTrue("$a overlaps $b", a.bottom <= b.top) }
            assertTrue(
                "SOUND_ENGINE_V2_CARD overlaps ACCENT_COLOR_SELECTOR",
                node(SOUND_ENGINE_V2_CARD).getUnclippedBoundsInRoot().bottom <=
                    node(ACCENT_COLOR_SELECTOR).getUnclippedBoundsInRoot().top,
            )

            node("r05_peak").performScrollTo().performClick()
            node(OUTPUT_BOOST_CARD).assertDoesNotExist()
            node(PEAK_FIELD).performScrollTo().assertIsDisplayed()
            val peakOrdered = listOf(
                "r05_peak", PEAK_FIELD, shiftFeelTag(ShiftFeelMode.SPORTY),
                IGNITION_CEREMONY_SWITCH, SPEAKER_PROFILE_SELECTOR, ACCENT_COLOR_SELECTOR,
            ).map { node(it).getUnclippedBoundsInRoot() }
            peakOrdered.zipWithNext().forEach { (a, b) -> assertTrue("$a overlaps $b", a.bottom <= b.top) }
            node(SOUND_ENGINE_V2_CARD).performScrollTo()

            openRideTab()
            node(BLE_DISCONNECT_BUTTON).performScrollTo().assertIsDisplayed()
            node(bleCandidateTag(candidate.address)).performScrollTo().assertIsDisplayed()
            node(HANDLEBAR_REMOTE_SELECTOR).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("끄면 음악 앱에서 미디어 버튼을 사용해요.").performScrollTo().assertIsDisplayed()
            node(SCOOTER_PANEL_TOGGLE)
                .performScrollTo()
                .assertIsDisplayed()
                .assertTextContains("바퀴 둘레")
                .performClick()
            node(WHEEL_FIELD).performScrollTo().assertIsDisplayed()
            checkCard(SCOOTER_CONNECTION_CARD)

            node(SIMULATOR_TUNNEL_BUTTON)
                .performScrollTo()
                .assertIsDisplayed()
                .assertIsNotEnabled()
                .assertTextContains("터널 테스트")
            node(AUDIO_ROUTING_CARD).assertDoesNotExist()
            node(DRIVING_SAFETY_NOTICE_CARD).assertDoesNotExist()
            val rideCreditBounds = node(SETTINGS_OMO_CREDIT_CARD)
                .assertIsDisplayed()
                .assertTextContains(OMO_CREDIT_TITLE)
                .getUnclippedBoundsInRoot()
            assertEquals("Fixed credit shifted across tabs", soundCreditBounds, rideCreditBounds)
            compose.onNodeWithText("고급 설정").performScrollTo().performClick()
            val rideOrdered = listOf(
                BLE_CSC_SWITCH, WHEEL_FIELD, HANDLEBAR_REMOTE_SELECTOR,
                SIMULATOR_TUNNEL_BUTTON, AUDIO_ROUTING_CARD, DRIVING_SAFETY_NOTICE_CARD,
            ).map { node(it).getUnclippedBoundsInRoot() }
            rideOrdered.zipWithNext().forEach { (a, b) -> assertTrue("$a overlaps $b", a.bottom <= b.top) }
            assertTrue(
                "SCOOTER_CONNECTION_CARD overlaps SIMULATOR_TUNNEL_BUTTON",
                node(SCOOTER_CONNECTION_CARD).getUnclippedBoundsInRoot().bottom <=
                    node(SIMULATOR_TUNNEL_BUTTON).getUnclippedBoundsInRoot().top,
            )
            assertTrue(
                "SCOOTER_CONNECTION_CARD overlaps AUDIO_ROUTING_CARD",
                node(SCOOTER_CONNECTION_CARD).getUnclippedBoundsInRoot().bottom <=
                    node(AUDIO_ROUTING_CARD).getUnclippedBoundsInRoot().top,
            )
            node(DRIVING_SAFETY_NOTICE_CARD).performScrollTo().assertIsDisplayed()
            val creditAfterScroll = node(SETTINGS_OMO_CREDIT_CARD)
                .assertIsDisplayed()
                .assertTextContains(OMO_CREDIT_TITLE)
                .getUnclippedBoundsInRoot()
            assertEquals("Fixed credit moved while scrolling", rideCreditBounds, creditAfterScroll)
            assertTrue(
                "DRIVING_SAFETY_NOTICE_CARD overlaps fixed credit",
                node(DRIVING_SAFETY_NOTICE_CARD).getUnclippedBoundsInRoot().bottom <= creditAfterScroll.top,
            )

            node(SCOOTER_PANEL_TOGGLE).performScrollTo().performClick()
            node(WHEEL_FIELD).assertDoesNotExist()
            node(BLE_CSC_SWITCH).assertExists()
            node(HANDLEBAR_REMOTE_SELECTOR).assertExists()
        }
    }

    @Test
    fun permissionDenialAndInvalidWheelStayInlineWhileOtherSettingsWork() {
        val applied = mutableListOf<Int>()
        var requests = 0
        dashboard(
            shell = RiderDashboardUiState(
                preferences = ExhaustPreferences(bleCscEnabled = true),
                blePermissionDenied = true,
                bleConnectionState = BleCscConnectionState.PermissionMissing,
            ),
            actions = DashboardActions(
                onRequestBlePermission = { requests++ },
                onWheelCircumferenceMmChange = { applied += it },
            ),
        )
        openSettings()
        openRideTab()
        with(DashboardTestTags) {
            node(BLE_CONNECTION_STATUS).performScrollTo().assertIsDisplayed().assertTextContains("권한 거부됨")
            node(BLE_PERMISSION_BANNER).performScrollTo().assertIsDisplayed().assertTextContains("센서 연결에 근처 기기 권한이 필요해요.")
            node(BLE_PERMISSION_REQUEST_BUTTON).performScrollTo().performClick()
            assertEquals(1, requests)
            node(BLE_SCAN_BUTTON).assertDoesNotExist()
            node(WHEEL_FIELD).assertDoesNotExist()
            node(SCOOTER_PANEL_TOGGLE)
                .performScrollTo()
                .assertTextContains("바퀴 둘레")
                .performClick()
            val field = node(WHEEL_FIELD).performScrollTo()
            val apply = node(WHEEL_APPLY)
            for (invalid in listOf("100", "abc", "9999", "399", "2601", "", "798.5")) {
                field.performScrollTo().performTextReplacement(invalid)
                apply.assertIsNotEnabled()
                node(WHEEL_ERROR).performScrollTo().assertIsDisplayed().assertTextContains("400~2600", substring = true)
                assertTrue(applied.isEmpty())
            }
            checkCard(SCOOTER_CONNECTION_CARD)
            val valid = listOf(798, 850, 400, 2600)
            for (mm in valid) {
                field.performScrollTo().performTextReplacement(mm.toString())
                node(WHEEL_ERROR).assertDoesNotExist()
                apply.performScrollTo().assertIsEnabled().performClick()
            }
            assertEquals(valid, applied)
            node(wheelPresetTag(WheelCircumferencePreset.SCOOTER_10_IN)).performScrollTo().assertIsSelected()
            WheelCircumferencePreset.entries.forEach { preset ->
                node(wheelPresetTag(preset)).performScrollTo().performClick()
                field.assertTextContains(preset.circumferenceMm.toString())
                assertEquals(preset.circumferenceMm, applied.last())
            }
        }
    }

    @Test
    fun gearFourFitsAndFastTicksLeaveSlowShellAndExpandedSettingsAlone() {
        val counts = mutableMapOf<String, Int>()
        val telemetry = mutableStateOf(CockpitTelemetrySlice(currentGear = 4, isRunning = true))
        dashboard(telemetry = telemetry) { name -> counts[name] = counts.getOrDefault(name, 0) + 1 }
        val gear = node(DashboardTestTags.GEAR_READOUT).assertIsDisplayed().assertTextContains("G4")
        gear.layout().assertFits()
        val bounds = gear.getUnclippedBoundsInRoot()
        assertTrue("$bounds", bounds.left >= 0.dp && bounds.right <= 360.dp && bounds.bottom <= 640.dp)
        fun assertFastTicksLeaveIdle(expectedObserved: List<String>, checkedIdle: List<String>) {
            compose.runOnIdle {
                assertTrue("Unobserved components: $counts", counts.keys.containsAll(expectedObserved))
                counts.clear()
            }
            compose.mainClock.autoAdvance = false
            repeat(120) { tick ->
                compose.runOnUiThread {
                    telemetry.value = telemetry.value.copy(
                        currentGear = tick % 4 + 1,
                        speedKmh = (tick + 1) * 0.5f,
                        currentRpm = 800f + tick * 30,
                        throttleLoad = tick / 120f,
                    )
                }
                compose.mainClock.advanceTimeBy(20, ignoreFrameDuration = true)
                compose.waitForIdle()
            }
            compose.mainClock.autoAdvance = true
            compose.runOnIdle {
                checkedIdle.forEach { name ->
                    val count = counts[name] ?: 0
                    println("$name post-initial recompositions=$count")
                    assertTrue("$name recomposed $count times", count <= 1)
                }
            }
        }

        openSettings()
        compose.onNodeWithText("세부 조정").performScrollTo().performClick()
        assertFastTicksLeaveIdle(
            expectedObserved = listOf("DashboardShell", "SoundEngineV2SettingsCard"),
            checkedIdle = listOf("DashboardShell", "SoundEngineV2SettingsCard"),
        )
        openRideTab()
        node(DashboardTestTags.SCOOTER_PANEL_TOGGLE).performScrollTo().performClick()
        assertFastTicksLeaveIdle(
            expectedObserved = listOf("ScooterBleAndRemoteCard"),
            checkedIdle = listOf("DashboardShell", "ScooterBleAndRemoteCard"),
        )
        node(DashboardTestTags.CLOSE_SETTINGS).performClick()
        node(DashboardTestTags.SPEED_READOUT).assertTextContains("60.0")
        gear.assertTextContains("G4")
    }

    @Test
    fun settingsGearAnimatesWithoutMovingTargetAndClicksOnRelease() {
        val clicks = mutableListOf<HapticFeedbackType>()
        val haptics = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                clicks += hapticFeedbackType
            }
        }
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f, fontScale = 1.3f),
                LocalHapticFeedback provides haptics,
            ) {
                EvExhaustTheme { EvExhaustDashboardScreen(RiderDashboardUiState(), DashboardActions()) }
            }
        }
        val gear = compose.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON)
            .assertContentDescriptionEquals("설정")
        val target = gear.getUnclippedBoundsInRoot()
        assertEquals(48.dp, target.width)
        assertEquals(48.dp, target.height)
        val resting = gear.captureToImage().asAndroidBitmap()
        compose.mainClock.autoAdvance = false
        gear.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(64)
        val moving = gear.captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(160)
        val pressed = gear.captureToImage().asAndroidBitmap()
        assertFalse(resting.sameAs(moving))
        assertFalse(moving.sameAs(pressed))
        // At the upper rim the accent stroke should be much brighter than the resting carbon.
        assertTrue(android.graphics.Color.green(pressed.getPixel(24, 0)) >
            android.graphics.Color.green(resting.getPixel(24, 0)))
        assertEquals(target, gear.getUnclippedBoundsInRoot())
        assertEquals(0, clicks.size)
        compose.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertDoesNotExist()
        gear.performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed()
        assertEquals(listOf(HapticFeedbackType.TextHandleMove), clicks)
    }
}
