package com.evexhaust.android.audio

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.telemetry.SynthControlSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class SafetyAudioGuardTest {
    private lateinit var audioManager: AudioManager
    private lateinit var routingController: AudioRoutingController
    private lateinit var engine: ExhaustSynthEngine
    private lateinit var guard: SafetyAudioGuard
    private lateinit var sink: FakeAudioSink
    private lateinit var player: AudioTrackPlayer

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        audioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.mode = AudioManager.MODE_NORMAL
        routingController = AudioRoutingController(audioManager)
        engine = ExhaustSynthEngine()
        guard = SafetyAudioGuard(app, audioManager, routingController)
        sink = FakeAudioSink()
        player = AudioTrackPlayer(engine, routingController) { sink }
        player.bindSafetyGuard(guard)
        player.updateControl(
            SynthControlSnapshot(
                speedKmh = 18f,
                throttleLoad = 0.5f,
                isExhaustMotionAudible = true,
                masterOutputEnabled = true,
            ),
        )
    }

    @After
    fun tearDown() {
        player.stop()
        guard.stop()
        routingController.stop()
    }

    @Test
    fun becomingNoisyLatchesBtDisconnectedAndNeverAutoResumesOnReconnect() {
        val app = RuntimeEnvironment.getApplication()
        val btSpeaker = createTestAudioDevice(601, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "JBL")
        routingController.start()
        guard.start()
        player.start()

        sink.fakeRouting.emitRoutingChanged(btSpeaker)
        assertTrue(player.isMasterOutputEnabled)
        val initialBlocks = sink.permitAndAwaitWrites(4)
        assertTrue(initialBlocks.any { block -> block.any { it != 0.toShort() } })

        app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(guard.isSafetyMuted)
        assertEquals(SafetyMuteReason.BT_DISCONNECTED, guard.muteReason)
        assertFalse(player.isMasterOutputEnabled)
        assertFalse(player.isOutputGateOpen)
        assertTrue(sink.permitAndAwaitWrites(3).all { block -> block.all { it == 0.toShort() } })

        // BT reconnects without user confirmation: MUST remain latched muted!
        sink.fakeRouting.emitRoutingChanged(btSpeaker)
        assertTrue(guard.isSafetyMuted)
        assertEquals(SafetyMuteReason.BT_DISCONNECTED, guard.muteReason)
        assertFalse(player.isMasterOutputEnabled)
        assertFalse(player.isOutputGateOpen)
        val stillMutedBlocks = sink.permitAndAwaitWrites(2)
        assertTrue(stillMutedBlocks.all { block -> block.all { it == 0.toShort() } })

        // Explicit user resume with confirmed external route unlocks exhaust.
        assertTrue(guard.requestResume())
        assertFalse(guard.isSafetyMuted)
        assertEquals(SafetyMuteReason.NONE, guard.muteReason)
        assertTrue(player.isMasterOutputEnabled)
        assertTrue(player.isOutputGateOpen)
        val resumedBlocks = sink.permitAndAwaitWrites(4)
        assertTrue(resumedBlocks.any { block -> block.any { it != 0.toShort() } })
    }

    @Test
    fun callModesLatchPhoneCallAndStayMutedAfterModeNormalUntilExplicitResumeAndExternalRoute() {
        val btSpeaker = createTestAudioDevice(701, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "BT-Call")
        val builtInSpeaker = createTestAudioDevice(702, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Speaker")
        val callModes = listOf(
            AudioManager.MODE_IN_CALL,
            AudioManager.MODE_IN_COMMUNICATION,
            AudioManager.MODE_RINGTONE,
        )

        routingController.start()
        guard.start()
        player.start()
        sink.fakeRouting.emitRoutingChanged(btSpeaker)
        assertTrue(player.isMasterOutputEnabled)

        for (callMode in callModes) {
            audioManager.mode = callMode
            assertTrue("Expected mute for call mode $callMode", guard.isSafetyMuted)
            assertEquals(SafetyMuteReason.PHONE_CALL, guard.muteReason)
            assertFalse(player.isMasterOutputEnabled)
            assertFalse(player.isOutputGateOpen)
            assertTrue(sink.permitAndAwaitWrites(3).all { block -> block.all { it == 0.toShort() } })

            // Resume attempt while still in call stays blocked
            assertFalse(guard.requestResume())
            assertTrue(guard.isSafetyMuted)
            assertEquals(SafetyMuteReason.PHONE_CALL, guard.muteReason)

            // Returning to MODE_NORMAL MUST NOT auto-resume
            audioManager.mode = AudioManager.MODE_NORMAL
            assertTrue("Must not auto-resume after $callMode -> MODE_NORMAL", guard.isSafetyMuted)
            assertEquals(SafetyMuteReason.PHONE_CALL, guard.muteReason)
            assertFalse(player.isMasterOutputEnabled)

            // Resume while routed to built-in speaker re-blocks as unverified route
            sink.fakeRouting.setRoutedDeviceWithoutCallback(builtInSpeaker)
            assertFalse(guard.requestResume())
            assertTrue(guard.isSafetyMuted)
            assertEquals(SafetyMuteReason.UNVERIFIED_OR_MISMATCHED_ROUTE, guard.muteReason)
            assertFalse(player.isMasterOutputEnabled)

            // Resume while route is null enters silent probe (blocked until callback confirms external)
            sink.fakeRouting.setRoutedDeviceWithoutCallback(null)
            assertFalse(guard.requestResume())
            assertEquals(RouteVerificationState.PROBING_SILENT, routingController.state.value.verificationState)
            assertFalse(player.isMasterOutputEnabled)

            // Once OnRoutingChangedListener confirms external BT device, output unlocks
            sink.fakeRouting.emitRoutingChanged(btSpeaker)
            assertFalse(guard.isSafetyMuted)
            assertTrue(player.isMasterOutputEnabled)
        }
    }

    @Test
    fun stopUnregistersNoisyReceiverAndModeListenerCleanlyAndIsIdempotent() {
        val app = RuntimeEnvironment.getApplication()
        routingController.start()
        guard.start()

        val noisyReceiversBefore = shadowOf(app).registeredReceivers.count { wrapper ->
            wrapper.intentFilter.hasAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        }
        assertEquals(1, noisyReceiversBefore)

        guard.stop()
        guard.stop()

        val noisyReceiversAfter = shadowOf(app).registeredReceivers.count { wrapper ->
            wrapper.intentFilter.hasAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        }
        assertEquals(0, noisyReceiversAfter)

        app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        shadowOf(Looper.getMainLooper()).idle()
        audioManager.mode = AudioManager.MODE_IN_CALL
        assertFalse(guard.isSafetyMuted)
        assertEquals(SafetyMuteReason.NONE, guard.muteReason)
    }
}
