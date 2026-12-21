package com.evexhaust.android.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.FeatureInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import androidx.core.app.ServiceCompat
import androidx.test.core.app.ApplicationProvider
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.SpeakerProfile
import com.evexhaust.android.audio.FakeAudioSink
import com.evexhaust.android.audio.createTestAudioDevice
import com.evexhaust.android.bootstrap.EvExhaustAppContainer
import com.evexhaust.android.bootstrap.EvExhaustApplication
import com.evexhaust.android.bootstrap.EvExhaustContainerConfig
import com.evexhaust.android.session.AudioControlSettings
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
class EvExhaustServiceFailureAndManifestTest {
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
    fun gpsRideWithoutFineLocationRejectsCleanlyWithNoFallbackAndZeroWakeLock() {
        val startReturn = service.onStartCommand(
            ExhaustServiceActions.createStartIntent(app, RideMode.GPS_RIDE),
            0,
            1,
        )

        assertEquals(Service.START_NOT_STICKY, startReturn)
        assertTrue(serviceShadow.foregroundTypes.isEmpty())
        assertTrue(serviceShadow.isStoppedBySelf)
        assertNull(ShadowPowerManager.getLatestWakeLock())
        assertFalse(container.telemetry.value.isRunning)
        assertEquals(RideMode.GPS_RIDE, container.telemetry.value.mode)
        assertFalse(container.audioTrackPlayer.isRunning)

        val state = container.serviceLifecycleState.value as ServiceLifecycleState.Error
        assertEquals(ServiceErrorReason.LOCATION_PERMISSION_MISSING, state.reason)
    }

    @Test
    fun startForegroundExceptionsAreCaughtCleanlyWithZeroWakeLock() {
        serviceShadow.startForegroundError = ForegroundServiceStartNotAllowedException("bg restricted")

        val firstReturn = service.onStartCommand(
            ExhaustServiceActions.createStartIntent(app, RideMode.SIMULATOR),
            0,
            1,
        )
        assertEquals(Service.START_NOT_STICKY, firstReturn)
        assertNull(ShadowPowerManager.getLatestWakeLock())
        assertTrue(serviceShadow.isStoppedBySelf)
        assertEquals(
            ServiceErrorReason.FOREGROUND_START_NOT_ALLOWED,
            (container.serviceLifecycleState.value as ServiceLifecycleState.Error).reason,
        )

        serviceShadow.startForegroundError = SecurityException("fgs security error")
        val secondReturn = service.onStartCommand(
            ExhaustServiceActions.createStartIntent(app, RideMode.SIMULATOR),
            0,
            2,
        )
        assertEquals(Service.START_NOT_STICKY, secondReturn)
        assertNull(ShadowPowerManager.getLatestWakeLock())
        assertEquals(
            ServiceErrorReason.SECURITY_EXCEPTION,
            (container.serviceLifecycleState.value as ServiceLifecycleState.Error).reason,
        )
    }

