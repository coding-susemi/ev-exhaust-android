package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.pow

// Real-time 48 kHz procedural exhaust synthesis engine.
// Lock-free control updates via AtomicReference; zero heap allocations inside renderBlock().
class ExhaustSynthEngine(val config: SynthConfig = SynthConfig()) {
    private val sampleRateHz: Int = config.sampleRateHz

    private val sfEvTurbineVoice = SfEvTurbineVoice(sampleRateHz)
    private val sfHyperIonVoice = SfHyperIonVoice(sampleRateHz)
    private val sfCyberPulseVoice = SfCyberPulseVoice(sampleRateHz)
    private val sfOrbitalWarpVoice = SfOrbitalWarpVoice(sampleRateHz)
    private val sfMechaServoVoice = SfMechaServoVoice(sampleRateHz)
    private val sfStealthGlideVoice = SfStealthGlideVoice(sampleRateHz)
    private val sfHeavyGliderVoice = SfHeavyGliderVoice(sampleRateHz)
    private val virtualShiftEngine = VirtualShiftEngine(sampleRateHz)
    private val chassisResonator = ChassisFormantResonator(sampleRateHz)
    private val speakerProfileProcessor = SpeakerProfileProcessor(sampleRateHz)
    private val outdoorLoudnessProcessor = OutdoorLoudnessProcessor(sampleRateHz)
    private val ignitionAndTakeoffProcessor = IgnitionAndTakeoffProcessor(sampleRateHz)

    private val speedGainSmoother = OnePoleSmoother(SPEED_GAIN_TAU_SEC, sampleRateHz, 0f)
    private val masterGainSmoother = OnePoleSmoother(
        VOLUME_TAU_SEC,
        sampleRateHz,
        AvasControlCurves.initialMasterGain(config),
    )
    private val boostDriveSmoother = OnePoleSmoother(
        BOOST_DRIVE_TAU_SEC,
        sampleRateHz,
        AvasControlCurves.initialBoostDrive(config),
    )
    private val satDeltaLpf = BiquadFilter(sampleRateHz)
    private val dcBlocker = DcBlocker(DcBlocker.DEFAULT_R)
    private val postBoostDcBlocker = DcBlocker(DcBlocker.DEFAULT_R)
    private val peakLimiter = PeakLimiter(sampleRateHz)
    private val stereoSpatializer = StereoSpatializer(sampleRateHz)

    private val controlRef = AtomicReference(
        SynthControlSnapshot(
            preset = config.preset,
            volumeMode = config.volumeMode,
            userVolume = AvasControlCurves.sanitizeUnit(config.userVolume),
            highSpeedTaperMode = config.highSpeedTaperMode,
            isExhaustMotionAudible = false,
            masterOutputEnabled = false,
            outputBoostMultiplier = AvasControlCurves.boostDriveForMultiplier(config.outputBoostMultiplier),
            virtualShiftEnabled = config.virtualShiftEnabled,
            shiftFeelMode = config.shiftFeelMode,
            ignitionCeremonyEnabled = config.ignitionCeremonyEnabled,
            chassisResonanceEnabled = config.chassisResonanceEnabled,
            speakerProfileEnabled = config.speakerProfileEnabled,
            speakerProfile = config.speakerProfile,
            outdoorMaxLoudnessEnabled = config.outdoorMaxLoudnessEnabled,
            soundResponseCurve = config.soundResponseCurve,
            volumeFollowsPeakSpeed = config.volumeFollowsPeakSpeed,
            throttleResponseEnabled = config.throttleResponseEnabled,
        ),
    )

    private val exhaustAttackStep: Double = 1.0 / (EXHAUST_ATTACK_SEC * sampleRateHz.toDouble())
    private val exhaustReleaseStep: Double = 1.0 / (EXHAUST_RELEASE_SEC * sampleRateHz.toDouble())
    private val masterGateStep: Double = 1.0 / (MASTER_GATE_RAMP_SEC * sampleRateHz.toDouble())
    private val presetFadeStep: Double = 1.0 / (PRESET_CROSSFADE_SEC * sampleRateHz.toDouble())

