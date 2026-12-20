package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import com.avas.core.telemetry.VolumeMode
import com.avas.core.wav.SampleScenario
import com.avas.core.wav.WavWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

// End-to-end 35-second synthetic WAV spectral verification suite covering assertions A1-A7.
class SyntheticWavVerificationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun thirtyFiveSecondScenarioSatisfiesA1ThroughA6AcrossAllPresets() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val centroids15Kmh = mutableMapOf<ExhaustPreset, Double>()

        for (preset in ExhaustPreset.entries) {
            val result = SampleScenario.renderPreset35s(preset)
            val samples = result.floatSamples
            val wavFile = File(tempFolder.root, SampleScenario.fileNameFor(preset))
            WavWriter.writeMonoPcm16(wavFile, sr, result.pcmSamples)

            // A1: finite, peak <= 0.892f, valid 44-byte RIFF/WAVE header, exact 3,360,044 bytes
            assertTrue("$preset contains NaN/Inf", SpectralAnalysis.hasAllFinite(samples))
            val peak = SpectralAnalysis.peakAbs(samples)
            assertTrue("$preset peak=$peak exceeds 0.892f", peak <= 0.892f)
            assertValidWavHeader(wavFile, SampleScenario.EXPECTED_WAV_BYTES, sr)

            // A2: stop & tunnel silence
            val stop1Rms = SpectralAnalysis.rms(samples, (0.5 * sr).toInt(), (3.0 * sr).toInt())
            val stop2Rms = SpectralAnalysis.rms(samples, (21.5 * sr).toInt(), (23.0 * sr).toInt())
            val tunnelRms = SpectralAnalysis.rms(samples, (34.0 * sr).toInt(), (35.0 * sr).toInt())
            assertTrue("$preset stop1 RMS=$stop1Rms > 1e-5f", stop1Rms <= 1e-5f)
            assertTrue("$preset stop2 RMS=$stop2Rms > 1e-5f", stop2Rms <= 1e-5f)
            assertTrue("$preset tunnel RMS=$tunnelRms > 1e-4f", tunnelRms <= 1e-4f)

            // A3: click/slew bound across full 35s ride
            val maxDelta = SpectralAnalysis.maxSampleDelta(samples)
            assertTrue("$preset maxDelta=$maxDelta > 0.16f", maxDelta <= 0.16f)

            // A4: HSS pitch monotonicity across W5, W15, W25
            val specW5 = SpectralAnalysis.averagedMagnitudeSpectrum(samples, (4.5 * sr).toInt(), (6.5 * sr).toInt())
            val specW15 = SpectralAnalysis.averagedMagnitudeSpectrum(samples, (10.5 * sr).toInt(), (12.5 * sr).toInt())
            val specW25 = SpectralAnalysis.averagedMagnitudeSpectrum(samples, (15.0 * sr).toInt(), (17.0 * sr).toInt())

            val hssW5 = SpectralAnalysis.estimateFundamentalHss(specW5, sr)
            val hssW15 = SpectralAnalysis.estimateFundamentalHss(specW15, sr)
            val hssW25 = SpectralAnalysis.estimateFundamentalHss(specW25, sr)
            assertTrue("$preset A4 W5->W15 failed: W5=$hssW5, W15=$hssW15", hssW5 + 8.0 < hssW15)
            assertTrue("$preset A4 W15->W25 failed: W15=$hssW15, W25=$hssW25", hssW15 + 8.0 < hssW25)

            // A5: chime Goertzel >= +12 dB over baseline + duplicate blocked at +0.30s
            val winLen = (0.10 * sr).toInt()
            val base1046 = SpectralAnalysis.goertzelMagnitude(samples, (21.6 * sr).toInt(), winLen, PedestrianChimeVoice.NOTE1_HZ, sr)
            val base1318 = SpectralAnalysis.goertzelMagnitude(samples, (21.6 * sr).toInt(), winLen, PedestrianChimeVoice.NOTE2_HZ, sr)
            val chime1046 = SpectralAnalysis.goertzelMagnitude(samples, (23.20 * sr).toInt(), winLen, PedestrianChimeVoice.NOTE1_HZ, sr)
            val chime1318 = SpectralAnalysis.goertzelMagnitude(samples, (23.31 * sr).toInt(), winLen, PedestrianChimeVoice.NOTE2_HZ, sr)
            val gain1046Db = SpectralAnalysis.dbRatio(chime1046, base1046)
            val gain1318Db = SpectralAnalysis.dbRatio(chime1318, base1318)

            assertTrue("$preset A5 1046.5Hz gain=$gain1046Db dB < 12 dB", gain1046Db >= 12.0)
            assertTrue("$preset A5 1318.5Hz gain=$gain1318Db dB < 12 dB", gain1318Db >= 12.0)
            assertTrue("$preset first chime must succeed", result.firstChimeAccepted)
            assertFalse("$preset duplicate chime at +0.30s must be blocked", result.duplicateChimeAccepted)
            assertEquals("$preset acceptedChimeCount", 1, result.acceptedChimeCount)

            val centroid15 = SpectralAnalysis.spectralCentroidHz(specW15, sr)
            centroids15Kmh[preset] = centroid15

            val summary = (
                "VERIFY $preset: peak=%.4f maxDelta=%.4f stop1Rms=%.2e stop2Rms=%.2e tunnelRms=%.2e " +
                    "HSS=(%.1f, %.1f, %.1f)Hz centroid15=%.1fHz chimeDb=(%.1f, %.1f) wavBytes=%d"
                ).format(
                peak, maxDelta, stop1Rms, stop2Rms, tunnelRms,
                hssW5, hssW15, hssW25, centroid15, gain1046Db, gain1318Db, wavFile.length(),
            )
            println(summary)
        }

        // A6: spectral centroid ordering at 15 km/h
        val cV8 = centroids15Kmh.getValue(ExhaustPreset.DEEP_V8)
        val cBike = centroids15Kmh.getValue(ExhaustPreset.STREET_BIKE)
        val cScooter = centroids15Kmh.getValue(ExhaustPreset.SCOOTER_SINGLE)
        assertTrue("A6 failed: C(V8)=$cV8 + 100 >= C(BIKE)=$cBike", cV8 + 100.0 < cBike)
        assertTrue("A6 failed: C(BIKE)=$cBike + 100 >= C(SCOOTER)=$cScooter", cBike + 100.0 < cScooter)
    }

    @Test
    fun nightVolumeModeAndHighSpeedTaperSatisfyA7() {
        for (preset in ExhaustPreset.entries) {
            val dayRms = renderSteadyCruiseRms(preset, 15f, VolumeMode.DAY, HighSpeedTaperMode.GENTLE_PLATEAU)
            val nightRms = renderSteadyCruiseRms(preset, 15f, VolumeMode.NIGHT, HighSpeedTaperMode.GENTLE_PLATEAU)
            val nightDropDb = SpectralAnalysis.dbRatio(dayRms.toDouble(), nightRms.toDouble())
            assertEquals("$preset A7 DAY-NIGHT drop dB", 5.0, nightDropDb, 0.6)

            val noneRms70 = renderSteadyCruiseRms(preset, 70f, VolumeMode.DAY, HighSpeedTaperMode.NONE)
            val taperRms70 = renderSteadyCruiseRms(preset, 70f, VolumeMode.DAY, HighSpeedTaperMode.STANDARD_TAPER)
            val taperDropDb = SpectralAnalysis.dbRatio(noneRms70.toDouble(), taperRms70.toDouble())
            assertTrue("$preset A7 STANDARD_TAPER @ 70km/h drop=$taperDropDb dB < 3.0 dB", taperDropDb >= 3.0)

            println("VERIFY_A7 $preset: nightDropDb=%.2f taperDrop70Db=%.2f".format(nightDropDb, taperDropDb))
        }
    }

    private fun renderSteadyCruiseRms(
        preset: ExhaustPreset,
        speedKmh: Float,
        volumeMode: VolumeMode,
        taperMode: HighSpeedTaperMode,
    ): Float {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val engine = ExhaustSynthEngine(
            SynthConfig(
                sampleRateHz = sr,
                preset = preset,
                volumeMode = volumeMode,
                userVolume = 0.8f,
                highSpeedTaperMode = taperMode,
            ),
        )
        engine.updateControl(
            SynthControlSnapshot(
                speedKmh = speedKmh,
                throttleLoad = 0.30f,
                preset = preset,
                volumeMode = volumeMode,
                userVolume = 0.8f,
                highSpeedTaperMode = taperMode,
                isExhaustMotionAudible = true,
                masterOutputEnabled = true,
            ),
        )
        val total = (1.5 * sr).toInt()
        val audio = FloatArray(total)
        val block = FloatArray(480)
        var offset = 0
        while (offset < total) {
            engine.renderBlockFloat(block, block.size)
            val len = minOf(block.size, total - offset)
            block.copyInto(audio, offset, 0, len)
            offset += len
        }
        return SpectralAnalysis.rms(audio, (0.5 * sr).toInt(), total)
    }

    private fun assertValidWavHeader(wavFile: File, expectedBytes: Int, expectedSampleRate: Int) {
        assertEquals("WAV file size for ${wavFile.name}", expectedBytes.toLong(), wavFile.length())
        val bytes = wavFile.readBytes()
        assertTrue(bytes.size >= WavWriter.HEADER_BYTES)
        val buf = ByteBuffer.wrap(bytes, 0, WavWriter.HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)

        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals(expectedBytes - 8, buf.getInt(4))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(bytes, 12, 4, Charsets.US_ASCII))
        assertEquals(16, buf.getInt(16))
        assertEquals(1.toShort(), buf.getShort(20))
        assertEquals(1.toShort(), buf.getShort(22))
        assertEquals(expectedSampleRate, buf.getInt(24))
        assertEquals(expectedSampleRate * 2, buf.getInt(28))
        assertEquals(2.toShort(), buf.getShort(32))
        assertEquals(16.toShort(), buf.getShort(34))
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        assertEquals(expectedBytes - WavWriter.HEADER_BYTES, buf.getInt(40))
    }
}
