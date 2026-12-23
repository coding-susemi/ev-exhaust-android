package com.evexhaust.android.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.avas.core.telemetry.MotionState
import com.evexhaust.android.session.RideUiTelemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class CockpitMotionMathTest {

    @Test
    fun ignitionStartupCeremonySweepsZeroToFullToLiveWithExpandingPulseWave() {
        val liveTarget = 0.62f
        val start = evaluateIgnitionStartup(0f, liveTarget)
        val midRise = evaluateIgnitionStartup(0.23f, liveTarget)
        val peak = evaluateIgnitionStartup(0.46f, liveTarget)
        val midSettle = evaluateIgnitionStartup(0.73f, liveTarget)
        val end = evaluateIgnitionStartup(1f, liveTarget)

        assertEquals(0f, start.arcProgress, 1e-4f)
        assertTrue("midRise should accelerate past half: ${midRise.arcProgress}", midRise.arcProgress > 0.5f)
        assertEquals(1f, peak.arcProgress, 1e-3f)
        assertTrue("midSettle between peak and live target: ${midSettle.arcProgress}", midSettle.arcProgress in liveTarget..1f)
        assertEquals(liveTarget, end.arcProgress, 1e-3f)

        assertTrue("pulse expands outward: ${start.pulseRadiusRatio} -> ${peak.pulseRadiusRatio}", peak.pulseRadiusRatio > start.pulseRadiusRatio)
        assertTrue("pulse alpha bright mid-ceremony: ${midRise.pulseAlpha}", midRise.pulseAlpha > 0.5f)
        assertEquals(0f, end.pulseAlpha, 1e-4f)
        assertTrue("spin boost high at startup and decays to 0", start.spinBoostDegPerSec > 180f && end.spinBoostDegPerSec == 0f)
    }

    @Test
    fun ignitionShutdownCeremonyDeceleratesSmoothlyToZeroAndContractsGlow() {
        val start = evaluateIgnitionShutdown(0f, 0.80f)
        val mid = evaluateIgnitionShutdown(0.5f, 0.80f)
        val end = evaluateIgnitionShutdown(1f, 0.80f)

        assertEquals(0.80f, start.arcProgress, 1e-4f)
        assertTrue("monotone deceleration: ${start.arcProgress} > ${mid.arcProgress} > ${end.arcProgress}", start.arcProgress > mid.arcProgress && mid.arcProgress > end.arcProgress)
        assertEquals(0f, end.arcProgress, 1e-4f)
        assertTrue("shutdown wave contracts inward", start.pulseRadiusRatio > end.pulseRadiusRatio)
        assertEquals(0f, end.glowMultiplier, 1e-4f)
    }

    @Test
    fun standbyBreathingPulseOscillatesSmoothlyAndLocksUnderReducedMotion() {
        assertEquals(0.5f, evaluateStandbyPulse(0f, reducedMotion = true), 1e-5f)
        assertEquals(0.5f, evaluateStandbyPulse(1.3f, reducedMotion = true), 1e-5f)
        assertEquals(0.5f, evaluateStandbyPulse(Float.NaN, reducedMotion = false), 1e-5f)

        val trough = evaluateStandbyPulse(0f, reducedMotion = false)
        val crest = evaluateStandbyPulse(STANDBY_BREATHE_PERIOD_SEC / 2f, reducedMotion = false)
        val wrap = evaluateStandbyPulse(STANDBY_BREATHE_PERIOD_SEC, reducedMotion = false)
        assertEquals(0f, trough, 1e-4f)
        assertEquals(1f, crest, 1e-4f)
        assertEquals(0f, wrap, 1e-4f)
    }

    @Test
    fun rpmLinkedGyroAndScannerVelocitiesScaleMonotonicallyWithRpmAndZeroWhenOff() {
        assertEquals(0f, computeGyroAngularVelocityDegPerSec(isEngineOn = false, currentRpm = 2500f, speedKmh = 50f), 0f)
        assertEquals(0f, computeScannerAngularVelocityDegPerSec(isEngineOn = false, currentRpm = 2500f, speedKmh = 50f), 0f)

        val idleVel = computeGyroAngularVelocityDegPerSec(isEngineOn = true, currentRpm = 580f, speedKmh = 0f)
        val cruiseVel = computeGyroAngularVelocityDegPerSec(isEngineOn = true, currentRpm = 2500f, speedKmh = 52.8f)
        val redlineVel = computeGyroAngularVelocityDegPerSec(isEngineOn = true, currentRpm = 5500f, speedKmh = 80f)
        assertTrue("idle=$idleVel cruise=$cruiseVel redline=$redlineVel", idleVel in 15f..45f && cruiseVel > idleVel * 3f && redlineVel > cruiseVel)

        val scanIdle = computeScannerAngularVelocityDegPerSec(isEngineOn = true, currentRpm = 580f, speedKmh = 0f)
        val scanCruise = computeScannerAngularVelocityDegPerSec(isEngineOn = true, currentRpm = 2500f, speedKmh = 52.8f)
        assertTrue("scanner scales with RPM: $scanIdle < $scanCruise", scanIdle > 5f && scanCruise > scanIdle * 3f)
    }

    @Test
    fun springTelemetryDampsSmoothlyTowardTargetAndSnapsWhenReducedMotion() {
        val snapped = stepSpringScalar(SpringScalarState(0.1f, 2f), target = 0.85f, dtSec = 0.016f, reducedMotion = true)
        assertEquals(0.85f, snapped.value, 1e-5f)
        assertEquals(0f, snapped.velocity, 1e-5f)

        var state = SpringScalarState(0f, 0f)
        val step1 = stepSpringScalar(state, target = 0.85f, dtSec = 1f / 60f)
        assertTrue("first step moves smoothly without instant jump: ${step1.value}", step1.value in 0.005f..0.25f)
        state = step1
        for (frame in 0 until 45) {
            state = stepSpringScalar(state, target = 0.85f, dtSec = 1f / 60f)
            assertTrue("bounded at frame $frame: ${state.value}", state.value in 0f..1f)
        }
        assertEquals(0.85f, state.value, 0.01f)
    }

    @Test
    fun vuPeakHoldHoldsBrieflyDecaysSmoothlyAndDropsInstantlyWhenMuted() {
        var peak = stepVuPeakHold(VuPeakHoldState(), currentLevel = 0.90f, isMutedOrOff = false, dtSec = 1f / 60f)
        assertEquals(0.90f, peak.peakLevel, 1e-4f)
        assertEquals(VU_PEAK_HOLD_DURATION_SEC, peak.holdRemainingSec, 1e-4f)
        assertEquals(28, vuPeakCapSegmentIndex(peak.peakLevel))
        assertEquals(31, vuPeakCapSegmentIndex(1f))
        assertEquals(0, vuPeakCapSegmentIndex(0.01f))

        for (i in 0 until 20) {
            peak = stepVuPeakHold(peak, currentLevel = 0.25f, isMutedOrOff = false, dtSec = 0.02f)
        }
        assertEquals("peak holds steady during hold window", 0.90f, peak.peakLevel, 1e-4f)
        assertTrue(peak.holdRemainingSec > 0f)

        for (i in 0 until 40) {
            peak = stepVuPeakHold(peak, currentLevel = 0.25f, isMutedOrOff = false, dtSec = 0.02f)
        }
        assertTrue("peak decays smoothly after hold expires: ${peak.peakLevel}", peak.peakLevel < 0.85f && peak.peakLevel >= 0.25f)

        val muted = stepVuPeakHold(peak, currentLevel = 0.25f, isMutedOrOff = true, dtSec = 1f / 60f)
        assertEquals(0f, muted.peakLevel, 0f)
        assertEquals(0f, muted.holdRemainingSec, 0f)
        assertNull(vuPeakCapSegmentIndex(muted.peakLevel))
    }

    @Test
    fun reducedMotionGuardRespectsAnimatorDurationScaleAndOverride() {
        assertTrue(isReducedMotionEnabled(animatorDurationScale = 0f, isRobolectricRuntime = false))
        assertTrue(isReducedMotionEnabled(animatorDurationScale = -1f, isRobolectricRuntime = false))
        assertTrue(isReducedMotionEnabled(animatorDurationScale = Float.NaN, isRobolectricRuntime = false))
        assertFalse(isReducedMotionEnabled(animatorDurationScale = 1f, isRobolectricRuntime = false))
        assertTrue(isReducedMotionEnabled(animatorDurationScale = 1f, isRobolectricRuntime = true))
        assertFalse(isReducedMotionEnabled(animatorDurationScale = 0f, isRobolectricRuntime = true, override = false))
        assertTrue(isReducedMotionEnabled(animatorDurationScale = 1f, isRobolectricRuntime = false, override = true))
    }

    @Test
    fun cockpitMotionStateStepFrameAdvancesAnglesSpringAndPeakHoldDeterministically() {
        val motion = CockpitMotionState(initialReducedMotion = false)
        val drivingSlice = CockpitTelemetrySlice(
            speedKmh = 52.8f,
            throttleLoad = 0.72f,
            currentRpm = 2500f,
            motionState = MotionState.MOVING,
            isRunning = true,
            isActiveOrStarting = true,
            activeVolume = 0.8f,
        )
        for (i in 0 until 30) {
            motion.stepFrame(drivingSlice, ceremonyProgress = 1f, dtSec = 1f / 60f)
        }
        assertTrue("gyro rotated: ${motion.gyroAngleDeg}", motion.gyroAngleDeg > 20f)
        assertTrue("scanner rotated: ${motion.scannerAngleDeg}", motion.scannerAngleDeg > 10f)
        assertTrue("spring progress converged near 52.8 km/h: ${motion.springProgress}", motion.springProgress > 0.75f)
        assertTrue("THR peak held high: ${motion.throttlePeakLevel}", motion.throttlePeakLevel >= 0.70f)
        assertTrue("OUT peak held high: ${motion.audioPeakLevel}", motion.audioPeakLevel >= 0.60f)

        val mutedSlice = drivingSlice.copy(isUserMuted = true)
        motion.stepFrame(mutedSlice, ceremonyProgress = 1f, dtSec = 1f / 60f)
        assertEquals("OUT peak drops cleanly to 0 on mute", 0f, motion.audioPeakLevel, 0f)
        assertNotNull("THR peak stays active while driving", vuPeakCapSegmentIndex(motion.throttlePeakLevel))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class CockpitMotionComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun motionGraphics60fpsClockAndIgnitionCeremonyDoNotRecomposeSetupOrRoutingCards() {
        val counts = mutableMapOf<String, Int>()
        val observed = listOf("PresetAndVolumeCard", "GaugeControls")
        val shellState = mutableStateOf(RiderDashboardUiState(telemetry = RideUiTelemetry(isRunning = false)))
        val telemetryState = mutableStateOf(
            CockpitTelemetrySlice(
                speedKmh = 0f,
                currentRpm = 0f,
                isRunning = false,
                isActiveOrStarting = false,
            ),
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(
                LocalCockpitReducedMotionOverride provides false,
                LocalCockpitRecompositionObserver provides { tag ->
                    counts[tag] = (counts[tag] ?: 0) + 1
                },
            ) {
                EvExhaustTheme {
                    val actions = remember { DashboardActions() }
                    EvExhaustDashboardScreen(shellState.value, telemetryState, actions)
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(32L, ignoreFrameDuration = true)
        composeRule.runOnIdle {
            assertTrue("Missing observer: $counts", counts.keys.containsAll(observed))
            assertEquals(0, counts["AudioRoutingSamsungCard"] ?: 0)
            counts.clear()
        }

        composeRule.runOnUiThread {
            telemetryState.value = telemetryState.value.copy(
                speedKmh = 52.8f,
                throttleLoad = 0.72f,
                currentRpm = 2600f,
                motionState = MotionState.MOVING,
                isRunning = true,
                isActiveOrStarting = true,
            )
        }
        for (frame in 1..45) {
            composeRule.mainClock.advanceTimeBy(16L, ignoreFrameDuration = true)
        }
        composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT)
            .assertIsDisplayed()
            .assertTextContains("52.8")
        composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            .assertContentDescriptionEquals("시동 끄기")
        composeRule.onNodeWithTag(DashboardTestTags.IGNITION_STOP_HINT_PILL).assertDoesNotExist()

        composeRule.runOnUiThread {
            telemetryState.value = telemetryState.value.copy(
                speedKmh = 0f,
                throttleLoad = 0f,
                currentRpm = 0f,
                motionState = MotionState.STOPPED_MUTED,
                isRunning = false,
                isActiveOrStarting = false,
            )
        }
        for (frame in 1..35) {
            composeRule.mainClock.advanceTimeBy(16L, ignoreFrameDuration = true)
        }
        composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("시동 켜기")
            .assertTextContains("터치하여 시작")
        composeRule.onNodeWithTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS).assertExists()

        composeRule.runOnIdle {
            (observed + "AudioRoutingSamsungCard").forEach { tag ->
                val count = counts[tag] ?: 0
                assertTrue("$tag recomposed $count times during 60fps GPU motion", count == 0)
            }
        }
    }

    @Test
    fun reducedMotionModePreservesCrispStateTransitionsWithoutRunningContinuousLoop() {
        val telemetryState = mutableStateOf(
            CockpitTelemetrySlice(
                speedKmh = 0f,
                currentRpm = 0f,
                isRunning = false,
                isActiveOrStarting = false,
            ),
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalCockpitReducedMotionOverride provides true) {
                EvExhaustTheme {
                    TelemetryHeroCard(telemetryState = telemetryState)
                }
            }
        }

        composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("시동 켜기")
            .assertTextContains("터치하여 시작")

        composeRule.runOnIdle {
            telemetryState.value = telemetryState.value.copy(
                speedKmh = 52.8f,
                currentRpm = 2494f,
                motionState = MotionState.MOVING,
                isRunning = true,
                isActiveOrStarting = true,
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT)
            .assertIsDisplayed()
            .assertTextContains("52.8")

        composeRule.runOnIdle {
            telemetryState.value = telemetryState.value.copy(
                speedKmh = 0f,
                currentRpm = 0f,
                motionState = MotionState.STOPPED_MUTED,
                isRunning = false,
                isActiveOrStarting = false,
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("시동 켜기")
            .assertTextContains("터치하여 시작")
    }
}