    private var exhaustGateProgress: Double = 0.0
    private var masterGateProgress: Double = 0.0
    private var sfEvTurbineWeight: Double = if (config.preset == ExhaustPreset.SF_EV_TURBINE) 1.0 else 0.0
    private var sfHyperIonWeight: Double = if (config.preset == ExhaustPreset.SF_HYPER_ION) 1.0 else 0.0
    private var sfCyberPulseWeight: Double = if (config.preset == ExhaustPreset.SF_CYBER_PULSE) 1.0 else 0.0
    private var sfOrbitalWarpWeight: Double = if (config.preset == ExhaustPreset.SF_ORBITAL_WARP) 1.0 else 0.0
    private var sfMechaServoWeight: Double = if (config.preset == ExhaustPreset.SF_MECHA_SERVO) 1.0 else 0.0
    private var sfStealthGlideWeight: Double = if (config.preset == ExhaustPreset.SF_STEALTH_GLIDE) 1.0 else 0.0
    private var sfHeavyGliderWeight: Double = if (config.preset == ExhaustPreset.SF_HEAVY_GLIDER) 1.0 else 0.0

    @Volatile
    private var latestRpm: Float = 0f

    @Volatile
    private var latestGear: Int = 1

    val currentRpm: Float
        get() = latestRpm

    val currentGear: Int
        get() = latestGear

    init {
        satDeltaLpf.setLowPass(SAT_DELTA_LPF_HZ, BUTTERWORTH_Q)
    }

    fun updateControl(snapshot: SynthControlSnapshot) {
        controlRef.set(AvasControlCurves.sanitizeSnapshot(snapshot))
    }

    fun renderBlock(out: ShortArray, frameCount: Int) {
        renderFrames(frameCount.coerceIn(0, out.size)) { i, left, right, _ ->
            out[i] = AvasControlCurves.floatToPcm16(0.5f * (left + right))
        }
    }

    fun renderBlockFloat(out: FloatArray, frameCount: Int) {
        renderFrames(frameCount.coerceIn(0, out.size)) { i, left, right, _ ->
            out[i] = 0.5f * (left + right)
        }
    }

    fun renderBlockStereo(outInterleavedPcm16: ShortArray, frames: Int = config.blockSizeFrames) {
        renderFrames(frames.coerceIn(0, outInterleavedPcm16.size / 2)) { i, left, right, _ ->
            outInterleavedPcm16[2 * i] = AvasControlCurves.floatToPcm16(left)
            outInterleavedPcm16[2 * i + 1] = AvasControlCurves.floatToPcm16(right)
        }
    }

    fun renderBlockStereoFloat(outInterleavedFloat: FloatArray, frames: Int = config.blockSizeFrames) {
        renderBlockStereoFloat(outInterleavedFloat, frames, null)
    }

    // The offline audit can capture the actual gated mid, independently of (L + R) / 2.
    internal fun renderBlockStereoFloat(outInterleavedFloat: FloatArray, frames: Int, midOut: FloatArray?) {
        val count = frames.coerceIn(0, outInterleavedFloat.size / 2)
        require(midOut == null || midOut.size >= count)
        renderFrames(count) { i, left, right, mid ->
            outInterleavedFloat[2 * i] = left
            outInterleavedFloat[2 * i + 1] = right
            if (midOut != null) midOut[i] = mid
        }
    }

