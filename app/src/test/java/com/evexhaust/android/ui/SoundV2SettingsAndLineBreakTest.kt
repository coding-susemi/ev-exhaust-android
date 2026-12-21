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
        node(BLE_CSC_SWITCH).assertDoesNotExist()
        node(SOUND_ENGINE_V2_CARD).performScrollTo().assertIsDisplayed()
        node(SCOOTER_PANEL_TOGGLE).performScrollTo().assertIsDisplayed().performClick()
        node(BLE_CSC_SWITCH).performScrollTo().assertIsDisplayed()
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
            checkCard(SOUND_ENGINE_V2_CARD)
            checkCard(SCOOTER_CONNECTION_CARD)
            val ordered = listOf(
                PEAK_FIELD, OUTPUT_BOOST_CARD, SOUND_ENGINE_V2_CARD, SCOOTER_CONNECTION_CARD, MODE_GPS_BUTTON,
                ACCENT_COLOR_SELECTOR, AUDIO_ROUTING_CARD, DRIVING_SAFETY_NOTICE_CARD, SETTINGS_OMO_CREDIT_CARD,
            ).map { node(it).getUnclippedBoundsInRoot() }
            ordered.zipWithNext().forEach { (a, b) -> assertTrue("$a overlaps $b", a.bottom <= b.top) }
            node(SOUND_ENGINE_V2_CARD).performScrollTo()
            node(BLE_DISCONNECT_BUTTON).performScrollTo().assertIsDisplayed()
            node(bleCandidateTag(candidate.address)).performScrollTo().assertIsDisplayed()
            node(HANDLEBAR_REMOTE_SELECTOR).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("끄기를 선택하면", substring = true).performScrollTo().assertIsDisplayed()
            node(SETTINGS_OMO_CREDIT_CARD).performScrollTo().assertIsDisplayed().assertTextContains(OMO_CREDIT_TITLE)
            node(SCOOTER_PANEL_TOGGLE).performScrollTo().performClick()
            node(WHEEL_FIELD).assertDoesNotExist()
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
        with(DashboardTestTags) {
            node(BLE_CONNECTION_STATUS).performScrollTo().assertIsDisplayed().assertTextContains("권한 필요")
            node(BLE_PERMISSION_BANNER).performScrollTo().assertIsDisplayed().assertTextContains("거부", substring = true)
            node(BLE_PERMISSION_REQUEST_BUTTON).performScrollTo().performClick()
            assertEquals(1, requests)
            node(BLE_SCAN_BUTTON).assertDoesNotExist()
            val field = node(WHEEL_FIELD).performScrollTo()
            val apply = node(WHEEL_APPLY)
            for (invalid in listOf("100", "abc", "9999", "399", "2601", "", "798.5")) {
                field.performTextReplacement(invalid)
                apply.assertIsNotEnabled()
                node(WHEEL_ERROR).performScrollTo().assertIsDisplayed().assertTextContains("400~2600", substring = true)
                assertTrue(applied.isEmpty())
            }
            checkCard(SCOOTER_CONNECTION_CARD)
            val valid = listOf(798, 850, 400, 2600)
            for (mm in valid) {
                field.performTextReplacement(mm.toString())
                node(WHEEL_ERROR).assertDoesNotExist()
                apply.performScrollTo().assertIsEnabled().performClick()
            }
            assertEquals(valid, applied)
            node(wheelPresetTag(WheelCircumferencePreset.SCOOTER_10_IN)).assertIsSelected()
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
        openSettings()
        val observed = listOf("DashboardShell", "SoundEngineV2SettingsCard", "ScooterBleAndRemoteCard")
        compose.runOnIdle {
            assertTrue("Unobserved components: $counts", counts.keys.containsAll(observed))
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
            observed.forEach { name ->
                val count = counts[name] ?: 0
                println("$name post-initial recompositions=$count")
                assertTrue("$name recomposed $count times", count <= 1)
            }
        }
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
