package com.evexhaust.android.session

import android.app.Application
import android.hardware.SensorManager
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.VolumeMode
import com.evexhaust.android.sensors.AndroidGpsLocationAdapter
import com.evexhaust.android.sensors.AndroidImuSensorAdapter
import com.evexhaust.android.session.RideSessionCoordinatorTest.Companion.STEP_20MS_NANOS
import com.evexhaust.android.session.RideSessionCoordinatorTest.Companion.renderMaxAbs
import com.evexhaust.android.session.RideSessionCoordinatorTest.Companion.renderRms
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RideSessionControlsTest {

    private lateinit var app: Application
    private lateinit var locationManager: LocationManager
    private lateinit var sensorManager: SensorManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        locationManager = app.getSystemService(LocationManager::class.java)
        sensorManager = app.getSystemService(SensorManager::class.java)
    }

    @Test
    fun muteExternalRouteAndSafetyMuteBlockAllOutput() {
        var nowNanos = 1_000_000_000L
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { nowNanos }

        assertEquals(SessionError.NONE, coordinator.start(RideMode.SIMULATOR))
        coordinator.setSimulatorTargetKmh(20f)
        repeat(25) {
            nowNanos += STEP_20MS_NANOS
            coordinator.stepOnce(nowNanos)
        }
        assertTrue(renderRms(coordinator.synthEngine, blocks = 30) > 0.001f)

        coordinator.setUserMuted(true)
        assertFalse(coordinator.telemetry.value.isMasterOutputEnabled)
        assertTrue(coordinator.telemetry.value.isUserMuted)
        renderRms(coordinator.synthEngine, blocks = 5)
        assertEquals(0f, renderMaxAbs(coordinator.synthEngine, blocks = 5), 0f)

        coordinator.toggleUserMute()
        assertTrue(coordinator.telemetry.value.isMasterOutputEnabled)

        coordinator.setExternalRouteAllowed(false)
        assertFalse(coordinator.telemetry.value.isMasterOutputEnabled)
        assertEquals(0f, renderMaxAbs(coordinator.synthEngine, blocks = 5), 0f)

        coordinator.setExternalRouteAllowed(true)
        coordinator.setSafetyMuted(true, "phone_call")
        assertFalse(coordinator.telemetry.value.isMasterOutputEnabled)
        assertEquals("phone_call", coordinator.telemetry.value.safetyMuteReason)
        assertEquals(0f, renderMaxAbs(coordinator.synthEngine, blocks = 5), 0f)

        coordinator.setSafetyMuted(false)
        assertTrue(coordinator.telemetry.value.isMasterOutputEnabled)
        assertNull(coordinator.telemetry.value.safetyMuteReason)
        coordinator.stop()
    }

    @Test
    fun stoppedSimulatorStaysSilentEvenWithAnOpenMasterGate() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { 1_000_000_000L }

        assertEquals(SessionError.NONE, coordinator.start(RideMode.SIMULATOR))
        val stopped = coordinator.telemetry.value
        assertEquals(MotionState.STOPPED_MUTED, stopped.motionTelemetry.motionState)
        assertFalse(stopped.motionTelemetry.isExhaustMotionAudible)
        assertTrue(stopped.isMasterOutputEnabled)

        assertEquals(0f, renderRms(coordinator.synthEngine, blocks = 260), 0f)
        coordinator.updateAudioSettings(AudioControlSettings(peakSpeedKmh = 40))
        assertEquals(0f, renderMaxAbs(coordinator.synthEngine, blocks = 120), 0f)
        coordinator.stop()
    }

    @Test
    fun simulatorControlsAnd50HzCoroutineLoopAdvanceMotionAndSettings() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val virtualClock = MonotonicClock { 1_000_000_000L + scope.testScheduler.currentTime * 1_000_000L }
        val coordinator = createCoordinator(scope, dispatcher, virtualClock)

        val customAudio = AudioControlSettings(
            preset = ExhaustPreset.SF_HYPER_ION,
            volumeMode = VolumeMode.NIGHT,
            userVolume = 0.6f,
            highSpeedTaperMode = HighSpeedTaperMode.STANDARD_TAPER,
        )
        coordinator.updateAudioSettings(customAudio)
        assertEquals(SessionError.NONE, coordinator.start(RideMode.SIMULATOR))
        coordinator.triggerSimulatorTakeoffPulse()
        coordinator.setSimulatorTargetKmh(18f)

        scope.advanceTimeBy(500L)
        scope.runCurrent()

        val moving = coordinator.telemetry.value
        assertEquals(customAudio, moving.audioSettings)
        assertTrue("Expected speed > 5 km/h, got ${moving.motionTelemetry.speedKmh}", moving.motionTelemetry.speedKmh > 5f)
        assertTrue(moving.motionTelemetry.isExhaustMotionAudible)

        coordinator.setSimulatorTunnelStale(true)
        scope.advanceTimeBy(200L)
        scope.runCurrent()

        val stale = coordinator.telemetry.value
        assertEquals(MotionState.STALE_FALLBACK, stale.motionTelemetry.motionState)
        assertTrue(stale.simulatorTunnelStale)

        coordinator.stop()
    }

    @Test
    fun v2SettingsPropagateChassisResonanceManualShiftIgnitionAndTakeoffSequences() {
        var nowNanos = 1_000_000_000L
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { nowNanos }

        // Legacy-OFF defaults preserved on AudioControlSettings().
        val defaults = AudioControlSettings()
        assertFalse(defaults.virtualShiftEnabled)
        assertFalse(defaults.ignitionCeremonyEnabled)
        assertFalse(defaults.chassisResonanceEnabled)
        assertFalse(defaults.speakerProfileEnabled)
        assertEquals(SpeakerProfile.CAR_AUDIO, defaults.speakerProfile)

        val v2Settings = AudioControlSettings(
            virtualShiftEnabled = true,
            ignitionCeremonyEnabled = true,
            chassisResonanceEnabled = true,
            speakerProfileEnabled = true,
            speakerProfile = SpeakerProfile.CAR_AUDIO,
        )
        coordinator.updateAudioSettings(v2Settings)

        // Start session while route is still probing -> ignition does NOT fire yet.
        coordinator.setExternalRouteAllowed(false)
        assertEquals(SessionError.NONE, coordinator.start(RideMode.SIMULATOR))
        assertEquals(0L, coordinator.telemetry.value.ignitionTriggerSeq)

        // First stationary gate-open fires ignitionTriggerSeq once (0 -> 1).
        coordinator.setExternalRouteAllowed(true)
        assertEquals(1L, coordinator.telemetry.value.ignitionTriggerSeq)
        val ignitionRms = renderRms(coordinator.synthEngine, blocks = 40)
        assertTrue("Expected audible ignition ceremony on first stationary gate-open, got $ignitionRms", ignitionRms > 0.001f)

        // Safety mute followed by unmute MUST NOT increment ignitionTriggerSeq.
        coordinator.setSafetyMuted(true, "BT_DISCONNECTED")
        coordinator.setSafetyMuted(false)
        assertEquals(1L, coordinator.telemetry.value.ignitionTriggerSeq)

        // Rising edge of takeoff increments takeoffTriggerSeq once.
        coordinator.triggerSimulatorTakeoffPulse()
        nowNanos += STEP_20MS_NANOS
        val takeoff1 = coordinator.stepOnce(nowNanos)
        assertTrue(takeoff1.motionTelemetry.isTakeoffActive)
        assertEquals(1L, takeoff1.takeoffTriggerSeq)
        nowNanos += STEP_20MS_NANOS
        val takeoff2 = coordinator.stepOnce(nowNanos)
        assertTrue(takeoff2.motionTelemetry.isTakeoffActive)
        assertEquals(1L, takeoff2.takeoffTriggerSeq)

        // Accelerate to cruising speed (~24 km/h) past takeoff pulse, then verify manual shift updates gear.
        coordinator.setSimulatorTargetKmh(24f)
        repeat(100) {
            nowNanos += STEP_20MS_NANOS
            coordinator.stepOnce(nowNanos)
        }
        renderRms(coordinator.synthEngine, blocks = 40)
        nowNanos += STEP_20MS_NANOS
        coordinator.stepOnce(nowNanos)
        val gearBeforeShift = coordinator.telemetry.value.currentGear

        coordinator.triggerManualShift(+1)
        assertEquals(1L, coordinator.telemetry.value.manualShiftSeq)
        assertEquals(+1, coordinator.telemetry.value.manualShiftDelta)
        renderRms(coordinator.synthEngine, blocks = 20)
        nowNanos += STEP_20MS_NANOS
        val afterShiftUp = coordinator.stepOnce(nowNanos)
        assertEquals(coordinator.synthEngine.currentGear, afterShiftUp.currentGear)
        assertTrue(
            "Expected manual upshift to advance gear (before=$gearBeforeShift, after=${afterShiftUp.currentGear})",
            afterShiftUp.currentGear >= (gearBeforeShift + 1).coerceAtMost(4),
        )

        // Verify live snapshot propagation includes chassisResonanceEnabled and all v2 fields.
        val live = afterShiftUp.audioSettings.toLiveSnapshot(
            motion = afterShiftUp.motionTelemetry,
            masterOutputEnabled = afterShiftUp.isMasterOutputEnabled,
            manualShiftSeq = afterShiftUp.manualShiftSeq,
            manualShiftDelta = afterShiftUp.manualShiftDelta,
            ignitionTriggerSeq = afterShiftUp.ignitionTriggerSeq,
            takeoffTriggerSeq = afterShiftUp.takeoffTriggerSeq,
        )
        assertTrue(live.chassisResonanceEnabled)
        assertTrue(live.virtualShiftEnabled)
        assertTrue(live.ignitionCeremonyEnabled)
        assertTrue(live.speakerProfileEnabled)
        assertEquals(SpeakerProfile.CAR_AUDIO, live.speakerProfile)
        assertEquals(1L, live.manualShiftSeq)
        assertEquals(+1, live.manualShiftDelta)
        assertEquals(1L, live.ignitionTriggerSeq)
        assertEquals(1L, live.takeoffTriggerSeq)

        // Confirm chassisResonanceEnabled=true changes rendered DSP waveform vs false.
        val engineWithChassis = ExhaustSynthEngine()
        val engineWithoutChassis = ExhaustSynthEngine()
        engineWithChassis.updateControl(live.copy(chassisResonanceEnabled = true))
        engineWithoutChassis.updateControl(live.copy(chassisResonanceEnabled = false))
        val bufOn = FloatArray(RideSessionCoordinatorTest.BLOCK_FRAMES)
        val bufOff = FloatArray(RideSessionCoordinatorTest.BLOCK_FRAMES)
        var maxDiff = 0f
        repeat(20) {
            engineWithChassis.renderBlockFloat(bufOn, bufOn.size)
            engineWithoutChassis.renderBlockFloat(bufOff, bufOff.size)
            for (i in bufOn.indices) {
                val diff = kotlin.math.abs(bufOn[i] - bufOff[i])
                if (diff > maxDiff) maxDiff = diff
            }
        }
        assertTrue("Expected chassisResonanceEnabled=true to alter rendered audio, maxDiff=$maxDiff", maxDiff > 1e-4f)

        coordinator.stop()
    }

    @Test
    fun disabledVirtualShiftIgnoresManualShiftAndNeverFiresDeferredShiftOnReenable() {
        var nowNanos = 1_000_000_000L
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { nowNanos }

        coordinator.updateAudioSettings(AudioControlSettings(virtualShiftEnabled = false))
        assertEquals(SessionError.NONE, coordinator.start(RideMode.SIMULATOR))
        coordinator.setSimulatorTargetKmh(10f)
        repeat(40) {
            nowNanos += STEP_20MS_NANOS
            coordinator.stepOnce(nowNanos)
        }
        renderRms(coordinator.synthEngine, blocks = 20)

        coordinator.triggerManualShift(+1)
        coordinator.triggerManualShift(+1)
        assertEquals(0L, coordinator.telemetry.value.manualShiftSeq)
        assertEquals(0, coordinator.telemetry.value.manualShiftDelta)
        assertEquals(1, coordinator.telemetry.value.currentGear)
        val offSnapshot = coordinator.telemetry.value.audioSettings.toLiveSnapshot(
            motion = coordinator.telemetry.value.motionTelemetry,
            masterOutputEnabled = true,
            manualShiftSeq = 9L,
            manualShiftDelta = +1,
        )
        assertFalse(offSnapshot.virtualShiftEnabled)
        assertEquals(0, offSnapshot.manualShiftDelta)

        coordinator.updateAudioSettings(AudioControlSettings(virtualShiftEnabled = true))
        renderRms(coordinator.synthEngine, blocks = 10)
        nowNanos += STEP_20MS_NANOS
        val afterReenable = coordinator.stepOnce(nowNanos)
        assertEquals(0L, afterReenable.manualShiftSeq)
        assertEquals(1, afterReenable.currentGear)

        coordinator.triggerManualShift(+1)
        assertEquals(1L, coordinator.telemetry.value.manualShiftSeq)
        assertEquals(+1, coordinator.telemetry.value.manualShiftDelta)
        coordinator.updateAudioSettings(AudioControlSettings(virtualShiftEnabled = false))
        assertEquals(0, coordinator.telemetry.value.manualShiftDelta)
        renderRms(coordinator.synthEngine, blocks = 10)
        nowNanos += STEP_20MS_NANOS
        assertEquals(1, coordinator.stepOnce(nowNanos).currentGear)

        coordinator.updateAudioSettings(AudioControlSettings(virtualShiftEnabled = true))
        renderRms(coordinator.synthEngine, blocks = 10)
        nowNanos += STEP_20MS_NANOS
        assertEquals(1, coordinator.stepOnce(nowNanos).currentGear)

        coordinator.stop()
    }

    @Test
    fun peak100GradualCurveAndVolumeFollowsPropagateToSessionSnapshotAndEngine() {
        var nowNanos = 1_000_000_000L
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { nowNanos }

        val relaxedSettings = AudioControlSettings(
            peakSpeedKmh = 100,
            soundResponseCurve = SoundResponseCurve.GRADUAL,
            volumeFollowsPeakSpeed = true,
            virtualShiftEnabled = false,
        )
        coordinator.updateAudioSettings(relaxedSettings)
        assertEquals(SessionError.NONE, coordinator.start(RideMode.SIMULATOR))
        coordinator.setSimulatorTargetKmh(20f)
        repeat(80) {
            nowNanos += STEP_20MS_NANOS
            coordinator.stepOnce(nowNanos)
        }
        val relaxedSnap = coordinator.telemetry.value.audioSettings.toLiveSnapshot(
            motion = coordinator.telemetry.value.motionTelemetry,
            masterOutputEnabled = true,
        )
        assertEquals(100, relaxedSnap.peakSpeedKmh)
        assertEquals(SoundResponseCurve.GRADUAL, relaxedSnap.soundResponseCurve)
        assertTrue(relaxedSnap.volumeFollowsPeakSpeed)
        val silencedSnap = coordinator.telemetry.value.audioSettings.toSilencedSnapshot()
        assertEquals(100, silencedSnap.peakSpeedKmh)
        assertEquals(SoundResponseCurve.GRADUAL, silencedSnap.soundResponseCurve)
        assertTrue(silencedSnap.volumeFollowsPeakSpeed)

        val relaxedRms = renderRms(coordinator.synthEngine, blocks = 40)
        val relaxedRpm = coordinator.synthEngine.currentRpm

        coordinator.updateAudioSettings(
            AudioControlSettings(
                peakSpeedKmh = 40,
                soundResponseCurve = SoundResponseCurve.RESPONSIVE,
                volumeFollowsPeakSpeed = false,
                virtualShiftEnabled = false,
            ),
        )
        nowNanos += STEP_20MS_NANOS
        coordinator.stepOnce(nowNanos)
        val responsiveRms = renderRms(coordinator.synthEngine, blocks = 40)
        val responsiveRpm = coordinator.synthEngine.currentRpm

        assertTrue("relaxedRms=$relaxedRms must be quieter than responsiveRms=$responsiveRms", relaxedRms < responsiveRms * 0.85f)
        assertTrue("relaxedRpm=$relaxedRpm must be lower than responsiveRpm=$responsiveRpm", relaxedRpm < responsiveRpm - 300f)

        coordinator.stop()
    }

    @Test
    fun throttleResponseDisabledDoubleGuardsLiveSnapshotAndSuppressesTakeoffInCoordinator() {
        var nowNanos = 1_000_000_000L
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { nowNanos }

        val disabledSettings = AudioControlSettings(
            throttleResponseEnabled = false,
            virtualShiftEnabled = false,
        )
        val rawMotion = com.avas.core.telemetry.MotionTelemetry.stopped().copy(
            speedKmh = 30f,
            speedMps = 30f / 3.6f,
            throttleLoad = 0.92f,
            decelOverrun = 0.78f,
            isTakeoffActive = true,
            isExhaustMotionAudible = true,
            motionState = MotionState.MOVING,
        )
        val liveSnap = disabledSettings.toLiveSnapshot(
            motion = rawMotion,
            masterOutputEnabled = true,
            takeoffTriggerSeq = 5L,
        )
        assertFalse(liveSnap.throttleResponseEnabled)
        assertEquals(0f, liveSnap.throttleLoad, 0f)
        assertEquals(0f, liveSnap.decelOverrun, 0f)
        assertFalse(liveSnap.isTakeoffActive)
        assertEquals(5L, liveSnap.takeoffTriggerSeq)

        val silencedSnap = disabledSettings.toSilencedSnapshot(takeoffTriggerSeq = 5L)
        assertFalse(silencedSnap.throttleResponseEnabled)

        coordinator.updateAudioSettings(disabledSettings)
        assertEquals(SessionError.NONE, coordinator.start(RideMode.SIMULATOR))
        coordinator.triggerSimulatorTakeoffPulse()
        nowNanos += STEP_20MS_NANOS
        coordinator.stepOnce(nowNanos)
        assertEquals(0f, renderMaxAbs(coordinator.synthEngine, blocks = 20), 0f)
        coordinator.stop()
    }

    private fun createCoordinator(
        scope: TestScope,
        dispatcher: TestDispatcher,
        clock: MonotonicClock,
    ): RideSessionCoordinator {
        val deps = RideSessionDependencies(
            gpsAdapter = AndroidGpsLocationAdapter(app, clock, locationManager),
            imuAdapter = AndroidImuSensorAdapter(app, clock, sensorManager),
            exhaustSynthEngine = ExhaustSynthEngine(),
            clock = clock,
        )
        return RideSessionCoordinator(deps, scope, dispatcher)
    }
}