    private inline fun renderFrames(count: Int, writeFrame: (Int, Float, Float, Float) -> Unit) {
        if (count == 0) return
        val snapshot = controlRef.get()
        // Non-finite speeds sanitize to zero, so callers must clear idle on stale telemetry.
        val idleActive = snapshot.idleEngineSoundEnabled && snapshot.masterOutputEnabled &&
            snapshot.speedKmh <= IDLE_MAX_SPEED_KMH
        val exhaustAudible = snapshot.isExhaustMotionAudible || idleActive
        val outdoorActive = snapshot.isOutdoorLoudnessActive()
        val targetSpeedGain = if (idleActive) {
            if (outdoorActive) {
                AvasControlCurves.OUTDOOR_IDLE_SPEED_GAIN_FLOOR
            } else {
                AvasControlCurves.IDLE_SPEED_GAIN_FLOOR
            }
        } else {
            AvasControlCurves.computeSpeedGain(
                speedKmh = snapshot.speedKmh,
                taperMode = snapshot.highSpeedTaperMode,
                outdoorMaxLoudness = outdoorActive,
                peakSpeedKmh = snapshot.peakSpeedKmh,
                responseCurve = snapshot.soundResponseCurve,
                volumeFollowsPeakSpeed = snapshot.volumeFollowsPeakSpeed,
            )
        }
        val targetMasterVol = snapshot.volumeMode.gainLinear *
            snapshot.userVolume.pow(AvasControlCurves.VOLUME_CURVE_EXP)
        val targetBoostDrive = AvasControlCurves.boostDriveForMultiplier(snapshot.outputBoostMultiplier)

        val progress = if (snapshot.virtualShiftEnabled) {
            0f
        } else {
            virtualShiftEngine.bypass(snapshot.manualShiftSeq)
            sfSpeedProgress(snapshot.speedKmh, snapshot.peakSpeedKmh, snapshot.soundResponseCurve)
        }
        val compact = snapshot.speakerProfileEnabled && snapshot.speakerProfile == SpeakerProfile.COMPACT_EXTERNAL
        for (i in 0 until count) {
            val masterGate = advanceMasterGate(snapshot.masterOutputEnabled).toFloat()
            val limited = renderSingleFrame(
                snapshot,
                progress,
                idleActive,
                exhaustAudible,
                targetSpeedGain,
                targetMasterVol,
                targetBoostDrive,
                outdoorActive,
                masterGate == 0f,
            )
            stereoSpatializer.processFrame(limited, snapshot.speakerProfileEnabled, snapshot.speakerProfile)
            // Gate both channels last: even a buffered side tap cannot escape a closed master.
            if (masterGate == 0f) {
                writeFrame(i, 0f, 0f, 0f)
            } else if (compact) {
                // A route switch must not expose the previous profile's fading side tap.
                val mid = stereoSpatializer.lastMid * masterGate
                writeFrame(i, mid, mid, mid)
            } else {
                val mid = if (snapshot.speakerProfileEnabled) stereoSpatializer.lastMid else limited
                writeFrame(
                    i,
                    stereoSpatializer.lastLeft * masterGate,
                    stereoSpatializer.lastRight * masterGate,
                    mid * masterGate,
                )
            }
        }
        publishTelemetry(snapshot)
    }

    fun reset() {
        sfEvTurbineVoice.reset()
        sfHyperIonVoice.reset()
        sfCyberPulseVoice.reset()
        sfOrbitalWarpVoice.reset()
        sfMechaServoVoice.reset()
        sfStealthGlideVoice.reset()
        sfHeavyGliderVoice.reset()
        virtualShiftEngine.reset()
        chassisResonator.reset()
        ignitionAndTakeoffProcessor.reset()
        speedGainSmoother.reset(0f)
        masterGainSmoother.reset(AvasControlCurves.initialMasterGain(config))
        boostDriveSmoother.reset(AvasControlCurves.initialBoostDrive(config))
        satDeltaLpf.reset()
        dcBlocker.reset()
        speakerProfileProcessor.reset()
        outdoorLoudnessProcessor.reset()
        postBoostDcBlocker.reset()
        peakLimiter.reset()
        stereoSpatializer.reset()
        exhaustGateProgress = 0.0
        masterGateProgress = 0.0
        val preset = controlRef.get().preset
        sfEvTurbineWeight = if (preset == ExhaustPreset.SF_EV_TURBINE) 1.0 else 0.0
        sfHyperIonWeight = if (preset == ExhaustPreset.SF_HYPER_ION) 1.0 else 0.0
        sfCyberPulseWeight = if (preset == ExhaustPreset.SF_CYBER_PULSE) 1.0 else 0.0
        sfOrbitalWarpWeight = if (preset == ExhaustPreset.SF_ORBITAL_WARP) 1.0 else 0.0
        sfMechaServoWeight = if (preset == ExhaustPreset.SF_MECHA_SERVO) 1.0 else 0.0
        sfStealthGlideWeight = if (preset == ExhaustPreset.SF_STEALTH_GLIDE) 1.0 else 0.0
        sfHeavyGliderWeight = if (preset == ExhaustPreset.SF_HEAVY_GLIDER) 1.0 else 0.0
        latestRpm = 0f
        latestGear = 1
    }

