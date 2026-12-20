package com.evexhaust.android.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.pm.ServiceInfo
import android.location.LocationManager
import android.media.AudioDeviceInfo
import androidx.core.app.ServiceCompat
import androidx.test.core.app.ApplicationProvider
import com.evexhaust.android.audio.FakeAudioSink
import com.evexhaust.android.audio.createTestAudioDevice
import com.evexhaust.android.bootstrap.EvExhaustAppContainer
import com.evexhaust.android.bootstrap.EvExhaustApplication
import com.evexhaust.android.bootstrap.EvExhaustContainerConfig
import com.evexhaust.android.session.RideMode
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [OrderedServiceShadow::class])
class EvExhaustForegroundServiceTest {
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

    private fun sendAction(action: String, startId: Int): Int =
        service.onStartCommand(ExhaustServiceActions.createActionIntent(app, action), 0, startId)

    companion object {
        private const val MEDIA_TYPE = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        private const val GPS_MEDIA_TYPE =
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        private const val STOP_REMOVE = ServiceCompat.STOP_FOREGROUND_REMOVE
    }
}
