package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import com.avas.core.telemetry.VolumeMode
import com.avas.core.wav.SampleScenario
import com.avas.core.wav.WavWriter
import org.junit.Assert.assertEquals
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
    fun compactShiftEnergyIncreasesAcrossModesAfterEqAndInLowSpeedPcm() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        var previousBand = 0f
        var previousPeak = 0f
        var previousUp = 0f
        var previousDown = 0f
        for (mode in ShiftFeelMode.entries) {
            // Isolate the impact: don't count stronger engine harmonics as a louder pop.
            val shift = VirtualShiftEngine()
            val eq = SpeakerProfileProcessor()
            val low = BiquadFilter(sr).apply { setHighPass(200.0, 0.707) }
            val high = BiquadFilter(sr).apply { setLowPass(1200.0, 0.707) }
            val impact = FloatArray(sr / 10)
            val onset = 120 * 48 - 1
            repeat(onset + impact.size) { i ->
                shift.processSample(5f, 20, shiftFeelMode = mode)
                val out = eq.processOutputEq(
                    shift.mixedImpact, true, SpeakerProfile.COMPACT_EXTERNAL, ExhaustPreset.SF_EV_TURBINE,
                )
                if (i >= onset) impact[i - onset] = high.process(low.process(out))
            }
            val band = SpectralAnalysis.rms(impact, 0, impact.size)
            val peak = SpectralAnalysis.peakAbs(impact)

            val pcm = SampleScenario.renderShiftComparison(mode)
            val file = tempFolder.newFile("$mode.wav")
            WavWriter.writeMonoPcm16(file, sr, pcm)
            assertValidWavHeader(file, 44 + sr * 3 * 2, sr)
            val buffer = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            val audio = FloatArray(pcm.size) { buffer.getShort(44 + it * 2) / 32767f }
            val up = SpectralAnalysis.rms(audio, 920 * 48, 960 * 48)
            val down = SpectralAnalysis.rms(audio, 1980 * 48, 2060 * 48)
            println("SHIFT_WAV $mode bandRms=$band bandPeak=$peak lowUpRms=$up downRms=$down")
            assertTrue("$mode band=$band peak=$peak", band > previousBand * 1.4f && peak > previousPeak * 1.4f)
            // At 5 km/h the engine is at 0.76 gain. Losing the impact floor must fail
            // even if the three attenuated hits still sort in the same order.
            if (mode == ShiftFeelMode.SPORTY) assertTrue("low-speed floor: $up", up >= 0.15f)
            assertTrue("$mode up=$up", up > previousUp * 1.1f)
            assertTrue("$mode down=$down", down > previousDown * 1.1f)
            assertTrue(SpectralAnalysis.peakAbs(audio) < 0.966f)
            assertTrue(SpectralAnalysis.maxSampleDelta(audio) <= 0.16f)
            assertEquals(0f, SpectralAnalysis.rms(audio, 2900 * 48, audio.size), 0f)
            previousBand = band
            previousPeak = peak
            previousUp = up
            previousDown = down
        }
    }

    @Test
    fun thirtyFiveSecondScenarioSatisfiesA1ThroughA6AcrossAllPresets() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val centroids15Kmh = mutableMapOf<ExhaustPreset, Double>()
        val spectra15Kmh = mutableMapOf<ExhaustPreset, DoubleArray>()

        for (preset in ExhaustPreset.entries) {
            val result = SampleScenario.renderPreset35s(preset)
            val samples = result.floatSamples
            val wavFile = File(tempFolder.root, SampleScenario.fileNameFor(preset))
            WavWriter.writeMonoPcm16(wavFile, sr, result.pcmSamples)

            // A1: finite, peak <= -0.3 dBFS ceiling, valid 44-byte RIFF/WAVE header, exact 3,360,044 bytes
            assertTrue("$preset contains NaN/Inf", SpectralAnalysis.hasAllFinite(samples))
            val peak = SpectralAnalysis.peakAbs(samples)
            assertTrue("$preset peak=$peak exceeds ${PeakLimiter.CEILING_STRICT}", peak <= PeakLimiter.CEILING_STRICT)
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

            val stoppedStart = 23 * sr
            val stoppedEnd = 25 * sr
            assertEquals("$preset stopped RMS", 0f, SpectralAnalysis.rms(samples, stoppedStart, stoppedEnd), 0f)
            assertTrue("$preset stopped PCM", (stoppedStart until stoppedEnd).all { result.pcmSamples[it] == 0.toShort() })

            val centroid15 = SpectralAnalysis.spectralCentroidHz(specW15, sr)
            centroids15Kmh[preset] = centroid15
            spectra15Kmh[preset] = specW15

            val summary = (
                "VERIFY $preset: peak=%.4f maxDelta=%.4f stop1Rms=%.2e stop2Rms=%.2e tunnelRms=%.2e " +
                    "HSS=(%.1f, %.1f, %.1f)Hz centroid15=%.1fHz wavBytes=%d"
                ).format(
                peak, maxDelta, stop1Rms, stop2Rms, tunnelRms,
                hssW5, hssW15, hssW25, centroid15, wavFile.length(),
            )
            println(summary)
        }

        // A6: spectral centroid ordering at 15 km/h across all SF presets
        val orderedByCentroid = listOf(
            ExhaustPreset.SF_HEAVY_GLIDER,
            ExhaustPreset.SF_STEALTH_GLIDE,
            ExhaustPreset.SF_HYPER_ION,
            ExhaustPreset.SF_ORBITAL_WARP,
            ExhaustPreset.SF_EV_TURBINE,
            ExhaustPreset.SF_CYBER_PULSE,
            ExhaustPreset.SF_MECHA_SERVO,
        )
        assertEquals(centroids15Kmh.keys, orderedByCentroid.toSet())
        for ((low, high) in orderedByCentroid.zipWithNext()) {
            val cLow = centroids15Kmh.getValue(low)
            val cHigh = centroids15Kmh.getValue(high)
            assertTrue("A6 failed: C($low)=$cLow + 30 >= C($high)=$cHigh", cLow + 30.0 < cHigh)
        }

        var maxPairSimilarity = 0.0
        var maxPairLabel = ""
        val binHz = sr.toDouble() / SpectralAnalysis.FFT_SIZE
        for (i in ExhaustPreset.entries.indices) {
            for (j in i + 1 until ExhaustPreset.entries.size) {
                val first = ExhaustPreset.entries[i]
                val second = ExhaustPreset.entries[j]
                val similarity = logSpectralCosine(
                    spectra15Kmh.getValue(first),
                    spectra15Kmh.getValue(second),
                    binHz,
                    40.0,
                    6000.0,
                )
                println("VERIFY_A6 $first/$second: logCosine=%.4f".format(similarity))
                if (similarity > maxPairSimilarity) {
                    maxPairSimilarity = similarity
                    maxPairLabel = "$first/$second"
                }
            }
        }
        println("VERIFY_A6_SPECTRAL_DISTINCTNESS: maxPairLogCosine=%.4f (%s)".format(maxPairSimilarity, maxPairLabel))
        assertTrue("A6 spectra too similar: maxPairLogCosine=$maxPairSimilarity ($maxPairLabel)", maxPairSimilarity < 0.85)
    }

    @Test
    fun sfSpeedProgressPeaksNearSixtyKmhWithSoftPlateauToEighty() {
        assertEquals(0f, sfSpeedProgress(0f), 1e-6f)
        val p50 = sfSpeedProgress(50f)
        val p55 = sfSpeedProgress(55f)
        val p60 = sfSpeedProgress(60f)
        val p65 = sfSpeedProgress(65f)
        val p80 = sfSpeedProgress(80f)
        val pCap = sfSpeedProgress(SoundPeak.CAP_KMH.toFloat())
        assertTrue("55 km/h progress=$p55 < 0.90", p55 >= 0.90f)
        assertTrue("60 km/h progress=$p60 < 0.93", p60 >= 0.93f)
        assertTrue("65 km/h progress=$p65 < 0.95", p65 >= 0.95f)
        assertTrue("progress must rise 50->55->60->65->80->cap", p50 < p55 && p55 < p60 && p60 < p65 && p65 < p80 && p80 < pCap)
        assertTrue("60 km/h progress=$p60 must be >= 0.95 of cap", p60 >= 0.95f * pCap)
        assertTrue("65..60 slope must stay soft plateau", p65 - p60 <= 0.025f)
        assertEquals(1f, pCap, 1e-6f)
        assertEquals(1f, sfSpeedProgress(120f), 1e-6f)
        println("VERIFY_SPEED_CURVE: p50=%.4f p55=%.4f p60=%.4f p65=%.4f p80=%.4f pCap=%.4f".format(p50, p55, p60, p65, p80, pCap))
    }

    @Test
    fun allSfPresetsReachAtLeastNinetyPercentOfEightyKmhFeelAtSixtyKmh() {
        for (preset in ExhaustPreset.entries) {
            val at60 = renderSteadyCapture(preset, 60f)
            val at80 = renderSteadyCapture(preset, 80f)
            val rpmRatio = at60.rpm / at80.rpm
            val rmsRatio = at60.rms / at80.rms
            val centroidRatio = at60.centroidHz / at80.centroidHz
            println(
                ("VERIFY_60KMH $preset: rpmRatio=%.3f rmsRatio=%.3f centroidRatio=%.3f " +
                    "centroid60=%.1fHz centroid80=%.1fHz rms60=%.4f rms80=%.4f").format(
                    rpmRatio, rmsRatio, centroidRatio, at60.centroidHz, at80.centroidHz, at60.rms, at80.rms,
                ),
            )
            assertTrue("$preset 60/80 rpm ratio=$rpmRatio < 0.90", rpmRatio >= 0.90f)
            assertTrue("$preset 60/80 rms ratio=$rmsRatio < 0.85", rmsRatio >= 0.85f)
            assertTrue("$preset 60/80 centroid ratio=$centroidRatio < 0.85", centroidRatio >= 0.85f)
        }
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

    @Test
    fun heavyGliderSwellsUnderLoadAndOnOverrun() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        fun energy(load: Float, overrun: Float) =
            renderVoiceRms(SfHeavyGliderVoice(sr), 20f, load, overrun, 0.5, 2.0)

        val cruise = energy(0f, 0f)
        val loaded = energy(0.75f, 0f)
        val decel = energy(0f, 0.65f)
        println("VERIFY_HEAVY: cruise=$cruise loaded=$loaded decel=$decel")
        assertTrue("Heavy Glider load should increase RMS", loaded > cruise * 1.1f)
        assertTrue("Heavy Glider overrun should increase RMS", decel > cruise * 1.1f)
    }

    @Test
    fun decelOverrunDrivesCyberRegenGlideAndMechaDamperRelease() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val cyberDry = renderVoiceRms(SfCyberPulseVoice(sr), 20f, 0.35f, 0f, 0.5, 1.0)
        val cyberRegen = renderVoiceRms(SfCyberPulseVoice(sr), 20f, 0.35f, 0.65f, 0.5, 1.0)
        println("VERIFY_DECEL_CYBER: dry=%.4f regen=%.4f ratio=%.3f".format(cyberDry, cyberRegen, cyberRegen / cyberDry))
        assertTrue("CyberPulse regen glide should add energy", cyberRegen >= cyberDry * 1.04f)

        val mechaBurst = renderVoiceRms(SfMechaServoVoice(sr), 20f, 0.35f, 0.65f, 0.0, 0.25)
        val mechaDry = renderVoiceRms(SfMechaServoVoice(sr), 20f, 0.35f, 0f, 0.0, 0.25)
        val mechaTailBurst = renderVoiceRms(SfMechaServoVoice(sr), 20f, 0.35f, 0.65f, 0.75, 1.0)
        val mechaTailDry = renderVoiceRms(SfMechaServoVoice(sr), 20f, 0.35f, 0f, 0.75, 1.0)
        println(
            "VERIFY_DECEL_MECHA: burst=%.4f dry=%.4f ratio=%.3f tailRatio=%.3f".format(
                mechaBurst, mechaDry, mechaBurst / mechaDry, mechaTailBurst / mechaTailDry,
            ),
        )
        assertTrue("MechaServo damper release should add onset energy", mechaBurst >= mechaDry * 1.05f)
        assertTrue("MechaServo damper release should be a one-shot burst", mechaTailBurst <= mechaTailDry * 1.05f)
    }

    private fun renderVoiceRms(
        voice: ExhaustVoice,
        speedKmh: Float,
        load: Float,
        overrun: Float,
        fromSec: Double,
        toSec: Double,
    ): Float {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val total = (toSec * sr).toInt()
        val samples = FloatArray(total)
        for (i in 0 until total) {
            samples[i] = voice.renderSample(speedKmh, load, overrun)
        }
        return SpectralAnalysis.rms(samples, (fromSec * sr).toInt(), total)
    }

    private fun logSpectralCosine(
        first: DoubleArray,
        second: DoubleArray,
        binHz: Double,
        minHz: Double,
        maxHz: Double,
    ): Double {
        var dot = 0.0
        var normFirst = 0.0
        var normSecond = 0.0
        for (k in first.indices) {
            val freq = k * binHz
            if (freq < minHz || freq > maxHz) continue
            val x = kotlin.math.ln(1.0 + first[k])
            val y = kotlin.math.ln(1.0 + second[k])
            dot += x * y
            normFirst += x * x
            normSecond += y * y
        }
        if (normFirst <= 0.0 || normSecond <= 0.0) return 1.0
        return dot / kotlin.math.sqrt(normFirst * normSecond)
    }

    private data class SteadyCapture(
        val rpm: Float,
        val rms: Float,
        val centroidHz: Double,
    )

    private fun renderSteadyCapture(
        preset: ExhaustPreset,
        speedKmh: Float,
    ): SteadyCapture {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val engine = ExhaustSynthEngine(
            SynthConfig(
                sampleRateHz = sr,
                preset = preset,
                volumeMode = VolumeMode.DAY,
                userVolume = 0.8f,
                highSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
            ),
        )
        engine.updateControl(
            SynthControlSnapshot(
                speedKmh = speedKmh,
                throttleLoad = 0.30f,
                preset = preset,
                volumeMode = VolumeMode.DAY,
                userVolume = 0.8f,
                highSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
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
        val start = (0.5 * sr).toInt()
        val spec = SpectralAnalysis.averagedMagnitudeSpectrum(audio, start, total)
        return SteadyCapture(
            rpm = engine.currentRpm,
            rms = SpectralAnalysis.rms(audio, start, total),
            centroidHz = SpectralAnalysis.spectralCentroidHz(spec, sr),
        )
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
