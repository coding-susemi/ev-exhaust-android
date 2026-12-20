package com.evexhaust.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CockpitGaugeMathTest {
    @Test
    fun negativeStoppedAndNonFiniteSpeedsLeaveTrackEmpty() {
        for (speed in floatArrayOf(-10f, -5f, 0f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertEquals("speed=$speed", 0f, progressAt(speed), 0f)
        }
    }

    @Test
    fun progressEasesIntoThePeakThenSoftensTowardTheCap() {
        // 0.95 * (1 - (2/3)^1.45) and 0.95 + 0.05 * (1 - (1/2)^1.5).
        assertEquals(0.4222949f, progressAt(20f), 1e-4f)
        assertEquals(0.92f, progressAt(55f), 0.01f)
        assertEquals(0.95f, progressAt(60f), 0.002f)
        assertEquals(0.9823223f, progressAt(70f), 1e-4f)
    }

    @Test
    fun finiteSpeedsAtOrAboveTheCapFillTheTrack() {
        for (speed in floatArrayOf(80f, 120f, 140f, Float.MAX_VALUE)) {
            assertEquals("speed=$speed", 1f, progressAt(speed), 0f)
        }
    }

    @Test
    fun progressNeverReversesAcrossThePeakOrBeyondTheCap() {
        var previous = progressAt(0f)
        for (step in 1..280) {
            val speed = step * 0.5f
            val current = progressAt(speed)
            assertTrue("speed=$speed: $previous -> $current", current >= previous)
            previous = current
        }
    }

    private fun progressAt(speed: Float): Float {
        val progress = cockpitPeakFeelProgress(speed)
        assertTrue("speed=$speed: $progress", progress.isFinite() && progress in 0f..1f)
        return progress
    }
}
