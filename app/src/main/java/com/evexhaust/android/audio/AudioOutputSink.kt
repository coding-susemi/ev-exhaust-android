package com.evexhaust.android.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.audiofx.LoudnessEnhancer

data class AudioTrackConfig(
    val sampleRateHz: Int = DEFAULT_SAMPLE_RATE_HZ,
    val blockSizeFrames: Int = DEFAULT_BLOCK_SIZE_FRAMES,
    val channelMask: Int = AudioFormat.CHANNEL_OUT_STEREO,
    val encoding: Int = AudioFormat.ENCODING_PCM_16BIT,
    val usage: Int = AudioAttributes.USAGE_MEDIA,
    val contentType: Int = AudioAttributes.CONTENT_TYPE_MUSIC,
    val transferMode: Int = AudioTrack.MODE_STREAM,
    val performanceMode: Int = AudioTrack.PERFORMANCE_MODE_LOW_LATENCY,
    val bufferMultiplierBlocks: Int = DEFAULT_BUFFER_BLOCKS,
) {
    val channelCount: Int
        get() = when (channelMask) {
            AudioFormat.CHANNEL_OUT_STEREO -> 2
            else -> 1
        }

    fun computeBufferSizeBytes(minBufferSizeBytes: Int): Int {
        val targetBytes = blockSizeFrames * channelCount * Short.SIZE_BYTES * bufferMultiplierBlocks
        val safeMin = if (minBufferSizeBytes > 0) minBufferSizeBytes else 0
        return maxOf(safeMin, targetBytes)
    }

    companion object {
        const val DEFAULT_SAMPLE_RATE_HZ = 48_000
        const val DEFAULT_BLOCK_SIZE_FRAMES = 480
        const val DEFAULT_BUFFER_BLOCKS = 4
    }
}

interface AudioSink {
    val config: AudioTrackConfig
    val bufferSizeBytes: Int
    val routing: AudioRouting

    fun play()
    fun write(pcm: ShortArray, offsetInShorts: Int, sizeInShorts: Int): Int
    fun setOutputBoostGainMb(gainMb: Int) {}
    fun pause()
    fun flush()
    fun release()
}

internal interface OutputLoudnessEffect {
    fun setTargetGain(gainMb: Int)
    fun setEnabled(enabled: Boolean)
    fun release()
}

private class AndroidLoudnessEnhancerEffect(
    private val enhancer: LoudnessEnhancer,
) : OutputLoudnessEffect {
    override fun setTargetGain(gainMb: Int) {
        enhancer.setTargetGain(gainMb)
    }

    override fun setEnabled(enabled: Boolean) {
        enhancer.enabled = enabled
    }

    override fun release() {
        enhancer.release()
    }
}

