package com.evexhaust.android.audio

import android.os.Process
import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.telemetry.OutputBoost
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.SynthControlSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

enum class PlaybackMode {
    GPS_RIDE,
    SIMULATOR,
}

class AudioTrackPlayer(
    private val engine: ExhaustSynthEngine,
    private val routingController: AudioRoutingController,
    private val sinkFactory: () -> AudioSink = { AndroidAudioTrackSink() },
) {
    private val lifecycleLock = Any()
    private val running = AtomicBoolean(false)
    private val verifiedOutputGate = AtomicBoolean(false)
    private val mutableOutputGateOpen = MutableStateFlow(false)
    private val safetyMuted = AtomicBoolean(false)
    @Volatile
    private var playbackMode: PlaybackMode = PlaybackMode.GPS_RIDE
    private val allowPhoneSpeakerPreviewRef = AtomicBoolean(false)
    private val desiredControlRef = AtomicReference(SynthControlSnapshot())

    private val monoRenderBuffer = ShortArray(AudioTrackConfig.DEFAULT_BLOCK_SIZE_FRAMES)
    private val stereoRenderBuffer = ShortArray(AudioTrackConfig.DEFAULT_BLOCK_SIZE_FRAMES * 2)
    private val stereoSilenceBuffer = ShortArray(AudioTrackConfig.DEFAULT_BLOCK_SIZE_FRAMES * 2)

    @Volatile
    private var activeSink: AudioSink? = null
    private var audioThread: Thread? = null
    private var boundSafetyGuard: SafetyAudioGuard? = null

    private val routingListener: (AudioRoutingState) -> Unit = {
        recomputeOutputGate()
    }

    private val safetyListener: (SafetyAudioState) -> Unit = { safetyState ->
        setSafetyMuted(safetyState.isSafetyMuted)
    }

    val isRunning: Boolean
        get() = running.get()

    val isOutputGateOpen: Boolean
        get() = verifiedOutputGate.get()

    val outputGateOpen: StateFlow<Boolean> = mutableOutputGateOpen.asStateFlow()

    val isMasterOutputEnabled: Boolean
        get() = desiredControlRef.get().masterOutputEnabled && verifiedOutputGate.get()

    fun isExternalRouteRequired(): Boolean =
        when (playbackMode) {
            PlaybackMode.GPS_RIDE -> true
            PlaybackMode.SIMULATOR -> !allowPhoneSpeakerPreviewRef.get()
        }

    fun bindSafetyGuard(guard: SafetyAudioGuard) {
        synchronized(lifecycleLock) {
            boundSafetyGuard?.removeStateListener(safetyListener)
            boundSafetyGuard = guard
            guard.setExternalRouteRequired(::isExternalRouteRequired)
            guard.addStateListener(safetyListener)
            setSafetyMuted(guard.isSafetyMuted)
        }
    }

    fun setPlaybackMode(mode: PlaybackMode) {
        playbackMode = mode
        boundSafetyGuard?.reevaluateCurrentRoute()
        recomputeOutputGate()
    }

    fun setAllowPhoneSpeakerPreview(allowed: Boolean) {
        allowPhoneSpeakerPreviewRef.set(allowed)
        boundSafetyGuard?.reevaluateCurrentRoute()
        recomputeOutputGate()
    }

    fun setSafetyMuted(muted: Boolean) {
        safetyMuted.set(muted)
        recomputeOutputGate()
    }

    fun updateControl(snapshot: SynthControlSnapshot) {
        desiredControlRef.set(snapshot)
        pushEffectiveControl()
    }

    fun start() {
        synchronized(lifecycleLock) {
            if (running.get()) return
            val sink = sinkFactory()
            activeSink = sink
            setOutputGateOpen(false)
            pushEffectiveControl()
            routingController.addStateListener(routingListener)
            routingController.attachRouting(sink.routing)
            recomputeOutputGate()

            running.set(true)
            val thread = Thread({ runAudioLoop(sink) }, AUDIO_THREAD_NAME).apply {
                isDaemon = true
            }
            audioThread = thread
            thread.start()
        }
    }

    fun stop() {
        val threadToJoin: Thread?
        val sinkToRelease: AudioSink?
        synchronized(lifecycleLock) {
            if (!running.getAndSet(false) && activeSink == null) return
            setOutputGateOpen(false)
            pushEffectiveControl()
            routingController.removeStateListener(routingListener)
            routingController.detachRouting()
            threadToJoin = audioThread
            audioThread = null
            sinkToRelease = activeSink
            activeSink = null
        }

        threadToJoin?.interrupt()
        threadToJoin?.join(STOP_JOIN_TIMEOUT_MS)

        if (sinkToRelease != null) {
            releaseSinkSafely(sinkToRelease)
        }
    }

    private fun runAudioLoop(sink: AudioSink) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        sink.play()
        val blockFrames = monoRenderBuffer.size
        val stereoOutput = sink.config.channelCount == 2
        val writeShorts = if (stereoOutput) blockFrames * 2 else blockFrames
        while (running.get() && !Thread.currentThread().isInterrupted) {
            val written = if (verifiedOutputGate.get()) {
                if (stereoOutput) {
                    engine.renderBlockStereo(stereoRenderBuffer, blockFrames)
                    sink.write(stereoRenderBuffer, 0, writeShorts)
                } else {
                    engine.renderBlock(monoRenderBuffer, blockFrames)
                    sink.write(monoRenderBuffer, 0, blockFrames)
                }
            } else {
                sink.write(stereoSilenceBuffer, 0, writeShorts)
            }
            if (written < 0) {
                break
            }
        }
    }

    private fun setOutputGateOpen(open: Boolean) {
        verifiedOutputGate.set(open)
        mutableOutputGateOpen.value = open
    }

    private fun recomputeOutputGate() {
        val routeState = routingController.state.value
        val routeAllowed = when (playbackMode) {
            PlaybackMode.GPS_RIDE ->
                routeState.verificationState == RouteVerificationState.VERIFIED_EXTERNAL
            PlaybackMode.SIMULATOR ->
                allowPhoneSpeakerPreviewRef.get() ||
                    routeState.verificationState == RouteVerificationState.VERIFIED_EXTERNAL
        }
        val gateOpen = !safetyMuted.get() && routeAllowed
        setOutputGateOpen(gateOpen)
        pushEffectiveControl()
    }

    private fun pushEffectiveControl() {
        val desired = desiredControlRef.get()
        val effectiveMaster = desired.masterOutputEnabled && verifiedOutputGate.get()
        engine.updateControl(
            if (desired.masterOutputEnabled == effectiveMaster) {
                desired
            } else {
                desired.copy(masterOutputEnabled = effectiveMaster)
            },
        )
        val sink = activeSink ?: return
        val externalBoostGainMb = if (
            effectiveMaster &&
            routingController.state.value.verificationState == RouteVerificationState.VERIFIED_EXTERNAL
        ) {
            loudnessGainMbForSnapshot(desired)
        } else {
            0
        }
        sink.setOutputBoostGainMb(externalBoostGainMb)
    }

    private fun releaseSinkSafely(sink: AudioSink) {
        try {
            try {
                sink.pause()
            } finally {
                sink.flush()
            }
        } finally {
            sink.release()
        }
    }

    companion object {
        const val LOUDNESS_BOOST_MB_PER_X = 350f
        const val EXTERNAL_LOUDNESS_BOOST_MB = 350
        const val COMPACT_EXTERNAL_MAX_LOUDNESS_GAIN_MB = 300
        const val COMPACT_EXTERNAL_OUTDOOR_MAX_LOUDNESS_GAIN_MB = AndroidAudioTrackSink.MAX_LOUDNESS_GAIN_MB
        private const val AUDIO_THREAD_NAME = "ev-exhaust-audio-track"
        private const val STOP_JOIN_TIMEOUT_MS = 1_500L

        fun loudnessGainMbForMultiplier(multiplier: Float): Int {
            val sanitized = OutputBoost.sanitize(multiplier)
            return ((sanitized - OutputBoost.MIN_MULTIPLIER) * LOUDNESS_BOOST_MB_PER_X)
                .roundToInt()
                .coerceIn(0, AndroidAudioTrackSink.MAX_LOUDNESS_GAIN_MB)
        }

        fun loudnessGainMbForSnapshot(snapshot: SynthControlSnapshot): Int {
            val baseGainMb = loudnessGainMbForMultiplier(snapshot.outputBoostMultiplier)
            if (!snapshot.speakerProfileEnabled) {
                return baseGainMb
            }
            return when (snapshot.speakerProfile) {
                SpeakerProfile.CAR_AUDIO -> baseGainMb
                SpeakerProfile.HEADPHONES_HELMET -> 0
                SpeakerProfile.COMPACT_EXTERNAL -> {
                    if (snapshot.outdoorMaxLoudnessEnabled) {
                        baseGainMb.coerceIn(0, COMPACT_EXTERNAL_OUTDOOR_MAX_LOUDNESS_GAIN_MB)
                    } else {
                        val normalized = (baseGainMb.toFloat() / AndroidAudioTrackSink.MAX_LOUDNESS_GAIN_MB.toFloat())
                            .coerceIn(0f, 1f)
                        (normalized * COMPACT_EXTERNAL_MAX_LOUDNESS_GAIN_MB)
                            .roundToInt()
                            .coerceIn(0, COMPACT_EXTERNAL_MAX_LOUDNESS_GAIN_MB)
                    }
                }
            }
        }

        internal fun duplicateMonoToStereo(
            mono: ShortArray,
            stereoOut: ShortArray,
            frameCount: Int,
        ) {
            var outIndex = 0
            for (i in 0 until frameCount) {
                val sample = mono[i]
                stereoOut[outIndex] = sample
                stereoOut[outIndex + 1] = sample
                outIndex += 2
            }
        }
    }
}
