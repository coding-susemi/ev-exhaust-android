package com.avas.core.wav

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Writes standard 44-byte RIFF/WAVE mono or stereo 16-bit little-endian PCM files.
 */
object WavWriter {
    const val HEADER_BYTES = 44
    const val CHANNELS = 1
    const val BITS_PER_SAMPLE = 16
    const val BYTES_PER_SAMPLE = BITS_PER_SAMPLE / 8

    fun writeMonoPcm16(outputFile: File, sampleRateHz: Int, samples: ShortArray) {
        require(sampleRateHz > 0) { "sampleRateHz must be positive, was $sampleRateHz" }
        outputFile.parentFile?.mkdirs()

        val dataBytes = samples.size * BYTES_PER_SAMPLE
        val riffChunkSize = 36 + dataBytes
        val byteRate = sampleRateHz * CHANNELS * BYTES_PER_SAMPLE
        val blockAlign = CHANNELS * BYTES_PER_SAMPLE

        val header = ByteArray(HEADER_BYTES)
        writeAscii(header, 0, "RIFF")
        writeIntLe(header, 4, riffChunkSize)
        writeAscii(header, 8, "WAVE")
        writeAscii(header, 12, "fmt ")
        writeIntLe(header, 16, 16)
        writeShortLe(header, 20, 1)
        writeShortLe(header, 22, CHANNELS)
        writeIntLe(header, 24, sampleRateHz)
        writeIntLe(header, 28, byteRate)
        writeShortLe(header, 32, blockAlign)
        writeShortLe(header, 34, BITS_PER_SAMPLE)
        writeAscii(header, 36, "data")
        writeIntLe(header, 40, dataBytes)

        val pcmBuffer = ByteArray(4096)
        BufferedOutputStream(FileOutputStream(outputFile)).use { stream ->
            stream.write(header)
            var bufIdx = 0
            for (sample in samples) {
                val value = sample.toInt()
                pcmBuffer[bufIdx++] = (value and 0xFF).toByte()
                pcmBuffer[bufIdx++] = ((value ushr 8) and 0xFF).toByte()
                if (bufIdx >= pcmBuffer.size) {
                    stream.write(pcmBuffer, 0, bufIdx)
                    bufIdx = 0
                }
            }
            if (bufIdx > 0) {
                stream.write(pcmBuffer, 0, bufIdx)
            }
        }
    }

    fun writeStereoPcm16(outputFile: File, sampleRateHz: Int, interleavedSamples: ShortArray) {
        require(sampleRateHz > 0) { "sampleRateHz must be positive, was $sampleRateHz" }
        require(interleavedSamples.size % 2 == 0) { "Stereo PCM requires complete L/R frames" }
        outputFile.parentFile?.mkdirs()

        val dataBytes = interleavedSamples.size * BYTES_PER_SAMPLE
        val blockAlign = 2 * BYTES_PER_SAMPLE
        val header = ByteArray(HEADER_BYTES)
        writeAscii(header, 0, "RIFF")
        writeIntLe(header, 4, 36 + dataBytes)
        writeAscii(header, 8, "WAVEfmt ")
        writeIntLe(header, 16, 16)
        writeShortLe(header, 20, 1)
        writeShortLe(header, 22, 2)
        writeIntLe(header, 24, sampleRateHz)
        writeIntLe(header, 28, sampleRateHz * blockAlign)
        writeShortLe(header, 32, blockAlign)
        writeShortLe(header, 34, BITS_PER_SAMPLE)
        writeAscii(header, 36, "data")
        writeIntLe(header, 40, dataBytes)

        val buffer = ByteArray(4096)
        outputFile.outputStream().buffered().use { stream ->
            stream.write(header)
            var offset = 0
            for (sample in interleavedSamples) {
                writeShortLe(buffer, offset, sample.toInt())
                offset += BYTES_PER_SAMPLE
                if (offset == buffer.size) {
                    stream.write(buffer)
                    offset = 0
                }
            }
            if (offset > 0) stream.write(buffer, 0, offset)
        }
    }

    private fun writeAscii(dest: ByteArray, offset: Int, text: String) {
        for (i in text.indices) {
            dest[offset + i] = text[i].code.toByte()
        }
    }

    private fun writeShortLe(dest: ByteArray, offset: Int, value: Int) {
        dest[offset] = (value and 0xFF).toByte()
        dest[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun writeIntLe(dest: ByteArray, offset: Int, value: Int) {
        dest[offset] = (value and 0xFF).toByte()
        dest[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        dest[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        dest[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }
}
