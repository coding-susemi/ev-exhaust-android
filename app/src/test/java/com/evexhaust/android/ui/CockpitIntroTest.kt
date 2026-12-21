package com.evexhaust.android.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.height
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
