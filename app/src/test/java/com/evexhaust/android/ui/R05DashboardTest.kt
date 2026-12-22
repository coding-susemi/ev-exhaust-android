package com.evexhaust.android.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioDeviceInfo
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.avas.core.fusion.MotionStateEngine
import com.avas.core.fusion.SimulatorSpeedSource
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
import com.evexhaust.android.audio.AudioOutputDevice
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
class R05DashboardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var captureDirectory = File(CAPTURE_OUTPUT_DIR)
    private lateinit var measurer: TextMeasurer

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun cockpitLabelsFit360At100() = checkLabelFit(360, 800, 1f)

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun cockpitLabelsFit360At130() = checkLabelFit(360, 800, 1.3f)

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun cockpitLabelsFit360At150() = checkLabelFit(360, 800, 1.5f)

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi")
    fun cockpitLabelsFit412At100() = checkLabelFit(412, 915, 1f)

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi")
    fun cockpitLabelsFit412At130() = checkLabelFit(412, 915, 1.3f)

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun simHudInlineRow360At100() = verifySimHudInlineRow(360, 800, 1f)

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun simHudInlineRow360At130() = verifySimHudInlineRow(360, 800, 1.3f)

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun simHudInlineRow360At150() = verifySimHudInlineRow(360, 800, 1.5f)

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi")
    fun simHudInlineRow412At100() = verifySimHudInlineRow(412, 915, 1f)

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi")
    fun simHudInlineRow412At130() = verifySimHudInlineRow(412, 915, 1.3f)

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi")
    fun cyberpunkFourHudDegenerateSizesDoNotCrash() {
        composeRule.setContent {
            EvExhaustTheme {
                Box(Modifier.size(64.dp).testTag(CAPTURE_ROOT_TAG)) {
                    Column {
                        for (dim in listOf(0.dp, 1.dp, 2.dp)) {
                            HudFace(ComposeColor(0xFFFFBD23), Modifier.size(dim), HudFaceStyle.PLATE) {}
                            HudFace(
                                CockpitNightOledColorScheme.primary,
                                Modifier.size(dim),
                                HudFaceStyle.CONTROL,
                                active = true,
                                pressed = true,
                            ) {}
                            HudLamp(ComposeColor(0xFFFFBD23), dim)
                            HudNeonSwitch(checked = false, accent = CockpitNightOledColorScheme.primary, pressed = false, width = dim, height = dim)
                            HudNeonSwitch(checked = true, accent = CockpitNightOledColorScheme.primary, pressed = true, width = dim, height = dim)
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val rendered = composeRule.onNodeWithTag(CAPTURE_ROOT_TAG).captureToImage().asAndroidBitmap()
        assertTrue(rendered.width > 0 && rendered.height > 0)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun unifiedHudRowFontSizeHandlesDegenerateSlots() {
        RuntimeEnvironment.setFontScale(1.3f)
        var emptyResolved = 0f
        var zeroWidthResolved = 0f
        var negativeHeightResolved = 0f
        var constrainedResolved = 0f
        var wideResolved = 0f
        composeRule.setContent {
            EvExhaustTheme {
                val textMeasurer = rememberTextMeasurer()
                val style = HudTokens.label()
                emptyResolved = resolveUnifiedHudFontSize(textMeasurer, style, emptyList()).value
                zeroWidthResolved = resolveUnifiedHudFontSize(
                    textMeasurer,
                    style,
                    listOf(HudTextSlot("60 피크", 0, 80, tabularNumerals = true)),
                ).value
                negativeHeightResolved = resolveUnifiedHudFontSize(
                    textMeasurer,
                    style,
                    listOf(HudTextSlot("출발", 80, -4)),
                ).value
                constrainedResolved = resolveUnifiedHudFontSize(
                    textMeasurer,
                    style,
                    listOf(
                        HudTextSlot("60 피크", 112, 80, tabularNumerals = true),
                        HudTextSlot("출발", 72, 80),
                        HudTextSlot("폰 출력", 90, 80),
                        HudTextSlot("80 상한", 112, 80, tabularNumerals = true),
                    ),
                ).value
                wideResolved = resolveUnifiedHudFontSize(
                    textMeasurer,
                    style,
                    listOf(
                        HudTextSlot("60 피크", 240, 80, tabularNumerals = true),
                        HudTextSlot("출발", 180, 80),
                        HudTextSlot("폰 출력", 240, 80),
                        HudTextSlot("80 상한", 240, 80, tabularNumerals = true),
                    ),
                ).value
            }
        }
        composeRule.waitForIdle()
        assertEquals(HudTokens.maxRowFontSize.value, emptyResolved, 0.0f)
        assertEquals(HudTokens.minRowFontSize.value, zeroWidthResolved, 0.0f)
        assertEquals(HudTokens.minRowFontSize.value, negativeHeightResolved, 0.0f)
        assertEquals(HudTokens.maxRowFontSize.value, wideResolved, 0.0f)
        assertTrue(
            "Constrained slot must shrink unified font size below max: $constrainedResolved",
            constrainedResolved >= HudTokens.minRowFontSize.value && constrainedResolved < HudTokens.maxRowFontSize.value,
        )
        assertEquals(
            "Unified font size must align to ${HudTokens.rowFontStepSp}sp steps",
            0f,
            (constrainedResolved - HudTokens.minRowFontSize.value) % HudTokens.rowFontStepSp,
            0.001f,
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun unifiedHudRowFontSizeCachesTelemetryUpdatesAndRecomputesOnPeakChange() {
        RuntimeEnvironment.setFontScale(1.3f)
        var telemetryTick by mutableStateOf(0)
        var peak by mutableStateOf(SoundPeak.DEFAULT_KMH)
        var recomputes = 0
        var latestFontSize = 0f
        var observedTick = -1
        composeRule.setContent {
            EvExhaustTheme {
                observedTick = telemetryTick
                latestFontSize = rememberUnifiedHudFontSize(
                    peakSpeedKmh = peak,
                    includeLimit = true,
                    plateWidth = 76.dp,
                    plateHeight = HudTokens.plateHeight,
                    plateLamp = HudTokens.compactMetrics.lampSize,
                    chipMetrics = HudTokens.compactMetrics,
                    onRecompute = { recomputes++ },
                ).value
            }
        }
        composeRule.waitForIdle()
        val fontSizeAt60 = latestFontSize
        assertEquals("Initial measurement must run exactly once", 1, recomputes)
        assertEquals(0, observedTick)

        for (step in 1..5) {
            telemetryTick = step
            composeRule.waitForIdle()
        }
        assertEquals(5, observedTick)
        assertEquals("Unrelated telemetry recompositions must not re-run HUD font measurement", 1, recomputes)
        assertEquals(fontSizeAt60, latestFontSize, 0.0f)

        peak = 100
        composeRule.waitForIdle()
        val fontSizeAt100 = latestFontSize
        assertEquals("Changing peakSpeedKmh must trigger exactly one recomputation", 2, recomputes)
        assertTrue(
            "Wider 3-digit peak label must shrink unified row fontSize: at100=$fontSizeAt100 vs at60=$fontSizeAt60",
            fontSizeAt100 < fontSizeAt60 && fontSizeAt100 >= HudTokens.minRowFontSize.value,
        )

        peak = SoundPeak.rangeKmh.first
        composeRule.waitForIdle()
        assertEquals("Switching peak again must recompute once", 3, recomputes)
        assertEquals(fontSizeAt60, latestFontSize, 0.0f)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun unifiedHudRowFontSizeAdaptsToDynamicPeakOnLiveDashboard() {
        RuntimeEnvironment.setFontScale(1.3f)
        val harness = mountDashboard(matchedSimulationState(), 1.3f)
        val initialSp = assertHudRowFontSizeParity(
            listOf("60 피크", "출발", "폰 출력", "80 상한"),
            "DynamicPeak-60 360x800@1.3x",
        )

        val peakMax = SoundPeak.rangeKmh.last
        harness.state = harness.state.copy(
            preferences = harness.state.preferences.copy(peakSpeedKmh = peakMax),
        )
        composeRule.waitForIdle()
        assertHudRowFontSizeParity(
            listOf("$peakMax 피크", "출발", "폰 출력", "80 상한"),
            "DynamicPeak-$peakMax 360x800@1.3x",
        )

        harness.state = harness.state.copy(
            preferences = harness.state.preferences.copy(peakSpeedKmh = 100),
        )
        composeRule.waitForIdle()
        val widePeakSp = assertHudRowFontSizeParity(
            listOf("100 피크", "출발", "폰 출력", "80 상한"),
            "DynamicPeak-100 360x800@1.3x",
        )
        assertTrue(
            "3-digit 100 피크 must shrink all 4 HUD texts together: $widePeakSp < $initialSp",
            widePeakSp < initialSp,
        )

        val peakMin = SoundPeak.rangeKmh.first
        harness.state = harness.state.copy(
            preferences = harness.state.preferences.copy(peakSpeedKmh = peakMin),
        )
        composeRule.waitForIdle()
        val restoredSp = assertHudRowFontSizeParity(
            listOf("$peakMin 피크", "출발", "폰 출력", "80 상한"),
            "DynamicPeak-$peakMin 360x800@1.3x",
        )
        assertEquals(initialSp, restoredSp, 0.0f)
    }

    @Test
    @Config(qualifiers = "w280dp-h640dp-xhdpi")
    fun unifiedHudRowFontSizeMatchesInNarrowStackedLayout() {
        RuntimeEnvironment.setFontScale(1.3f)
        mountDashboard(matchedSimulationState(), 1.3f)
        val peakBounds = composeRule.onNodeWithTag("hud_peak").assertIsDisplayed().getUnclippedBoundsInRoot()
        val launchBounds = composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(
            "280dp viewport must stack plates above SIM chips: peak=$peakBounds vs launch=$launchBounds",
            peakBounds.bottom <= launchBounds.top,
        )
        assertHudRowFontSizeParity(
            listOf("60 피크", "80 상한"),
            "StackedPlates 280x640@1.3x",
        )
        assertHudRowFontSizeParity(
            listOf("출발", "폰 출력"),
            "StackedChips 280x640@1.3x",
        )
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi")
    fun cyberpunkFourHudStatesContrastAndAlignment() {
        RuntimeEnvironment.setFontScale(1f)
        captureDirectory = File("build/r06-v4-row-font-parity-captures")
        val harness = mountDashboard(matchedSimulationState(), 1f)
        val primary = CockpitNightOledColorScheme.primary

        fun relativeLuminance(argb: Int): Double {
            fun channel(c: Int): Double {
                val s = c / 255.0
                return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * channel(android.graphics.Color.red(argb)) +
                0.7152 * channel(android.graphics.Color.green(argb)) +
                0.0722 * channel(android.graphics.Color.blue(argb))
        }

        fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
            val l1 = relativeLuminance(fgArgb)
            val l2 = relativeLuminance(bgArgb)
            val hi = maxOf(l1, l2)
            val lo = minOf(l1, l2)
            return (hi + 0.05) / (lo + 0.05)
        }

        fun brightestInteriorBg(bitmap: Bitmap, x0: Int, x1: Int, yBands: List<IntRange>): Int {
            var worstArgb = android.graphics.Color.BLACK
            var worstLum = -1.0
            for (yBand in yBands) {
                for (y in yBand) {
                    for (x in x0..x1) {
                        val px = bitmap.getPixel(x, y)
                        val lum = relativeLuminance(px)
                        if (lum > worstLum) {
                            worstLum = lum
                            worstArgb = px
                        }
                    }
                }
            }
            assertTrue("Expected sampled HUD background pixels", worstLum >= 0.0)
            return worstArgb
        }

        fun assertCleanTouchApron(bitmap: Bitmap, sampleX: Int, touchTopPx: Int, topPx: Int, bottomPx: Int, touchBottomPx: Int, label: String) {
            for (y in touchTopPx until topPx) {
                val px = bitmap.getPixel(sampleX, y)
                assertTrue(
                    "$label top 4dp touch apron at y=$y must stay background, got #${Integer.toHexString(px)}",
                    android.graphics.Color.red(px) < 40 && android.graphics.Color.green(px) < 50 && android.graphics.Color.blue(px) < 60,
                )
            }
            for (y in (bottomPx + 1)..touchBottomPx) {
                val px = bitmap.getPixel(sampleX, y)
                assertTrue(
                    "$label bottom 4dp touch apron at y=$y must stay background, got #${Integer.toHexString(px)}",
                    android.graphics.Color.red(px) < 40 && android.graphics.Color.green(px) < 50 && android.graphics.Color.blue(px) < 60,
                )
            }
        }

        val initialFrame = composeRule.onNodeWithTag(CAPTURE_ROOT_TAG).captureToImage().asAndroidBitmap()
        assertSimHudInlineGeometry(412, 915, 1f, frame = initialFrame)

        val pxPerDp = initialFrame.width.toFloat() / 412f
        val peakRect = composeRule.onNodeWithTag("hud_peak").getUnclippedBoundsInRoot()
        val launchTouch = composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).getUnclippedBoundsInRoot()
        val phoneTouch = composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).getUnclippedBoundsInRoot()
        val launchRect = composeRule.onNodeWithTag("hud_launch_face", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val phoneRect = composeRule.onNodeWithTag("hud_phone_face", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val limitRect = composeRule.onNodeWithTag("hud_limit").getUnclippedBoundsInRoot()
        val topPx = (peakRect.top.value * pxPerDp).roundToInt()
        val bottomPx = (peakRect.bottom.value * pxPerDp).roundToInt() - 1
        val touchTopPx = (launchTouch.top.value * pxPerDp).roundToInt()
        val touchBottomPx = (launchTouch.bottom.value * pxPerDp).roundToInt() - 1
        val phoneSampleX = ((phoneRect.left.value + 14f) * pxPerDp).roundToInt()
        val launchSampleX = ((launchRect.left.value + 14f) * pxPerDp).roundToInt()
        val bgBands = listOf(
            ((peakRect.top.value + 5.5f) * pxPerDp).roundToInt()..((peakRect.top.value + 9.5f) * pxPerDp).roundToInt(),
            ((peakRect.bottom.value - 9.5f) * pxPerDp).roundToInt()..((peakRect.bottom.value - 5.5f) * pxPerDp).roundToInt(),
        )

        for (preset in CockpitAccentPreset.entries) {
            val accent = resolveCockpitAccent(preset).accent
            harness.state = harness.state.copy(
                allowPhoneSpeakerPreview = true,
                preferences = harness.state.preferences.copy(accentPreset = preset),
            )
            composeRule.waitForIdle()
            val presetFrame = composeRule.onNodeWithTag(CAPTURE_ROOT_TAG).captureToImage().asAndroidBitmap()
            assertEquals(
                "$preset launch idle rim must match preset accent",
                hudCyberRimColor(HudFaceStyle.CONTROL, accent, active = false).toArgb(),
                presetFrame.getPixel(launchSampleX, topPx),
            )
            assertEquals(
                "$preset phone ON rim must match preset accent",
                hudCyberRimColor(HudFaceStyle.CONTROL, accent, active = true).toArgb(),
                presetFrame.getPixel(phoneSampleX, topPx),
            )
            val checks = listOf(
                Triple("60 피크", ComposeColor(0xFFFFBD23).toArgb(), peakRect),
                Triple("출발", accent.toArgb(), launchRect),
                Triple("폰 출력", CockpitColors.TextPrimary.toArgb(), phoneRect),
                Triple("80 상한", ComposeColor(0xFFF4F8FF).toArgb(), limitRect),
            )
            for ((name, fg, rect) in checks) {
                val x0 = ((rect.left.value + 22f) * pxPerDp).roundToInt()
                val x1 = ((rect.right.value - 22f) * pxPerDp).roundToInt().coerceAtLeast(x0 + 2)
                val worstBg = brightestInteriorBg(presetFrame, x0, x1, bgBands)
                val ratio = contrastRatio(fg, worstBg)
                val minRatio = if (preset == CockpitAccentPreset.NEON_GREEN || name != "출발") 7.0 else 4.5
                assertTrue("$preset $name worst-case interior contrast must be >= $minRatio:1, got $ratio", ratio >= minRatio)
            }
        }

        harness.state = matchedSimulationState()
        composeRule.waitForIdle()
        val launchNode = composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON)
        val phoneNode = composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH)

        val phoneOnRim = initialFrame.getPixel(phoneSampleX, topPx)
        val launchIdleRim = initialFrame.getPixel(launchSampleX, topPx)
        phoneNode.performClick()
        composeRule.waitForIdle()
        val phoneOffFrame = capturePng("Sim-PhoneOff-412.png", 412, 915)
        val expectedPhoneOffRim = hudCyberRimColor(HudFaceStyle.CONTROL, MainInstruments.output, active = false).toArgb()
        assertEquals("Phone OFF top rim must match cool cyan-steel state", expectedPhoneOffRim, phoneOffFrame.getPixel(phoneSampleX, topPx))
        assertEquals("Phone OFF bottom rim must match cool cyan-steel state", expectedPhoneOffRim, phoneOffFrame.getPixel(phoneSampleX, bottomPx))
        assertTrue("Phone ON and OFF rims must be visually distinct", phoneOnRim != expectedPhoneOffRim)

        val ride = harness.state.telemetry
        harness.state = harness.state.copy(
            allowPhoneSpeakerPreview = true,
            telemetry = ride.copy(
                motionTelemetry = ride.motionTelemetry.copy(motionState = MotionState.TAKEOFF_ANTICIPATION),
            ),
        )
        composeRule.waitForIdle()
        val launchActiveFrame = capturePng("Sim-LaunchActive-412.png", 412, 915)
        val expectedLaunchActiveRim = hudCyberRimColor(HudFaceStyle.CONTROL, primary, active = true).toArgb()
        assertEquals("Launch active top rim must ignite in neon primary", expectedLaunchActiveRim, launchActiveFrame.getPixel(launchSampleX, topPx))
        assertEquals("Launch active bottom rim must ignite in neon primary", expectedLaunchActiveRim, launchActiveFrame.getPixel(launchSampleX, bottomPx))
        assertTrue("Launch idle and active rims must be visually distinct", launchIdleRim != expectedLaunchActiveRim)

        harness.state = matchedSimulationState()
        composeRule.waitForIdle()
        launchNode.performTouchInput { down(center) }
        composeRule.waitForIdle()
        val launchPressedFrame = composeRule.onNodeWithTag(CAPTURE_ROOT_TAG).captureToImage().asAndroidBitmap()
        val expectedLaunchPressedRim = hudCyberRimColor(HudFaceStyle.CONTROL, primary, active = false, pressed = true).toArgb()
        assertEquals("Launch pressed top rim must intensify", expectedLaunchPressedRim, launchPressedFrame.getPixel(launchSampleX, topPx))
        assertEquals("Launch pressed bottom rim must intensify", expectedLaunchPressedRim, launchPressedFrame.getPixel(launchSampleX, bottomPx))
        assertCleanTouchApron(launchPressedFrame, launchSampleX, touchTopPx, topPx, bottomPx, touchBottomPx, "launchPressed")
        launchNode.performTouchInput { cancel() }
        composeRule.waitForIdle()

        phoneNode.performTouchInput { down(center) }
        composeRule.waitForIdle()
        val phonePressedFrame = composeRule.onNodeWithTag(CAPTURE_ROOT_TAG).captureToImage().asAndroidBitmap()
        val expectedPhonePressedRim = hudCyberRimColor(HudFaceStyle.CONTROL, primary, active = true, pressed = true).toArgb()
        val phonePressedTop = phonePressedFrame.getPixel(phoneSampleX, topPx)
        val phonePressedBottom = phonePressedFrame.getPixel(phoneSampleX, bottomPx)
        assertTrue(
            "Phone pressed top rim must brighten over ON rim: pressed=#${Integer.toHexString(phonePressedTop)} vs on=#${Integer.toHexString(phoneOnRim)}",
            relativeLuminance(phonePressedTop) > relativeLuminance(phoneOnRim) + 0.08,
        )
        assertTrue(
            "Phone pressed bottom rim must brighten over ON rim: pressed=#${Integer.toHexString(phonePressedBottom)} vs on=#${Integer.toHexString(phoneOnRim)}",
            relativeLuminance(phonePressedBottom) > relativeLuminance(phoneOnRim) + 0.08,
        )
        assertTrue(
            "Phone pressed top rim must stay within ripple blend of pressed rim token",
            abs(android.graphics.Color.red(phonePressedTop) - android.graphics.Color.red(expectedPhonePressedRim)) <= 24 &&
                abs(android.graphics.Color.green(phonePressedTop) - android.graphics.Color.green(expectedPhonePressedRim)) <= 24 &&
                abs(android.graphics.Color.blue(phonePressedTop) - android.graphics.Color.blue(expectedPhonePressedRim)) <= 24,
        )
        assertCleanTouchApron(phonePressedFrame, phoneSampleX, touchTopPx, topPx, bottomPx, touchBottomPx, "phonePressed")
        phoneNode.performTouchInput { cancel() }
        composeRule.waitForIdle()

        composeRule.runOnIdle { assertTrue(harness.inputMode.requestInputMode(InputMode.Keyboard)) }
        phoneNode.performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()
        phoneNode.assertIsFocused()
        val phoneFocusFrame = composeRule.onNodeWithTag(CAPTURE_ROOT_TAG).captureToImage().asAndroidBitmap()
        assertEquals("Phone focus border top must align at 40dp face top", android.graphics.Color.WHITE, phoneFocusFrame.getPixel(phoneSampleX, topPx))
        assertEquals("Phone focus border bottom must align at 40dp face bottom", android.graphics.Color.WHITE, phoneFocusFrame.getPixel(phoneSampleX, bottomPx))
        assertCleanTouchApron(phoneFocusFrame, phoneSampleX, (phoneTouch.top.value * pxPerDp).roundToInt(), topPx, bottomPx, (phoneTouch.bottom.value * pxPerDp).roundToInt() - 1, "phoneFocus")
    }

    private fun verifySimHudInlineRow(widthDp: Int, heightDp: Int, scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        val harness = mountDashboard(matchedGpsState(), scale)
        val gpsRows = captureMainControlRowBoundsPx()
        val gpsDial = composeRule.onNodeWithTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS).fetchSemanticsNode().boundsInRoot
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
        assertHudRowFontSizeParity(
            listOf("60 피크", "80 상한"),
            "GPS ${widthDp}x${heightDp}@${scale}x",
        )

        harness.state = matchedSimulationState()
        composeRule.waitForIdle()
        assertEquals(
            "Four main control rows must stay fixed Y px on GPS -> SIM at ${widthDp}dp ${scale}x",
            gpsRows,
            captureMainControlRowBoundsPx(),
        )
        val simDial = composeRule.onNodeWithTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS).fetchSemanticsNode().boundsInRoot
        assertEquals("Dial width must stay unchanged between GPS and SIM", gpsDial.width, simDial.width, 0.5f)
        if (widthDp == 360) {
            assertEquals("Dial vertical center must stay fixed on 360dp GPS -> SIM", gpsDial.center.y, simDial.center.y, 0.5f)
        }
        val frame = composeRule.onNodeWithTag(CAPTURE_ROOT_TAG).captureToImage().asAndroidBitmap()
        assertSimHudInlineGeometry(widthDp, heightDp, scale, frame = frame)
    }

    private fun assertHudRowFontSizeParity(
        titles: List<String>,
        context: String,
        report: StringBuilder? = null,
    ): Float {
        assertTrue("Expected at least 2 HUD labels for parity check: $titles", titles.size >= 2)
        val sizes = titles.map { title ->
            val layouts = mutableListOf<TextLayoutResult>()
            composeRule.onNodeWithText(title, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
            val layout = layouts.single()
            assertEquals("$context $title must remain single line", 1, layout.lineCount)
            assertFalse(
                "$context $title must not overflow: size=${layout.size} mp=${layout.multiParagraph.width}x${layout.multiParagraph.height} " +
                    "ovW=${layout.didOverflowWidth} ovH=${layout.didOverflowHeight} fontSize=${layout.layoutInput.style.fontSize} " +
                    "constraints=${layout.layoutInput.constraints} lines=${layout.lineCount} end=${layout.getLineEnd(0, visibleEnd = true)}",
                layout.hasVisualOverflow,
            )
            assertFalse("$context $title must not overflow height", layout.didOverflowHeight)
            assertFalse("$context $title must not ellipsize", layout.isLineEllipsized(0))
            assertEquals("$context $title must show all characters", title.length, layout.getLineEnd(0, visibleEnd = true))
            val fontSize = layout.layoutInput.style.fontSize
            assertTrue("$context $title fontSize must be in sp, got $fontSize", fontSize.isSp)
            assertTrue(
                "$context $title fontSize must stay within ${HudTokens.minRowFontSize}..${HudTokens.maxRowFontSize}, got $fontSize",
                fontSize.value in HudTokens.minRowFontSize.value..HudTokens.maxRowFontSize.value,
            )
            title to fontSize.value
        }
        val expectedSp = sizes.first().second
        for ((title, actualSp) in sizes.drop(1)) {
            assertEquals(
                "$context $title fontSize (${actualSp}sp) must equal ${sizes.first().first} (${expectedSp}sp) with 0.0sp tolerance",
                expectedSp,
                actualSp,
                0.0f,
            )
        }
        report?.appendLine(
            "HUD-FONT-PARITY $context unified=${expectedSp}sp " +
                sizes.joinToString(", ") { "${it.first}=${it.second}sp" },
        )
        return expectedSp
    }

    private fun assertSimHudInlineGeometry(
        widthDp: Int,
        heightDp: Int,
        scale: Float,
        report: StringBuilder? = null,
        frame: Bitmap? = null,
    ) {
        val peakNode = composeRule.onNodeWithTag("hud_peak").assertIsDisplayed()
        val launchNode = composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).assertIsDisplayed()
        val phoneNode = composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertIsDisplayed()
        val limitNode = composeRule.onNodeWithTag("hud_limit").assertIsDisplayed()
        val launchFaceNode = composeRule.onNodeWithTag("hud_launch_face", useUnmergedTree = true).assertIsDisplayed()
        val phoneFaceNode = composeRule.onNodeWithTag("hud_phone_face", useUnmergedTree = true).assertIsDisplayed()

        val peak = peakNode.getUnclippedBoundsInRoot()
        val launch = launchNode.getUnclippedBoundsInRoot()
        val phone = phoneNode.getUnclippedBoundsInRoot()
        val limit = limitNode.getUnclippedBoundsInRoot()
        val launchFace = launchFaceNode.getUnclippedBoundsInRoot()
        val phoneFace = phoneFaceNode.getUnclippedBoundsInRoot()

        val peakCenterY = (peak.top + peak.bottom) / 2
        val launchCenterY = (launch.top + launch.bottom) / 2
        val phoneCenterY = (phone.top + phone.bottom) / 2
        val limitCenterY = (limit.top + limit.bottom) / 2

        val gapPeakLaunch = launch.left - peak.right
        val gapLaunchPhone = phone.left - launch.right
        val gapPhoneLimit = limit.left - phone.right

        report?.appendLine(
            "SIM-HUD ${widthDp}x${heightDp}@${scale}x " +
                "peak=[${peak.left.value}..${peak.right.value},top=${peak.top.value},bot=${peak.bottom.value},cy=${peakCenterY.value},h=${peak.height.value}] " +
                "launchTouch=[${launch.left.value}..${launch.right.value},top=${launch.top.value},bot=${launch.bottom.value},cy=${launchCenterY.value},h=${launch.height.value}] " +
                "launchFace=[${launchFace.left.value}..${launchFace.right.value},top=${launchFace.top.value},bot=${launchFace.bottom.value},h=${launchFace.height.value}] " +
                "phoneTouch=[${phone.left.value}..${phone.right.value},top=${phone.top.value},bot=${phone.bottom.value},cy=${phoneCenterY.value},h=${phone.height.value}] " +
                "phoneFace=[${phoneFace.left.value}..${phoneFace.right.value},top=${phoneFace.top.value},bot=${phoneFace.bottom.value},h=${phoneFace.height.value}] " +
                "limit=[${limit.left.value}..${limit.right.value},top=${limit.top.value},bot=${limit.bottom.value},cy=${limitCenterY.value},h=${limit.height.value}] " +
                "gaps=[${gapPeakLaunch.value},${gapLaunchPhone.value},${gapPhoneLimit.value}]",
        )

        assertTrue("peak and launch must share one horizontal row: $peak vs $launch", abs(peakCenterY.value - launchCenterY.value) <= 0.5f)
        assertTrue("launch and phone must share one horizontal row: $launch vs $phone", abs(launchCenterY.value - phoneCenterY.value) <= 0.5f)
        assertTrue("phone and limit must share one horizontal row: $phone vs $limit", abs(phoneCenterY.value - limitCenterY.value) <= 0.5f)
        assertTrue("peak and launch vertical spans must overlap", peak.top < launch.bottom && launch.top < peak.bottom)
        assertTrue("limit and phone vertical spans must overlap", limit.top < phone.bottom && phone.top < limit.bottom)

        val expectedGap = if (widthDp >= 412) 12.dp else 8.dp
        assertEquals(16.dp, peak.left)
        assertEquals(widthDp.dp - 16.dp, limit.right)
        assertTrue("peak.right ($peak) + $expectedGap <= launch.left ($launch)", peak.right + expectedGap <= launch.left)
        assertTrue("launch.right ($launch) + $expectedGap <= phone.left ($phone)", launch.right + expectedGap <= phone.left)
        assertTrue("phone.right ($phone) + $expectedGap <= limit.left ($limit)", phone.right + expectedGap <= limit.left)
        assertTrue("button gap must be >= 8dp, got $gapLaunchPhone", gapLaunchPhone >= 8.dp)

        assertEquals("launch touch target height must stay 48dp", CockpitSpacing.controlTargetMin, launch.height)
        assertEquals("phone touch target height must stay 48dp", CockpitSpacing.controlTargetMin, phone.height)
        assertTrue("launch touch target >= 48x48dp, got $launch", launch.height >= 48.dp && launch.width >= 48.dp)
        assertTrue("phone touch target height >= 48dp, got $phone", phone.height >= 48.dp && phone.width >= 94.dp)

        assertEquals("peak visual face height must be 40dp", HudTokens.plateHeight, peak.height)
        assertEquals("launch visual face height must be 40dp", HudTokens.plateHeight, launchFace.height)
        assertEquals("phone visual face height must be 40dp", HudTokens.plateHeight, phoneFace.height)
        assertEquals("limit visual face height must be 40dp", HudTokens.plateHeight, limit.height)
        assertEquals("launch face top must match peak top", peak.top, launchFace.top)
        assertEquals("phone face top must match peak top", peak.top, phoneFace.top)
        assertEquals("limit face top must match peak top", peak.top, limit.top)
        assertEquals("launch face bottom must match peak bottom", peak.bottom, launchFace.bottom)
        assertEquals("phone face bottom must match peak bottom", peak.bottom, phoneFace.bottom)
        assertEquals("limit face bottom must match peak bottom", peak.bottom, limit.bottom)
        assertEquals("launch face left must match touch container", launch.left, launchFace.left)
        assertEquals("launch face right must match touch container", launch.right, launchFace.right)
        assertEquals("phone face left must match touch container", phone.left, phoneFace.left)
        assertEquals("phone face right must match touch container", phone.right, phoneFace.right)
        assertEquals("launch face centered in 48dp touch container", 4.dp, launchFace.top - launch.top)
        assertEquals("phone face centered in 48dp touch container", 4.dp, phoneFace.top - phone.top)

        if (frame != null) {
            val pxPerDp = frame.width.toFloat() / widthDp
            val topPx = (peak.top.value * pxPerDp).roundToInt()
            val bottomPx = (peak.bottom.value * pxPerDp).roundToInt() - 1
            val touchTopPx = (launch.top.value * pxPerDp).roundToInt()
            val touchBottomPx = (launch.bottom.value * pxPerDp).roundToInt() - 1
            val accentPrimary = CockpitNightOledColorScheme.primary
            val faces = listOf(
                Triple("peak", peak, hudCyberRimColor(HudFaceStyle.PLATE, ComposeColor(0xFFFFBD23)).toArgb()),
                Triple("launchFace", launchFace, hudCyberRimColor(HudFaceStyle.CONTROL, accentPrimary, active = false).toArgb()),
                Triple("phoneFace", phoneFace, hudCyberRimColor(HudFaceStyle.CONTROL, accentPrimary, active = true).toArgb()),
                Triple("limit", limit, hudCyberRimColor(HudFaceStyle.PLATE, ComposeColor(0xFF36E0F6)).toArgb()),
            )
            for ((name, rect, expectedRim) in faces) {
                val sampleX = ((rect.left.value + 14f) * pxPerDp).roundToInt()
                assertEquals("$name top cyberpunk rim pixel must align at y=$topPx", expectedRim, frame.getPixel(sampleX, topPx))
                assertEquals("$name bottom cyberpunk rim pixel must align at y=$bottomPx", expectedRim, frame.getPixel(sampleX, bottomPx))
                if (name == "launchFace" || name == "phoneFace") {
                    for (y in touchTopPx until topPx) {
                        val px = frame.getPixel(sampleX, y)
                        assertTrue(
                            "$name top 4dp touch apron at y=$y must stay background, got #${Integer.toHexString(px)}",
                            px != expectedRim && android.graphics.Color.red(px) < 40 &&
                                android.graphics.Color.green(px) < 50 && android.graphics.Color.blue(px) < 60,
                        )
                    }
                    for (y in (bottomPx + 1)..touchBottomPx) {
                        val px = frame.getPixel(sampleX, y)
                        assertTrue(
                            "$name bottom 4dp touch apron at y=$y must stay background, got #${Integer.toHexString(px)}",
                            px != expectedRim && android.graphics.Color.red(px) < 40 &&
                                android.graphics.Color.green(px) < 50 && android.graphics.Color.blue(px) < 60,
                        )
                    }
                }
            }
        }

        val chipsCenterX = (launch.left + phone.right) / 2
        assertTrue(
            "SIM buttons must stay centered in ${widthDp}dp viewport: center=$chipsCenterX",
            abs(chipsCenterX.value - widthDp / 2f) <= 0.5f,
        )
        assertTrue(
            "Left and right plate-to-button gaps must be symmetric: $gapPeakLaunch vs $gapPhoneLimit",
            abs(gapPeakLaunch.value - gapPhoneLimit.value) <= 0.5f,
        )

        val hint = composeRule.onNodeWithTag(DashboardTestTags.IGNITION_STOP_HINT_PILL, useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Stop hint $hint must clear inline HUD row",
            hint.bottom + 10.dp <= minOf(peak.top, launch.top, phone.top, limit.top),
        )
        val rail = composeRule.onNodeWithTag("${DashboardTestTags.THROTTLE_VERTICAL_METER}_rail", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue("Plates $peak must clear throttle rail $rail", peak.top >= rail.bottom + 8.dp)

        assertHudRowFontSizeParity(
            listOf("60 피크", "출발", "폰 출력", "80 상한"),
            "SIM ${widthDp}x${heightDp}@${scale}x",
            report,
        )
        val stopHintLayouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("중앙 터치 시 정지", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(stopHintLayouts)) }
        val stopHintText = stopHintLayouts.single()
        assertEquals("중앙 터치 시 정지 must remain single line", 1, stopHintText.lineCount)
        assertFalse("중앙 터치 시 정지 must not overflow", stopHintText.hasVisualOverflow)
        assertFalse("중앙 터치 시 정지 must not ellipsize", stopHintText.isLineEllipsized(0))
        assertEquals("중앙 터치 시 정지 must show all characters", "중앙 터치 시 정지".length, stopHintText.getLineEnd(0, visibleEnd = true))
    }

    private fun checkLabelFit(width: Int, height: Int, scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        captureDirectory = File("build/r06-v4-row-font-parity-captures")
        val suffix = if (scale == 1f) "$width" else "$width-${(scale * 100).roundToInt()}"
        val harness = mountDashboard(matchedGpsState(), scale)
        val rows = captureMainControlRowBoundsPx()
        val failures = mutableListOf<String>()
        val report = StringBuilder()
        fun inspect(screen: String, popup: Bitmap? = null): Bitmap {
            val name = "$screen-$suffix.png"
            val frame = if (popup == null) {
                capturePng(name, width, height)
            } else {
                capturePngWithPopup(name, width, height, popup)
            }
            val cockpit = screen.startsWith("Main-")
            if (cockpit && popup == null) {
                val bounds = captureMainControlRowBoundsPx()
                assertEquals(screen, rows, bounds)
                report.appendLine("$screen $bounds")
            }
            val texts = composeRule.onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true,
            )
            val labels = texts.fetchSemanticsNodes().indices.map { index ->
                val layouts = mutableListOf<TextLayoutResult>()
                texts[index].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
                val layout = layouts.single()
                val input = layout.layoutInput
                val label = input.text.text
                val fitted = if (!cockpit && layout.didOverflowWidth && layout.multiParagraph.width > layout.size.width) {
                    measurer.measure(
                        input.text, style = input.style, constraints = Constraints.fixed(layout.size.width, layout.size.height),
                        overflow = input.overflow, softWrap = input.softWrap, maxLines = input.maxLines, density = input.density,
                    )
                } else layout
                val info = "$screen $label ${layout.size} fontSize=${input.style.fontSize} scale=${input.density.fontScale} " +
                    "lines=${layout.lineCount} overflow=${fitted.hasVisualOverflow}"
                report.appendLine(info)
                val single = cockpit || input.maxLines == 1 ||
                    label in setOf("설정", "닫기", "사운드 엔진 v2", "오디오 · 컬러", "킥보드 · BLE", "핸들바 리모컨") ||
                    label.startsWith("시동음 ") || label.startsWith("삼성 오디오 라우팅")
                val completeLine = layout.lineCount == 1 && fitted.lineCount == 1 && !layout.isLineEllipsized(0) &&
                    layout.getLineEnd(0, visibleEnd = true) == label.length &&
                    layout.getLineRight(0) - layout.getLineLeft(0) <= layout.size.width
                if (input.density.fontScale != scale || fitted.hasVisualOverflow ||
                    layout.didOverflowHeight || (single && !completeLine)) {
                    failures += info
                }
                label
            }
            assertTrue("$screen missing text", labels.isNotEmpty())
            if (screen == "Main-GPS") {
                assertHudRowFontSizeParity(
                    listOf("60 피크", "80 상한"),
                    "GPS ${width}x${height}@${scale}x",
                    report,
                )
            }
            if (screen == "Main-Stale") assertTrue("GPS 신호 끊김" in labels)
            if (screen == "Settings-Profile") assertTrue(labels.any { it.endsWith("헬멧·이어폰") })
            if (screen == "Main-ModeMenu") assertTrue(labels.containsAll(listOf("GPS", "SIM", "시뮬레이터")))
            if (screen == "Main-Sim") {
                assertTrue(labels.containsAll(listOf("폰 출력", "출발", "중앙 터치 시 정지")))
                assertSimHudInlineGeometry(width, height, scale, report, frame)
            }
            if (screen == "Main-PresetMenu") assertTrue(labels.containsAll(ExhaustPreset.entries.map { it.toKoreanTitle() }))
            return frame
        }
        val gps = inspect("Main-GPS")
        composeRule.onNodeWithTag(MODE_SELECTOR).performClick()
        inspect("Main-ModeMenu", gps)
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).performClick()
        composeRule.onNodeWithTag(PRESET_SELECTOR).performClick()
        inspect("Main-PresetMenu", gps)
        composeRule.onNodeWithTag(DashboardTestTags.presetCardTag(ExhaustPreset.SF_EV_TURBINE)).performClick()
        composeRule.onNodeWithTag(PRESET_MENU).assertDoesNotExist()
        harness.state = matchedSimulationState()
        inspect("Main-Sim")
        harness.state = matchedGpsState()
        composeRule.onNodeWithTag(PRESET_SELECTOR).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.presetCardTag(ExhaustPreset.SF_HYPER_ION)).performClick()
        inspect("Main-LongPreset")
        val ride = harness.state.telemetry
        harness.state = harness.state.copy(telemetry = ride.copy(
            motionTelemetry = ride.motionTelemetry.copy(isStale = true, motionState = MotionState.STALE_FALLBACK),
        ))
        inspect("Main-Stale")
        harness.state = matchedSimulationState()
        composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON).performClick()
        inspect("Main-Standby")
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        inspect("Settings-Sound")
        harness.state = harness.state.copy(
            preferences = harness.state.preferences.copy(speakerProfile = SpeakerProfile.HEADPHONES_HELMET),
        )
        inspect("Settings-Profile")
        composeRule.onNodeWithTag(R05_RIDE_TAB).performClick()
        inspect("Settings-Ride")
        File(captureDirectory, "layout-$suffix.txt").writeText(report.toString())
        assertTrue("$suffix:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
    fun capturesMainAndSettingsTabsAt360dpLargeFont() {
        captureFullR06Suite(
            suffix = "360",
            expectedWidthDp = 360,
            expectedHeightDp = 640,
            fontScale = 1.3f,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun capturesMainAndSettingsTabsAt360dpTallLargeFont() {
        captureFullR06Suite(
            suffix = "360-tall",
            expectedWidthDp = 360,
            expectedHeightDp = 800,
            fontScale = 1.3f,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
    fun capturesMainAndSettingsTabsAt412dp() {
        captureFullR06Suite(
            suffix = "412",
            expectedWidthDp = 412,
            expectedHeightDp = 915,
            fontScale = 1.0f,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
    fun mainModeMenuSelectionSwitchesModesAndKeepsFourControlRowsFixedY() {
        val harness = mountDashboard(matchedGpsState(), fontScale = 1.0f)

        composeRule.onNodeWithTag(MODE_SELECTOR)
            .assertIsDisplayed()
            .assertTextContains("GPS 실주행")
        composeRule.onNodeWithTag(MODE_MENU).assertDoesNotExist()
        composeRule.onNodeWithTag(SIMULATOR_SPEED_RING).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
        val gpsRowBounds = captureMainControlRowBoundsPx()

        composeRule.onNodeWithTag(MODE_SELECTOR).performClick()
        composeRule.onNodeWithTag(MODE_MENU).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON)
            .assertIsDisplayed()
            .assertIsSelected()
            .assertTextContains("GPS 실주행")
            .assertTextContains("GPS")
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON)
            .assertIsDisplayed()
            .assertIsNotSelected()
            .assertTextContains("시뮬레이터")
            .assertTextContains("SIM")
            .performClick()

        assertEquals(listOf(RideMode.SIMULATOR), harness.selectedModes)
        assertEquals(RideMode.SIMULATOR, harness.state.selectedMode)
        composeRule.onNodeWithTag(MODE_MENU).assertDoesNotExist()
        composeRule.onNodeWithTag(MODE_SELECTOR)
            .assertIsDisplayed()
            .assertTextContains("시뮬레이터")
        composeRule.onNodeWithTag(SIMULATOR_SPEED_RING).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertIsDisplayed()

        val simRowBounds = captureMainControlRowBoundsPx()
        assertEquals(
            "Four main control rows must stay at identical Y px when switching GPS -> SIM",
            gpsRowBounds,
            simRowBounds,
        )

        composeRule.onNodeWithTag(MODE_SELECTOR).performClick()
        composeRule.onNodeWithTag(MODE_MENU).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON).assertIsSelected()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON)
            .assertIsNotSelected()
            .performClick()

        assertEquals(listOf(RideMode.SIMULATOR, RideMode.GPS_RIDE), harness.selectedModes)
        assertEquals(RideMode.GPS_RIDE, harness.state.selectedMode)
        composeRule.onNodeWithTag(MODE_MENU).assertDoesNotExist()
        composeRule.onNodeWithTag(MODE_SELECTOR)
            .assertIsDisplayed()
            .assertTextContains("GPS 실주행")
        composeRule.onNodeWithTag(SIMULATOR_SPEED_RING).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
        assertEquals(
            "Four main control rows must stay at identical Y px when switching SIM -> GPS",
            gpsRowBounds,
            captureMainControlRowBoundsPx(),
        )

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag(R05_RIDE_TAB).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
    }

    @Test
    fun settingsTabsSwitchBetweenSoundAndRideBle() {
        val harness = mountDashboard(matchedSimulationState(), fontScale = 1.0f)

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON)
            .assertIsDisplayed()
            .performClick()

        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed()
        composeRule.onNodeWithTag(R05_SOUND_TAB).assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag(R05_RIDE_TAB).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()
        composeRule.onNodeWithTag(R05_BOOST).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(ShiftFeelMode.SPORTY))
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_PANEL_TOGGLE).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_CSC_SWITCH).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.HANDLEBAR_REMOTE_SELECTOR).assertDoesNotExist()

        composeRule.onNodeWithTag(R05_RIDE_TAB).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(R05_BOOST).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()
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
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()

        composeRule.onNodeWithTag(R05_SOUND_TAB).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(R05_BOOST).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_CSC_SWITCH).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()

        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(R05_SOUND_TAB).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD).assertDoesNotExist()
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
        composeRule.onNodeWithTag(R05_BOOST).performScrollTo().assertTextContains("3.5×")
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_SLIDER)
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed().performClick()
        assertNoBoostExposedOnMain()
        assertEquals(3.5f, harness.state.activeOutputBoostMultiplier, 0.001f)
    }

    @Test
    fun simulatorRemovesQuickControlsWhileKeepingMainRingChipsAndRideTabTunnel() {
        val harness = mountDashboard(matchedSimulationState(), fontScale = 1.0f)

        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_PANEL_TOGGLE).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON).assertDoesNotExist()
        assertQuickSpeedButtonsRemoved()

        composeRule.onNodeWithTag(SIMULATOR_SPEED_RING)
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(42f)) }
        assertTrue(
            "Expected simulator_speed_ring SetProgress near 42 km/h, got ${harness.simulatorSpeeds}",
            harness.simulatorSpeeds.any { it in 41.5f..42.5f },
        )
        assertEquals(42f, harness.state.telemetry.simulatorTargetKmh, 0.01f)

        val takeoffNode = composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON)
            .assertIsDisplayed()
            .assertTextContains("출발")
            .assertContentDescriptionEquals("출발 펀치")
        val takeoffBounds = takeoffNode.getUnclippedBoundsInRoot()
        assertTrue("Takeoff chip hit height must be >= 48dp, got $takeoffBounds", takeoffBounds.height >= 48.dp)
        takeoffNode.performClick()
        assertEquals(1, harness.takeoffPulses)

        val previewNode = composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH)
            .assertIsDisplayed()
            .assertTextContains("폰 출력")
            .assertContentDescriptionEquals("폰 스피커로 실내 미리듣기")
            .assertIsOn()
        val previewBounds = previewNode.getUnclippedBoundsInRoot()
        assertTrue("Phone preview chip hit height must be >= 48dp, got $previewBounds", previewBounds.height >= 48.dp)
        previewNode.performClick()
            .assertIsOff()
            .assertTextContains("폰 출력")
            .assertContentDescriptionEquals("폰 스피커로 실내 미리듣기")
        assertEquals(listOf(false), harness.phonePreviewToggles)

        composeRule.onNodeWithText("${SoundPeak.DEFAULT_KMH} 피크").assertIsDisplayed()

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_PANEL_TOGGLE).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON).assertDoesNotExist()
        assertQuickSpeedButtonsRemoved()

        composeRule.onNodeWithTag(R05_RIDE_TAB).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER).assertDoesNotExist()

        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTextContains("터널 테스트")
            .performClick()
            .assertTextContains("터널 끊김 해제")
        assertEquals(listOf(true), harness.tunnelToggles)

        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON)
            .performScrollTo()
            .performClick()
            .assertTextContains("터널 테스트")
        assertEquals(listOf(true, false), harness.tunnelToggles)

        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed().performClick()
        composeRule.onNodeWithText("${SoundPeak.DEFAULT_KMH} 피크").assertIsDisplayed()
    }

    @Test
    fun soundTabShiftFeelThreeStepsSyncWithActionsAndMainControlsStayWired() {
        val harness = mountDashboard(
            matchedSimulationState(shiftFeelMode = ShiftFeelMode.SPORTY),
            fontScale = 1.0f,
        )

        ShiftFeelMode.entries.forEach { mode ->
            composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(mode)).assertDoesNotExist()
        }

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()

        val expectedLabels = mapOf(
            ShiftFeelMode.SOFT to "부드럽게",
            ShiftFeelMode.SPORTY to "스포티",
            ShiftFeelMode.HARD to "하드",
        )
        expectedLabels.forEach { (mode, label) ->
            val node = composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(mode))
                .performScrollTo()
                .assertIsDisplayed()
                .assertTextContains(label)
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue("Sound tab shift $mode hit height must be >= 48dp, got $bounds", bounds.height >= 48.dp)
        }
        composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(ShiftFeelMode.SPORTY)).assertIsSelected()

        for (mode in listOf(ShiftFeelMode.SOFT, ShiftFeelMode.HARD, ShiftFeelMode.SPORTY)) {
            composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(mode))
                .performScrollTo()
                .performClick()
                .assertIsSelected()
            assertEquals(mode, harness.state.preferences.shiftFeelMode)
        }
        assertEquals(
            listOf(ShiftFeelMode.SOFT, ShiftFeelMode.HARD, ShiftFeelMode.SPORTY),
            harness.shiftFeelChanges,
        )

        composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(ShiftFeelMode.HARD))
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag(R05_RIDE_TAB).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(ShiftFeelMode.HARD)).assertDoesNotExist()
        composeRule.onNodeWithTag(R05_SOUND_TAB).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(ShiftFeelMode.HARD))
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsSelected()

        composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(ShiftFeelMode.SOFT))
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed().performClick()
        ShiftFeelMode.entries.forEach { mode ->
            composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(mode)).assertDoesNotExist()
        }

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(ShiftFeelMode.SOFT))
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsSelected()
        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed().performClick()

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

    private fun captureFullR06Suite(
        suffix: String,
        expectedWidthDp: Int,
        expectedHeightDp: Int,
        fontScale: Float,
    ) {
        val harness = mountDashboard(matchedGpsState(), fontScale = fontScale)

        composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT)
            .assertIsDisplayed()
            .assertTextContains("58.7")
        composeRule.onNodeWithTag(DashboardTestTags.GEAR_READOUT)
            .assertIsDisplayed()
            .assertTextContains("G4")
        composeRule.onNodeWithTag(DashboardTestTags.RPM_READOUT)
            .assertIsDisplayed()
            .assertTextContains("2,567 RPM")
        composeRule.onNodeWithTag(DashboardTestTags.ROUTE_STATUS_CHIP)
            .assertIsDisplayed()
            .assertTextContains("외부 스피커 확인됨")
        composeRule.onNodeWithTag(MODE_SELECTOR)
            .assertIsDisplayed()
            .assertTextContains("GPS 실주행")
        composeRule.onNodeWithTag(PRESET_SELECTOR).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_SLIDER).assertDoesNotExist()
        composeRule.onNodeWithTag(R05_BOOST).assertDoesNotExist()
        composeRule.onNodeWithTag(SIMULATOR_SPEED_RING).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertDoesNotExist()
        ShiftFeelMode.entries.forEach { mode ->
            composeRule.onNodeWithTag(DashboardTestTags.shiftFeelTag(mode)).assertDoesNotExist()
        }
        val gpsRowBounds = captureMainControlRowBoundsPx()
        val dial = composeRule.onNodeWithTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS).fetchSemanticsNode().boundsInRoot
        if (expectedWidthDp == 412) {
            assertEquals(540f, dial.center.y, 0.5f)
            assertEquals(584f, dial.width, 0f)
        }
        checkMeterCaptions(expectedWidthDp, simulator = false)
        val gpsMainBitmap = capturePng("Main-GPS-$suffix.png", expectedWidthDp, expectedHeightDp)
        composeRule.onNodeWithTag(DashboardTestTags.MOTION_STATE_PILL).assertTextContains("주행 중")

        composeRule.onNodeWithTag(MODE_SELECTOR).performClick()
        composeRule.onNodeWithTag(MODE_MENU).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON)
            .assertIsDisplayed()
            .assertIsSelected()
            .assertTextContains("GPS 실주행")
            .assertTextContains("GPS")
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON)
            .assertIsDisplayed()
            .assertIsNotSelected()
            .assertTextContains("시뮬레이터")
            .assertTextContains("SIM")
        capturePngWithPopup(
            fileName = "Main-ModeMenu-$suffix.png",
            expectedWidthDp = expectedWidthDp,
            expectedHeightDp = expectedHeightDp,
            baselineBitmap = gpsMainBitmap,
        )
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).performClick()
        composeRule.onNodeWithTag(MODE_MENU).assertDoesNotExist()

        composeRule.onNodeWithTag(PRESET_SELECTOR).performClick()
        composeRule.onNodeWithTag(PRESET_MENU).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.presetCardTag(ExhaustPreset.SF_EV_TURBINE))
            .assertIsDisplayed()
            .assertIsSelected()
        capturePngWithPopup(
            fileName = "Main-PresetMenu-$suffix.png",
            expectedWidthDp = expectedWidthDp,
            expectedHeightDp = expectedHeightDp,
            baselineBitmap = gpsMainBitmap,
        )
        composeRule.onNodeWithTag(DashboardTestTags.presetCardTag(ExhaustPreset.SF_EV_TURBINE)).performClick()
        composeRule.onNodeWithTag(PRESET_MENU).assertDoesNotExist()

        harness.state = matchedSimulationState()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT)
            .assertIsDisplayed()
            .assertTextContains("58.7")
        composeRule.onNodeWithTag(DashboardTestTags.GEAR_READOUT)
            .assertIsDisplayed()
            .assertTextContains("G4")
        composeRule.onNodeWithTag(DashboardTestTags.RPM_READOUT)
            .assertIsDisplayed()
            .assertTextContains("2,567 RPM")
        composeRule.onNodeWithTag(MODE_SELECTOR)
            .assertIsDisplayed()
            .assertTextContains("시뮬레이터")
        composeRule.onNodeWithTag(DashboardTestTags.OUTPUT_BOOST_SLIDER).assertDoesNotExist()
        composeRule.onNodeWithTag(R05_BOOST).assertDoesNotExist()
        composeRule.onNodeWithTag(SIMULATOR_SPEED_RING).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH)
            .assertIsDisplayed()
            .assertIsOn()
        val simRowBounds = captureMainControlRowBoundsPx()
        assertEquals(
            "Four main control rows must keep identical Y px between GPS and SIM at $suffix",
            gpsRowBounds,
            simRowBounds,
        )
        composeRule.onNodeWithTag(DashboardTestTags.MOTION_STATE_PILL).assertTextContains("시뮬 중")
        checkMeterCaptions(expectedWidthDp, simulator = true)
        assertEquals(dial.width, composeRule.onNodeWithTag(SIMULATOR_SPEED_RING).fetchSemanticsNode().boundsInRoot.width, 0f)
        val simFrame = capturePng("Main-Sim-$suffix.png", expectedWidthDp, expectedHeightDp)
        if (expectedWidthDp == 412) {
            for (x in 578..601) {
                assertEquals("Continuous white cap tick at x=$x", 0xFFF4F8FF.toInt(), simFrame.getPixel(x, x + 117))
            }
        } else if (expectedHeightDp == 800) {
            val center = composeRule.onNodeWithTag(SIMULATOR_SPEED_RING).fetchSemanticsNode().boundsInRoot.center
            assertEquals(0xFFFFBD23.toInt(), simFrame.getPixel(center.x.roundToInt(), center.y.roundToInt() + 274))
        }
        composeRule.onNodeWithTag(SIMULATOR_SPEED_RING)
            .performSemanticsAction(SemanticsActions.RequestFocus)
            .assertIsFocused()
        capturePng("Sim-Focus-$suffix.png", expectedWidthDp, expectedHeightDp)

        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON)
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).assertIsDisplayed()
        composeRule.onNodeWithTag(R05_SOUND_TAB).assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag(R05_RIDE_TAB).assertIsDisplayed()
        composeRule.onNodeWithTag(R05_BOOST).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_CONTROLS_SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_SPEED_SLIDER).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag("audio_color_summary").assertIsDisplayed()
            .assertTextContains("주간").assertTextContains("일렉트릭 그린")
        val summaryBottom = composeRule.onNodeWithText("일렉트릭 그린", useUnmergedTree = true)
            .assertIsDisplayed().getUnclippedBoundsInRoot().bottom
        val footerTop = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD)
            .getUnclippedBoundsInRoot().top
        assertTrue("Collapsed accent must clear the fixed footer", summaryBottom + 12.dp <= footerTop)
        capturePng("Settings-Tab1-$suffix.png", expectedWidthDp, expectedHeightDp)
        val credit = composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD)
        val footer = credit.getUnclippedBoundsInRoot()
        composeRule.onNodeWithText("오디오 · 컬러").performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.taperChipTag(HighSpeedTaperMode.entries.last()))
            .performScrollTo().assertIsDisplayed()
        assertEquals(footer, credit.assertIsDisplayed().getUnclippedBoundsInRoot())
        capturePng("Sound-End-$suffix.png", expectedWidthDp, expectedHeightDp)

        composeRule.onNodeWithTag(R05_RIDE_TAB)
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag(R05_RIDE_TAB).assertIsSelected()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_GPS_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.MODE_SIMULATOR_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_CSC_SWITCH).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_CONNECTION_STATUS)
            .assertIsDisplayed()
            .assertTextContains("권한 거부됨")
        composeRule.onNodeWithTag(DashboardTestTags.BLE_PERMISSION_BANNER).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.BLE_PERMISSION_REQUEST_BUTTON)
            .assertIsDisplayed()
            .assertTextContains("권한 요청")
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON).assertExists()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD).assertIsDisplayed()
        capturePng("Settings-Tab2-$suffix.png", expectedWidthDp, expectedHeightDp)
        composeRule.onNodeWithText("고급 설정").performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.DRIVING_SAFETY_NOTICE_CARD).performScrollTo().assertIsDisplayed()
        assertEquals(footer, credit.assertIsDisplayed().getUnclippedBoundsInRoot())
        capturePng("Ride-End-$suffix.png", expectedWidthDp, expectedHeightDp)
        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT).assertDoesNotExist()
        composeRule.onNodeWithText("시동 ON").assertIsDisplayed()
        val status = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("대기 중 · OFF", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(status)) }
        assertFalse(status.single().hasVisualOverflow)
        assertEquals("대기 중 · OFF".length, status.single().getLineEnd(0, visibleEnd = true))
        assertEquals(gpsRowBounds, captureMainControlRowBoundsPx())
        capturePng("Sim-Standby-$suffix.png", expectedWidthDp, expectedHeightDp)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun hudTracksTheConfiguredPeakAndShowsTakeoffAndPhoneState() {
        val harness = mountDashboard(matchedSimulationState(), fontScale = 1.3f)
        val dial = composeRule.onNodeWithTag(SIMULATOR_SPEED_RING).fetchSemanticsNode().boundsInRoot
        val launch = composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON)
        val phone = composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH)
        val rows = captureMainControlRowBoundsPx()
        composeRule.runOnIdle { assertTrue(harness.inputMode.requestInputMode(InputMode.Keyboard)) }
        launch.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        launch.performKeyInput { keyDown(Key.Enter) }
        capturePng("Launch-Pressed.png", 360, 800)
        launch.performKeyInput { keyUp(Key.Enter) }
        assertEquals(1, harness.takeoffPulses)
        launch.performKeyInput { pressKey(Key.Tab) }
        phone.assertIsFocused().performKeyInput { keyDown(Key.Enter) }
        capturePng("Phone-Pressed.png", 360, 800)
        phone.performKeyInput { keyUp(Key.Enter) }.assertIsOff()
        val state = harness.state
        val motion = MotionStateEngine()
        motion.update(harness.speedSource.tick(0L))
        harness.state = state.copy(
            preferences = state.preferences.copy(peakSpeedKmh = 40),
            telemetry = state.telemetry.copy(
                motionTelemetry = motion.update(harness.speedSource.tick(200_000_000L)),
            ),
            routingState = verifiedExternalRoutingState(),
        )
        composeRule.onNodeWithText("40 피크").assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.ROUTE_STATUS_CHIP).assertTextContains("외부 스피커 확인됨")
        phone.assertIsOff().assertIsFocused()
        composeRule.onNodeWithTag(DashboardTestTags.MOTION_STATE_PILL).assertTextContains("출발 보정")
        assertEquals("출발 중", launch.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        capturePng("Phone-Focus.png", 360, 800)
        launch.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        val bitmap = capturePng("Sim-Takeoff-360-tall.png", 360, 800)
        val pixel = bitmap.getPixel(dial.center.x.roundToInt(), (dial.center.y - dial.width * 0.917f / 2).roundToInt())
        assertEquals("40 km/h must light the top contact", 0xFFFFBD23.toInt(), pixel)
        File(CAPTURE_OUTPUT_DIR, "hud-semantics.txt").writeText(composeRule.onNodeWithTag(CAPTURE_ROOT_TAG).printToString())
        for (ms in listOf(400, 600, 800, 1000)) {
            val telemetry = harness.state.telemetry.copy(motionTelemetry = motion.update(harness.speedSource.tick(ms * 1_000_000L)))
            harness.state = harness.state.copy(telemetry = telemetry)
        }
        assertEquals("대기", launch.assertIsFocused().fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        capturePng("Launch-Reset.png", 360, 800)
        assertEquals(rows, captureMainControlRowBoundsPx())
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).performClick()
        phone.assertIsOff()
        phone.performClick().assertIsOn()
        composeRule.onNodeWithTag(DashboardTestTags.ROUTE_STATUS_CHIP).assertTextContains("실내 미리듣기(폰 스피커)")
        assertEquals(listOf(false, true), harness.phonePreviewToggles)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun hudKeepsRowsFixedAcrossInterruptedIgnitionAndStaleTelemetry() {
        composeRule.mainClock.autoAdvance = false
        val gps = matchedGpsState()
        val harness = mountDashboard(gps, 1.3f)
        composeRule.mainClock.advanceTimeByFrame()
        val rows = captureMainControlRowBoundsPx()
        fun frame(name: String, millis: Long): Bitmap {
            composeRule.mainClock.advanceTimeBy(millis, ignoreFrameDuration = true)
            assertEquals(rows, captureMainControlRowBoundsPx())
            return capturePng("$name.png", 360, 800)
        }
        fun awaitText(tag: String, text: String) {
            composeRule.mainClock.advanceTimeUntil(timeoutMillis = 256) {
                composeRule.onAllNodes(hasTestTag(tag) and hasText(text)).fetchSemanticsNodes().size == 1
            }
        }
        for (reduced in listOf(false, true)) {
            val mode = if (reduced) "Reduced" else "Normal"
            composeRule.runOnUiThread {
                harness.reducedMotion = reduced
                harness.state = gps
            }
            awaitText(DashboardTestTags.MOTION_STATE_PILL, "주행 중")
            frame("$mode-Gps", 32)
            val ignition = composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            ignition.performClick()
            awaitText(DashboardTestTags.START_STOP_BUTTON, "시동 ON")
            frame("$mode-Off", 480)
            ignition.performClick()
            awaitText(DashboardTestTags.START_STOP_BUTTON, "터치 시 정지")
            frame("$mode-Startup", 100)
            composeRule.runOnUiThread { harness.actions.onSelectMode(RideMode.SIMULATOR) }
            frame("$mode-Interrupt", 16)
            composeRule.mainClock.advanceTimeUntil(timeoutMillis = 256) {
                composeRule.onAllNodes(hasTestTag(SIMULATOR_SPEED_RING))
                    .fetchSemanticsNodes().size == 1
            }
            val ring = composeRule.onNodeWithTag(SIMULATOR_SPEED_RING)
            fun target(kmh: Int, name: String, ms: Long, x: Int, y: Int) {
                ring.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(kmh.toFloat())) }
                composeRule.mainClock.advanceTimeUntil(timeoutMillis = 256) {
                    ring.fetchSemanticsNode().config[SemanticsProperties.StateDescription] == "$kmh km/h"
                }
                val rendered = frame("$mode-$name", ms)
                assertEquals("$mode $kmh km/h target dot", android.graphics.Color.WHITE, rendered.getPixel(x, y))
            }
            target(24, "Target", 96, 207, 387)
            target(68, "Settled", 640, 548, 513)
            assertEquals(68f, harness.state.telemetry.simulatorTargetKmh, 0f)
            composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).assertIsOff()
        }
        val stale = gps.telemetry.motionTelemetry.copy(isStale = true, motionState = MotionState.STALE_FALLBACK)
        composeRule.runOnUiThread { harness.state = gps.copy(telemetry = gps.telemetry.copy(motionTelemetry = stale)) }
        awaitText(DashboardTestTags.MOTION_STATE_PILL, "GPS 신호 끊김")
        frame("Gps-Stale", 32)
        composeRule.onNodeWithTag(DashboardTestTags.MOTION_STATE_PILL).assertTextContains("GPS 신호 끊김")
        composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).assertDoesNotExist()
        composeRule.mainClock.autoAdvance = true
    }

    private fun checkMeterCaptions(widthDp: Int, simulator: Boolean) {
        val peak = composeRule.onNodeWithText("60 피크").assertIsDisplayed()
        val limit = composeRule.onNodeWithText("80 상한").assertIsDisplayed()
        val left = composeRule.onNodeWithTag("hud_peak").assertIsDisplayed().getUnclippedBoundsInRoot()
        val right = composeRule.onNodeWithTag("hud_limit").assertIsDisplayed().getUnclippedBoundsInRoot()
        val margin = if (!simulator && widthDp == 412) 17.dp else 16.dp
        assertEquals(margin, left.left)
        assertEquals(widthDp.dp - margin, right.right)
        if (!simulator) {
            assertEquals(if (widthDp == 412) 96.dp else 90.dp, left.width)
            assertEquals(left.width, right.width)
            assertEquals(40.dp, left.height)
        }
        assertEquals(left.top, right.top)
        assertEquals(left.bottom, right.bottom)
        assertTrue(peak.getUnclippedBoundsInRoot().left >= left.left + 8.dp)
        assertTrue(limit.getUnclippedBoundsInRoot().right <= right.right - 4.dp)
        val expectedFontSize = assertHudRowFontSizeParity(
            if (simulator) listOf("60 피크", "출발", "폰 출력", "80 상한") else listOf("60 피크", "80 상한"),
            "${if (simulator) "SIM" else "GPS"} ${widthDp}dp",
        )
        assertTrue("Unified HUD fontSize must stay legible >= 10sp, got $expectedFontSize", expectedFontSize >= 10f)
        val rail = composeRule.onNodeWithTag("${DashboardTestTags.THROTTLE_VERTICAL_METER}_rail", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue("Caption $left intrudes on throttle $rail", left.top >= rail.bottom + 8.dp)
        if (simulator) {
            val launch = composeRule.onNodeWithTag(DashboardTestTags.SIMULATOR_TAKEOFF_BUTTON).getUnclippedBoundsInRoot()
            val phone = composeRule.onNodeWithTag(DashboardTestTags.PHONE_SPEAKER_PREVIEW_SWITCH).getUnclippedBoundsInRoot()
            val minGap = if (widthDp >= 412) 12.dp else 8.dp
            val minLaunchWidth = if (widthDp >= 412) 60.dp else 56.dp
            val minPhoneWidth = if (widthDp >= 412) 104.dp else 96.dp
            assertTrue(launch.height >= 48.dp && launch.width >= minLaunchWidth && phone.height >= 48.dp && phone.width >= minPhoneWidth)
            assertTrue(launch.right + minGap <= phone.left)
            val hint = composeRule.onNodeWithTag(DashboardTestTags.IGNITION_STOP_HINT_PILL, useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            assertTrue("Stop $hint vs plates $left and keys $launch", hint.bottom + 10.dp <= minOf(left.top, launch.top))
            assertTrue(abs(((left.top + left.bottom) / 2).value - ((launch.top + launch.bottom) / 2).value) <= 0.5f)
            assertTrue(left.right + minGap <= launch.left && phone.right + minGap <= right.left)
            val stopHint = mutableListOf<TextLayoutResult>()
            composeRule.onNodeWithText("중앙 터치 시 정지", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(stopHint)) }
            assertFalse("중앙 터치 시 정지", stopHint.single().hasVisualOverflow)
            assertEquals("중앙 터치 시 정지".length, stopHint.single().getLineEnd(0, visibleEnd = true))
        }
    }

    private fun assertQuickSpeedButtonsRemoved() {
        for (speed in listOf(0, 25, SoundPeak.DEFAULT_KMH, SoundPeak.CAP_KMH)) {
            composeRule.onNode(hasText(speed.toString(), substring = false), useUnmergedTree = true)
                .assertDoesNotExist()
            composeRule.onNode(hasContentDescription("$speed km/h", substring = false))
                .assertDoesNotExist()
        }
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
        composeRule.onNodeWithTag(PRESET_SELECTOR).assertIsDisplayed()
        composeRule.onNodeWithTag(MODE_SELECTOR).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.VOLUME_SLIDER).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.MUTE_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH).assertIsDisplayed()
    }

    private data class VerticalBoundsPx(val top: Int, val bottom: Int)

    private fun captureMainControlRowBoundsPx(): Map<String, VerticalBoundsPx> {
        composeRule.waitForIdle()
        val bounds = MAIN_CONTROL_ROW_TAGS.associateWith { tag ->
            val rect = composeRule.onNodeWithTag(tag)
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
            VerticalBoundsPx(rect.top.roundToInt(), rect.bottom.roundToInt())
        }
        val orderedTops = MAIN_CONTROL_ROW_TAGS.map { bounds.getValue(it).top }
        assertTrue(
            "Expected strictly increasing Y px for four main control rows, got $bounds",
            orderedTops.zipWithNext().all { (a, b) -> a < b },
        )
        return bounds
    }

    private fun mountDashboard(
        initialState: RiderDashboardUiState,
        fontScale: Float,
    ): DashboardTestHarness {
        val harness = DashboardTestHarness(initialState)
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            harness.inputMode = LocalInputModeManager.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = fontScale),
                LocalCockpitReducedMotionOverride provides harness.reducedMotion,
            ) {
                measurer = rememberTextMeasurer()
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
    ): Bitmap {
        composeRule.waitForIdle()
        val bitmap = composeRule.onNodeWithTag(CAPTURE_ROOT_TAG)
            .captureToImage()
            .asAndroidBitmap()
        writeVerifiedPng(bitmap, fileName, expectedWidthDp, expectedHeightDp)
        return bitmap
    }

    private fun capturePngWithPopup(
        fileName: String,
        expectedWidthDp: Int,
        expectedHeightDp: Int,
        baselineBitmap: Bitmap,
    ): Bitmap {
        composeRule.waitForIdle()
        val rootInteraction = composeRule.onNodeWithTag(CAPTURE_ROOT_TAG)
        val rootNode = rootInteraction.fetchSemanticsNode()
        val rootBitmap = rootInteraction.captureToImage().asAndroidBitmap()
        assertEquals(
            "$fileName root width px at xhdpi (2x)",
            expectedWidthDp * 2,
            rootBitmap.width,
        )
        assertEquals(
            "$fileName root height px at xhdpi (2x)",
            expectedHeightDp * 2,
            rootBitmap.height,
        )

        val popupInteraction = composeRule.onNode(isPopup()).assertIsDisplayed()
        val popupNode = popupInteraction.fetchSemanticsNode()
        val popupBitmap = popupInteraction.captureToImage().asAndroidBitmap()
        assertTrue(
            "$fileName popup must have positive dimensions, got ${popupBitmap.width}x${popupBitmap.height}",
            popupBitmap.width > 0 && popupBitmap.height > 0,
        )
        assertTrue(
            "$fileName popup must contain non-uniform rendered pixels",
            hasNonUniformPixels(popupBitmap),
        )

        val (rootOriginX, rootOriginY) = screenOriginPx(rootNode)
        val (popupOriginX, popupOriginY) = screenOriginPx(popupNode)
        val dx = popupOriginX - rootOriginX
        val dy = popupOriginY - rootOriginY
        assertTrue(
            "$fileName popup rect ($dx, $dy, ${popupBitmap.width}x${popupBitmap.height}) must intersect root ${rootBitmap.width}x${rootBitmap.height}",
            dx < rootBitmap.width &&
                dy < rootBitmap.height &&
                dx + popupBitmap.width > 0 &&
                dy + popupBitmap.height > 0,
        )

        val composited = rootBitmap.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(composited).drawBitmap(popupBitmap, dx.toFloat(), dy.toFloat(), null)
        assertTrue(
            "$fileName must contain rendered DropdownMenu popup pixels over baseline root",
            bitmapsDiffer(baselineBitmap, composited),
        )
        writeVerifiedPng(composited, fileName, expectedWidthDp, expectedHeightDp)
        return composited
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

    private fun writeVerifiedPng(
        bitmap: Bitmap,
        fileName: String,
        expectedWidthDp: Int,
        expectedHeightDp: Int,
    ) {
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
        val outFile = File(captureDirectory, fileName)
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

    private fun bitmapsDiffer(first: Bitmap, second: Bitmap): Boolean {
        if (first.width != second.width || first.height != second.height) return true
        val stepX = (first.width / 48).coerceAtLeast(1)
        val stepY = (first.height / 48).coerceAtLeast(1)
        var y = 0
        while (y < first.height) {
            var x = 0
            while (x < first.width) {
                if (first.getPixel(x, y) != second.getPixel(x, y)) return true
                x += stepX
            }
            y += stepY
        }
        return false
    }

    private fun verifiedExternalRoutingState(): AudioRoutingState = AudioRoutingState(
        availableExternalOutputs = listOf(
            AudioOutputDevice(
                id = 11,
                type = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                productName = "JBL Clip",
                isAllowedExternal = true,
            ),
        ),
        routedDeviceId = 11,
        routedDeviceType = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        routedDeviceName = "JBL Clip",
        verificationState = RouteVerificationState.VERIFIED_EXTERNAL,
    )

    private fun matchedGpsState(
        shiftFeelMode: ShiftFeelMode = ShiftFeelMode.SPORTY,
        outputBoostMultiplier: Float = OutputBoost.DEFAULT_MULTIPLIER,
    ): RiderDashboardUiState = matchedSimulationState(
        shiftFeelMode = shiftFeelMode,
        outputBoostMultiplier = outputBoostMultiplier,
    ).let { sim ->
        sim.copy(
            selectedMode = RideMode.GPS_RIDE,
            telemetry = sim.telemetry.copy(
                mode = RideMode.GPS_RIDE,
                motionTelemetry = sim.telemetry.motionTelemetry.copy(
                    sourceKind = SpeedSourceKind.GPS_IMU,
                ),
            ),
            routingState = verifiedExternalRoutingState(),
            serviceLifecycleState = ServiceLifecycleState.Running(RideMode.GPS_RIDE),
            gpsPermissionGranted = true,
            gpsPermissionDenied = false,
            allowPhoneSpeakerPreview = false,
        )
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

    private inner class DashboardTestHarness(initialState: RiderDashboardUiState) {
        lateinit var inputMode: InputModeManager
        var reducedMotion by mutableStateOf(true)
        var state by mutableStateOf(initialState)
        var ignitionToggles = 0
        var muteToggles = 0
        var takeoffPulses = 0
        val speedSource = SimulatorSpeedSource { 0L }
        var blePermissionRequests = 0
        val selectedModes = mutableListOf<RideMode>()
        val selectedPresets = mutableListOf<ExhaustPreset>()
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
                        motionTelemetry = if (nextRunning) state.telemetry.motionTelemetry else
                            MotionTelemetry.stopped(state.selectedMode.speedSourceKind()),
                        isMasterOutputEnabled = nextRunning && !state.telemetry.isUserMuted,
                    ),
                    serviceLifecycleState = if (nextRunning) {
                        ServiceLifecycleState.Running(state.selectedMode)
                    } else {
                        ServiceLifecycleState.Stopped
                    },
                )
            },
            onSelectMode = { mode ->
                selectedModes += mode
                state = state.copy(
                    selectedMode = mode,
                    telemetry = state.telemetry.copy(
                        mode = mode,
                        motionTelemetry = state.telemetry.motionTelemetry.copy(
                            sourceKind = if (mode == RideMode.SIMULATOR) {
                                SpeedSourceKind.SIMULATOR
                            } else {
                                SpeedSourceKind.GPS_IMU
                            },
                        ),
                    ),
                    routingState = if (mode == RideMode.GPS_RIDE) {
                        verifiedExternalRoutingState()
                    } else {
                        state.routingState
                    },
                    serviceLifecycleState = if (state.telemetry.isRunning) {
                        ServiceLifecycleState.Running(mode)
                    } else {
                        state.serviceLifecycleState
                    },
                    gpsPermissionGranted = if (mode == RideMode.GPS_RIDE) true else state.gpsPermissionGranted,
                )
            },
            onSelectPreset = { preset ->
                selectedPresets += preset
                state = state.copy(
                    preferences = state.preferences.copy(preset = preset),
                )
            },
            onSimulatorSpeedChange = { speed ->
                simulatorSpeeds += speed
                state = state.copy(
                    telemetry = state.telemetry.copy(simulatorTargetKmh = speed),
                )
            },
            onSimulatorTakeoffPulse = {
                takeoffPulses++
                speedSource.triggerTakeoffPulse()
            },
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
        private const val CAPTURE_OUTPUT_DIR = "build/r06-v3-impl-captures"
        private const val PRESET_SELECTOR = "preset_selector"
        private const val PRESET_MENU = "preset_menu"
        private const val MODE_SELECTOR = "mode_selector"
        private const val MODE_MENU = "mode_menu"
        private const val SIMULATOR_SPEED_RING = "simulator_speed_ring"
        private const val R05_SOUND_TAB = "r05_sound_tab"
        private const val R05_RIDE_TAB = "r05_ride_tab"
        private const val R05_BOOST = "r05_boost"
        private val MAIN_CONTROL_ROW_TAGS = listOf(
            PRESET_SELECTOR,
            MODE_SELECTOR,
            DashboardTestTags.VOLUME_MUTE_ROW,
            DashboardTestTags.IDLE_ENGINE_ROW,
        )
    }
}
