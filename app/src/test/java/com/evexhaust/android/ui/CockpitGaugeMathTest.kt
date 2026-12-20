package com.evexhaust.android.ui

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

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

    @Test
    fun radialTicksCoverFull250DegreeArcWithMajorMinorAndPeakZone() {
        val ticks = buildGaugeRadialTicks()
        assertTrue("Expected 16..25 ticks, got ${ticks.size}", ticks.size in 16..25)
        assertEquals(23, ticks.size)
        assertEquals(0f, ticks.first().progress, 1e-5f)
        assertEquals(GAUGE_START_ANGLE, ticks.first().angleDeg, 1e-4f)
        assertEquals(1f, ticks.last().progress, 1e-5f)
        assertEquals(GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE, ticks.last().angleDeg, 1e-4f)

        for (i in 1 until ticks.size) {
            assertTrue("Non-monotonic tick progress at $i", ticks[i].progress > ticks[i - 1].progress)
            assertTrue("Non-monotonic tick angle at $i", ticks[i].angleDeg > ticks[i - 1].angleDeg)
        }

        val peakAnchors = ticks.filter { it.isPeakAnchor }
        assertEquals(1, peakAnchors.size)
        assertEquals(GAUGE_PEAK_PROGRESS, peakAnchors.single().progress, 1e-5f)
        assertTrue(peakAnchors.single().isMajor)
        assertTrue(peakAnchors.single().isPeakZone)

        val peakZoneTicks = ticks.filter { it.isPeakZone }
        assertEquals(4, peakZoneTicks.size)
        assertTrue(ticks.any { !it.isMajor })
        assertTrue(ticks.any { it.isMajor && !it.isPeakZone })
    }

    @Test
    fun radialTickZoneClassificationSeparatesActivePeakAndInactive() {
        val ticks = buildGaugeRadialTicks()

        val atZero = ticks.map { classifyRadialTickZone(it, 0f) }
        assertEquals(0, atZero.count { it == GaugeTickZone.ACTIVE })
        assertEquals(4, atZero.count { it == GaugeTickZone.PEAK_ZONE })
        assertEquals(ticks.size - 4, atZero.count { it == GaugeTickZone.INACTIVE })

        val midProgress = cockpitPeakFeelProgress(40f)
        val atMid = ticks.map { it to classifyRadialTickZone(it, midProgress) }
        val activeMid = atMid.filter { it.second == GaugeTickZone.ACTIVE }
        assertTrue("Expected active ticks at 40 km/h", activeMid.size >= 10)
        assertTrue(activeMid.all { !it.first.isPeakZone && it.first.progress <= midProgress + 1e-4f })
        assertEquals(4, atMid.count { it.second == GaugeTickZone.PEAK_ZONE })

        val atCap = ticks.map { classifyRadialTickZone(it, 1f) }
        assertEquals(0, atCap.count { it == GaugeTickZone.INACTIVE })
        assertEquals(4, atCap.count { it == GaugeTickZone.PEAK_ZONE })
        assertEquals(ticks.size - 4, atCap.count { it == GaugeTickZone.ACTIVE })

        assertEquals(GaugeTickZone.INACTIVE, classifyRadialTickZone(ticks.first(), Float.NaN))
    }

    @Test
    fun turbineVanesStayStrictlyInsideAnnulusAndSanitizeRotation() {
        assertEquals(24, TURBINE_VANE_COUNT)
        assertEquals(15f, TURBINE_VANE_STEP_DEG, 1e-4f)
        assertEquals(0f, turbineVaneRotationOffsetDeg(0f, 0f), 1e-5f)
        assertEquals(0f, turbineVaneRotationOffsetDeg(-5f, -100f), 1e-5f)
        assertEquals(0f, turbineVaneRotationOffsetDeg(Float.NaN, Float.POSITIVE_INFINITY), 1e-5f)

        val runningOffset = turbineVaneRotationOffsetDeg(48f, 4200f)
        assertTrue("offset=$runningOffset", runningOffset >= 0f && runningOffset < TURBINE_VANE_STEP_DEG)

        val center = Offset(130f, 115f)
        val radius = 86f
        for (i in 0 until TURBINE_VANE_COUNT) {
            val angle = i * TURBINE_VANE_STEP_DEG + runningOffset
            val (outer, inner) = turbineVaneEndpoints(center, radius, angle)
            val outerDist = hypot(outer.x - center.x, outer.y - center.y)
            val innerDist = hypot(inner.x - center.x, inner.y - center.y)
            assertTrue("outerDist=$outerDist exceeds outer ring", outerDist < radius * TURBINE_OUTER_RING_RATIO)
            assertTrue("innerDist=$innerDist intrudes inner ring", innerDist > radius * TURBINE_INNER_RING_RATIO)
            assertTrue("vane $i must slant outward to inward", outerDist > innerDist)
        }
    }

    @Test
    fun turbineVaneHighlightingGrowsMonotonicallyWithSpeed() {
        fun countHighlighted(speed: Float): Int {
            val progress = cockpitPeakFeelProgress(speed)
            return (0 until TURBINE_VANE_COUNT).count { i ->
                turbineVaneIsHighlighted(i * TURBINE_VANE_STEP_DEG, progress)
            }
        }

        assertEquals(0, countHighlighted(0f))
        assertFalse(turbineVaneIsHighlighted(0f, Float.NaN))
        val c20 = countHighlighted(20f)
        val c40 = countHighlighted(40f)
        val c60 = countHighlighted(60f)
        val c80 = countHighlighted(80f)
        assertTrue("Expected growing highlight: $c20 <= $c40 <= $c60 <= $c80", c20 in 1..c40 && c40 <= c60 && c60 <= c80)
        assertTrue("Expected > half vanes lit at 80 km/h, got $c80", c80 >= 16)
    }

    private fun progressAt(speed: Float): Float {
        val progress = cockpitPeakFeelProgress(speed)
        assertTrue("speed=$speed: $progress", progress.isFinite() && progress in 0f..1f)
        return progress
    }
}
