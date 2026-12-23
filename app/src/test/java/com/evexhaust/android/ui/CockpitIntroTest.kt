package com.evexhaust.android.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.sp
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

class CockpitIntroTimingTest {
    @Test
    fun carbonAndBezelLeadFullSweepThenWordmarkHoldsAtRest() {
        assertTrue(COCKPIT_INTRO_DURATION_MS in 900..1100)
        val start = evaluateCockpitIntro(0f)
        assertEquals(0f, start.carbonAlpha)
        assertEquals(0f, start.bezelAlpha)
        val powerOn = evaluateCockpitIntro(0.18f)
        assertEquals(1f, powerOn.carbonAlpha)
        assertTrue(powerOn.bezelAlpha in 0.1f..0.9f)
        assertEquals(0f, powerOn.sweepFraction)
        assertEquals(0f, powerOn.lockIn)
        fun arc(t: Float) = evaluateIgnitionStartup(evaluateCockpitIntro(t).sweepFraction, 0f).arcProgress
        assertEquals(0f, arc(0f))
        assertEquals(1f, arc(0.515f), 0.001f)
        assertTrue(arc(0.7f) in 0.1f..0.9f)
        assertEquals(0f, arc(0.9f))
        assertEquals(1f, evaluateCockpitIntro(0.9f).lockIn)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class CockpitIntroTest {
    @get:Rule
    val compose = createComposeRule()

    private fun launch(reduced: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalCockpitReducedMotionOverride provides reduced) {
                CockpitIntro()
            }
        }
        compose.mainClock.advanceTimeBy(64L)
    }

    @Test
    fun finishesWithoutLeavingAnInputTarget() {
        launch()
        compose.mainClock.advanceTimeBy(450L)
        compose.onNodeWithTag("cockpit_intro").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(600L)
        compose.onNodeWithTag("cockpit_intro").assertDoesNotExist()
    }

    @Test
    fun tapDismissesBeforeSweep() {
        launch()
        compose.onNodeWithTag("cockpit_intro").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("cockpit_intro").assertDoesNotExist()
    }