    private fun renderSingleFrame(
        snapshot: SynthControlSnapshot,
        progress: Float,
        idleActive: Boolean,
        exhaustAudible: Boolean,
        targetSpeedGain: Float,
        targetMasterVol: Float,
        targetBoostDrive: Float,
        outdoorActive: Boolean,
        muted: Boolean,
    ): Float {
        advancePresetWeights(snapshot.preset)
        val exhaustGate = advanceExhaustGate(exhaustAudible)
        val speedGain = speedGainSmoother.process(targetSpeedGain)
        val masterVol = masterGainSmoother.process(targetMasterVol)
        val boostDrive = boostDriveSmoother.process(targetBoostDrive)

        val effectiveTakeoffActive = snapshot.throttleResponseEnabled && snapshot.isTakeoffActive
        val effectiveProgress = if (snapshot.virtualShiftEnabled) {
            virtualShiftEngine.processSample(
                snapshot.speedKmh,
                snapshot.peakSpeedKmh,
                effectiveTakeoffActive,
                snapshot.manualShiftSeq,
                snapshot.manualShiftDelta,
                snapshot.shiftFeelMode,
                snapshot.soundResponseCurve,
            )
        } else {
            progress
        }
        val voices = renderBlendedVoices(snapshot, effectiveProgress)
        val shifted = if (snapshot.virtualShiftEnabled) {
            voices * virtualShiftEngine.torqueCutGain
        } else {
            voices
        }
        val exhaustRaw = if (snapshot.chassisResonanceEnabled) {
            chassisResonator.processSample(shifted, snapshot.preset, idleActive, snapshot.speakerProfileEnabled)
        } else {
            shifted
        }

        // Clock trigger sequences even during mute; a closed gate must not queue new attacks.
        val effectiveLoad = if (snapshot.throttleResponseEnabled) snapshot.throttleLoad else 0f
        val oneShots = ignitionAndTakeoffProcessor.processSample(
            snapshot.preset,
            snapshot.ignitionCeremonyEnabled,
            snapshot.speedKmh,
            effectiveLoad,
            snapshot.isTakeoffActive,
            snapshot.ignitionTriggerSeq,
            snapshot.takeoffTriggerSeq,
            snapshot.throttleResponseEnabled,
        )
        if (muted) {
            satDeltaLpf.process(0f)
            dcBlocker.process(0f)
            speakerProfileProcessor.processOutputEq(
                0f, snapshot.speakerProfileEnabled, snapshot.speakerProfile, snapshot.preset, outdoorActive,
            )
            postBoostDcBlocker.process(0f)
            outdoorLoudnessProcessor.process(0f, outdoorActive, boostDrive, masterVol)
            peakLimiter.process(0f)
            return 0f
        }

        val baseDrive = boostDrive.coerceAtMost(AvasControlCurves.MAKEUP_DRIVE_BOOST)
        val extraDrive = (boostDrive / baseDrive).coerceAtLeast(1.0f)

        val voiced = speakerProfileProcessor.processPreDriveBass(
            exhaustRaw, snapshot.speakerProfileEnabled, snapshot.speakerProfile,
        )
        val driven = voiced * baseDrive
        val saturated = AvasControlCurves.softSaturate(driven)
        val shaped = driven + satDeltaLpf.process(saturated - driven)
        // Only the impact gets a low-speed floor. Keep it inside both gates and the output EQ.
        var moving = shaped * exhaustGate.toFloat() * speedGain
        if (snapshot.virtualShiftEnabled) {
            val impactGain = maxOf(speedGain, 0.98f)
            moving += virtualShiftEngine.mixedImpact * baseDrive * impactGain * exhaustGate.toFloat()
        }
        val mixed = (moving + oneShots) * masterVol
        val dcCleaned = dcBlocker.process(mixed)
        // The disabled profile already applies the original 75 Hz Butterworth high-pass.
        val hpfOut = speakerProfileProcessor.processOutputEq(
            dcCleaned, snapshot.speakerProfileEnabled, snapshot.speakerProfile, snapshot.preset, outdoorActive,
        )
        val boosted = if (extraDrive > 1.0f) {
            val extraDriven = hpfOut * extraDrive
            val highSat = AvasControlCurves.softSaturate(
                extraDriven,
                knee = AvasControlCurves.HIGH_BOOST_KNEE,
                ceiling = AvasControlCurves.HIGH_BOOST_CEILING,
            )
            val satBlend = ((extraDrive - 1.0f) / AvasControlCurves.HIGH_BOOST_BLEND_SPAN).coerceIn(0f, 1f)
            val shapedHigh = extraDriven + satBlend * (highSat - extraDriven)
            postBoostDcBlocker.process(shapedHigh)
        } else {
            postBoostDcBlocker.process(hpfOut)
            hpfOut
        }
        val conditioned = outdoorLoudnessProcessor.process(boosted, outdoorActive, boostDrive, masterVol)
        return peakLimiter.process(conditioned)
    }

