package com.evexhaust.android.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.content.pm.ServiceInfo
import android.location.LocationManager
import android.media.AudioDeviceInfo
import androidx.core.app.ServiceCompat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.MonotonicClock
import com.evexhaust.android.audio.FakeAudioSink
import com.evexhaust.android.audio.createTestAudioDevice
import com.evexhaust.android.bootstrap.EvExhaustAppContainer
import com.evexhaust.android.bootstrap.EvExhaustApplication
import com.evexhaust.android.bootstrap.EvExhaustContainerConfig
import com.evexhaust.android.sensors.AndroidBleCscAdapter
import com.evexhaust.android.sensors.BleCscActionResult
import com.evexhaust.android.sensors.BleCscConnectionState
import com.evexhaust.android.sensors.BleCscDeviceCandidate
import com.evexhaust.android.sensors.BleCscScanner
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.storage.ExhaustPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [OrderedServiceShadow::class])
class EvExhaustForegroundServiceTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var app: EvExhaustApplication
    private lateinit var fakeSink: FakeAudioSink
    private lateinit var container: EvExhaustAppContainer
    private lateinit var serviceController: ServiceController<EvExhaustForegroundService>

    private val service: EvExhaustForegroundService
        get() = serviceController.get()

    private val serviceShadow: OrderedServiceShadow
        get() = shadowOf(service) as OrderedServiceShadow

    @Before
    fun setUp() {
        ShadowPowerManager.reset()
        app = ApplicationProvider.getApplicationContext()
        fakeSink = FakeAudioSink()
        container = EvExhaustAppContainer.createDefault(
            context = app,
            config = EvExhaustContainerConfig(
                sinkFactory = { fakeSink },
                tickDispatcher = Dispatchers.Unconfined,
            ),
        )
        EvExhaustApplication.installContainerForTesting(container)
        serviceController = Robolectric.buildService(EvExhaustForegroundService::class.java).create()
    }

    @After
    fun tearDown() {
        serviceController.destroy()
        container.close()
        EvExhaustApplication.installContainerForTesting(null)
        ShadowPowerManager.reset()
    }

    @Test
    fun simulatorStartsWithMediaPlaybackOnlyHandlesActionsAndReleasesWakeLock() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val startReturn = service.onStartCommand(
            ExhaustServiceActions.createStartIntent(app, RideMode.SIMULATOR),
            0,
            1,
        )

        assertEquals(Service.START_NOT_STICKY, startReturn)
        assertEquals(listOf(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK), serviceShadow.foregroundTypes)
        assertEquals(ServiceLifecycleState.Running(RideMode.SIMULATOR), container.serviceLifecycleState.value)

        val wakeLock = ShadowPowerManager.getLatestWakeLock()
        assertNotNull(wakeLock)
        assertTrue(wakeLock.isHeld)

        val channel = app.getSystemService(NotificationManager::class.java)
            .getNotificationChannel(ExhaustNotificationFactory.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)

        val notification = serviceShadow.lastForegroundNotification
        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertEquals(2, notification.actions.size)
        assertNull(channel.sound)
        val actionIntents = notification.actions.map { action ->
            val pendingShadow = shadowOf(action.actionIntent)
            assertTrue((pendingShadow.flags and PendingIntent.FLAG_IMMUTABLE) != 0)
            pendingShadow.savedIntent.action
        }
        assertEquals(
            listOf(
                ExhaustServiceActions.ACTION_TOGGLE_MUTE,
                ExhaustServiceActions.ACTION_STOP,
            ),
            actionIntents,
        )

        val btSpeaker = createTestAudioDevice(10, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Helmet BT")
        fakeSink.fakeRouting.emitRoutingChanged(btSpeaker)
        assertTrue(container.telemetry.value.isMasterOutputEnabled)

        assertEquals(Service.START_NOT_STICKY, sendAction("com.evexhaust.android.action.TRIGGER_CHIME", 2))
        assertTrue(fakeSink.permitAndAwaitWrites(30).all { block -> block.all { it == 0.toShort() } })

        assertEquals(Service.START_NOT_STICKY, sendAction(ExhaustServiceActions.ACTION_TOGGLE_MUTE, 3))
        assertTrue(container.telemetry.value.isUserMuted)
        assertFalse(container.telemetry.value.isMasterOutputEnabled)

        assertEquals(Service.START_NOT_STICKY, sendAction(ExhaustServiceActions.ACTION_STOP, 4))
        assertTrue(serviceShadow.stopForegroundFlags.contains(ServiceCompat.STOP_FOREGROUND_REMOVE))
        assertEquals(
            listOf("promote:$MEDIA_TYPE", "stopForeground:$STOP_REMOVE", "stop:self"),
            serviceShadow.order,
        )
        assertFalse(wakeLock.isHeld)
        assertFalse(container.audioTrackPlayer.isRunning)
        assertFalse(container.telemetry.value.isRunning)
        assertEquals(ServiceLifecycleState.Stopped, container.serviceLifecycleState.value)
    }

    @Test
    fun gpsRidePromotesWithLocationAndMediaPlaybackAndReleasesWakeLockOnDestroy() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val locationManager = app.getSystemService(LocationManager::class.java)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)

        val startReturn = service.onStartCommand(ExhaustServiceActions.createStartIntent(app, RideMode.GPS_RIDE), 0, 1)

        assertEquals(Service.START_NOT_STICKY, startReturn)
        assertEquals(listOf(GPS_MEDIA_TYPE), serviceShadow.foregroundTypes)
        assertEquals(ServiceLifecycleState.Running(RideMode.GPS_RIDE), container.serviceLifecycleState.value)
        val wakeLock = requireNotNull(ShadowPowerManager.getLatestWakeLock())
        assertTrue(wakeLock.isHeld)
        assertTrue(container.telemetry.value.gpsActive)

        serviceController.destroy()

        assertFalse(wakeLock.isHeld)
        assertTrue(serviceShadow.stopForegroundFlags.contains(ServiceCompat.STOP_FOREGROUND_REMOVE))
        assertEquals(listOf("promote:$GPS_MEDIA_TYPE", "stopForeground:$STOP_REMOVE"), serviceShadow.order)
        assertFalse(container.telemetry.value.gpsActive)
        assertFalse(container.audioTrackPlayer.isRunning)
    }

    @Test
    fun stopBeforeDeliveryPromotesThenStopsWithZeroWakeLock() {
        val activityController = Robolectric.buildActivity(GateTestActivity::class.java).setup()
        try {
            val result = container.foregroundServiceGate.start(activityController.get(), RideMode.SIMULATOR)
            assertTrue(result is StartGateResult.Started)
            val startIntent = requireNotNull(shadowOf(app).nextStartedService)

            container.foregroundServiceGate.stop()

            val returnCode = service.onStartCommand(startIntent, 0, 1)
            assertEquals(Service.START_NOT_STICKY, returnCode)
            assertEquals(listOf(MEDIA_TYPE), serviceShadow.foregroundTypes)
            assertTrue(serviceShadow.stopForegroundFlags.contains(ServiceCompat.STOP_FOREGROUND_REMOVE))
            assertTrue(serviceShadow.isStoppedBySelf)
            assertEquals(listOf("promote:$MEDIA_TYPE", "stopForeground:$STOP_REMOVE", "stop:1"), serviceShadow.order)
            assertNull(ShadowPowerManager.getLatestWakeLock())
            assertFalse(container.audioTrackPlayer.isRunning)
            assertEquals(ServiceLifecycleState.Stopped, container.serviceLifecycleState.value)
        } finally {
            activityController.close()
        }
    }

    @Test
    fun rapidCancelResumeDeliverOneThenTwoRunsGenTwoAndReleasesWakeLock() {
        val activityController = Robolectric.buildActivity(GateTestActivity::class.java).setup()
        try {
            val gate = container.foregroundServiceGate
            val first = gate.start(activityController.get(), RideMode.SIMULATOR) as StartGateResult.Started
            val intent1 = requireNotNull(shadowOf(app).nextStartedService)
            gate.stop()
            val second = gate.start(activityController.get(), RideMode.SIMULATOR) as StartGateResult.Started
            assertTrue(second.generation > first.generation)
            val intent2 = requireNotNull(shadowOf(app).nextStartedService)

            assertEquals(Service.START_NOT_STICKY, service.onStartCommand(intent1, 0, 1))
            assertEquals(ServiceLifecycleState.Starting(RideMode.SIMULATOR), container.serviceLifecycleState.value)
            assertNull(ShadowPowerManager.getLatestWakeLock())
            assertFalse(container.audioTrackPlayer.isRunning)

            assertEquals(Service.START_NOT_STICKY, service.onStartCommand(intent2, 0, 2))
            assertEquals(ServiceLifecycleState.Running(RideMode.SIMULATOR), container.serviceLifecycleState.value)
            val wakeLock = requireNotNull(ShadowPowerManager.getLatestWakeLock())
            assertTrue(wakeLock.isHeld)
            assertTrue(container.audioTrackPlayer.isRunning)

            gate.stop()
            assertEquals(ServiceLifecycleState.Stopped, container.serviceLifecycleState.value)
            assertFalse(wakeLock.isHeld)
            assertFalse(container.audioTrackPlayer.isRunning)
            assertEquals(
                listOf(
                    "promote:$MEDIA_TYPE", "stopForeground:$STOP_REMOVE", "stop:1",
                    "promote:$MEDIA_TYPE", "stopForeground:$STOP_REMOVE", "stop:self",
                ),
                serviceShadow.order,
            )
        } finally {
            activityController.close()
        }
    }

    @Test
    fun rapidDoubleStartSimulatorThenGpsRideRunsLatestGeneration() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val locationManager = app.getSystemService(LocationManager::class.java)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val activityController = Robolectric.buildActivity(GateTestActivity::class.java).setup()
        try {
            val gate = container.foregroundServiceGate
            gate.start(activityController.get(), RideMode.SIMULATOR)
            val intent1 = requireNotNull(shadowOf(app).nextStartedService)
            gate.start(activityController.get(), RideMode.GPS_RIDE)
            val intent2 = requireNotNull(shadowOf(app).nextStartedService)

            service.onStartCommand(intent1, 0, 1)
            assertEquals(ServiceLifecycleState.Starting(RideMode.GPS_RIDE), container.serviceLifecycleState.value)
            assertNull(ShadowPowerManager.getLatestWakeLock())

            service.onStartCommand(intent2, 0, 2)
            assertEquals(ServiceLifecycleState.Running(RideMode.GPS_RIDE), container.serviceLifecycleState.value)
            val wakeLock = requireNotNull(ShadowPowerManager.getLatestWakeLock())
            assertTrue(wakeLock.isHeld)
            assertTrue(container.telemetry.value.gpsActive)

            gate.stop()
            assertFalse(wakeLock.isHeld)
            assertEquals(ServiceLifecycleState.Stopped, container.serviceLifecycleState.value)
            assertEquals(
                listOf(
                    "promote:$MEDIA_TYPE", "stopForeground:$STOP_REMOVE", "stop:1",
                    "promote:$GPS_MEDIA_TYPE", "stopForeground:$STOP_REMOVE", "stop:self",
                ),
                serviceShadow.order,
            )
        } finally {
            activityController.close()
        }
    }

    @Test
    fun liveHandlebarRemoteModeSwitchingCyclesPresetsPersistsShiftsAndDeactivatesOnStop() {
        var nowNanos = 1_000_000_000L
        val clock = MonotonicClock { nowNanos }
        val dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val prefsFile = File(tempFolder.newFolder("fgs_remote_prefs"), "prefs.preferences_pb")
        val prefsRepo = ExhaustPreferencesRepository(
            PreferenceDataStoreFactory.create(scope = dataStoreScope) { prefsFile },
        )

        val localSink = FakeAudioSink()
        val localContainer = EvExhaustAppContainer.createDefault(
            context = app,
            config = EvExhaustContainerConfig(
                sinkFactory = { localSink },
                clock = clock,
                tickDispatcher = Dispatchers.Unconfined,
                preferencesRepository = prefsRepo,
            ),
        )
        serviceController.destroy()
        container.close()
        EvExhaustApplication.installContainerForTesting(localContainer)
        val localController = Robolectric.buildService(EvExhaustForegroundService::class.java).create()
        val localService = localController.get()

        try {
            assertEquals(HandlebarRemoteMode.OFF, localContainer.handlebarRemoteMode.value)
            assertEquals(
                Service.START_NOT_STICKY,
                localService.onStartCommand(ExhaustServiceActions.createStartIntent(app, RideMode.SIMULATOR), 0, 1),
            )
            assertFalse(localService.mediaSessionController.isActive)
            assertNull(localService.mediaSessionController.activeMediaSession)

            // OFF -> PRESET_SWITCH activates MediaSession live mid-ride.
            localContainer.setHandlebarRemoteMode(HandlebarRemoteMode.PRESET_SWITCH)
            assertTrue(localService.mediaSessionController.isActive)
            assertEquals(HandlebarRemoteMode.PRESET_SWITCH, localService.mediaSessionController.currentMode)
            val firstSession = requireNotNull(localService.mediaSessionController.activeMediaSession)
            val callback = requireNotNull(localService.mediaSessionController.sessionCallback)

            callback.onSkipToNext()
            assertEquals(ExhaustPreset.SF_HYPER_ION, localContainer.telemetry.value.audioSettings.preset)
            runBlocking {
                val persisted = withTimeout(2_000L) {
                    prefsRepo.preferences.first { it.preset == ExhaustPreset.SF_HYPER_ION }
                }
                assertEquals(ExhaustPreset.SF_HYPER_ION, persisted.preset)
            }

            // Wrap backward from index 1 -> 0 -> 6 (SF_HEAVY_GLIDER).
            nowNanos += 200_000_000L
            callback.onSkipToPrevious()
            assertEquals(ExhaustPreset.SF_EV_TURBINE, localContainer.telemetry.value.audioSettings.preset)
            nowNanos += 200_000_000L
            callback.onSkipToPrevious()
            assertEquals(ExhaustPreset.SF_HEAVY_GLIDER, localContainer.telemetry.value.audioSettings.preset)

            // PRESET_SWITCH -> MANUAL_SHIFT updates in place without recreating MediaSession.
            localContainer.setHandlebarRemoteMode(HandlebarRemoteMode.MANUAL_SHIFT)
            assertTrue(localService.mediaSessionController.isActive)
            assertEquals(HandlebarRemoteMode.MANUAL_SHIFT, localService.mediaSessionController.currentMode)
            assertSame(firstSession, localService.mediaSessionController.activeMediaSession)

            nowNanos += 200_000_000L
            callback.onSkipToNext()
            assertEquals(0L, localContainer.telemetry.value.manualShiftSeq)
            assertEquals(0, localContainer.telemetry.value.manualShiftDelta)

            localContainer.updateAudioSettings(
                localContainer.telemetry.value.audioSettings.copy(virtualShiftEnabled = true),
            )
            nowNanos += 200_000_000L
            callback.onSkipToNext()
            assertEquals(1L, localContainer.telemetry.value.manualShiftSeq)
            assertEquals(+1, localContainer.telemetry.value.manualShiftDelta)
            assertEquals(ExhaustPreset.SF_HEAVY_GLIDER, localContainer.telemetry.value.audioSettings.preset)

            // MANUAL_SHIFT -> OFF immediately releases MediaSession so music apps keep control.
            localContainer.setHandlebarRemoteMode(HandlebarRemoteMode.OFF)
            assertFalse(localService.mediaSessionController.isActive)
            assertNull(localService.mediaSessionController.activeMediaSession)

            // OFF -> PRESET_SWITCH reactivates live mid-ride without restarting the session.
            localContainer.setHandlebarRemoteMode(HandlebarRemoteMode.PRESET_SWITCH)
            assertTrue(localService.mediaSessionController.isActive)
            val secondCallback = requireNotNull(localService.mediaSessionController.sessionCallback)

            // Stop via handlebar remote stops service and deactivates MediaSession cleanly.
            nowNanos += 200_000_000L
            secondCallback.onStop()
            assertFalse(localService.mediaSessionController.isActive)
            assertNull(localService.mediaSessionController.activeMediaSession)
            assertFalse(localContainer.telemetry.value.isRunning)
            assertEquals(ServiceLifecycleState.Stopped, localContainer.serviceLifecycleState.value)
        } finally {
            localController.destroy()
            localContainer.close()
            dataStoreScope.cancel()
        }
    }

    @Test
    fun shutdownDeactivatesMediaSessionAndReleasesWakeLockInsideTryFinallyEvenOnStopFailure() {
        val failingSink = FakeAudioSink(pauseException = IllegalStateException("pause boom"))
        val localContainer = EvExhaustAppContainer.createDefault(
            context = app,
            config = EvExhaustContainerConfig(
                sinkFactory = { failingSink },
                tickDispatcher = Dispatchers.Unconfined,
            ),
        )
        localContainer.setHandlebarRemoteMode(HandlebarRemoteMode.PRESET_SWITCH)
        serviceController.destroy()
        container.close()
        EvExhaustApplication.installContainerForTesting(localContainer)
        val localController = Robolectric.buildService(EvExhaustForegroundService::class.java).create()
        val localService = localController.get()

        try {
            assertEquals(
                Service.START_NOT_STICKY,
                localService.onStartCommand(ExhaustServiceActions.createStartIntent(app, RideMode.SIMULATOR), 0, 1),
            )
            assertTrue(localService.mediaSessionController.isActive)
            val wakeLock = requireNotNull(ShadowPowerManager.getLatestWakeLock())
            assertTrue(wakeLock.isHeld)

            var caught: Throwable? = null
            try {
                localService.shutdown(reportStopped = true)
            } catch (t: IllegalStateException) {
                caught = t
            }

            assertNotNull("Expected sink pause exception to propagate after finally cleanup", caught)
            assertFalse(localService.mediaSessionController.isActive)
            assertNull(localService.mediaSessionController.activeMediaSession)
            assertFalse(wakeLock.isHeld)
            assertEquals(ServiceLifecycleState.Stopped, localContainer.serviceLifecycleState.value)
        } finally {
            try {
                localController.destroy()
            } catch (_: IllegalStateException) {
            }
            try {
                localContainer.close()
            } catch (_: IllegalStateException) {
            }
        }
    }

    @Test
    fun containerExposesBleCscScanControlAndStateFlows() {
        shadowOf(app).grantPermissions(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
        val btManager = app.getSystemService(BluetoothManager::class.java)
        shadowOf(btManager.adapter).setEnabled(true)

        var emittedCallback: ((BleCscDeviceCandidate) -> Unit)? = null
        val fakeScanner = object : BleCscScanner {
            override fun startScan(
                serviceUuid: UUID,
                onCandidate: (BleCscDeviceCandidate) -> Unit,
                onFailure: (Int) -> Unit,
            ): Boolean {
                emittedCallback = onCandidate
                return true
            }

            override fun stopScan() {
                emittedCallback = null
            }
        }
        val bleAdapter = AndroidBleCscAdapter(
            context = app,
            bluetoothManager = btManager,
            scannerFactory = { fakeScanner },
        )
        val bleContainer = EvExhaustAppContainer.createDefault(
            context = app,
            config = EvExhaustContainerConfig(
                sinkFactory = { FakeAudioSink() },
                tickDispatcher = Dispatchers.Unconfined,
                bleCscAdapter = bleAdapter,
            ),
        )
        try {
            assertEquals(BleCscActionResult.Started, bleContainer.startBleCscScan())
            assertEquals(BleCscConnectionState.Scanning, bleContainer.bleConnectionState.value)
            emittedCallback?.invoke(BleCscDeviceCandidate("11:22:33:44:55:66", "Wheel CSC", -54))
            assertEquals(1, bleContainer.bleScannedDevices.value.size)
            assertEquals("11:22:33:44:55:66", bleContainer.bleScannedDevices.value.single().address)

            bleContainer.stopBleCscScan()
            assertEquals(BleCscConnectionState.Disconnected, bleContainer.bleConnectionState.value)
        } finally {
            bleContainer.close()
        }
    }

    private fun sendAction(action: String, startId: Int): Int =
        service.onStartCommand(ExhaustServiceActions.createActionIntent(app, action), 0, startId)

    companion object {
        private const val MEDIA_TYPE = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        private const val GPS_MEDIA_TYPE =
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        private const val STOP_REMOVE = ServiceCompat.STOP_FOREGROUND_REMOVE
    }
}