class AndroidAudioTrackSink internal constructor(
    override val config: AudioTrackConfig = AudioTrackConfig(),
    private val loudnessEffectFactory: (Int) -> OutputLoudnessEffect? = ::createDefaultLoudnessEffect,
    private val trackFactory: (AudioTrackConfig, Int, Int) -> AudioTrack = ::buildDefaultAudioTrack,
) : AudioSink {
    constructor(config: AudioTrackConfig = AudioTrackConfig()) : this(
        config = config,
        loudnessEffectFactory = ::createDefaultLoudnessEffect,
        trackFactory = ::buildDefaultAudioTrack,
    )

    private val minBufferSize = AudioTrack.getMinBufferSize(
        config.sampleRateHz,
        config.channelMask,
        config.encoding,
    )

    override val bufferSizeBytes: Int = config.computeBufferSizeBytes(minBufferSize)

    val effectivePerformanceMode: Int
    val audioTrack: AudioTrack

    init {
        val (resolvedTrack, resolvedMode) = createAudioTrackWithFallback(
            config = config,
            bufferSizeBytes = bufferSizeBytes,
            trackFactory = trackFactory,
        )
        audioTrack = resolvedTrack
        effectivePerformanceMode = resolvedMode
    }

    private val effectLock = Any()
    private var loudnessEffect: OutputLoudnessEffect? = null
    private var loudnessUnavailable: Boolean = false
    private var lastAppliedGainMb: Int = 0
    private var released: Boolean = false

    override val routing: AudioRouting
        get() = audioTrack

    override fun play() {
        audioTrack.play()
    }

    override fun write(pcm: ShortArray, offsetInShorts: Int, sizeInShorts: Int): Int =
        audioTrack.write(pcm, offsetInShorts, sizeInShorts, AudioTrack.WRITE_BLOCKING)

    override fun setOutputBoostGainMb(gainMb: Int) {
        val clampedGainMb = gainMb.coerceIn(0, MAX_LOUDNESS_GAIN_MB)
        synchronized(effectLock) {
            if (released || loudnessUnavailable) return
            if (clampedGainMb == lastAppliedGainMb && (clampedGainMb == 0 || loudnessEffect != null)) return
            if (clampedGainMb == 0 && loudnessEffect == null) return

            val effect = loudnessEffect ?: run {
                val created = try {
                    loudnessEffectFactory(audioTrack.audioSessionId)
                } catch (_: Throwable) {
                    null
                }
                if (created == null) {
                    loudnessUnavailable = true
                    return
                }
                loudnessEffect = created
                created
            }

            try {
                effect.setTargetGain(clampedGainMb)
                effect.setEnabled(clampedGainMb > 0)
                lastAppliedGainMb = clampedGainMb
            } catch (_: Throwable) {
                loudnessUnavailable = true
                lastAppliedGainMb = 0
                loudnessEffect = null
                try {
                    effect.release()
                } catch (_: Throwable) {
                    // Ignore release failures from unsupported audio effect engines.
                }
            }
        }
    }

    override fun pause() {
        audioTrack.pause()
    }

    override fun flush() {
        audioTrack.flush()
    }

    override fun release() {
        val effectToRelease = synchronized(effectLock) {
            released = true
            lastAppliedGainMb = 0
            val existing = loudnessEffect
            loudnessEffect = null
            existing
        }
        try {
            if (effectToRelease != null) {
                try {
                    effectToRelease.setEnabled(false)
                } catch (_: Throwable) {
                    // Best-effort disable before native effect teardown.
                }
                try {
                    effectToRelease.release()
                } catch (_: Throwable) {
                    // Ensure AudioTrack still releases even if effect release throws.
                }
            }
        } finally {
            audioTrack.release()
        }
    }

    companion object {
        const val MAX_LOUDNESS_GAIN_MB = 1400

        private fun buildDefaultAudioTrack(
            config: AudioTrackConfig,
            bufferSizeBytes: Int,
            performanceMode: Int,
        ): AudioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(config.usage)
                    .setContentType(config.contentType)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(config.sampleRateHz)
                    .setChannelMask(config.channelMask)
                    .setEncoding(config.encoding)
                    .build(),
            )
            .setTransferMode(config.transferMode)
            .setPerformanceMode(performanceMode)
            .setBufferSizeInBytes(bufferSizeBytes)
            .build()

        private fun createAudioTrackWithFallback(
            config: AudioTrackConfig,
            bufferSizeBytes: Int,
            trackFactory: (AudioTrackConfig, Int, Int) -> AudioTrack,
        ): Pair<AudioTrack, Int> {
            val primaryMode = config.performanceMode
            if (primaryMode == AudioTrack.PERFORMANCE_MODE_NONE) {
                return trackFactory(config, bufferSizeBytes, primaryMode) to primaryMode
            }
            val primaryTrack = try {
                trackFactory(config, bufferSizeBytes, primaryMode)
            } catch (_: RuntimeException) {
                null
            }
            if (primaryTrack != null && primaryTrack.state == AudioTrack.STATE_INITIALIZED) {
                return primaryTrack to primaryMode
            }
            if (primaryTrack != null) {
                try {
                    primaryTrack.release()
                } catch (_: Throwable) {
                    // Best-effort cleanup of uninitialized low-latency track before fallback.
                }
            }
            val fallbackTrack = trackFactory(config, bufferSizeBytes, AudioTrack.PERFORMANCE_MODE_NONE)
            return fallbackTrack to AudioTrack.PERFORMANCE_MODE_NONE
        }

        private fun createDefaultLoudnessEffect(audioSessionId: Int): OutputLoudnessEffect? =
            try {
                AndroidLoudnessEnhancerEffect(LoudnessEnhancer(audioSessionId))
            } catch (_: Throwable) {
                null
            }
    }
}