    private fun renderBlendedVoices(snapshot: SynthControlSnapshot, progress: Float): Float {
        val load = if (snapshot.throttleResponseEnabled) snapshot.throttleLoad else 0f
        val overrun = if (snapshot.throttleResponseEnabled) snapshot.decelOverrun else 0f

        var blended = 0.0
        var weightSum = 0.0
        if (sfEvTurbineWeight > 0.0) {
            blended += sfEvTurbineVoice.renderAtProgress(progress, load, overrun) * sfEvTurbineWeight
            weightSum += sfEvTurbineWeight
        }
        if (sfHyperIonWeight > 0.0) {
            blended += sfHyperIonVoice.renderAtProgress(progress, load, overrun) * sfHyperIonWeight
            weightSum += sfHyperIonWeight
        }
        if (sfCyberPulseWeight > 0.0) {
            blended += sfCyberPulseVoice.renderAtProgress(progress, load, overrun) * sfCyberPulseWeight
            weightSum += sfCyberPulseWeight
        }
        if (sfOrbitalWarpWeight > 0.0) {
            blended += sfOrbitalWarpVoice.renderAtProgress(progress, load, overrun) * sfOrbitalWarpWeight
            weightSum += sfOrbitalWarpWeight
        }
        if (sfMechaServoWeight > 0.0) {
            blended += sfMechaServoVoice.renderAtProgress(progress, load, overrun) * sfMechaServoWeight
            weightSum += sfMechaServoWeight
        }
        if (sfStealthGlideWeight > 0.0) {
            blended += sfStealthGlideVoice.renderAtProgress(progress, load, overrun) * sfStealthGlideWeight
            weightSum += sfStealthGlideWeight
        }
        if (sfHeavyGliderWeight > 0.0) {
            blended += sfHeavyGliderVoice.renderAtProgress(progress, load, overrun) * sfHeavyGliderWeight
            weightSum += sfHeavyGliderWeight
        }
        if (weightSum <= 0.0) return 0f
        return flushSubnormal((blended / weightSum).toFloat())
    }

