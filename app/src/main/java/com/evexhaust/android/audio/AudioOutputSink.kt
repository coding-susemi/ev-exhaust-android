package com.evexhaust.android.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRouting
import android.media.AudioTrack

data class AudioTrackConfig(
    val sampleRateHz: Int = DEFAULT_SAMPLE_RATE_HZ,
    val blockSizeFrames: Int = DEFAULT_BLOCK_SIZE_FRAMES,
    val channelMask: Int = AudioFormat.CHANNEL_OUT_MONO,
    val encoding: Int = AudioFormat.ENCODING_PCM_16BIT,
    val usage: Int = AudioAttributes.USAGE_MEDIA,
    val contentType: Int = AudioAttributes.CONTENT_TYPE_MUSIC,
    val transferMode: Int = AudioTrack.MODE_STREAM,
    val performanceMode: Int = AudioTrack.PERFORMANCE_MODE_LOW_LATENCY,
    val bufferMultiplierBlocks: Int = DEFAULT_BUFFER_BLOCKS,
) {
    fun computeBufferSizeBytes(minBufferSizeBytes: Int): Int {
        val targetBytes = blockSizeFrames * Short.SIZE_BYTES * bufferMultiplierBlocks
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
    fun pause()
    fun flush()
    fun release()
}

class AndroidAudioTrackSink(
    override val config: AudioTrackConfig = AudioTrackConfig(),
) : AudioSink {
    private val minBufferSize = AudioTrack.getMinBufferSize(
        config.sampleRateHz,
        config.channelMask,
        config.encoding,
    )

    override val bufferSizeBytes: Int = config.computeBufferSizeBytes(minBufferSize)

    val audioTrack: AudioTrack = AudioTrack.Builder()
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
        .setPerformanceMode(config.performanceMode)
        .setBufferSizeInBytes(bufferSizeBytes)
        .build()

    override val routing: AudioRouting
        get() = audioTrack

    override fun play() {
        audioTrack.play()
    }

    override fun write(pcm: ShortArray, offsetInShorts: Int, sizeInShorts: Int): Int =
        audioTrack.write(pcm, offsetInShorts, sizeInShorts, AudioTrack.WRITE_BLOCKING)

    override fun pause() {
        audioTrack.pause()
    }

    override fun flush() {
        audioTrack.flush()
    }

    override fun release() {
        audioTrack.release()
    }
}
