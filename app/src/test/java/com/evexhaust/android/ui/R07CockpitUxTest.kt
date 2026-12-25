package com.evexhaust.android.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioDeviceInfo
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SpeedSourceKind
import com.evexhaust.android.audio.AudioOutputDevice
import com.evexhaust.android.audio.AudioRoutingState
import com.evexhaust.android.audio.RouteBlockCause
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.audio.SafetyAudioState
import com.evexhaust.android.audio.SafetyMuteReason
import com.evexhaust.android.sensors.BleCscConnectionState
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.storage.ExhaustPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class R07CockpitUxTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun idleScreenRemovesStartOnAndPillFrameAndCentersNeonPowerGlyphAboveStandaloneHint() {
        var started = 0
        var speedChanges = 0
        val state = r07SimState(running = false)
        mountR07(
            state,
            actions = DashboardActions(
                onToggleStartStop = { started++ },
                onSimulatorSpeedChange = { speedChanges++ },
            ),
        )

        composeRule.onNodeWithTag(DashboardTestTags.IGNITION_STATUS_PILL).assertDoesNotExist()
        composeRule.onNodeWithText("대기 중 · OFF", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("시동 ON", useUnmergedTree = true).assertDoesNotExist()

        val gaugeBounds = composeRule.onNodeWithTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS).getUnclippedBoundsInRoot()
        val startButtonBounds = composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val powerGlyphBounds = composeRule.onNodeWithTag(DashboardTestTags.IGNITION_POWER_GLYPH, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val subLabelBounds = composeRule.onNodeWithTag(DashboardTestTags.IGNITION_STANDBY_HINT, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        composeRule.onNodeWithText("터치하여 시작", useUnmergedTree = true).assertIsDisplayed()

        val gaugeCenterY = (gaugeBounds.top + gaugeBounds.bottom) / 2
        val gaugeCenterX = (gaugeBounds.left + gaugeBounds.right) / 2
        val glyphCenterX = (powerGlyphBounds.left + powerGlyphBounds.right) / 2
        val glyphCenterY = (powerGlyphBounds.top + powerGlyphBounds.bottom) / 2
        val subCenterX = (subLabelBounds.left + subLabelBounds.right) / 2

        assertTrue(
            "Power glyph must be 60dp..72dp on standard 412dp screen: $powerGlyphBounds",
            powerGlyphBounds.width in 60.dp..72.dp && powerGlyphBounds.height in 60.dp..72.dp,
        )
        assertTrue(
            "Power glyph must sit dead-center horizontally in dial: $glyphCenterX vs $gaugeCenterX",
            abs(glyphCenterX.value - gaugeCenterX.value) <= 1.5f,
        )
        assertTrue(
            "Power glyph must sit dead-center vertically in dial: $glyphCenterY vs $gaugeCenterY",
            abs(glyphCenterY.value - gaugeCenterY.value) <= 1.5f,
        )
        assertTrue(
            "Standalone hint must sit >6dp beneath power glyph inside dial: sub=$subLabelBounds glyph=$powerGlyphBounds gauge=$gaugeBounds",
            subLabelBounds.top >= powerGlyphBounds.bottom + 6.dp && subLabelBounds.bottom < gaugeBounds.bottom - 20.dp,
        )
        assertTrue(
            "Standalone hint must stay horizontally centered in dial: $subCenterX vs $gaugeCenterX",
            abs(subCenterX.value - gaugeCenterX.value) <= 1.5f,
        )
        assertTrue(
            "Standalone hint must remain inside SIM center ignition hit circle: sub=$subLabelBounds button=$startButtonBounds",
            subLabelBounds.top >= startButtonBounds.top &&
                subLabelBounds.bottom <= startButtonBounds.bottom &&
                subLabelBounds.left >= startButtonBounds.left &&
                subLabelBounds.right <= startButtonBounds.right,
        )

        val standbyBitmap = composeRule.onNodeWithTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS)
            .captureToImage()
            .asAndroidBitmap()
        val centerRegion = sampleRegionAverageColor(standbyBitmap, 0.44f, 0.56f, 0.44f, 0.56f)
        val darkCorner = sampleRegionAverageColor(standbyBitmap, 0.34f, 0.40f, 0.34f, 0.40f)
        assertTrue(
            "Center power glyph must radiate neon-green luminance above dark cavity: center=$centerRegion cavity=$darkCorner",
            centerRegion.second > darkCorner.second + 25,
        )

        composeRule.onNodeWithTag(DashboardTestTags.IGNITION_POWER_GLYPH, useUnmergedTree = true)
            .performTouchInput { click() }
        assertEquals(1, started)
        composeRule.onNodeWithTag(DashboardTestTags.IGNITION_STANDBY_HINT, useUnmergedTree = true)
            .performTouchInput { click() }
        assertEquals(2, started)
        composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("시동 켜기")
            .performClick()
        assertEquals(3, started)
        assertEquals("Center standby taps must not trigger simulator speed ring", 0, speedChanges)
    }

    @Test
    fun runningScreenRemovesStopHintAndShiftsHybridGearSlotAboveSpeed() {
        var state by mutableStateOf(r07SimState(running = true, gear = 2))
        var stopped = 0
        mountR07Dynamic(
            stateProvider = { state },
            actions = DashboardActions(onToggleStartStop = { stopped++ }),
        )

        composeRule.onNodeWithTag(DashboardTestTags.IGNITION_STOP_HINT_PILL).assertDoesNotExist()
        composeRule.onNodeWithText("중앙 터치 시 정지", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("터치 시 정지", useUnmergedTree = true).assertDoesNotExist()

        val gaugeBounds = composeRule.onNodeWithTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS).getUnclippedBoundsInRoot()
        val slotBounds = composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_SLOT, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val speedBounds = composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        val gaugeCenterX = (gaugeBounds.left + gaugeBounds.right) / 2
        val slotCenterX = (slotBounds.left + slotBounds.right) / 2
        assertTrue(
            "Hybrid gear slot must sit above speed readout (C position): slot=$slotBounds speed=$speedBounds",
            slotBounds.bottom <= speedBounds.top + 1.dp,
        )
        assertTrue(
            "Hybrid gear slot must stay horizontally centered in dial: $slotCenterX vs $gaugeCenterX",
            abs(slotCenterX.value - gaugeCenterX.value) <= 1.5f,
        )
        assertTrue(
            "Hybrid gear slot must stay inside circular dial: slot=$slotBounds gauge=$gaugeBounds",
            slotBounds.top >= gaugeBounds.top + 30.dp,
        )

        composeRule.onNodeWithTag(DashboardTestTags.GEAR_READOUT, useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains("G2")
        assertEquals(
            "G2 / 4단",
            composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_LEDS, useUnmergedTree = true)
                .fetchSemanticsNode()
                .config[SemanticsProperties.StateDescription],
        )

        composeRule.runOnUiThread {
            state = state.copy(telemetry = state.telemetry.copy(currentGear = 4))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(DashboardTestTags.GEAR_READOUT, useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains("G4")
        assertEquals(
            "G4 / 4단",
            composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_LEDS, useUnmergedTree = true)
                .fetchSemanticsNode()
                .config[SemanticsProperties.StateDescription],
        )

        composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            .assertContentDescriptionEquals("시동 끄기")
            .performClick()
        assertEquals(1, stopped)
    }

    @Test
    fun selectorLeftIconsAlignToMeasuredCockpitKeyLeftSlotCenter() {
        mountR07(r07SimState(running = true))

        for (id in listOf("preset", "mode")) {
            val selector = composeRule.onNodeWithTag("${id}_selector").assertIsDisplayed().getUnclippedBoundsInRoot()
            val icon = composeRule.onNodeWithTag("${id}_slot_icon", useUnmergedTree = true)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
            val expectedCenterX = selector.left + selector.width * KEY_LEFT_SLOT_CENTER_FRACTION
            val actualCenterX = (icon.left + icon.right) / 2
            assertTrue(
                "$id slot icon center $actualCenterX must match measured left slot center $expectedCenterX (selector=$selector)",
                abs(actualCenterX.value - expectedCenterX.value) <= 1.5f,
            )
            assertTrue(
                "$id slot icon right edge ${icon.right} must stay inside left square slot (<15% of width)",
                icon.right <= selector.left + selector.width * 0.15f,
            )
        }
    }

    @Test
    fun upwardMenuPositionProviderPlacesPopupAboveAnchorWithSafeTopMargin() {
        val provider = UpwardMenuPositionProvider(gapPx = 12, topMarginPx = 24, sideMarginPx = 16)
        val anchor = IntRect(left = 32, top = 1200, right = 792, bottom = 1316)
        val window = IntSize(824, 1830)
        val popup = IntSize(760, 488)
        val offset = provider.calculatePosition(anchor, window, LayoutDirection.Ltr, popup)
        assertEquals(32, offset.x)
        assertEquals(1200 - 488 - 12, offset.y)

        val crampedAnchor = IntRect(left = 32, top = 260, right = 792, bottom = 376)
        val clamped = provider.calculatePosition(crampedAnchor, window, LayoutDirection.Ltr, popup)
        assertEquals(376 + 12, clamped.y)
    }

    @Test
    fun presetMenuOpensUpwardAboveSelectorAndScrollsToFinalPreset() {
        var selected: ExhaustPreset? = null
        mountR07(
            r07SimState(running = true),
            actions = DashboardActions(onSelectPreset = { selected = it }),
        )

        val selectorNode = composeRule.onNodeWithTag("preset_selector").assertIsDisplayed().fetchSemanticsNode()
        composeRule.onNodeWithTag("preset_selector").performClick()
        composeRule.waitForIdle()

        val popupNode = composeRule.onNode(isPopup()).assertIsDisplayed().fetchSemanticsNode()
        val selectorOrigin = screenOriginPx(selectorNode)
        val popupOrigin = screenOriginPx(popupNode)
        val popupBottomPx = popupOrigin.second + popupNode.size.height
        assertTrue(
            "Preset popup bottom ($popupBottomPx) must sit above preset selector top (${selectorOrigin.second})",
            popupBottomPx <= selectorOrigin.second,
        )
        assertTrue(
            "Preset popup height (${popupNode.size.height}px) must stay bounded for scroll without covering gauge",
            popupNode.size.height <= 540,
        )

        val lastPreset = ExhaustPreset.SF_HEAVY_GLIDER
        composeRule.onNodeWithTag(DashboardTestTags.presetCardTag(lastPreset))
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(lastPreset, selected)
        composeRule.onNodeWithTag("preset_menu").assertDoesNotExist()
    }

    @Test
    fun stationaryExhaustRowIsFullWidthToggleWithDistinctOnOffColor() {
        var state by mutableStateOf(r07SimState(running = true, idleEnabled = false))
        mountR07Dynamic(
            stateProvider = { state },
            actions = DashboardActions(
                onToggleIdleEngineSound = { enabled ->
                    state = state.copy(preferences = state.preferences.copy(idleEngineSoundEnabled = enabled))
                },
                onVirtualShiftEnabledChange = { enabled ->
                    state = state.copy(preferences = state.preferences.copy(virtualShiftEnabled = enabled))
                },
                onThrottleResponseEnabledChange = { enabled ->
                    state = state.copy(preferences = state.preferences.copy(throttleResponseEnabled = enabled))
                },
            ),
        )

        composeRule.onNodeWithText("시동 · 정차 아이들", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("IDLE", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("시동 OFF", useUnmergedTree = true).assertDoesNotExist()

        val rowBounds = composeRule.onNodeWithTag(DashboardTestTags.IDLE_ENGINE_ROW)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val switchNode = composeRule.onNodeWithTag(DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("정차 배기음")
            .assertTextContains("정차 배기음")
            .assertTextContains("OFF")
            .assertIsOff()
        val shiftNode = composeRule.onNodeWithTag(DashboardTestTags.MAIN_VIRTUAL_SHIFT_SWITCH)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("기어 변속")
            .assertTextContains("기어 변속")
            .assertTextContains("ON")
            .assertIsOn()
        val throttleNode = composeRule.onNodeWithTag(DashboardTestTags.MAIN_THROTTLE_RESPONSE_SWITCH)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("스로틀 반응")
            .assertTextContains("스로틀")
            .assertTextContains("ON")
            .assertIsOn()
        val switchBounds = switchNode.getUnclippedBoundsInRoot()
        val shiftBounds = shiftNode.getUnclippedBoundsInRoot()
        val throttleBounds = throttleNode.getUnclippedBoundsInRoot()
        assertTrue(
            "Three switches must span IDLE_ENGINE_ROW cleanly with >= 8dp gaps: idle=$switchBounds shift=$shiftBounds throttle=$throttleBounds row=$rowBounds",
            switchBounds.left <= rowBounds.left + 2.dp &&
                throttleBounds.right >= rowBounds.right - 2.dp &&
                shiftBounds.left - switchBounds.right >= 8.dp &&
                throttleBounds.left - shiftBounds.right >= 8.dp &&
                switchBounds.height >= 48.dp &&
                shiftBounds.height >= 48.dp &&
                throttleBounds.height >= 48.dp,
        )
        val idleOffBitmap = switchNode.captureToImage().asAndroidBitmap()
        val shiftOnBitmap = shiftNode.captureToImage().asAndroidBitmap()
        val throttleOnBitmap = throttleNode.captureToImage().asAndroidBitmap()

        switchNode.performClick()
        shiftNode.performClick()
        throttleNode.performClick()
        composeRule.waitForIdle()
        switchNode.assertIsOn().assertTextContains("ON")
        shiftNode.assertIsOff().assertTextContains("OFF")
        throttleNode.assertIsOff().assertTextContains("OFF")
        composeRule.onNodeWithTag(DashboardTestTags.THROTTLE_VERTICAL_METER)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("스로틀 반응 꺼짐 (순수 속도 비례)")
            .assertTextContains("OFF")
        val idleOnBitmap = switchNode.captureToImage().asAndroidBitmap()
        val shiftOffBitmap = shiftNode.captureToImage().asAndroidBitmap()
        val throttleOffBitmap = throttleNode.captureToImage().asAndroidBitmap()

        val offTrack = sampleRegionAverageColor(idleOffBitmap, 0.24f, 0.76f, 0.50f, 0.92f)
        val onTrack = sampleRegionAverageColor(idleOnBitmap, 0.24f, 0.76f, 0.50f, 0.92f)
        assertTrue(
            "ON switch track must illuminate distinctly from calm OFF track: off=$offTrack on=$onTrack",
            onTrack.second > offTrack.second + 25,
        )
        val shiftOnTrack = sampleRegionAverageColor(shiftOnBitmap, 0.24f, 0.76f, 0.50f, 0.92f)
        val shiftOffTrack = sampleRegionAverageColor(shiftOffBitmap, 0.24f, 0.76f, 0.50f, 0.92f)
        assertTrue(
            "Virtual shift ON track must illuminate distinctly from OFF track: on=$shiftOnTrack off=$shiftOffTrack",
            shiftOnTrack.second > shiftOffTrack.second + 25,
        )
        val throttleOnTrack = sampleRegionAverageColor(throttleOnBitmap, 0.24f, 0.76f, 0.50f, 0.92f)
        val throttleOffTrack = sampleRegionAverageColor(throttleOffBitmap, 0.24f, 0.76f, 0.50f, 0.92f)
        assertTrue(
            "Throttle ON track must illuminate distinctly from OFF track: on=$throttleOnTrack off=$throttleOffTrack",
            throttleOnTrack.second > throttleOffTrack.second + 25,
        )
    }

    @Test
    fun hybridGearShiftSlotShowsDirectDriveAndExtinguishesLedsWhenVirtualShiftDisabled() {
        var state by mutableStateOf(r07SimState(running = true, gear = 4))
        composeRule.mainClock.autoAdvance = false
        try {
            mountR07Dynamic(
                stateProvider = { state },
                reducedMotionProvider = { false },
            )
            composeRule.mainClock.advanceTimeBy(300L)
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(DashboardTestTags.GEAR_READOUT, useUnmergedTree = true)
                .assertIsDisplayed()
                .assertTextContains("G4")
            assertEquals(
                "G4 / 4단",
                composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_LEDS, useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .config[SemanticsProperties.StateDescription],
            )
            val activeSlotBitmap = composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_SLOT, useUnmergedTree = true)
                .captureToImage()
                .asAndroidBitmap()
            val activeLedsGreen = sampleRegionAverageColor(activeSlotBitmap, 0.15f, 0.85f, 0.70f, 0.98f).second

            composeRule.runOnUiThread {
                state = state.copy(preferences = state.preferences.copy(virtualShiftEnabled = false))
            }
            composeRule.mainClock.advanceTimeBy(300L)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(DashboardTestTags.GEAR_READOUT, useUnmergedTree = true)
                .assertIsDisplayed()
                .assertTextContains("직결")
            assertEquals(
                "변속 꺼짐 (직결)",
                composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_LEDS, useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .config[SemanticsProperties.StateDescription],
            )
            val directSlotBitmap = composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_SLOT, useUnmergedTree = true)
                .captureToImage()
                .asAndroidBitmap()
            val directLedsGreen = sampleRegionAverageColor(directSlotBitmap, 0.15f, 0.85f, 0.70f, 0.98f).second
            assertTrue(
                "Direct-drive OFF state must extinguish all 4 gear LEDs: active=$activeLedsGreen direct=$directLedsGreen",
                activeLedsGreen > directLedsGreen + 20,
            )

            composeRule.runOnUiThread {
                state = state.copy(telemetry = state.telemetry.copy(currentGear = 2))
            }
            composeRule.mainClock.advanceTimeBy(48L)
            composeRule.waitForIdle()
            val afterGearChangeBitmap = composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_SLOT, useUnmergedTree = true)
                .captureToImage()
                .asAndroidBitmap()
            val directAvg = sampleRegionAverageColor(directSlotBitmap, 0.10f, 0.90f, 0.05f, 0.75f).second
            val afterAvg = sampleRegionAverageColor(afterGearChangeBitmap, 0.10f, 0.90f, 0.05f, 0.75f).second
            assertTrue(
                "Gear shift flash must remain disabled while virtualShiftEnabled=false: before=$directAvg after=$afterAvg",
                kotlin.math.abs(afterAvg - directAvg) <= 3,
            )
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun hybridGearShiftFlashCancelsCleanlyWhenReducedMotionTogglesMidFlight() {
        var state by mutableStateOf(r07SimState(running = true, gear = 2))
        var reduced by mutableStateOf(false)
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                val baseDensity = LocalDensity.current
                val current = state
                val isReduced = reduced
                CompositionLocalProvider(
                    LocalDensity provides Density(density = baseDensity.density, fontScale = 1.0f),
                    LocalCockpitReducedMotionOverride provides isReduced,
                ) {
                    EvExhaustTheme(accentPreset = current.activeAccentPreset) {
                        Box(Modifier.fillMaxSize().testTag(R07_ROOT_TAG)) {
                            EvExhaustDashboardScreen(state = current, actions = DashboardActions())
                        }
                    }
                }
            }
            composeRule.mainClock.advanceTimeBy(32L, ignoreFrameDuration = true)
            composeRule.runOnUiThread {
                state = state.copy(telemetry = state.telemetry.copy(currentGear = 4))
            }
            composeRule.mainClock.advanceTimeBy(48L, ignoreFrameDuration = true)
            val midFlashBitmap = composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_SLOT, useUnmergedTree = true)
                .captureToImage()
                .asAndroidBitmap()

            composeRule.runOnUiThread { reduced = true }
            composeRule.mainClock.advanceTimeBy(32L, ignoreFrameDuration = true)
            val canceledBitmap = composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_SLOT, useUnmergedTree = true)
                .captureToImage()
                .asAndroidBitmap()

            composeRule.runOnUiThread { reduced = false }
            repeat(20) {
                composeRule.mainClock.advanceTimeBy(16L, ignoreFrameDuration = true)
            }
            val settledBitmap = composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_SLOT, useUnmergedTree = true)
                .captureToImage()
                .asAndroidBitmap()

            val midFlashGreen = sampleRegionAverageColor(midFlashBitmap, 0.04f, 0.22f, 0.12f, 0.55f).second
            val canceledGreen = sampleRegionAverageColor(canceledBitmap, 0.04f, 0.22f, 0.12f, 0.55f).second
            val settledGreen = sampleRegionAverageColor(settledBitmap, 0.04f, 0.22f, 0.12f, 0.55f).second
            assertTrue(
                "Mid-flight shift flash rim ($midFlashGreen) must be brighter than canceled rim ($canceledGreen)",
                midFlashGreen > canceledGreen + 8,
            )
            assertTrue(
                "Reduced-motion snap rim ($canceledGreen) must match settled gear slot rim ($settledGreen) without stuck glow",
                abs(canceledGreen - settledGreen) <= 3,
            )
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun settingsGearRespectsReducedMotionOverrideOnPressRelease() {
        var reduced by mutableStateOf(true)
        var clicks = 0
        composeRule.setContent {
            CompositionLocalProvider(LocalCockpitReducedMotionOverride provides reduced) {
                EvExhaustTheme {
                    Box(Modifier.testTag(R07_ROOT_TAG)) {
                        SettingsGear(onClick = { clicks++ })
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val restBitmap = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).captureToImage().asAndroidBitmap()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performTouchInput { down(center) }
        composeRule.waitForIdle()
        val pressedReducedBitmap = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).captureToImage().asAndroidBitmap()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performTouchInput { up() }
        composeRule.waitForIdle()
        assertEquals(1, clicks)
        assertNotEquals(
            "Reduced-motion press must still show immediate accent highlight",
            sampleRegionAverageColor(restBitmap, 0.1f, 0.9f, 0.1f, 0.9f),
            sampleRegionAverageColor(pressedReducedBitmap, 0.1f, 0.9f, 0.1f, 0.9f),
        )

        composeRule.runOnUiThread { reduced = false }
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        assertEquals(2, clicks)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun compact360dpAt150ScalePreservesGeometrySafetyResumeAndSingleScrollSettings() {
        RuntimeEnvironment.setFontScale(1.5f)
        var resumed = 0
        val blockedState = RiderDashboardUiState(
            selectedMode = RideMode.GPS_RIDE,
            gpsPermissionGranted = true,
            blePermissionDenied = true,
            bleConnectionState = BleCscConnectionState.PermissionMissing,
            preferences = ExhaustPreferences(bleCscEnabled = true),
            routingState = AudioRoutingState(
                verificationState = RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH,
                blockCause = RouteBlockCause.UNVERIFIED_OR_MISMATCHED,
            ),
            safetyState = SafetyAudioState(true, SafetyMuteReason.UNVERIFIED_OR_MISMATCHED_ROUTE),
            telemetry = RideUiTelemetry(
                mode = RideMode.GPS_RIDE,
                isRunning = true,
                isSafetyMuted = true,
                isExternalRouteAllowed = false,
                currentGear = 3,
                currentRpm = 2100f,
                motionTelemetry = MotionTelemetry.stopped().copy(
                    speedMps = 10f,
                    speedKmh = 36f,
                    throttleLoad = 0.5f,
                    motionState = MotionState.MOVING,
                    isExhaustMotionAudible = false,
                    timestampNanos = 1_000_000_000L,
                ),
            ),
        )
        mountR07(
            blockedState,
            actions = DashboardActions(onRequestResume = { resumed++ }),
            fontScale = 1.5f,
        )

        composeRule.onNodeWithTag(DashboardTestTags.SAFETY_ROUTE_BANNER).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.SAFETY_RESUME_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, resumed)

        val gearBounds = composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_SLOT, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val speedBounds = composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("360dp@1.5x gear must clear speed: $gearBounds vs $speedBounds", gearBounds.bottom <= speedBounds.top + 1.dp)
        assertTrue(
            "360dp@1.5x mute button >= 48dp",
            composeRule.onNodeWithTag(DashboardTestTags.MUTE_BUTTON).getUnclippedBoundsInRoot().height >= 48.dp,
        )

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag("r05_sound_tab").assertDoesNotExist()
        composeRule.onNodeWithTag("r05_ride_tab").assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD).performScrollTo().assertIsDisplayed()
        val arrowBounds = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_ARROW, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertEquals(28.dp, arrowBounds.width)
        assertEquals(28.dp, arrowBounds.height)
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_RIDE_BLE).performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_CSC_SWITCH).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BACK_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_ROW_AUDIO_ROUTING).performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.DRIVING_SAFETY_NOTICE_CARD).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
    fun standard412dpAt130ScalePreservesBoundsNonOverlapAndControls() {
        RuntimeEnvironment.setFontScale(1.3f)
        mountR07(r07SimState(running = true, gear = 3, idleEnabled = true, volume = 0.76f), fontScale = 1.3f)

        val gearBounds = composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_SLOT, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val speedBounds = composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("412dp@1.3x gear must clear speed: $gearBounds vs $speedBounds", gearBounds.bottom <= speedBounds.top + 1.dp)

        val takeoffBounds = composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val phoneBounds = composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue(
            "412dp@1.3x 4-HUD inline controls must not overlap: takeoff=$takeoffBounds phone=$phoneBounds",
            takeoffBounds.right <= phoneBounds.left + 1.dp,
        )
        assertTrue(
            "412dp@1.3x start/stop button >= 48dp",
            composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON).getUnclippedBoundsInRoot().height >= 48.dp,
        )
        assertTrue(
            "412dp@1.3x mute button >= 48dp",
            composeRule.onNodeWithTag(DashboardTestTags.MUTE_BUTTON).getUnclippedBoundsInRoot().height >= 48.dp,
        )

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag("r05_sound_tab").assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD).performScrollTo().assertIsDisplayed()
        val arrowBounds = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_ARROW, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertEquals(28.dp, arrowBounds.width)
        assertEquals(28.dp, arrowBounds.height)
    }

    @Test
    fun volumeLevelColorInterpolatesAcrossBandsAndMutesCalmly() {
        val mutedColor = Color(0xFF7D8DA4)
        val low = resolveVolumeLevelColor(0.20f, muted = false, mutedColor = mutedColor)
        val mid = resolveVolumeLevelColor(0.60f, muted = false, mutedColor = mutedColor)
        val high = resolveVolumeLevelColor(0.82f, muted = false, mutedColor = mutedColor)
        val peak = resolveVolumeLevelColor(1.00f, muted = false, mutedColor = mutedColor)
        val muted = resolveVolumeLevelColor(0.90f, muted = true, mutedColor = mutedColor)

        assertTrue("Low volume must stay cool cyan: $low", low.blue > low.red + 0.4f)
        assertTrue("Mid volume must turn neon lime/green: $mid", mid.green > mid.blue + 0.4f)
        assertTrue("High volume must turn amber orange: $high", high.red > high.green && high.green > high.blue + 0.3f)
        assertTrue("Peak volume must reach red: $peak", peak.red > 0.9f && peak.green < 0.45f)
        assertEquals(mutedColor, muted)
        assertEquals(0f, resolveVolumeGlowAlpha(0.95f, muted = true), 0.0001f)
        assertTrue(
            "Volume glow must strengthen with volume",
            resolveVolumeGlowAlpha(0.95f, muted = false) > resolveVolumeGlowAlpha(0.20f, muted = false) + 0.3f,
        )
    }

    @Test
    fun volumeRailSnapsImmediatelyToMutedToneWhenMotionEnabled() {
        var muted by mutableStateOf(false)
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                val slice = r07SimState(running = true, volume = 0.94f, muted = muted).toPresetAndTuningSlice()
                CompositionLocalProvider(LocalCockpitReducedMotionOverride provides false) {
                    EvExhaustTheme {
                        Box(Modifier.testTag(R07_ROOT_TAG)) {
                            VolumeAndMuteRowCard(
                                presetSlice = slice,
                                actions = DashboardActions(onToggleMute = { muted = !muted }),
                            )
                        }
                    }
                }
            }
            composeRule.waitForIdle()
            val activeSlider = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_SLIDER).captureToImage().asAndroidBitmap()
            val activeRail = sampleRegionAverageColor(activeSlider, 0.55f, 0.88f, 0.45f, 0.55f)
            val activeGlow = sampleRegionAverageColor(activeSlider, 0.55f, 0.88f, 0.38f, 0.42f)
            val activePercent = sampleRegionAverageColor(
                composeRule.onNodeWithTag(DashboardTestTags.VOLUME_PERCENT_TEXT).captureToImage().asAndroidBitmap(),
                0.08f, 0.92f, 0.15f, 0.85f,
            )
            assertTrue(
                "Active 94% volume rail must display warm peak-red fill: $activeRail",
                activeRail.first > activeRail.third + 50,
            )
            assertTrue(
                "Active 94% volume glow halo must display warm peak-red tint: $activeGlow",
                activeGlow.first > activeGlow.third + 25,
            )
            assertTrue(
                "Active 94% volume percent must show warm red-tinted text/glow: $activePercent",
                activePercent.first > activePercent.third + 10,
            )

            composeRule.onNodeWithTag(DashboardTestTags.MUTE_BUTTON).performClick()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
            val firstMutedSlider = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_SLIDER).captureToImage().asAndroidBitmap()
            val firstMutedRail = sampleRegionAverageColor(firstMutedSlider, 0.55f, 0.88f, 0.45f, 0.55f)
            val firstMutedGlow = sampleRegionAverageColor(firstMutedSlider, 0.55f, 0.88f, 0.38f, 0.42f)
            val firstMutedPercent = sampleRegionAverageColor(
                composeRule.onNodeWithTag(DashboardTestTags.VOLUME_PERCENT_TEXT).captureToImage().asAndroidBitmap(),
                0.08f, 0.92f, 0.15f, 0.85f,
            )

            composeRule.mainClock.advanceTimeBy(300L, ignoreFrameDuration = true)
            composeRule.waitForIdle()
            val settledMutedSlider = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_SLIDER).captureToImage().asAndroidBitmap()
            val settledMutedRail = sampleRegionAverageColor(settledMutedSlider, 0.55f, 0.88f, 0.45f, 0.55f)
            val settledMutedGlow = sampleRegionAverageColor(settledMutedSlider, 0.55f, 0.88f, 0.38f, 0.42f)
            val settledMutedPercent = sampleRegionAverageColor(
                composeRule.onNodeWithTag(DashboardTestTags.VOLUME_PERCENT_TEXT).captureToImage().asAndroidBitmap(),
                0.08f, 0.92f, 0.15f, 0.85f,
            )

            assertTrue(
                "Muted rail must immediately drop peak-red fill on first frame: active=$activeRail muted=$firstMutedRail",
                activeRail.first - firstMutedRail.first > 50 && abs(firstMutedRail.first - firstMutedRail.third) <= 30,
            )
            assertTrue(
                "Muted glow halo must immediately vanish on first frame: active=$activeGlow muted=$firstMutedGlow",
                activeGlow.first - firstMutedGlow.first > 20 && abs(firstMutedGlow.first - firstMutedGlow.third) <= 25,
            )
            assertTrue(
                "Muted percent text must immediately drop warm red glow on first frame: active=$activePercent muted=$firstMutedPercent",
                activePercent.first - firstMutedPercent.first > 8 && firstMutedPercent.first <= firstMutedPercent.third + 5,
            )
            for ((label, first, settled) in listOf(
                Triple("rail", firstMutedRail, settledMutedRail),
                Triple("glow", firstMutedGlow, settledMutedGlow),
                Triple("percent", firstMutedPercent, settledMutedPercent),
            )) {
                assertTrue(
                    "First-frame muted $label ($first) must match settled muted $label ($settled) without 220ms lag",
                    abs(first.first - settled.first) <= 2 &&
                        abs(first.second - settled.second) <= 2 &&
                        abs(first.third - settled.third) <= 2,
                )
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun settingsSingleScrollOrdersAllSectionsWithUnpinnedCreditAndVectorArrow() {
        mountR07(r07SimState(running = true))

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag("r05_sound_tab").assertDoesNotExist()
        composeRule.onNodeWithTag("r05_ride_tab").assertDoesNotExist()

        val orderedTags = listOf(
            DashboardTestTags.SETTINGS_ROW_SOUND_ENGINE,
            DashboardTestTags.SETTINGS_ROW_OUTPUT_TUNING,
            DashboardTestTags.SETTINGS_ROW_ACCENT_COLOR,
            DashboardTestTags.SETTINGS_ROW_RIDE_BLE,
            DashboardTestTags.SETTINGS_ROW_AUDIO_ROUTING,
            DashboardTestTags.SETTINGS_ROW_SIMULATOR,
            DashboardTestTags.SETTINGS_OMO_CREDIT_CARD,
        )
        val tops = orderedTags.map { tag ->
            composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot().top
        }
        tops.zipWithNext().forEachIndexed { idx, (a, b) ->
            assertTrue("Row ${orderedTags[idx]} ($a) must sit above ${orderedTags[idx + 1]} ($b)", a < b)
        }

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("↗", useUnmergedTree = true).assertDoesNotExist()
        val arrowBounds = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_ARROW, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertEquals(28.dp, arrowBounds.width)
        assertEquals(28.dp, arrowBounds.height)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
    fun captureR07AfterSuite412dp() {
        RuntimeEnvironment.setFontScale(1.0f)
        var state by mutableStateOf(r07SimState(running = false))
        mountR07Dynamic(stateProvider = { state })

        savePng("Main-Standby-412.png", 412, 915)

        composeRule.runOnUiThread { state = r07SimState(running = true, gear = 4, idleEnabled = false, volume = 0.80f) }
        composeRule.waitForIdle()
        val simG4 = savePng("Main-Sim-G4-412.png", 412, 915)

        composeRule.runOnUiThread { state = r07SimState(running = true, gear = 2, idleEnabled = true, volume = 0.58f) }
        composeRule.waitForIdle()
        savePng("Main-Sim-G2-IdleOn-VolMid-412.png", 412, 915)

        composeRule.runOnUiThread { state = r07SimState(running = true, gear = 4, idleEnabled = true, volume = 0.20f) }
        composeRule.waitForIdle()
        savePng("Main-VolLow20-412.png", 412, 915)

        composeRule.runOnUiThread { state = r07SimState(running = true, gear = 4, idleEnabled = true, volume = 0.94f) }
        composeRule.waitForIdle()
        savePng("Main-VolHigh94-412.png", 412, 915)

        composeRule.runOnUiThread { state = r07SimState(running = true, gear = 4, idleEnabled = false, volume = 0.80f, muted = true) }
        composeRule.waitForIdle()
        savePng("Main-VolMuted-412.png", 412, 915)

        composeRule.runOnUiThread { state = r07SimState(running = true, gear = 4, idleEnabled = false, volume = 0.80f) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("preset_selector").performClick()
        composeRule.waitForIdle()
        savePngWithPopup("Main-PresetMenu-412.png", 412, 915, simG4)
        composeRule.onNodeWithTag(DashboardTestTags.presetCardTag(ExhaustPreset.SF_EV_TURBINE)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("mode_selector").performClick()
        composeRule.waitForIdle()
        savePngWithPopup("Main-ModeMenu-412.png", 412, 915, simG4)
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.waitForIdle()
        savePng("Settings-Top-412.png", 412, 915)

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD).performScrollTo()
        composeRule.waitForIdle()
        savePng("Settings-Bottom-412.png", 412, 915)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun captureR07AfterSuite360dp() {
        RuntimeEnvironment.setFontScale(1.0f)
        var state by mutableStateOf(r07SimState(running = false))
        mountR07Dynamic(stateProvider = { state }, fontScale = 1.0f)

        savePng("Main-Standby-360.png", 360, 800)

        composeRule.runOnUiThread { state = r07SimState(running = true, gear = 4, idleEnabled = true, volume = 0.58f) }
        composeRule.waitForIdle()
        val sim360 = savePng("Main-Sim-360.png", 360, 800)

        composeRule.onNodeWithTag("preset_selector").performClick()
        composeRule.waitForIdle()
        savePngWithPopup("Main-PresetMenu-360.png", 360, 800, sim360)
        composeRule.onNodeWithTag(DashboardTestTags.presetCardTag(ExhaustPreset.SF_EV_TURBINE)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.waitForIdle()
        savePng("Settings-Top-360.png", 360, 800)

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD).performScrollTo()
        composeRule.waitForIdle()
        savePng("Settings-Bottom-360.png", 360, 800)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun captureR07AfterSuite360dpLargeFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        var state by mutableStateOf(r07SimState(running = false))
        mountR07Dynamic(stateProvider = { state }, fontScale = 1.3f)

        savePng("Main-Standby-360-130.png", 360, 800)

        composeRule.runOnUiThread { state = r07SimState(running = true, gear = 4, idleEnabled = true, volume = 0.80f) }
        composeRule.waitForIdle()
        savePng("Main-Sim-360-130.png", 360, 800)

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.waitForIdle()
        savePng("Settings-Top-360-130.png", 360, 800)

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD).performScrollTo()
        composeRule.waitForIdle()
        savePng("Settings-Bottom-360-130.png", 360, 800)
    }

    private fun mountR07(
        state: RiderDashboardUiState,
        actions: DashboardActions = DashboardActions(),
        fontScale: Float = 1.0f,
    ) = mountR07Dynamic(stateProvider = { state }, actions = actions, fontScale = fontScale)

    private fun mountR07Dynamic(
        stateProvider: () -> RiderDashboardUiState,
        actions: DashboardActions = DashboardActions(),
        fontScale: Float = 1.0f,
        reducedMotionProvider: () -> Boolean = { true },
    ) {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            val current = stateProvider()
            val reduced = reducedMotionProvider()
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = fontScale),
                LocalCockpitReducedMotionOverride provides reduced,
            ) {
                EvExhaustTheme(accentPreset = current.activeAccentPreset) {
                    Box(Modifier.fillMaxSize().testTag(R07_ROOT_TAG)) {
                        EvExhaustDashboardScreen(state = current, actions = actions)
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun savePng(fileName: String, expectedWidthDp: Int, expectedHeightDp: Int): Bitmap {
        val bitmap = composeRule.onNodeWithTag(R07_ROOT_TAG).captureToImage().asAndroidBitmap()
        writePng(bitmap, fileName, expectedWidthDp, expectedHeightDp)
        return bitmap
    }

    private fun savePngWithPopup(
        fileName: String,
        expectedWidthDp: Int,
        expectedHeightDp: Int,
        @Suppress("UNUSED_PARAMETER") baseline: Bitmap,
    ): Bitmap {
        val rootInteraction = composeRule.onNodeWithTag(R07_ROOT_TAG)
        val rootNode = rootInteraction.fetchSemanticsNode()
        val liveRootBitmap = rootInteraction.captureToImage().asAndroidBitmap()
        val popupInteraction = composeRule.onNode(isPopup()).assertIsDisplayed()
        val popupNode = popupInteraction.fetchSemanticsNode()
        val popupBitmap = popupInteraction.captureToImage().asAndroidBitmap()
        val (rx, ry) = screenOriginPx(rootNode)
        val (px, py) = screenOriginPx(popupNode)
        val composited = liveRootBitmap.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(composited).drawBitmap(popupBitmap, (px - rx).toFloat(), (py - ry).toFloat(), null)
        writePng(composited, fileName, expectedWidthDp, expectedHeightDp)
        return composited
    }

    private fun writePng(bitmap: Bitmap, fileName: String, expectedWidthDp: Int, expectedHeightDp: Int) {
        assertEquals(expectedWidthDp * 2, bitmap.width)
        assertEquals(expectedHeightDp * 2, bitmap.height)
        if (!java.lang.Boolean.getBoolean(WRITE_CAPTURES_PROPERTY)) return
        val outFile = File(AFTER_CAPTURE_DIR, fileName)
        outFile.parentFile!!.mkdirs()
        FileOutputStream(outFile).use { stream ->
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }

    private fun screenOriginPx(node: SemanticsNode): Pair<Int, Int> {
        val rootView = node.root as? View
        val viewOrigin = if (rootView != null) {
            IntArray(2).also { rootView.getLocationOnScreen(it) }
        } else {
            intArrayOf(
                (node.positionOnScreen.x - node.positionInRoot.x).roundToInt(),
                (node.positionOnScreen.y - node.positionInRoot.y).roundToInt(),
            )
        }
        val left = (viewOrigin[0] + node.boundsInRoot.left).roundToInt().coerceAtLeast(0)
        val top = (viewOrigin[1] + node.boundsInRoot.top).roundToInt().coerceAtLeast(0)
        return left to top
    }

    private fun sampleRegionAverageColor(
        bitmap: Bitmap,
        xStartFrac: Float,
        xEndFrac: Float,
        yStartFrac: Float,
        yEndFrac: Float,
    ): Triple<Int, Int, Int> {
        val x0 = (bitmap.width * xStartFrac).roundToInt().coerceIn(0, bitmap.width - 1)
        val x1 = (bitmap.width * xEndFrac).roundToInt().coerceIn(x0 + 1, bitmap.width)
        val y0 = (bitmap.height * yStartFrac).roundToInt().coerceIn(0, bitmap.height - 1)
        val y1 = (bitmap.height * yEndFrac).roundToInt().coerceIn(y0 + 1, bitmap.height)
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0L
        for (y in y0 until y1 step 2) {
            for (x in x0 until x1 step 2) {
                val c = bitmap.getPixel(x, y)
                r += (c shr 16) and 0xFF
                g += (c shr 8) and 0xFF
                b += c and 0xFF
                n++
            }
        }
        return Triple((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }

    private fun r07SimState(
        running: Boolean,
        gear: Int = 4,
        idleEnabled: Boolean = false,
        volume: Float = 0.80f,
        muted: Boolean = false,
    ): RiderDashboardUiState {
        val speedKmh = if (running) 58.7f else 0f
        val rpm = if (running) 2567f else 0f
        val throttle = if (running) 0.62f else 0f
        return RiderDashboardUiState(
            selectedMode = RideMode.SIMULATOR,
            allowPhoneSpeakerPreview = true,
            audioOutputGateOpen = true,
            blePermissionDenied = true,
            bleConnectionState = BleCscConnectionState.PermissionMissing,
            serviceLifecycleState = if (running) ServiceLifecycleState.Running(RideMode.SIMULATOR) else ServiceLifecycleState.Idle,
            preferences = ExhaustPreferences(
                preset = ExhaustPreset.SF_EV_TURBINE,
                userVolume = volume,
                peakSpeedKmh = SoundPeak.DEFAULT_KMH,
                shiftFeelMode = ShiftFeelMode.SPORTY,
                idleEngineSoundEnabled = idleEnabled,
                bleCscEnabled = true,
            ),
            routingState = AudioRoutingState(
                verificationState = RouteVerificationState.VERIFIED_EXTERNAL,
                routedDeviceName = "Helmet BT",
                routedDeviceType = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                availableExternalOutputs = listOf(
                    AudioOutputDevice(
                        id = 21,
                        productName = "Helmet BT",
                        type = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                        isAllowedExternal = true,
                    ),
                ),
            ),
            telemetry = RideUiTelemetry(
                mode = RideMode.SIMULATOR,
                isRunning = running,
                isUserMuted = muted,
                isExternalRouteAllowed = true,
                isMasterOutputEnabled = running && !muted,
                simulatorTargetKmh = speedKmh,
                currentRpm = rpm,
                currentGear = gear,
                motionTelemetry = MotionTelemetry.stopped().copy(
                    speedMps = speedKmh / 3.6f,
                    speedKmh = speedKmh,
                    throttleLoad = throttle,
                    motionState = if (running) MotionState.MOVING else MotionState.STOPPED_MUTED,
                    isExhaustMotionAudible = running,
                    isStale = false,
                    timestampNanos = 1_000_000_000L,
                    sourceKind = SpeedSourceKind.SIMULATOR,
                ),
            ),
        )
    }

    private companion object {
        private const val R07_ROOT_TAG = "r07_capture_root"
        private const val AFTER_CAPTURE_DIR = "build/r07-impl-captures/after"
        private const val WRITE_CAPTURES_PROPERTY = "ev.r07.writeCaptures"
    }
}
