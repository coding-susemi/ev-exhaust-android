package com.evexhaust.android.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AudioRoutingControllerTest {
    private lateinit var audioManager: AudioManager
    private lateinit var controller: AudioRoutingController

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        audioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        controller = AudioRoutingController(audioManager)
    }

    @After
    fun tearDown() {
        controller.stop()
    }

    @Test
    fun listsAllowedExternalAndWiredAuxTypesByDefaultAndRejectsInternalOrSco() {
        val devices = listOf(
            createTestAudioDevice(1, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Phone Speaker"),
            createTestAudioDevice(2, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, "Earpiece"),
            createTestAudioDevice(3, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Headset SCO"),
            createTestAudioDevice(10, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "JBL Flip 6"),
            createTestAudioDevice(11, AudioDeviceInfo.TYPE_BLE_SPEAKER, "LE Audio Speaker"),
            createTestAudioDevice(12, AudioDeviceInfo.TYPE_USB_DEVICE, "USB DAC"),
            createTestAudioDevice(13, AudioDeviceInfo.TYPE_AUX_LINE, "AUX Out"),
            createTestAudioDevice(14, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, "Wired AUX"),
            createTestAudioDevice(15, AudioDeviceInfo.TYPE_WIRED_HEADSET, "Wired Headset"),
            createTestAudioDevice(16, AudioDeviceInfo.TYPE_LINE_ANALOG, "Analog Line"),
            createTestAudioDevice(17, AudioDeviceInfo.TYPE_USB_HEADSET, "USB-C DAC"),
        )
        shadowOf(audioManager).setOutputDevices(devices)

        controller.start()

        val externals = controller.state.value.availableExternalOutputs
        assertEquals(
            listOf(
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLE_SPEAKER,
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_AUX_LINE,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_LINE_ANALOG,
                AudioDeviceInfo.TYPE_USB_HEADSET,
            ),
            externals.map { it.type },
        )
        assertTrue(externals.all { it.isAllowedExternal })
        assertFalse(AudioRoutingController.isAllowedExternalType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertFalse(AudioRoutingController.isAllowedExternalType(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE))
        assertFalse(AudioRoutingController.isAllowedExternalType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
    }

    @Test
    fun verifiesAllExternalAndWiredAuxTypesAndBlocksDisallowedOutputs() {
        val fakeRouting = FakeAudioRouting()
        controller.start()
        controller.attachRouting(fakeRouting)
        assertEquals(RouteVerificationState.PROBING_SILENT, controller.state.value.verificationState)

        val allowedTypes = listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_AUX_LINE,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_USB_HEADSET,
        )
        for ((index, type) in allowedTypes.withIndex()) {
            val device = createTestAudioDevice(20 + index, type, "Ext-$type")
            fakeRouting.emitRoutingChanged(device)
            assertEquals(
                "Expected VERIFIED_EXTERNAL for type $type",
                RouteVerificationState.VERIFIED_EXTERNAL,
                controller.state.value.verificationState,
            )
            assertEquals(20 + index, controller.state.value.routedDeviceId)
            assertEquals(type, controller.state.value.routedDeviceType)
            assertEquals("Ext-$type", controller.state.value.routedDeviceName)
        }

        val blockedTypes = listOf(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        )
        for ((index, type) in blockedTypes.withIndex()) {
            val device = createTestAudioDevice(50 + index, type, "Blocked-$type")
            fakeRouting.emitRoutingChanged(device)
            assertEquals(
                "Expected BLOCKED_UNVERIFIED_OR_MISMATCH for type $type",
                RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH,
                controller.state.value.verificationState,
            )
        }

        fakeRouting.emitRoutingChanged(null)
        assertEquals(RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH, controller.state.value.verificationState)
        assertNull(controller.state.value.routedDeviceId)
    }

    @Test
    fun pinnedPreferredDeviceRequiresExactDeviceIdMatchAndNullAllowsSystemDefault() {
        val speakerA = createTestAudioDevice(101, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "BT-A")
        val speakerB = createTestAudioDevice(102, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "BT-B")
        val fakeRouting = FakeAudioRouting()

        controller.start()
        controller.attachRouting(fakeRouting)

        assertTrue(controller.setPreferredDevice(speakerA))
        assertEquals(speakerA, fakeRouting.preferredDevice)
        assertEquals(RouteVerificationState.PROBING_SILENT, controller.state.value.verificationState)

        fakeRouting.emitRoutingChanged(speakerB)
        assertEquals(RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH, controller.state.value.verificationState)

        fakeRouting.emitRoutingChanged(speakerA)
        assertEquals(RouteVerificationState.VERIFIED_EXTERNAL, controller.state.value.verificationState)

        assertTrue(controller.setPreferredDevice(null))
        assertNull(fakeRouting.preferredDevice)
        // Android is already routed to speakerA, so switching to system default verifies immediately without deadlocking.
        assertEquals(RouteVerificationState.VERIFIED_EXTERNAL, controller.state.value.verificationState)

        fakeRouting.emitRoutingChanged(speakerB)
        assertEquals(RouteVerificationState.VERIFIED_EXTERNAL, controller.state.value.verificationState)
    }

    @Test
    fun setPreferredDeviceWhenAlreadyRoutedToAuxVerifiesImmediatelyWithoutProbingDeadlock() {
        val usbAux = createTestAudioDevice(301, AudioDeviceInfo.TYPE_USB_HEADSET, "Samsung USB-C DAC")
        val wiredAux = createTestAudioDevice(302, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, "Car 3.5mm AUX")
        val fakeRouting = FakeAudioRouting()

        controller.start()
        controller.attachRouting(fakeRouting)

        // Android is ALREADY routed to USB-C AUX and will not re-fire OnRoutingChangedListener on setPreferredDevice.
        fakeRouting.setRoutedDeviceWithoutCallback(usbAux)
        assertTrue(controller.setPreferredDevice(usbAux))
        assertEquals(RouteVerificationState.VERIFIED_EXTERNAL, controller.state.value.verificationState)
        assertEquals(301, controller.state.value.routedDeviceId)
        assertEquals(AudioDeviceInfo.TYPE_USB_HEADSET, controller.state.value.routedDeviceType)

        // Same check for wired 3.5mm headphones AUX.
        fakeRouting.setRoutedDeviceWithoutCallback(wiredAux)
        assertTrue(controller.setPreferredDevice(wiredAux))
        assertEquals(RouteVerificationState.VERIFIED_EXTERNAL, controller.state.value.verificationState)
        assertEquals(302, controller.state.value.routedDeviceId)
        assertEquals(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, controller.state.value.routedDeviceType)
    }

    @Test
    fun removingPinnedBluetoothClearsStalePreferredDeviceSoSubsequentAuxVerifies() {
        val btSpeaker = createTestAudioDevice(201, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Moto BT")
        val usbAux = createTestAudioDevice(202, AudioDeviceInfo.TYPE_USB_HEADSET, "Car AUX DAC")
        val fakeRouting = FakeAudioRouting()
        shadowOf(audioManager).setOutputDevices(listOf(btSpeaker))

        controller.start()
        controller.attachRouting(fakeRouting)
        controller.setPreferredDevice(btSpeaker)
        fakeRouting.emitRoutingChanged(btSpeaker)
        assertEquals(RouteVerificationState.VERIFIED_EXTERNAL, controller.state.value.verificationState)
        assertEquals(201, controller.state.value.preferredDeviceId)
        assertEquals(1, fakeRouting.registeredListenerCount)

        shadowOf(audioManager).removeOutputDevice(btSpeaker, true)

        assertEquals(RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH, controller.state.value.verificationState)
        assertEquals(RouteBlockCause.EXTERNAL_DEVICE_REMOVED, controller.state.value.blockCause)
        assertNull(controller.state.value.routedDeviceId)
        assertNull(controller.state.value.preferredDeviceId)
        assertNull(controller.state.value.preferredDeviceName)
        assertNull(fakeRouting.preferredDevice)

        // Plugging in AUX afterwards is NOT blocked as MISMATCH by stale BT preferredDeviceId.
        fakeRouting.setRoutedDeviceWithoutCallback(usbAux)
        shadowOf(audioManager).addOutputDevice(usbAux, true)
        assertEquals(RouteVerificationState.VERIFIED_EXTERNAL, controller.state.value.verificationState)
        assertEquals(202, controller.state.value.routedDeviceId)

        controller.stop()
        assertEquals(0, fakeRouting.registeredListenerCount)
    }

    @Test
    fun usbHeadsetAllowedByDefaultWithTrueFlagAndBlockedWhenToggleDisabled() {
        val usbHeadset = createTestAudioDevice(id = 44, type = AudioDeviceInfo.TYPE_USB_HEADSET, productName = "USB-C DAC")
        shadowOf(audioManager).setOutputDevices(listOf(usbHeadset))

        controller.start()
        assertEquals(listOf(44), controller.state.value.availableExternalOutputs.map { it.id })
        assertTrue(controller.state.value.availableExternalOutputs.single().isAllowedExternal)
        assertTrue(AudioRoutingController.isAllowedExternalType(AudioDeviceInfo.TYPE_USB_HEADSET))

        controller.setAllowUsbHeadsetAsExternal(false)
        assertTrue(controller.state.value.availableExternalOutputs.isEmpty())
        assertFalse(AudioRoutingController.isAllowedExternalType(AudioDeviceInfo.TYPE_USB_HEADSET, allowUsbHeadset = false))

        controller.setAllowUsbHeadsetAsExternal(true)
        assertEquals(listOf(44), controller.state.value.availableExternalOutputs.map { it.id })
        assertTrue(controller.state.value.availableExternalOutputs.single().isAllowedExternal)
        controller.stop()
    }
}
