package com.evexhaust.android.session

import android.app.Application
import android.hardware.SensorManager
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.MotionState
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
    fun muteExternalRouteAndSafetyMuteBlockBothExhaustAndChime() {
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
        assertFalse(coordinator.triggerChime())
        renderRms(coordinator.synthEngine, blocks = 5)
        assertEquals(0f, renderMaxAbs(coordinator.synthEngine, blocks = 5), 0f)

        coordinator.toggleUserMute()
        assertTrue(coordinator.telemetry.value.isMasterOutputEnabled)

        coordinator.setExternalRouteAllowed(false)
        assertFalse(coordinator.telemetry.value.isMasterOutputEnabled)
        assertFalse(coordinator.triggerChime())

        coordinator.setExternalRouteAllowed(true)
        coordinator.setSafetyMuted(true, "phone_call")
        assertFalse(coordinator.telemetry.value.isMasterOutputEnabled)
        assertEquals("phone_call", coordinator.telemetry.value.safetyMuteReason)
        assertFalse(coordinator.triggerChime())

        coordinator.setSafetyMuted(false)
        assertTrue(coordinator.telemetry.value.isMasterOutputEnabled)
        assertNull(coordinator.telemetry.value.safetyMuteReason)
        coordinator.stop()
    }

    @Test
    fun chimeWorksWhileStoppedMutedAndEnforcesCooldown() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { 1_000_000_000L }

        assertEquals(SessionError.NONE, coordinator.start(RideMode.SIMULATOR))
        val stopped = coordinator.telemetry.value
        assertEquals(MotionState.STOPPED_MUTED, stopped.motionTelemetry.motionState)
        assertFalse(stopped.motionTelemetry.isExhaustMotionAudible)
        assertTrue(stopped.isMasterOutputEnabled)

        assertTrue(coordinator.triggerChime())
        assertEquals(1, coordinator.telemetry.value.acceptedChimeCount)
        assertFalse("Immediate re-trigger must be blocked by 1.20 s cooldown", coordinator.triggerChime())

        // 120 blocks * 480 frames = 57,600 frames = 1.20 s at 48 kHz.
        val chimeRms = renderRms(coordinator.synthEngine, blocks = 120)
        assertTrue("Expected audible chime while stopped-muted, got $chimeRms", chimeRms > 0.001f)

        assertTrue("Chime should be allowed again after 1.20 s cooldown", coordinator.triggerChime())
        assertEquals(2, coordinator.telemetry.value.acceptedChimeCount)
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