    private fun advancePresetWeights(targetPreset: ExhaustPreset) {
        sfEvTurbineWeight = slewWeight(sfEvTurbineWeight, if (targetPreset == ExhaustPreset.SF_EV_TURBINE) 1.0 else 0.0)
        sfHyperIonWeight = slewWeight(sfHyperIonWeight, if (targetPreset == ExhaustPreset.SF_HYPER_ION) 1.0 else 0.0)
        sfCyberPulseWeight = slewWeight(sfCyberPulseWeight, if (targetPreset == ExhaustPreset.SF_CYBER_PULSE) 1.0 else 0.0)
        sfOrbitalWarpWeight = slewWeight(sfOrbitalWarpWeight, if (targetPreset == ExhaustPreset.SF_ORBITAL_WARP) 1.0 else 0.0)
        sfMechaServoWeight = slewWeight(sfMechaServoWeight, if (targetPreset == ExhaustPreset.SF_MECHA_SERVO) 1.0 else 0.0)
        sfStealthGlideWeight = slewWeight(sfStealthGlideWeight, if (targetPreset == ExhaustPreset.SF_STEALTH_GLIDE) 1.0 else 0.0)
        sfHeavyGliderWeight = slewWeight(sfHeavyGliderWeight, if (targetPreset == ExhaustPreset.SF_HEAVY_GLIDER) 1.0 else 0.0)
    }

    private fun slewWeight(current: Double, target: Double): Double =
        when {
            current < target -> (current + presetFadeStep).coerceAtMost(target)
            current > target -> (current - presetFadeStep).coerceAtLeast(target)
            else -> current
        }

    private fun advanceExhaustGate(audible: Boolean): Double {
        exhaustGateProgress = if (audible) {
            (exhaustGateProgress + exhaustAttackStep).coerceAtMost(1.0)
        } else {
            (exhaustGateProgress - exhaustReleaseStep).coerceAtLeast(0.0)
        }
        return AvasControlCurves.raisedCosine(exhaustGateProgress)
    }

    private fun advanceMasterGate(enabled: Boolean): Double {
        // Master is a safety interlock: ramp on entry, close immediately on revocation.
        // Ordinary stops still use the independent 260 ms motion-gate release.
        masterGateProgress = if (enabled) {
            (masterGateProgress + masterGateStep).coerceAtMost(1.0)
        } else {
            0.0
        }
        return AvasControlCurves.raisedCosine(masterGateProgress)
    }

    private fun publishTelemetry(snapshot: SynthControlSnapshot) {
        latestRpm = when (snapshot.preset) {
            ExhaustPreset.SF_EV_TURBINE -> sfEvTurbineVoice.currentRpm
            ExhaustPreset.SF_HYPER_ION -> sfHyperIonVoice.currentRpm
            ExhaustPreset.SF_CYBER_PULSE -> sfCyberPulseVoice.currentRpm
            ExhaustPreset.SF_ORBITAL_WARP -> sfOrbitalWarpVoice.currentRpm
            ExhaustPreset.SF_MECHA_SERVO -> sfMechaServoVoice.currentRpm
            ExhaustPreset.SF_STEALTH_GLIDE -> sfStealthGlideVoice.currentRpm
            ExhaustPreset.SF_HEAVY_GLIDER -> sfHeavyGliderVoice.currentRpm
        }
        latestGear = if (snapshot.virtualShiftEnabled) virtualShiftEngine.currentGear else 1
    }

    private companion object {
        const val IDLE_MAX_SPEED_KMH = 2f
        const val EXHAUST_ATTACK_SEC = 0.180
        const val EXHAUST_RELEASE_SEC = 0.260
        const val MASTER_GATE_RAMP_SEC = 0.010
        const val PRESET_CROSSFADE_SEC = 0.040
        const val SPEED_GAIN_TAU_SEC = 0.030
        const val VOLUME_TAU_SEC = 0.025
        const val BOOST_DRIVE_TAU_SEC = 0.025
        const val SAT_DELTA_LPF_HZ = 400.0
        const val BUTTERWORTH_Q = 0.7071067811865476
    }
}
