package com.evexhaust.android.audio

import android.os.Process
import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.telemetry.SynthControlSnapshot
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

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
    private val safetyMuted = AtomicBoolean(false)
    @Volatile
    private var playbackMode: PlaybackMode = PlaybackMode.GPS_RIDE
    private val allowPhoneSpeakerPreviewRef = AtomicBoolean(false)
    private val desiredControlRef = AtomicReference(SynthControlSnapshot())

    private val renderBuffer = ShortArray(AudioTrackConfig.DEFAULT_BLOCK_SIZE_FRAMES)
    private val silenceBuffer = ShortArray(AudioTrackConfig.DEFAULT_BLOCK_SIZE_FRAMES)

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
            verifiedOutputGate.set(false)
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
            verifiedOutputGate.set(false)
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
        val blockFrames = renderBuffer.size
        while (running.get() && !Thread.currentThread().isInterrupted) {
            val written = if (verifiedOutputGate.get()) {
                engine.renderBlock(renderBuffer, blockFrames)
                sink.write(renderBuffer, 0, blockFrames)
            } else {
                sink.write(silenceBuffer, 0, blockFrames)
            }
            if (written < 0) {
                break
            }
        }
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
        verifiedOutputGate.set(gateOpen)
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
        val externalBoostActive = effectiveMaster &&
            desired.outputBoostEnabled &&
            routingController.state.value.verificationState == RouteVerificationState.VERIFIED_EXTERNAL
        sink.setOutputBoostGainMb(if (externalBoostActive) EXTERNAL_LOUDNESS_BOOST_MB else 0)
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
        const val EXTERNAL_LOUDNESS_BOOST_MB = 350
        private const val AUDIO_THREAD_NAME = "ev-exhaust-audio-track"
        private const val STOP_JOIN_TIMEOUT_MS = 1_500L
    }
}
