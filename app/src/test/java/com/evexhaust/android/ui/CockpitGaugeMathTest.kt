package com.evexhaust.android.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.VolumeMode
import com.evexhaust.android.storage.CockpitAccentPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
    fun animatedAndStaticMetersFollowPeakWithoutChangingSpeed() {
        val motion = CockpitMotionState(initialReducedMotion = false)
        val early = CockpitTelemetrySlice(speedKmh = 40f, peakSpeedKmh = 40, isRunning = true)
        motion.syncStatic(early)
        assertEquals(0.95f, motion.springProgress, 0f)
        val throttle = motion.throttleSpringLevel
        val audio = motion.audioSpringLevel
        val late = early.copy(peakSpeedKmh = 70)
        repeat(120) { motion.stepFrame(late, 1f, 1f / 60f) }
        assertTrue(motion.springProgress < 0.8f)
        assertTrue(motion.throttleSpringLevel < throttle)
        assertTrue(motion.audioSpringLevel < audio)
        val animated = motion.springProgress
        motion.syncStatic(late)
        assertEquals(animated, motion.springProgress, 0.001f)
    }

    @Test
    fun progressEasesIntoThePeakThenSoftensTowardTheCap() {
        assertEquals(0.4222949f, progressAt(20f), 1e-4f)
        assertEquals(0.92f, progressAt(55f), 0.01f)
        assertEquals(0.95f, progressAt(60f), 0.002f)
        val plateauMid = (SoundPeak.DEFAULT_KMH + SoundPeak.CAP_KMH) / 2f
        assertEquals(0.9823223f, progressAt(plateauMid), 1e-4f)
    }

    @Test
    fun finiteSpeedsAtOrAboveTheCapFillTheTrack() {
        for (speed in floatArrayOf(SoundPeak.CAP_KMH.toFloat(), 120f, 140f, Float.MAX_VALUE)) {
            assertEquals("speed=$speed", 1f, progressAt(speed), 0f)
        }
    }

    @Test
    fun responseCurvesShapeGaugeMetersAndMotionInOrderAtPeak100() {
        val g = cockpitPeakFeelProgress(30f, 100, SoundResponseCurve.GRADUAL)
        val b = cockpitPeakFeelProgress(30f, 100, SoundResponseCurve.BALANCED)
        val r = cockpitPeakFeelProgress(30f, 100, SoundResponseCurve.RESPONSIVE)
        assertTrue("expected $g < $b < $r", g < b && b < r)
        assertEquals(0.95f, cockpitPeakFeelProgress(100f, 100, SoundResponseCurve.GRADUAL), 1e-6f)
        assertEquals(1f, cockpitPeakFeelProgress(SoundPeak.CAP_KMH.toFloat(), 100, SoundResponseCurve.GRADUAL), 0f)

        val motion = CockpitMotionState(initialReducedMotion = false)
        val gradualSlice = CockpitTelemetrySlice(
            speedKmh = 30f,
            peakSpeedKmh = 100,
            soundResponseCurve = SoundResponseCurve.GRADUAL,
            isRunning = true,
        )
        motion.syncStatic(gradualSlice)
        val gradualProgress = motion.springProgress
        val gradualAudio = motion.audioSpringLevel
        val responsiveSlice = gradualSlice.copy(soundResponseCurve = SoundResponseCurve.RESPONSIVE)
        motion.syncStatic(responsiveSlice)
        assertTrue("gradual=$gradualProgress < responsive=${motion.springProgress}", gradualProgress < motion.springProgress)
        assertTrue("gradualAudio=$gradualAudio < responsiveAudio=${motion.audioSpringLevel}", gradualAudio < motion.audioSpringLevel)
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

    @Test
    fun gyroCounterRotationAndSecondaryColorAreDeterministicAcrossAccents() {
        assertEquals(0f, gyroCounterRotationDeg(0f, 0f), 1e-5f)
        assertEquals(0f, gyroCounterRotationDeg(Float.NaN, Float.NEGATIVE_INFINITY), 1e-5f)
        val rot = gyroCounterRotationDeg(52f, 3800f)
        assertTrue("rot=$rot", rot >= 0f && rot < 360f)
        assertEquals(rot, gyroCounterRotationDeg(52f, 3800f), 1e-5f)

        for (preset in CockpitAccentPreset.entries) {
            val accent = resolveCockpitAccent(preset).accent
            val secondary = resolveGyroSecondaryColor(accent)
            assertNotEquals("$preset secondary must contrast accent", accent, secondary)
            assertEquals(1f, secondary.alpha, 1e-4f)
        }
        assertEquals(Color(0xFF3BF5C8), resolveGyroSecondaryColor(Color(0xFF00E5FF)))
        assertEquals(Color(0xFF29D4FF), resolveGyroSecondaryColor(Color(0xFFBAFF30)))
    }

    @Test
    fun throttleAndAudioVerticalMetersTrackStateAndZeroOutWhenMuted() {
        assertEquals(0f, computeThrottleMeterLevel(45f, 0.7f, 3500f, isRunning = false), 0f)
        assertEquals(0f, computeThrottleMeterLevel(Float.NaN, Float.NaN, Float.NaN, isRunning = true), 0f)
        val idleThr = computeThrottleMeterLevel(0f, 0f, 650f, isRunning = true)
        val cruiseThr = computeThrottleMeterLevel(48f, 0.45f, 2800f, isRunning = true)
        val peakThr = computeThrottleMeterLevel(60f, 0.95f, 5200f, isRunning = true)
        assertTrue("idle=$idleThr cruise=$cruiseThr peak=$peakThr", idleThr > 0f && cruiseThr > idleThr && peakThr > cruiseThr)
        assertEquals(
            0f,
            computeThrottleMeterLevel(60f, 0.95f, 5200f, isRunning = true, throttleResponseEnabled = false),
            0f,
        )

        val motion = CockpitMotionState(initialReducedMotion = false)
        val activeSlice = CockpitTelemetrySlice(
            speedKmh = 45f,
            throttleLoad = 0.85f,
            currentRpm = 4200f,
            isRunning = true,
            throttleResponseEnabled = true,
        )
        motion.syncStatic(activeSlice)
        assertTrue(motion.throttleSpringLevel > 0.7f)
        assertTrue(motion.throttlePeakLevel > 0.7f)
        val offSlice = activeSlice.copy(throttleResponseEnabled = false)
        repeat(120) { motion.stepFrame(offSlice, 1f, 1f / 60f) }
        assertTrue("throttleSpringLevel must settle to 0 when OFF: ${motion.throttleSpringLevel}", motion.throttleSpringLevel < 0.01f)
        assertEquals(0f, motion.throttlePeakLevel, 0.01f)
        assertTrue("audioSpringLevel must remain active when throttle OFF: ${motion.audioSpringLevel}", motion.audioSpringLevel > 0.3f)

        assertEquals(0f, computeAudioOutputMeterLevel(0.8f, isRunning = false, isUserMuted = false, isSafetyMuted = false, speedKmh = 48f, isIdleEngineSoundAudible = false, volumeMode = VolumeMode.DAY), 0f)
        assertEquals(0f, computeAudioOutputMeterLevel(0.8f, isRunning = true, isUserMuted = true, isSafetyMuted = false, speedKmh = 48f, isIdleEngineSoundAudible = false, volumeMode = VolumeMode.DAY), 0f)
        assertEquals(0f, computeAudioOutputMeterLevel(0.8f, isRunning = true, isUserMuted = false, isSafetyMuted = true, speedKmh = 48f, isIdleEngineSoundAudible = false, volumeMode = VolumeMode.DAY), 0f)
        assertEquals(0f, computeAudioOutputMeterLevel(0.8f, isRunning = true, isUserMuted = false, isSafetyMuted = false, speedKmh = 0f, isIdleEngineSoundAudible = false, volumeMode = VolumeMode.DAY), 0f)
        assertEquals(0, activeVerticalMeterSegments(0f))
        assertEquals(0, activeVerticalMeterSegments(Float.NaN))

        val idleAudio = computeAudioOutputMeterLevel(0.8f, isRunning = true, isUserMuted = false, isSafetyMuted = false, speedKmh = 0f, isIdleEngineSoundAudible = true, volumeMode = VolumeMode.DAY)
        val driveDay = computeAudioOutputMeterLevel(0.8f, isRunning = true, isUserMuted = false, isSafetyMuted = false, speedKmh = 50f, isIdleEngineSoundAudible = false, volumeMode = VolumeMode.DAY)
        val driveNight = computeAudioOutputMeterLevel(0.8f, isRunning = true, isUserMuted = false, isSafetyMuted = false, speedKmh = 50f, isIdleEngineSoundAudible = false, volumeMode = VolumeMode.NIGHT)
        assertTrue("idleAudio=$idleAudio driveDay=$driveDay", idleAudio > 0.1f && driveDay > idleAudio)
        assertTrue("driveNight=$driveNight < driveDay=$driveDay", driveNight < driveDay)
        assertEquals(12, activeVerticalMeterSegments(idleAudio))
        assertEquals(24, activeVerticalMeterSegments(driveDay))
        assertEquals(1, activeVerticalMeterSegments(0.01f))
        assertEquals(32, activeVerticalMeterSegments(1f))
        assertEquals(32, activeVerticalMeterSegments(1.2f))
    }

    @Test
    fun measuredBezelRadiiFormConcentricNonOverlappingTracks() {
        assertTrue(BEZEL_INNER_CAVITY_RATIO in 0.40f..0.50f)
        assertTrue(BEZEL_INNER_CAVITY_RATIO < BEZEL_INNER_GYRO_INNER_RATIO)
        assertTrue(BEZEL_INNER_GYRO_INNER_RATIO < BEZEL_INNER_GYRO_MID_RATIO)
        assertTrue(BEZEL_INNER_GYRO_MID_RATIO < BEZEL_INNER_GYRO_OUTER_RATIO)
        assertEquals(BEZEL_INNER_GYRO_OUTER_RATIO, BEZEL_PRIMARY_RING_INNER_RATIO, 1e-4f)
        assertTrue(BEZEL_PRIMARY_RING_INNER_RATIO < BEZEL_PRIMARY_RING_OUTER_RATIO)
        assertEquals(BEZEL_PRIMARY_RING_OUTER_RATIO, BEZEL_SPEED_TRACK_INNER_RATIO, 1e-4f)
        assertTrue(BEZEL_SPEED_TRACK_INNER_RATIO < BEZEL_SPEED_TRACK_MID_RATIO)
        assertTrue(BEZEL_SPEED_TRACK_MID_RATIO < BEZEL_SPEED_TRACK_OUTER_RATIO)
        assertTrue(BEZEL_SPEED_TRACK_OUTER_RATIO < BEZEL_OUTER_RIM_RATIO)
        assertTrue(BEZEL_OUTER_RIM_RATIO < 1f)
        val gyroMidRelativeToBezel = BEZEL_SPEED_TRACK_MID_RATIO * GYRO_ORBIT_RING_RATIO
        assertTrue(
            "Gyro orbit ($gyroMidRelativeToBezel) must stay inside bezel inner gyro groove",
            gyroMidRelativeToBezel in BEZEL_INNER_GYRO_INNER_RATIO..BEZEL_INNER_GYRO_OUTER_RATIO,
        )
    }

    private fun progressAt(speed: Float): Float {
        val progress = cockpitPeakFeelProgress(speed)
        assertTrue("speed=$speed: $progress", progress.isFinite() && progress in 0f..1f)
        return progress
    }
}
