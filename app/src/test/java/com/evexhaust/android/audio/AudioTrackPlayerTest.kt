package com.evexhaust.android.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.SynthControlSnapshot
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
class AudioTrackPlayerTest {
    private lateinit var audioManager: AudioManager
    private lateinit var routingController: AudioRoutingController
    private lateinit var engine: ExhaustSynthEngine
    private var activePlayer: AudioTrackPlayer? = null
    private var activeGuard: SafetyAudioGuard? = null

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        audioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        routingController = AudioRoutingController(audioManager)
        engine = ExhaustSynthEngine()
    }

    @After
    fun tearDown() {
        activePlayer?.stop()
        activeGuard?.stop()
        routingController.stop()
    }

    @Test
    fun streamsExactZeroStereoPcmDuringSilentProbeAndDuplicatesMonoToStereoAfterVerification() {
        val externalTypes = listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_AUX_LINE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
        )

        val expectedStereoShorts = AudioTrackConfig.DEFAULT_BLOCK_SIZE_FRAMES * 2
        for ((index, deviceType) in externalTypes.withIndex()) {
            val freshEngine = ExhaustSynthEngine()
            val freshRouting = AudioRoutingController(audioManager)
            val sink = FakeAudioSink()
            val player = AudioTrackPlayer(freshEngine, freshRouting) { sink }
            player.updateControl(audibleRidingSnapshot())

            freshRouting.start()
            player.start()
            try {
                assertFalse(player.isMasterOutputEnabled)
                assertFalse(player.isOutputGateOpen)
                assertFalse(player.outputGateOpen.value)

                val probeBlocks = sink.permitAndAwaitWrites(3)
                assertTrue(
                    "Expected all-zero silent stereo probe PCM for type $deviceType",
                    probeBlocks.all { block -> block.size == expectedStereoShorts && block.all { it == 0.toShort() } },
                )

                val extDevice = createTestAudioDevice(300 + index, deviceType, "Ext-$deviceType")
                sink.fakeRouting.emitRoutingChanged(extDevice)

                assertTrue(player.isMasterOutputEnabled)
                assertTrue(player.isOutputGateOpen)
                assertTrue(player.outputGateOpen.value)
                val activeBlocks = sink.permitAndAwaitWrites(4)
                assertTrue(
                    "Expected non-zero PCM after verifying type $deviceType",
                    activeBlocks.any { block -> block.any { it != 0.toShort() } },
                )
                for (block in activeBlocks) {
                    assertEquals(expectedStereoShorts, block.size)
                    for (i in 0 until block.size step 2) {
                        assertEquals("Stereo L and R must match at frame ${i / 2}", block[i], block[i + 1])
                    }
                }
            } finally {
                player.stop()
                freshRouting.stop()
            }
        }
    }

    @Test
    fun androidAudioTrackSinkUsesStereoLowLatencyMediaConfigWithFallbackAndNeverRequestsAudioFocus() {
        val sink = AndroidAudioTrackSink()
        try {
            val expectedMinBuffer = maxOf(
                AudioTrack.getMinBufferSize(
                    48_000,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ),
                480 * 2 * Short.SIZE_BYTES * 4,
            )

            assertEquals(AudioAttributes.USAGE_MEDIA, sink.audioTrack.audioAttributes.usage)
            assertEquals(AudioAttributes.CONTENT_TYPE_MUSIC, sink.audioTrack.audioAttributes.contentType)
            assertEquals(AudioFormat.CHANNEL_OUT_STEREO, sink.config.channelMask)
            assertEquals(2, sink.config.channelCount)
            assertEquals(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY, sink.config.performanceMode)
            assertEquals(48_000, sink.audioTrack.sampleRate)
            assertEquals(AudioFormat.ENCODING_PCM_16BIT, sink.audioTrack.audioFormat)
            assertTrue(sink.bufferSizeBytes >= expectedMinBuffer)
            assertNull(shadowOf(audioManager).lastAudioFocusRequest)
        } finally {
            sink.pause()
            sink.flush()
            sink.release()
        }

        // Low-latency init failure cleanly falls back to PERFORMANCE_MODE_NONE.
        val requestedModes = mutableListOf<Int>()
        val fallbackSink = AndroidAudioTrackSink(
            trackFactory = { cfg, bufBytes, mode ->
                requestedModes += mode
                if (mode == AudioTrack.PERFORMANCE_MODE_LOW_LATENCY) {
                    throw UnsupportedOperationException("USB DAC rejected low-latency track")
                }
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(cfg.usage)
                            .setContentType(cfg.contentType)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(cfg.sampleRateHz)
                            .setChannelMask(cfg.channelMask)
                            .setEncoding(cfg.encoding)
                            .build(),
                    )
                    .setTransferMode(cfg.transferMode)
                    .setPerformanceMode(mode)
                    .setBufferSizeInBytes(bufBytes)
                    .build()
            },
        )
        try {
            assertEquals(
                listOf(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY, AudioTrack.PERFORMANCE_MODE_NONE),
                requestedModes,
            )
            assertEquals(AudioTrack.PERFORMANCE_MODE_NONE, fallbackSink.effectivePerformanceMode)
        } finally {
            fallbackSink.release()
        }
    }

    @Test
    fun midRideFlipToBuiltInSpeakerOrMismatchedPinnedDeviceBlocksExhaust() {
        val app = RuntimeEnvironment.getApplication()
        val btPinned = createTestAudioDevice(401, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Pinned BT")
        val btOther = createTestAudioDevice(402, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Other BT")
        val builtInSpeaker = createTestAudioDevice(403, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Speaker")

        val sink = FakeAudioSink()
        val guard = SafetyAudioGuard(app, audioManager, routingController)
        val player = AudioTrackPlayer(engine, routingController) { sink }
        activeGuard = guard
        activePlayer = player

        player.bindSafetyGuard(guard)
        player.updateControl(audibleRidingSnapshot())
        routingController.setPreferredDevice(btPinned)
        routingController.start()
        guard.start()
        player.start()

        sink.fakeRouting.emitRoutingChanged(btPinned)
        assertTrue(player.isMasterOutputEnabled)
        val runningBlocks = sink.permitAndAwaitWrites(4)
        assertTrue(runningBlocks.any { block -> block.any { it != 0.toShort() } })

        // Flip to mismatched A2DP device while btPinned is pinned
        sink.fakeRouting.emitRoutingChanged(btOther)
        assertEquals(RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH, routingController.state.value.verificationState)
        assertTrue(guard.isSafetyMuted)
        assertEquals(SafetyMuteReason.UNVERIFIED_OR_MISMATCHED_ROUTE, guard.muteReason)
        assertFalse(player.isMasterOutputEnabled)
        assertFalse(player.isOutputGateOpen)

        val mismatchBlocks = sink.permitAndAwaitWrites(3)
        assertTrue(mismatchBlocks.all { block -> block.all { it == 0.toShort() } })

        // Recover back to pinned BT, then flip to built-in speaker
        sink.fakeRouting.emitRoutingChanged(btPinned)
        assertTrue(guard.requestResume())
        assertTrue(player.isMasterOutputEnabled)

        sink.fakeRouting.emitRoutingChanged(builtInSpeaker)
        assertEquals(RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH, routingController.state.value.verificationState)
        assertTrue(guard.isSafetyMuted)
        assertEquals(SafetyMuteReason.UNVERIFIED_OR_MISMATCHED_ROUTE, guard.muteReason)
        assertFalse(player.isMasterOutputEnabled)
        assertFalse(player.isOutputGateOpen)

        val speakerBlocks = sink.permitAndAwaitWrites(3)
        assertTrue(speakerBlocks.all { block -> block.all { it == 0.toShort() } })
    }

    @Test
    fun simulatorDefaultsToExternalVerificationUnlessPreviewOptInAndGpsRideAlwaysBlocksSpeaker() {
        val app = RuntimeEnvironment.getApplication()
        val speaker = createTestAudioDevice(501, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Speaker")
        val sink = FakeAudioSink()
        val guard = SafetyAudioGuard(app, audioManager, routingController)
        val player = AudioTrackPlayer(engine, routingController) { sink }
        activeGuard = guard
        activePlayer = player

        player.bindSafetyGuard(guard)
        player.setPlaybackMode(PlaybackMode.SIMULATOR)
        player.updateControl(audibleRidingSnapshot())
        routingController.start()
        guard.start()
        player.start()

        // Default SIMULATOR blocks built-in speaker
        sink.fakeRouting.emitRoutingChanged(speaker)
        assertFalse(player.isMasterOutputEnabled)
        assertTrue(guard.isSafetyMuted)

        // Explicit opt-in allows SIMULATOR preview on speaker after user resume
        player.setAllowPhoneSpeakerPreview(true)
        assertTrue(guard.requestResume())
        assertTrue(player.isMasterOutputEnabled)
        val previewBlocks = sink.permitAndAwaitWrites(4)
        assertTrue(previewBlocks.any { block -> block.any { it != 0.toShort() } })

        // Switching to GPS_RIDE MUST ignore allowPhoneSpeakerPreview and block built-in speaker
        player.setPlaybackMode(PlaybackMode.GPS_RIDE)
        assertFalse(player.isMasterOutputEnabled)
        assertTrue(guard.isSafetyMuted)
        assertEquals(SafetyMuteReason.UNVERIFIED_OR_MISMATCHED_ROUTE, guard.muteReason)
        assertFalse(player.isOutputGateOpen)
        val gpsBlockedBlocks = sink.permitAndAwaitWrites(3)
        assertTrue(gpsBlockedBlocks.all { block -> block.all { it == 0.toShort() } })
    }

    @Test
    fun stopAlwaysRunsPauseFlushReleaseAndIsIdempotent() {
        val sink = FakeAudioSink(pauseException = IllegalStateException("pause failed"))
        val player = AudioTrackPlayer(engine, routingController) { sink }
        activePlayer = player

        routingController.start()
        player.start()
        sink.permitAndAwaitWrites(1)

        try {
            player.stop()
        } catch (_: IllegalStateException) {
            // Expected from pauseException; finally blocks must still run flush() and release().
        }

        assertEquals(listOf("play", "pause", "flush", "release"), sink.lifecycleEvents)
        assertEquals(0, sink.fakeRouting.registeredListenerCount)
        assertFalse(player.isRunning)

        // Second stop() is a clean no-op
        player.stop()
        assertEquals(listOf("play", "pause", "flush", "release"), sink.lifecycleEvents)
    }

    @Test
    fun externalVerifiedRouteAppliesProportionalLoudnessBoost1xTo5xAndAudioSinkReleasesSafely() {
        val btDevice = createTestAudioDevice(601, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Car BT")
        val speaker = createTestAudioDevice(602, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Phone Speaker")
        val sink = FakeAudioSink()
        val player = AudioTrackPlayer(engine, routingController) { sink }
        activePlayer = player

        player.setPlaybackMode(PlaybackMode.SIMULATOR)
        player.setAllowPhoneSpeakerPreview(true)
        player.updateControl(audibleRidingSnapshot().copy(outputBoostMultiplier = 2.0f))
        routingController.start()
        player.start()

        assertEquals(0, sink.appliedBoostGainsMb.lastOrNull() ?: 0)

        sink.fakeRouting.emitRoutingChanged(speaker)
        assertEquals(0, sink.appliedBoostGainsMb.last())

        sink.fakeRouting.emitRoutingChanged(btDevice)
        assertEquals(350, sink.appliedBoostGainsMb.last())

        player.updateControl(audibleRidingSnapshot().copy(outputBoostMultiplier = 1.0f))
        assertEquals(0, sink.appliedBoostGainsMb.last())

        player.updateControl(audibleRidingSnapshot().copy(outputBoostMultiplier = 3.0f))
        assertEquals(700, sink.appliedBoostGainsMb.last())

        player.updateControl(audibleRidingSnapshot().copy(outputBoostMultiplier = 4.0f))
        assertEquals(1050, sink.appliedBoostGainsMb.last())

        player.updateControl(audibleRidingSnapshot().copy(outputBoostMultiplier = 5.0f))
        assertEquals(1400, sink.appliedBoostGainsMb.last())

        player.updateControl(audibleRidingSnapshot().copy(outputBoostMultiplier = 9.0f))
        assertEquals(1400, sink.appliedBoostGainsMb.last())

        player.setSafetyMuted(true)
        assertEquals(0, sink.appliedBoostGainsMb.last())
    }

    @Test
    fun androidAudioTrackSinkReleasesLoudnessEffectClampsTo1400MbAndIgnoresUnsupportedFactoryFailures() {
        val events = mutableListOf<String>()
        val fakeEffect = object : OutputLoudnessEffect {
            override fun setTargetGain(gainMb: Int) {
                events += "gain:$gainMb"
            }

            override fun setEnabled(enabled: Boolean) {
                events += "enabled:$enabled"
            }

            override fun release() {
                events += "release"
            }
        }
        val sink = AndroidAudioTrackSink(loudnessEffectFactory = { fakeEffect })
        try {
            sink.setOutputBoostGainMb(350)
            sink.setOutputBoostGainMb(0)
            sink.setOutputBoostGainMb(2000)
        } finally {
            sink.release()
        }
        assertEquals(
            listOf("gain:350", "enabled:true", "gain:0", "enabled:false", "gain:1400", "enabled:true", "enabled:false", "release"),
            events,
        )

        val fallbackSink = AndroidAudioTrackSink(loudnessEffectFactory = { throw UnsupportedOperationException("no effect") })
        try {
            fallbackSink.setOutputBoostGainMb(1400)
            fallbackSink.setOutputBoostGainMb(0)
        } finally {
            fallbackSink.release()
        }
    }

    @Test
    fun stereoSpatializerRunsOnlyForSpatialProfilesWhileDisabledAndCompactStayMono() {
        val btDevice = createTestAudioDevice(701, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Car Stereo")

        // 1) CAR_AUDIO + speakerProfileEnabled = true -> L != R
        run {
            val freshEngine = ExhaustSynthEngine()
            val freshRouting = AudioRoutingController(audioManager)
            val sink = FakeAudioSink()
            val player = AudioTrackPlayer(freshEngine, freshRouting) { sink }
            player.updateControl(
                audibleRidingSnapshot().copy(
                    speakerProfileEnabled = true,
                    speakerProfile = SpeakerProfile.CAR_AUDIO,
                ),
            )
            freshRouting.start()
            player.start()
            try {
                sink.fakeRouting.emitRoutingChanged(btDevice)
                val blocks = sink.permitAndAwaitWrites(8)
                val hasStereoDifference = blocks.any { block ->
                    var diff = false
                    for (i in 0 until block.size step 2) {
                        if (block[i] != block[i + 1]) {
                            diff = true
                            break
                        }
                    }
                    diff
                }
                assertTrue("Expected L != R for CAR_AUDIO with speakerProfileEnabled=true", hasStereoDifference)
            } finally {
                player.stop()
                freshRouting.stop()
            }
        }

        // 2) COMPACT_EXTERNAL + speakerProfileEnabled = true -> exact L == R
        run {
            val freshEngine = ExhaustSynthEngine()
            val freshRouting = AudioRoutingController(audioManager)
            val sink = FakeAudioSink()
            val player = AudioTrackPlayer(freshEngine, freshRouting) { sink }
            player.updateControl(
                audibleRidingSnapshot().copy(
                    speakerProfileEnabled = true,
                    speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
                ),
            )
            freshRouting.start()
            player.start()
            try {
                sink.fakeRouting.emitRoutingChanged(btDevice)
                val blocks = sink.permitAndAwaitWrites(8)
                assertTrue(blocks.any { block -> block.any { it != 0.toShort() } })
                for (block in blocks) {
                    for (i in 0 until block.size step 2) {
                        assertEquals("COMPACT_EXTERNAL must emit identical L and R", block[i], block[i + 1])
                    }
                }
            } finally {
                player.stop()
                freshRouting.stop()
            }
        }

        // 3) speakerProfileEnabled = false -> exact L == R even when speakerProfile is CAR_AUDIO
        run {
            val freshEngine = ExhaustSynthEngine()
            val freshRouting = AudioRoutingController(audioManager)
            val sink = FakeAudioSink()
            val player = AudioTrackPlayer(freshEngine, freshRouting) { sink }
            player.updateControl(
                audibleRidingSnapshot().copy(
                    speakerProfileEnabled = false,
                    speakerProfile = SpeakerProfile.CAR_AUDIO,
                ),
            )
            freshRouting.start()
            player.start()
            try {
                sink.fakeRouting.emitRoutingChanged(btDevice)
                val blocks = sink.permitAndAwaitWrites(8)
                assertTrue(blocks.any { block -> block.any { it != 0.toShort() } })
                for (block in blocks) {
                    for (i in 0 until block.size step 2) {
                        assertEquals("Disabled speaker profile must emit identical L and R", block[i], block[i + 1])
                    }
                }
            } finally {
                player.stop()
                freshRouting.stop()
            }
        }
    }

    @Test
    fun speakerProfileLoudnessGainPolicyCapsCompactAt300MbZeroesHeadphonesAndPreservesCarAudio1400Mb() {
        val btDevice = createTestAudioDevice(710, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "External BT")
        val sink = FakeAudioSink()
        val player = AudioTrackPlayer(engine, routingController) { sink }
        activePlayer = player

        player.updateControl(
            audibleRidingSnapshot().copy(
                speakerProfileEnabled = true,
                speakerProfile = SpeakerProfile.CAR_AUDIO,
                outputBoostMultiplier = 5.0f,
            ),
        )
        routingController.start()
        player.start()
        sink.fakeRouting.emitRoutingChanged(btDevice)

        // CAR_AUDIO + speakerProfileEnabled=true preserves exact 0..1400 mB curve.
        assertEquals(1400, sink.appliedBoostGainsMb.last())
        player.updateControl(
            audibleRidingSnapshot().copy(
                speakerProfileEnabled = true,
                speakerProfile = SpeakerProfile.CAR_AUDIO,
                outputBoostMultiplier = 2.0f,
            ),
        )
        assertEquals(350, sink.appliedBoostGainsMb.last())

        // HEADPHONES_HELMET + speakerProfileEnabled=true forces 0 mB even at 5.0x boost.
        player.updateControl(
            audibleRidingSnapshot().copy(
                speakerProfileEnabled = true,
                speakerProfile = SpeakerProfile.HEADPHONES_HELMET,
                outputBoostMultiplier = 5.0f,
            ),
        )
        assertEquals(0, sink.appliedBoostGainsMb.last())

        // COMPACT_EXTERNAL + speakerProfileEnabled=true smoothly scales within 0..300 mB.
        val compactCases = listOf(1.0f to 0, 2.0f to 75, 3.0f to 150, 4.0f to 225, 5.0f to 300, 9.0f to 300)
        for ((multiplier, expectedGainMb) in compactCases) {
            player.updateControl(
                audibleRidingSnapshot().copy(
                    speakerProfileEnabled = true,
                    speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
                    outputBoostMultiplier = multiplier,
                ),
            )
            val actualGain = sink.appliedBoostGainsMb.last()
            assertEquals("Unexpected COMPACT_EXTERNAL gain at ${multiplier}x", expectedGainMb, actualGain)
            assertTrue("COMPACT_EXTERNAL gain must never exceed 300 mB", actualGain <= 300)
        }

        // Safety mute writes exact 0 to BOTH L and R even after CAR_AUDIO stereo spatializer was active.
        player.updateControl(
            audibleRidingSnapshot().copy(
                speakerProfileEnabled = true,
                speakerProfile = SpeakerProfile.CAR_AUDIO,
                outputBoostMultiplier = 5.0f,
            ),
        )
        sink.permitAndAwaitWrites(4)
        player.setSafetyMuted(true)
        assertEquals(0, sink.appliedBoostGainsMb.last())
        val mutedBlocks = sink.permitAndAwaitWrites(4)
        assertTrue(
            "Safety-muted stereo blocks must be exact 0 on both L and R",
            mutedBlocks.all { block -> block.all { it == 0.toShort() } },
        )
    }

    @Test
    fun outdoorMaxLoudnessUnlocksCompactExternalTo1400MbAndKeepsHeadphonesHelmetAtZeroMb() {
        val btDevice = createTestAudioDevice(715, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Compact Outdoor BT")
        val sink = FakeAudioSink()
        val player = AudioTrackPlayer(engine, routingController) { sink }
        activePlayer = player

        player.updateControl(
            audibleRidingSnapshot().copy(
                speakerProfileEnabled = true,
                speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
                outputBoostMultiplier = 5.0f,
                outdoorMaxLoudnessEnabled = false,
            ),
        )
        routingController.start()
        player.start()
        sink.fakeRouting.emitRoutingChanged(btDevice)
        assertEquals(300, sink.appliedBoostGainsMb.last())

        val outdoorCompactCases = listOf(1.0f to 0, 2.0f to 350, 3.0f to 700, 4.0f to 1050, 5.0f to 1400, 9.0f to 1400)
        for ((multiplier, expectedGainMb) in outdoorCompactCases) {
            player.updateControl(
                audibleRidingSnapshot().copy(
                    speakerProfileEnabled = true,
                    speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
                    outputBoostMultiplier = multiplier,
                    outdoorMaxLoudnessEnabled = true,
                ),
            )
            assertEquals("Outdoor COMPACT_EXTERNAL gain at ${multiplier}x", expectedGainMb, sink.appliedBoostGainsMb.last())
        }

        for (multiplier in listOf(1.0f, 2.0f, 5.0f, 9.0f)) {
            player.updateControl(
                audibleRidingSnapshot().copy(
                    speakerProfileEnabled = true,
                    speakerProfile = SpeakerProfile.HEADPHONES_HELMET,
                    outputBoostMultiplier = multiplier,
                    outdoorMaxLoudnessEnabled = true,
                ),
            )
            assertEquals("HEADPHONES_HELMET must stay 0 mB even in outdoor mode at ${multiplier}x", 0, sink.appliedBoostGainsMb.last())
        }

        player.updateControl(
            audibleRidingSnapshot().copy(
                speakerProfileEnabled = true,
                speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
                outputBoostMultiplier = 5.0f,
                outdoorMaxLoudnessEnabled = false,
            ),
        )
        assertEquals(300, sink.appliedBoostGainsMb.last())
    }

    @Test
    fun monoSinkFallbackStillRendersMonoBlocksCleanly() {
        val btDevice = createTestAudioDevice(720, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Mono BT")
        val monoConfig = AudioTrackConfig(channelMask = AudioFormat.CHANNEL_OUT_MONO)
        val sink = FakeAudioSink(config = monoConfig)
        val player = AudioTrackPlayer(engine, routingController) { sink }
        activePlayer = player

        player.updateControl(audibleRidingSnapshot())
        routingController.start()
        player.start()
        sink.fakeRouting.emitRoutingChanged(btDevice)

        val blocks = sink.permitAndAwaitWrites(4)
        assertTrue(blocks.all { it.size == AudioTrackConfig.DEFAULT_BLOCK_SIZE_FRAMES })
        assertTrue(blocks.any { block -> block.any { it != 0.toShort() } })
    }

    private fun audibleRidingSnapshot(): SynthControlSnapshot =
        SynthControlSnapshot(
            speedKmh = 20f,
            throttleLoad = 0.6f,
            isExhaustMotionAudible = true,
            masterOutputEnabled = true,
        )
}