    @Test
    fun retiredActionProducesNoAudioBeforeVerificationDuringMuteOrAfterResume() {
        fun assertSilent(startId: Int, enabled: Boolean) {
            val legacy = ExhaustServiceActions.createActionIntent(app, "com.evexhaust.android.action.TRIGGER_CHIME")
            assertEquals(Service.START_NOT_STICKY, service.onStartCommand(legacy, 0, startId))
            assertEquals(enabled, container.telemetry.value.isMasterOutputEnabled)
            assertTrue(fakeSink.permitAndAwaitWrites(30).all { block -> block.all { it == 0.toShort() } })
        }
        service.onStartCommand(ExhaustServiceActions.createStartIntent(app, RideMode.SIMULATOR), 0, 1)

        // Route is PROBING_SILENT -> masterOutputEnabled == false
        assertFalse(container.telemetry.value.isMasterOutputEnabled)
        assertSilent(2, false)

        // Verify external BT route, then user-mute -> still blocked
        val btSpeaker = createTestAudioDevice(11, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Bike BT")
        fakeSink.fakeRouting.emitRoutingChanged(btSpeaker)
        assertTrue(container.telemetry.value.isMasterOutputEnabled)

        service.onStartCommand(ExhaustServiceActions.createActionIntent(app, ExhaustServiceActions.ACTION_TOGGLE_MUTE), 0, 3)
        assertSilent(4, false)

        // Unmute, then trigger safety mute via ACTION_AUDIO_BECOMING_NOISY -> blocked
        service.onStartCommand(ExhaustServiceActions.createActionIntent(app, ExhaustServiceActions.ACTION_TOGGLE_MUTE), 0, 5)
        app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(container.telemetry.value.isSafetyMuted)
        assertFalse(container.telemetry.value.isMasterOutputEnabled)

        assertSilent(6, false)

        // Explicit requestResume re-verifies route and unlocks output
        assertTrue(container.requestResume())
        assertTrue(container.telemetry.value.isMasterOutputEnabled)
        assertSilent(7, true)
    }

    @Test
    fun malformedAndMissingRideModeRejectCleanlyWithZeroWakeLockAndNoFallback() {
        val cases = listOf(
            Intent(app, EvExhaustForegroundService::class.java)
                .setAction(ExhaustServiceActions.ACTION_START)
                .putExtra(ExhaustServiceActions.EXTRA_RIDE_MODE, "BOGUS_MODE"),
            Intent(app, EvExhaustForegroundService::class.java)
                .setAction(ExhaustServiceActions.ACTION_START),
        )
        cases.forEachIndexed { index, intent ->
            val startId = index + 1
            assertEquals(Service.START_NOT_STICKY, service.onStartCommand(intent, 0, startId))
            assertTrue(serviceShadow.foregroundTypes.isEmpty())
            assertNull(ShadowPowerManager.getLatestWakeLock())
            assertFalse(container.audioTrackPlayer.isRunning)
            assertFalse(container.telemetry.value.isRunning)
            assertEquals(RideMode.GPS_RIDE, container.telemetry.value.mode)
            assertEquals(
                ServiceErrorReason.INVALID_START_REQUEST,
                (container.serviceLifecycleState.value as ServiceLifecycleState.Error).reason,
            )
        }
        assertEquals(listOf("stop:1", "stop:2"), serviceShadow.order)
    }

    @Test
    fun retiredActionAfterStopCannotRestartAudio() {
        service.onStartCommand(ExhaustServiceActions.createStartIntent(app, RideMode.SIMULATOR), 0, 1)
        val btSpeaker = createTestAudioDevice(12, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Helmet BT")
        fakeSink.fakeRouting.emitRoutingChanged(btSpeaker)
        assertTrue(container.telemetry.value.isMasterOutputEnabled)

        assertEquals(
            Service.START_NOT_STICKY,
            service.onStartCommand(ExhaustServiceActions.createActionIntent(app, ExhaustServiceActions.ACTION_STOP), 0, 2),
        )
        assertEquals(ServiceLifecycleState.Stopped, container.serviceLifecycleState.value)

        assertEquals(
            Service.START_NOT_STICKY,
            service.onStartCommand(ExhaustServiceActions.createActionIntent(app, "com.evexhaust.android.action.TRIGGER_CHIME"), 0, 3),
        )
        assertFalse(container.audioTrackPlayer.isRunning)
        assertFalse(container.telemetry.value.isRunning)
        assertFalse(container.telemetry.value.isMasterOutputEnabled)
        assertEquals(
            listOf(
                "promote:${ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK}",
                "stopForeground:${ServiceCompat.STOP_FOREGROUND_REMOVE}",
                "stop:self",
                "stop:3",
            ),
            serviceShadow.order,
        )
    }

    @Test
    fun becomingNoisySafetyMuteAndRequestResumeNeverBypassGuardNeverTriggerIgnitionAndZeroBothChannels() {
        var nowNanos = 1_000_000_000L
        val clock = MonotonicClock { nowNanos }
        val localSink = FakeAudioSink()
        val localContainer = EvExhaustAppContainer.createDefault(
            context = app,
            config = EvExhaustContainerConfig(
                sinkFactory = { localSink },
                clock = clock,
                tickDispatcher = Dispatchers.Unconfined,
            ),
        )
        localContainer.updateAudioSettings(
            AudioControlSettings(
                ignitionCeremonyEnabled = true,
                speakerProfileEnabled = true,
                speakerProfile = SpeakerProfile.CAR_AUDIO,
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
            // Route starts PROBING_SILENT -> no ignition fired yet, exact 0 on both L and R.
            assertEquals(0L, localContainer.telemetry.value.ignitionTriggerSeq)
            val probeBlocks = localSink.permitAndAwaitWrites(3)
            assertTrue(probeBlocks.all { block -> block.all { it == 0.toShort() } })

            // Verify external BT A2DP route -> first stationary gate-open fires ignitionTriggerSeq once (0 -> 1).
            val btSpeaker = createTestAudioDevice(31, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Car BT")
            val phoneSpeaker = createTestAudioDevice(32, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Phone Speaker")
            localSink.fakeRouting.emitRoutingChanged(btSpeaker)
            assertTrue(localContainer.telemetry.value.isMasterOutputEnabled)
            assertEquals(1L, localContainer.telemetry.value.ignitionTriggerSeq)
            val ceremonyBlocks = localSink.permitAndAwaitWrites(20)
            assertTrue(
                "Expected audible ignition ceremony on first stationary gate-open",
                ceremonyBlocks.any { block -> block.any { it != 0.toShort() } },
            )

            // Trigger ACTION_AUDIO_BECOMING_NOISY -> safety mute latches (BT_DISCONNECTED) and writes exact 0 on BOTH L and R.
            app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(localContainer.telemetry.value.isSafetyMuted)
            assertFalse(localContainer.telemetry.value.isMasterOutputEnabled)
            assertFalse(localContainer.audioTrackPlayer.isOutputGateOpen)
            val noisyMutedBlocks = localSink.permitAndAwaitWrites(6)
            assertTrue(
                "Safety-muted blocks during BECOMING_NOISY must write exact 0 to both L and R",
                noisyMutedBlocks.all { block -> block.all { it == 0.toShort() } },
            )

            // Press remote Play/Pause while safety-muted on verified BT route -> invokes requestResume() ONLY,
            // clears safety mute without toggling user mute, and NEVER increments ignitionTriggerSeq!
            val callback = requireNotNull(localService.mediaSessionController.sessionCallback)
            callback.onPlay()
            assertFalse(localContainer.telemetry.value.isSafetyMuted)
            assertFalse(localContainer.telemetry.value.isUserMuted)
            assertTrue(localContainer.telemetry.value.isMasterOutputEnabled)
            assertEquals(1L, localContainer.telemetry.value.ignitionTriggerSeq)

            // Flip route to built-in speaker (blocked!) and press remote Play/Pause -> MUST NOT bypass SafetyAudioGuard!
            localSink.fakeRouting.emitRoutingChanged(phoneSpeaker)
            assertTrue(localContainer.telemetry.value.isSafetyMuted)
            assertFalse(localContainer.telemetry.value.isMasterOutputEnabled)
            nowNanos += 200_000_000L
            callback.onPlay()
            assertTrue(localContainer.telemetry.value.isSafetyMuted)
            assertFalse(localContainer.telemetry.value.isUserMuted)
            assertFalse(localContainer.telemetry.value.isMasterOutputEnabled)
            assertEquals(1L, localContainer.telemetry.value.ignitionTriggerSeq)
            val blockedBlocks = localSink.permitAndAwaitWrites(4)
            assertTrue(blockedBlocks.all { block -> block.all { it == 0.toShort() } })

            // Restore verified external BT route, trigger second BECOMING_NOISY, and verify direct
            // container.requestResume() also leaves ignitionTriggerSeq at 1 and zeros both channels while muted.
            localSink.fakeRouting.emitRoutingChanged(btSpeaker)
            app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(localContainer.telemetry.value.isSafetyMuted)
            val secondMutedBlocks = localSink.permitAndAwaitWrites(4)
            assertTrue(secondMutedBlocks.all { block -> block.all { it == 0.toShort() } })

            assertTrue(localContainer.requestResume())
            assertFalse(localContainer.telemetry.value.isSafetyMuted)
            assertTrue(localContainer.telemetry.value.isMasterOutputEnabled)
            assertEquals(1L, localContainer.telemetry.value.ignitionTriggerSeq)
        } finally {
            localController.destroy()
            localContainer.close()
        }
    }

    @Test
    fun manifestDeclaresExactElevenPermissionsAndSecureServiceConfig() {
        val packageInfo = app.packageManager.getPackageInfo(
            app.packageName,
            PackageManager.GET_PERMISSIONS or
                PackageManager.GET_SERVICES or
                PackageManager.GET_CONFIGURATIONS,
        )

        val expectedAllElevenPermissions = setOf(
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
            "android.permission.FOREGROUND_SERVICE_LOCATION",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.WAKE_LOCK",
            "android.permission.BLUETOOTH_SCAN",
            "android.permission.BLUETOOTH_CONNECT",
            "android.permission.BLUETOOTH",
            "android.permission.BLUETOOTH_ADMIN",
        )
        // On API 35, Android's PackageManager omits BLUETOOTH / BLUETOOTH_ADMIN due to maxSdkVersion="30".
        val expectedApi35ActivePermissions = expectedAllElevenPermissions - setOf(
            "android.permission.BLUETOOTH",
            "android.permission.BLUETOOTH_ADMIN",
        )
        val declaredPermissions = packageInfo.requestedPermissions?.toSet().orEmpty()
        val androidPermissions = declaredPermissions.filter { it.startsWith("android.permission.") }.toSet()
        val nonAndroidPermissions = declaredPermissions - androidPermissions
        assertEquals(expectedApi35ActivePermissions, androidPermissions)
        assertTrue(
            "Unexpected non-Android permissions: $nonAndroidPermissions",
            nonAndroidPermissions.all { it == "${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" },
        )

        val forbiddenPermissions = setOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.RECORD_AUDIO",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.READ_PHONE_STATE",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
            "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION",
            "android.permission.CAMERA",
        )
        assertTrue(declaredPermissions.intersect(forbiddenPermissions).isEmpty())

        val bleFeature = packageInfo.reqFeatures?.firstOrNull {
            it.name == PackageManager.FEATURE_BLUETOOTH_LE
        }
        assertNotNull("Expected optional bluetooth_le feature declaration", bleFeature)
        assertEquals(0, bleFeature!!.flags and FeatureInfo.FLAG_REQUIRED)

        val manifestFile = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate AndroidManifest.xml from ${File(".").absolutePath}")
        val doc = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }.newDocumentBuilder().parse(manifestFile)

        val androidNs = "http://schemas.android.com/apk/res/android"
        val permissionNodes = doc.getElementsByTagName("uses-permission")
        val xmlPermissionElements = (0 until permissionNodes.length)
            .map { permissionNodes.item(it) as Element }
            .associateBy { it.getAttributeNS(androidNs, "name") }

        assertEquals(expectedAllElevenPermissions, xmlPermissionElements.keys)
        assertTrue(xmlPermissionElements.keys.intersect(forbiddenPermissions).isEmpty())
        assertEquals(
            "neverForLocation",
            xmlPermissionElements.getValue("android.permission.BLUETOOTH_SCAN")
                .getAttributeNS(androidNs, "usesPermissionFlags"),
        )
        assertEquals(
            "30",
            xmlPermissionElements.getValue("android.permission.BLUETOOTH")
                .getAttributeNS(androidNs, "maxSdkVersion"),
        )
        assertEquals(
            "30",
            xmlPermissionElements.getValue("android.permission.BLUETOOTH_ADMIN")
                .getAttributeNS(androidNs, "maxSdkVersion"),
        )

        val featureNodes = doc.getElementsByTagName("uses-feature")
        val bleFeatureElement = (0 until featureNodes.length)
            .map { featureNodes.item(it) as Element }
            .firstOrNull { it.getAttributeNS(androidNs, "name") == PackageManager.FEATURE_BLUETOOTH_LE }
        assertNotNull(bleFeatureElement)
        assertEquals("false", bleFeatureElement!!.getAttributeNS(androidNs, "required"))

        assertEquals(0, app.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        assertEquals(EvExhaustApplication::class.java.name, app.applicationInfo.className)

        val fgsInfo = packageInfo.services?.firstOrNull { it.name == EvExhaustForegroundService::class.java.name }
        assertNotNull(fgsInfo)
        assertFalse(fgsInfo!!.exported)
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            fgsInfo.foregroundServiceType,
        )
    }

    @Test
    @Config(sdk = [30])
    fun manifestAtApi30IncludesLegacyBluetoothPermissionsWithinMaxSdk30() {
        val packageInfo = app.packageManager.getPackageInfo(
            app.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val declaredPermissions = packageInfo.requestedPermissions?.toSet().orEmpty()
        val androidPermissions = declaredPermissions.filter { it.startsWith("android.permission.") }.toSet()
        val expectedAllElevenPermissions = setOf(
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
            "android.permission.FOREGROUND_SERVICE_LOCATION",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.WAKE_LOCK",
            "android.permission.BLUETOOTH_SCAN",
            "android.permission.BLUETOOTH_CONNECT",
            "android.permission.BLUETOOTH",
            "android.permission.BLUETOOTH_ADMIN",
        )
        assertEquals(expectedAllElevenPermissions, androidPermissions)
    }
}
