package com.evexhaust.android.service

import android.Manifest
import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import androidx.test.core.app.ApplicationProvider
import com.evexhaust.android.session.RideMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ForegroundServiceGateTest {
    private lateinit var app: Application
    private lateinit var activityController: org.robolectric.android.controller.ActivityController<GateTestActivity>

    private val activity: GateTestActivity
        get() = activityController.get()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        activityController = Robolectric.buildActivity(GateTestActivity::class.java).setup()
    }

    @After
    fun tearDown() {
        activityController.close()
    }

    @Test
    fun simulatorStartsWithoutLocationPermission() {
        val gate = ForegroundServiceGate()

        val result = gate.start(activity, RideMode.SIMULATOR)

        assertTrue(result is StartGateResult.Started)
        result as StartGateResult.Started
        assertEquals(RideMode.SIMULATOR, result.mode)
        assertEquals(ServiceLifecycleState.Starting(RideMode.SIMULATOR), gate.lifecycleState.value)

        val startedIntent = shadowOf(app).nextStartedService
        assertEquals(ExhaustServiceActions.ACTION_START, startedIntent?.action)
        assertEquals(RideMode.SIMULATOR.name, startedIntent?.getStringExtra(ExhaustServiceActions.EXTRA_RIDE_MODE))
        assertEquals(result.generation, startedIntent?.getLongExtra(ExhaustServiceActions.EXTRA_GENERATION, -1L))
    }

    @Test
    fun gpsRideStartsWhenFineLocationPermissionGranted() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val gate = ForegroundServiceGate()

        val result = gate.start(activity, RideMode.GPS_RIDE)

        assertTrue(result is StartGateResult.Started)
        assertEquals(ServiceLifecycleState.Starting(RideMode.GPS_RIDE), gate.lifecycleState.value)

        val startedIntent = shadowOf(app).nextStartedService
        assertEquals(ExhaustServiceActions.ACTION_START, startedIntent?.action)
        assertEquals(RideMode.GPS_RIDE.name, startedIntent?.getStringExtra(ExhaustServiceActions.EXTRA_RIDE_MODE))
    }

    @Test
    fun gpsRideDeniedWithoutFineLocationAndNeverFallsBackToSimulator() {
        val gate = ForegroundServiceGate()

        val result = gate.start(activity, RideMode.GPS_RIDE)

        assertEquals(StartGateResult.LocationPermissionMissing, result)
        val state = gate.lifecycleState.value
        assertTrue(state is ServiceLifecycleState.Error)
        assertEquals(ServiceErrorReason.LOCATION_PERMISSION_MISSING, (state as ServiceLifecycleState.Error).reason)
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test
    fun rejectsNonResumedActivityAndNonMainThread() {
        val pausedController = Robolectric.buildActivity(GateTestActivity::class.java).create().start()
        try {
            val gate = ForegroundServiceGate()
            val visibilityResult = gate.start(pausedController.get(), RideMode.SIMULATOR)

            assertEquals(StartGateResult.ActivityNotVisible, visibilityResult)
            val state = gate.lifecycleState.value as ServiceLifecycleState.Error
            assertEquals(ServiceErrorReason.ACTIVITY_NOT_VISIBLE, state.reason)
            assertNull(shadowOf(app).nextStartedService)
        } finally {
            pausedController.destroy()
        }

        val offMainGate = ForegroundServiceGate(
            ForegroundServiceGateConfig(isMainThread = { false }),
        )
        val threadResult = offMainGate.start(activity, RideMode.SIMULATOR)

        assertEquals(StartGateResult.NotOnMainThread, threadResult)
        val threadState = offMainGate.lifecycleState.value as ServiceLifecycleState.Error
        assertEquals(ServiceErrorReason.NOT_ON_MAIN_THREAD, threadState.reason)
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test
    fun catchesForegroundServiceStartNotAllowedAndSecurityExceptionCleanly() {
        val gate = ForegroundServiceGate()
        activity.startDenial = ForegroundServiceStartNotAllowedException("Background start blocked")

        val notAllowed = gate.start(activity, RideMode.SIMULATOR)
        assertTrue(notAllowed is StartGateResult.StartDenied)
        assertEquals(
            ServiceErrorReason.FOREGROUND_START_NOT_ALLOWED,
            (notAllowed as StartGateResult.StartDenied).reason,
        )
        assertEquals(
            ServiceErrorReason.FOREGROUND_START_NOT_ALLOWED,
            (gate.lifecycleState.value as ServiceLifecycleState.Error).reason,
        )

        activity.startDenial = SecurityException("Missing foreground service permission")
        val securityDenied = gate.start(activity, RideMode.SIMULATOR)
        assertTrue(securityDenied is StartGateResult.StartDenied)
        assertEquals(
            ServiceErrorReason.SECURITY_EXCEPTION,
            (securityDenied as StartGateResult.StartDenied).reason,
        )
        assertEquals(
            ServiceErrorReason.SECURITY_EXCEPTION,
            (gate.lifecycleState.value as ServiceLifecycleState.Error).reason,
        )
    }

    @Test
    fun staleGenerationCallbacksDoNotClobberNewerPendingGeneration() {
        val gate = ForegroundServiceGate()
        val gen1 = (gate.start(activity, RideMode.SIMULATOR) as StartGateResult.Started).generation
        gate.stop()
        val gen2 = (gate.start(activity, RideMode.SIMULATOR) as StartGateResult.Started).generation

        gate.onServiceStopped(gen1)
        gate.onServiceFailed(gen1, ServiceErrorReason.SECURITY_EXCEPTION, "stale failure")
        assertEquals(false, gate.onServiceRunning(gen1, RideMode.SIMULATOR) {})
        assertEquals(ServiceLifecycleState.Starting(RideMode.SIMULATOR), gate.lifecycleState.value)

        assertEquals(gen2, gate.acceptServiceStart(gen2))
        var stopInvoked = false
        assertTrue(gate.onServiceRunning(gen2, RideMode.SIMULATOR) { stopInvoked = true })
        assertEquals(ServiceLifecycleState.Running(RideMode.SIMULATOR), gate.lifecycleState.value)

        gate.stop()
        assertTrue(stopInvoked)
        assertEquals(ServiceLifecycleState.Stopped, gate.lifecycleState.value)
    }
}
