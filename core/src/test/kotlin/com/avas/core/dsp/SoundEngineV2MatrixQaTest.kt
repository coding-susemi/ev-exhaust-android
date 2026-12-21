package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import com.avas.core.wav.V2AuditScenario
import com.avas.core.wav.V2AuditWavCliMain
import com.avas.core.wav.WavWriter
import com.sun.management.ThreadMXBean
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.lang.management.ManagementFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class SoundEngineV2MatrixQaTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun allPresetsProfilesBoostsShiftsIgnitionsAndTakeoffsMeetSafetyLimits() {
        val cases = V2AuditScenario.cases
        assertEquals(7 * 3 * 3 * 2 * 2 * 2, cases.toSet().size)
        assertEquals(setOf(1f, 2f, 5f), cases.map { it.boost }.toSet())
        assertEquals(21, cases.count { it.representative })
        for (c in cases) {
            val result = V2AuditScenario.render(c)
            val label = result.toString()
            assertTrue(label, result.maxPeak < 0.966f && result.maxDelta <= 0.16f)
            assertTrue(label, result.maxAbsDc < 1e-3 && result.maxMonoFolddownError < 1e-5f)
            assertEquals(label, 0, result.nanOrInfCount + result.clipCount + result.mutedNonZeroCount)
            assertEquals(label, if (c.shift) listOf(1, 2, 3, 4) else listOf(1), result.gearsObserved)
            assertEquals(label, c.profile != SpeakerProfile.COMPACT_EXTERNAL, result.channelDifference > 0f)
            assertEquals(label, c.ignition, result.ignitionPeak > 1e-3f)
            assertEquals(label, c.takeoff, result.takeoffPeak > 1e-3f)
            assertTrue(label, result.passed)
        }
        println("V2 matrix: ${cases.size} cases x ${V2AuditScenario.FRAMES} frames passed")
    }

    @Test
    fun everyShiftFeelIsSafeAtMaxBoostAndBypassesBitExactlyWhenOff() {
        val baseline = ShortArray(V2AuditScenario.FRAMES * 2)
        val bypass = ShortArray(baseline.size)
        for (case in V2AuditScenario.cases.filter { it.representative }) {
            val off = case.copy(shift = false)
            assertTrue(V2AuditScenario.render(off, baseline).passed)
            for (mode in ShiftFeelMode.entries) {
                val result = V2AuditScenario.render(case.copy(shiftFeelMode = mode))
                println("SHIFT_MATRIX $mode ${case.preset} ${case.profile} peak=${result.maxPeak} " +
                    "dc=${result.maxAbsDc} delta=${result.maxDelta}")
                assertTrue(result.toString(), result.passed)
                val disabled = V2AuditScenario.render(off.copy(shiftFeelMode = mode), bypass)
                assertTrue(disabled.toString(), disabled.passed)
                assertArrayEquals("$case $mode", baseline, bypass)
            }
        }
    }

    @Test
    fun reEnablingShiftDoesNotReplayManualTapsFromBypass() {
        val engine = ExhaustSynthEngine()
        val block = FloatArray(480)
        fun render(enabled: Boolean, seq: Long): Int {
            engine.updateControl(SynthControlSnapshot(
                speedKmh = 10f, isExhaustMotionAudible = true, masterOutputEnabled = true,
                virtualShiftEnabled = enabled, manualShiftSeq = seq, manualShiftDelta = 1,
            ))
            engine.renderBlockFloat(block, block.size)
            return engine.currentGear
        }
        assertEquals(2, render(true, 1L))
        assertEquals(1, render(false, 1L))
        assertEquals(1, render(false, 2L))
        assertEquals(1, render(true, 2L))
        assertEquals(2, render(true, 3L))
    }

    @Test
    fun auditRejectsThresholdViolationsEvenAmongPassingCases() {
        val valid = V2AuditScenario.render(V2AuditScenario.cases.first { it.representative })
        assertTrue(valid.passed)
        for (bad in listOf(
            valid.copy(maxPeak = 0.966f),
            valid.copy(maxDelta = 0.161f),
            valid.copy(maxAbsDc = 1e-3),
            valid.copy(maxMonoFolddownError = 1e-5f),
            valid.copy(nanOrInfCount = 1),
            valid.copy(clipCount = 1),
            valid.copy(mutedNonZeroCount = 1),
            valid.copy(gearsObserved = listOf(1, 4)),
            valid.copy(channelDifference = 0.001f), // First profile is compact mono.
        )) {
            assertTrue(bad.toString(), !bad.passed)
            assertTrue(V2AuditWavCliMain.reportJson(listOf(valid, bad)).contains("\"overallPass\": false"))
        }
    }

    @Test
    fun allFourRenderersAdvanceExactlyOneVoiceFrameAndAgreeOnPcmAndFoldDown() {
        val config = SynthConfig(blockSizeFrames = 317)
        val frames = config.blockSizeFrames
        val stereo = FloatArray(frames * 2 + 1) { 9f }
        val stereoPcm = ShortArray(frames * 2 + 1) { 9 }
        val mono = FloatArray(frames)
        val monoPcm = ShortArray(frames)
        for (profile in SpeakerProfile.entries) {
            for (enabled in booleanArrayOf(false, true)) {
                val engines = Array(4) { ExhaustSynthEngine(config) }
                val control = SynthControlSnapshot(
                    speedKmh = 35f, throttleLoad = 0.8f, masterOutputEnabled = true,
                    isExhaustMotionAudible = true, speakerProfile = profile, speakerProfileEnabled = enabled,
                )
                engines.forEach { it.updateControl(control) }
                val reference = SfEvTurbineVoice(config.sampleRateHz)
                val progress = sfSpeedProgress(control.speedKmh)
                var stereoObserved = false
                repeat(50) {
                    engines[0].renderBlockStereoFloat(stereo)
                    engines[1].renderBlockStereo(stereoPcm)
                    engines[2].renderBlockFloat(mono, frames)
                    engines[3].renderBlock(monoPcm, frames)
                    for (i in 0 until frames) {
                        reference.renderAtProgress(progress, control.throttleLoad, 0f)
                        val l = stereo[2 * i]
                        val r = stereo[2 * i + 1]
                        if (l != r) stereoObserved = true
                        assertEquals(0.5f * (l + r), mono[i], 0f)
                        assertEquals(AvasControlCurves.floatToPcm16(l), stereoPcm[2 * i])
                        assertEquals(AvasControlCurves.floatToPcm16(r), stereoPcm[2 * i + 1])
                        assertEquals(AvasControlCurves.floatToPcm16(mono[i]), monoPcm[i])
                    }
                    for (engine in engines) assertEquals(reference.currentRpm, engine.currentRpm, 0f)
                }
                assertEquals(enabled && profile != SpeakerProfile.COMPACT_EXTERNAL, stereoObserved)
                assertEquals(9f, stereo.last(), 0f)
                assertEquals(9.toShort(), stereoPcm.last())
            }
        }
    }

    @Test
    fun stereoWriterEmitsCompleteLittleEndianFramesAcrossBufferBoundary() {
        val file = temporaryFolder.newFile("stereo.wav")
        val samples = ShortArray(2050) { (it * 59 - 32_768).toShort() }
        WavWriter.writeStereoPcm16(file, 48_000, samples)
        val bytes = file.readBytes()
        assertEquals(44 + 2 * samples.size, bytes.size)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals(bytes.size - 8, buf.getInt(4))
        assertEquals("WAVEfmt ", String(bytes, 8, 8, Charsets.US_ASCII))
        assertEquals(16, buf.getInt(16))
        assertEquals(1.toShort(), buf.getShort(20))
        assertEquals(2.toShort(), buf.getShort(22))
        assertEquals(48_000, buf.getInt(24))
        assertEquals(192_000, buf.getInt(28))
        assertEquals(4.toShort(), buf.getShort(32))
        assertEquals(16.toShort(), buf.getShort(34))
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        assertEquals(2 * samples.size, buf.getInt(40))
        for (i in samples.indices) assertEquals(samples[i], buf.getShort(44 + 2 * i))
        assertThrows(IllegalArgumentException::class.java) { WavWriter.writeStereoPcm16(file, 48_000, ShortArray(3)) }
        assertThrows(IllegalArgumentException::class.java) { WavWriter.writeStereoPcm16(file, 0, samples) }
    }

    private val stress = SynthControlSnapshot(
        speedKmh = 75f, throttleLoad = 1f, decelOverrun = 1f,
        preset = ExhaustPreset.SF_HEAVY_GLIDER, userVolume = 1f, outputBoostMultiplier = 5f,
        isExhaustMotionAudible = true, masterOutputEnabled = true, highSpeedTaperMode = HighSpeedTaperMode.NONE,
        virtualShiftEnabled = true, ignitionCeremonyEnabled = true, chassisResonanceEnabled = true,
        speakerProfileEnabled = true,
    )

    @Test
    fun maxDriveOverrunAndPunchDuringShiftStayBoundedEvenBeforeSettling() {
        val stereo = FloatArray(960)
        for (profile in SpeakerProfile.entries) {
            for (preset in ExhaustPreset.entries) {
                val engine = ExhaustSynthEngine(SynthConfig(preset = preset, userVolume = 1f, outputBoostMultiplier = 5f))
                val drive = stress.copy(preset = preset, speakerProfile = profile)
                engine.updateControl(drive)
                repeat(30) { engine.renderBlockStereoFloat(stereo) }
                assertEquals(4, engine.currentGear)
                engine.updateControl(drive.copy(takeoffTriggerSeq = 1L, manualShiftSeq = 1L, manualShiftDelta = -1))
                var sumLeft = 0.0
                var sumRight = 0.0
                var peak = 0f
                repeat(150) { block ->
                    engine.renderBlockStereoFloat(stereo)
                    if (block == 0) assertEquals(3, engine.currentGear)
                    for (i in stereo.indices step 2) {
                        val l = stereo[i]
                        val r = stereo[i + 1]
                        assertTrue(l.isFinite() && r.isFinite())
                        peak = maxOf(peak, abs(l), abs(r))
                        sumLeft += l
                        sumRight += r
                    }
                }
                val dc = maxOf(abs(sumLeft), abs(sumRight)) / (150 * 480)
                assertTrue("$preset $profile peak=$peak dc=$dc", peak > 0.01f && peak < 0.966f && dc < 1e-3)
            }
        }
    }

    @Test
    fun switchingFromAnActiveStereoProfileToCompactDiscardsTheSideTapImmediately() {
        val stereo = FloatArray(960)
        val mid = FloatArray(480)
        for (profile in listOf(SpeakerProfile.CAR_AUDIO, SpeakerProfile.HEADPHONES_HELMET)) {
            val engine = ExhaustSynthEngine()
            engine.updateControl(stress.copy(speakerProfile = profile))
            repeat(30) { engine.renderBlockStereoFloat(stereo) }
            assertTrue(mid.indices.any { stereo[it * 2] != stereo[it * 2 + 1] })
            engine.updateControl(stress.copy(speakerProfile = SpeakerProfile.COMPACT_EXTERNAL))
            repeat(3) {
                engine.renderBlockStereoFloat(stereo, mid.size, mid)
                for (i in mid.indices) {
                    assertEquals(mid[i], stereo[i * 2], 0f)
                    assertEquals(mid[i], stereo[i * 2 + 1], 0f)
                    assertTrue(abs(mid[i]) <= 0.858f)
                }
            }
        }
    }

    @Test
    fun closedMasterRejectsBothDelayedChannelsAndNewTriggersFromBlock30Through260() {
        val pcm = ShortArray(960)
        val stereo = FloatArray(960)
        for (profile in SpeakerProfile.entries) {
            val pcmEngine = ExhaustSynthEngine()
            val floatEngine = ExhaustSynthEngine()
            for (block in 0..260) {
                val stopped = block >= 30 && block % 80 < 40
                val snapshot = stress.copy(
                    speakerProfile = profile,
                    masterOutputEnabled = block < 30,
                    speedKmh = if (stopped) 0f else 75f,
                    throttleLoad = if (stopped) 0f else 1f,
                    idleEngineSoundEnabled = stopped,
                    ignitionTriggerSeq = if (stopped) block.toLong() else 0L,
                    isTakeoffActive = block % 80 == 40,
                    takeoffTriggerSeq = (block / 80 + 1).toLong(),
                    manualShiftSeq = block.toLong(),
                    manualShiftDelta = if (block % 2 == 0) -1 else 1,
                )
                pcmEngine.updateControl(snapshot)
                floatEngine.updateControl(snapshot)
                pcmEngine.renderBlockStereo(pcm)
                floatEngine.renderBlockStereoFloat(stereo)
                if (block == 29) assertTrue(pcm.any { it != 0.toShort() })
                if (block >= 30) {
                    assertTrue("$profile PCM leak at $block", pcm.all { it == 0.toShort() })
                    assertTrue("$profile float leak at $block", stereo.all { it.toRawBits() == 0 })
                }
            }
        }
    }

    @Test
    fun resetReplaysTheSameIgnitionPunchIdleFiltersAndGearsAsANewEngine() {
        val config = SynthConfig(preset = stress.preset)
        val engine = ExhaustSynthEngine(config)
        val fresh = ExhaustSynthEngine(config)
        val actual = FloatArray(960)
        val expected = FloatArray(960)
        val ignition = stress.copy(
            speedKmh = 0f, throttleLoad = 0f, isExhaustMotionAudible = false,
            idleEngineSoundEnabled = true, ignitionTriggerSeq = 1L, speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
        )
        val punch = stress.copy(isTakeoffActive = true, takeoffTriggerSeq = 1L)
        val shift = stress.copy(manualShiftSeq = 1L, manualShiftDelta = 1)
        val controls = arrayOf(ignition, punch, shift, stress)
        for (control in controls) {
            engine.updateControl(control)
            repeat(30) { engine.renderBlockStereoFloat(actual) }
        }
        engine.reset()
        assertEquals(1, engine.currentGear)
        assertEquals(0f, engine.currentRpm, 0f)
        for (control in controls) {
            engine.updateControl(control)
            fresh.updateControl(control)
            repeat(30) {
                engine.renderBlockStereoFloat(actual)
                fresh.renderBlockStereoFloat(expected)
                assertArrayEquals(expected, actual, 0f)
                assertEquals(fresh.currentGear, engine.currentGear)
            }
        }
    }

    @Test
    fun warmedRenderersAllocateZeroBytesAcrossPresetAndProfileChanges() {
        val bean = ManagementFactory.getThreadMXBean() as ThreadMXBean
        assertTrue(bean.isThreadAllocatedMemorySupported)
        if (!bean.isThreadAllocatedMemoryEnabled) bean.isThreadAllocatedMemoryEnabled = true
        val engine = ExhaustSynthEngine()
        val pcm = ShortArray(960)
        val floats = FloatArray(960)
        val controls = Array(21) { i ->
            stress.copy(
                preset = ExhaustPreset.entries[i % 7],
                speakerProfile = SpeakerProfile.entries[i % 3],
                shiftFeelMode = ShiftFeelMode.entries[i / 7],
                speedKmh = if (i == 0) 0f else 65f,
                throttleLoad = if (i == 0) 0f else 1f,
                ignitionTriggerSeq = 1L,
                takeoffTriggerSeq = if (i == 0) 0L else 1L,
                manualShiftSeq = i.toLong(),
                manualShiftDelta = if (i % 2 == 0) 1 else -1,
            )
        }
        fun render() {
            engine.reset()
            for (control in controls) {
                engine.updateControl(control)
                engine.renderBlock(pcm, 480)
                engine.renderBlockFloat(floats, 480)
                engine.renderBlockStereo(pcm)
                engine.renderBlockStereoFloat(floats)
            }
        }
        repeat(8) { render() }
        val before = bean.currentThreadAllocatedBytes
        repeat(4) { render() }
        val bytes = bean.currentThreadAllocatedBytes - before
        println("V2 render allocation: $bytes bytes in ${4 * controls.size * 4 * 480} frames")
        assertTrue(before >= 0L)
        assertEquals(0L, bytes)
    }
}