    @Test
    fun reducedMotionOmitsOverlayEntirely() {
        launch(reduced = true)
        compose.onNodeWithTag("cockpit_intro").assertDoesNotExist()
        compose.onNodeWithTag(DashboardTestTags.INTRO_OMO_WATERMARK, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun introDisplaysBottomOmoWatermarkAndDismissesItWithIntro() {
        launch()
        compose.mainClock.advanceTimeBy(450L)

        val introBounds = compose.onNodeWithTag("cockpit_intro").assertIsDisplayed().getUnclippedBoundsInRoot()
        val watermark = compose.onNodeWithTag(DashboardTestTags.INTRO_OMO_WATERMARK, useUnmergedTree = true)
            .assertIsDisplayed()
        compose.onNode(
            hasText(OMO_INTRO_WATERMARK_TEXT) and hasAnyAncestor(hasTestTag(DashboardTestTags.INTRO_OMO_WATERMARK)),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        val watermarkBounds = watermark.getUnclippedBoundsInRoot()
        assertTrue(
            "Intro watermark should sit in lower half: intro=$introBounds watermark=$watermarkBounds",
            watermarkBounds.top > introBounds.top + (introBounds.height / 2f),
        )

        watermark.performTouchInput { click() }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("cockpit_intro").assertDoesNotExist()
        compose.onNodeWithTag(DashboardTestTags.INTRO_OMO_WATERMARK, useUnmergedTree = true).assertDoesNotExist()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ko-rKR-w360dp-h800dp-xhdpi")
class CockpitIntroWatermarkParityTest {
    @get:Rule
    val compose = createComposeRule()

    private fun renderIntroFrame(fontScale: Float, advanceMs: Long = 664L) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale),
                LocalCockpitReducedMotionOverride provides false,
            ) {
                EvExhaustTheme {
                    CockpitIntro()
                }
            }
        }
        compose.mainClock.advanceTimeBy(16L)
        compose.mainClock.advanceTimeBy(advanceMs)
    }

    private fun saveCaptureIfRequested(bitmap: Bitmap, fileName: String) {
        val raw = (System.getenv("OPENING_INTRO_CAPTURE_DIR") ?: System.getProperty("opening.intro.capture.dir"))
            ?.trim()
            .orEmpty()
        if (raw.isEmpty()) return
        val dir = File(raw).apply { mkdirs() }
        File(dir, fileName).outputStream().use { out ->
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
        }
    }

    private fun readWatermarkTextLayout(): TextLayoutResult {
        val textNode = compose.onNode(
            hasText(OMO_INTRO_WATERMARK_TEXT) and hasAnyAncestor(hasTestTag(DashboardTestTags.INTRO_OMO_WATERMARK)),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        textNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { result ->
            result(layouts)
        }
        assertEquals(1, layouts.size)
        return layouts.single()
    }

    @Test
    fun openingWatermarkMatchesVlChatCapsuleGeometryTypographyAndVisualBorderAt1x() {
        renderIntroFrame(fontScale = 1.0f)
        val watermark = compose.onNodeWithTag(DashboardTestTags.INTRO_OMO_WATERMARK, useUnmergedTree = true)
            .assertIsDisplayed()
        val innerBounds = watermark.fetchSemanticsNode().boundsInRoot
        assertEquals(36f, innerBounds.height, 1f)
        assertEquals(360f, innerBounds.center.x, 1f)
        assertEquals(1538f, innerBounds.bottom, 1f)

        val layout = readWatermarkTextLayout()
        assertEquals(1, layout.lineCount)
        assertFalse(layout.hasVisualOverflow)
        assertFalse(layout.isLineEllipsized(0))
        assertEquals(OMO_INTRO_WATERMARK_TEXT.length, layout.getLineEnd(0, visibleEnd = true))
        assertEquals(FontFamily.Monospace, layout.layoutInput.style.fontFamily)
        assertEquals(11.sp, layout.layoutInput.style.fontSize)
        assertEquals(16.sp, layout.layoutInput.style.lineHeight)
        assertEquals(0.12.em, layout.layoutInput.style.letterSpacing)

        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        assertEquals(720, bitmap.width)
        assertEquals(1600, bitmap.height)
        saveCaptureIfRequested(bitmap, "00-opening-intro-1.0x.png")

        val capsuleTopY = (innerBounds.top - 14f).toInt().coerceIn(0, bitmap.height - 1)
        val capsuleFillY = (innerBounds.top - 8f).toInt().coerceIn(0, bitmap.height - 1)
        val centerX = innerBounds.center.x.toInt()
        val outsidePx = bitmap.getPixel(32, capsuleFillY)
        val fillPx = bitmap.getPixel(centerX, capsuleFillY)
        val borderPx = bitmap.getPixel(centerX, capsuleTopY)

        assertTrue(
            "Capsule fill should lift navy blue channel over carbon background: fill=#${Integer.toHexString(fillPx)} outside=#${Integer.toHexString(outsidePx)}",
            AndroidColor.blue(fillPx) >= AndroidColor.blue(outsidePx) + 12 &&
                AndroidColor.blue(fillPx) > AndroidColor.red(fillPx) + 8,
        )
        assertTrue(
            "Capsule 1dp top border should show EV neon green lift over navy fill: border=#${Integer.toHexString(borderPx)} fill=#${Integer.toHexString(fillPx)}",
            AndroidColor.green(borderPx) >= AndroidColor.green(fillPx) + 18,
        )
    }

    @Test
    fun openingWatermarkStaysSingleLineWithinSideMarginsAt13x() {
        renderIntroFrame(fontScale = 1.3f)
        val watermark = compose.onNodeWithTag(DashboardTestTags.INTRO_OMO_WATERMARK, useUnmergedTree = true)
            .assertIsDisplayed()
        val innerBounds = watermark.fetchSemanticsNode().boundsInRoot
        assertEquals(360f, innerBounds.center.x, 1f)
        assertTrue("Capsule left edge must keep >=16dp side margin: $innerBounds", innerBounds.left - 26f >= 32f)
        assertTrue("Capsule right edge must keep >=16dp side margin: $innerBounds", innerBounds.right + 26f <= 688f)

        val layout = readWatermarkTextLayout()
        assertEquals(1, layout.lineCount)
        assertFalse(layout.hasVisualOverflow)
        assertFalse(layout.isLineEllipsized(0))
        assertEquals(OMO_INTRO_WATERMARK_TEXT.length, layout.getLineEnd(0, visibleEnd = true))

        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        assertEquals(720, bitmap.width)
        assertEquals(1600, bitmap.height)
        saveCaptureIfRequested(bitmap, "00-opening-intro-1.3x.png")
    }
}
