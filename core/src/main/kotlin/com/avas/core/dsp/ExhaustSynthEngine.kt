package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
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
    private val outputHpf = BiquadFilter(sampleRateHz)
    private val postBoostDcBlocker = DcBlocker(DcBlocker.DEFAULT_R)
    private val peakLimiter = PeakLimiter(sampleRateHz)

    private val controlRef = AtomicReference(
        SynthControlSnapshot(
            preset = config.preset,
            volumeMode = config.volumeMode,
            userVolume = AvasControlCurves.sanitizeUnit(config.userVolume),
            highSpeedTaperMode = config.highSpeedTaperMode,
            isExhaustMotionAudible = false,
            masterOutputEnabled = false,
            outputBoostMultiplier = AvasControlCurves.boostDriveForMultiplier(config.outputBoostMultiplier),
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
        outputHpf.setHighPass(OUTPUT_HPF_HZ, BUTTERWORTH_Q)
    }

    fun updateControl(snapshot: SynthControlSnapshot) {
        controlRef.set(AvasControlCurves.sanitizeSnapshot(snapshot))
    }

    fun renderBlock(out: ShortArray, frameCount: Int) {
        renderSamples(frameCount.coerceIn(0, out.size)) { i, sample ->
            out[i] = AvasControlCurves.floatToPcm16(sample)
        }
    }

    fun renderBlockFloat(out: FloatArray, frameCount: Int) {
        renderSamples(frameCount.coerceIn(0, out.size)) { i, sample -> out[i] = sample }
    }

    private inline fun renderSamples(count: Int, writeSample: (Int, Float) -> Unit) {
        if (count == 0) return
        val snapshot = controlRef.get()
        // Non-finite speeds sanitize to zero, so callers must clear idle on stale telemetry.
        val idleActive = snapshot.idleEngineSoundEnabled && snapshot.masterOutputEnabled &&
            snapshot.speedKmh <= IDLE_MAX_SPEED_KMH
        val exhaustAudible = snapshot.isExhaustMotionAudible || idleActive
        val targetSpeedGain = if (idleActive) {
            AvasControlCurves.IDLE_SPEED_GAIN_FLOOR
        } else {
            AvasControlCurves.computeSpeedGain(snapshot.speedKmh, snapshot.highSpeedTaperMode)
        }
        val targetMasterVol = snapshot.volumeMode.gainLinear *
            snapshot.userVolume.pow(AvasControlCurves.VOLUME_CURVE_EXP)
        val targetBoostDrive = AvasControlCurves.boostDriveForMultiplier(snapshot.outputBoostMultiplier)

        val progress = sfSpeedProgress(snapshot.speedKmh, snapshot.peakSpeedKmh)
        for (i in 0 until count) {
            writeSample(
                i,
                renderSingleSample(
                    snapshot,
                    progress,
                    exhaustAudible,
                    targetSpeedGain,
                    targetMasterVol,
                    targetBoostDrive,
                ),
            )
        }
        publishTelemetry(snapshot.preset)
    }

    fun reset() {
        sfEvTurbineVoice.reset()
        sfHyperIonVoice.reset()
        sfCyberPulseVoice.reset()
        sfOrbitalWarpVoice.reset()
        sfMechaServoVoice.reset()
        sfStealthGlideVoice.reset()
        sfHeavyGliderVoice.reset()
        speedGainSmoother.reset(0f)
        masterGainSmoother.reset(AvasControlCurves.initialMasterGain(config))
        boostDriveSmoother.reset(AvasControlCurves.initialBoostDrive(config))
        satDeltaLpf.reset()
        dcBlocker.reset()
        outputHpf.reset()
        postBoostDcBlocker.reset()
        peakLimiter.reset()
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

    private fun renderSingleSample(
        snapshot: SynthControlSnapshot,
        progress: Float,
        exhaustAudible: Boolean,
        targetSpeedGain: Float,
        targetMasterVol: Float,
        targetBoostDrive: Float,
    ): Float {
        advancePresetWeights(snapshot.preset)
        val exhaustGate = advanceExhaustGate(exhaustAudible)
        val masterGate = advanceMasterGate(snapshot.masterOutputEnabled)
        val speedGain = speedGainSmoother.process(targetSpeedGain)
        val masterVol = masterGainSmoother.process(targetMasterVol)
        val boostDrive = boostDriveSmoother.process(targetBoostDrive)

        val exhaustRaw = renderBlendedVoices(snapshot, progress)

        if (masterGate <= 0.0) {
            satDeltaLpf.process(0f)
            dcBlocker.process(0f)
            outputHpf.process(0f)
            postBoostDcBlocker.process(0f)
            peakLimiter.process(0f)
            return 0f
        }

        val baseDrive = boostDrive.coerceAtMost(AvasControlCurves.MAKEUP_DRIVE_BOOST)
        val extraDrive = (boostDrive / baseDrive).coerceAtLeast(1.0f)

        val driven = exhaustRaw * baseDrive
        val saturated = AvasControlCurves.softSaturate(driven)
        val shaped = driven + satDeltaLpf.process(saturated - driven)
        val mixed = shaped * exhaustGate.toFloat() * speedGain * masterVol
        val dcCleaned = dcBlocker.process(mixed)
        val hpfOut = outputHpf.process(dcCleaned)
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
        val gated = boosted * masterGate.toFloat()
        return peakLimiter.process(gated)
    }

    private fun renderBlendedVoices(snapshot: SynthControlSnapshot, progress: Float): Float {
        val load = snapshot.throttleLoad
        val overrun = snapshot.decelOverrun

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
        masterGateProgress = if (enabled) {
            (masterGateProgress + masterGateStep).coerceAtMost(1.0)
        } else {
            (masterGateProgress - masterGateStep).coerceAtLeast(0.0)
        }
        return AvasControlCurves.raisedCosine(masterGateProgress)
    }

    private fun publishTelemetry(preset: ExhaustPreset) {
        when (preset) {
            ExhaustPreset.SF_EV_TURBINE -> {
                latestRpm = sfEvTurbineVoice.currentRpm
                latestGear = sfEvTurbineVoice.currentGear
            }
            ExhaustPreset.SF_HYPER_ION -> {
                latestRpm = sfHyperIonVoice.currentRpm
                latestGear = sfHyperIonVoice.currentGear
            }
            ExhaustPreset.SF_CYBER_PULSE -> {
                latestRpm = sfCyberPulseVoice.currentRpm
                latestGear = sfCyberPulseVoice.currentGear
            }
            ExhaustPreset.SF_ORBITAL_WARP -> {
                latestRpm = sfOrbitalWarpVoice.currentRpm
                latestGear = sfOrbitalWarpVoice.currentGear
            }
            ExhaustPreset.SF_MECHA_SERVO -> {
                latestRpm = sfMechaServoVoice.currentRpm
                latestGear = sfMechaServoVoice.currentGear
            }
            ExhaustPreset.SF_STEALTH_GLIDE -> {
                latestRpm = sfStealthGlideVoice.currentRpm
                latestGear = sfStealthGlideVoice.currentGear
            }
            ExhaustPreset.SF_HEAVY_GLIDER -> {
                latestRpm = sfHeavyGliderVoice.currentRpm
                latestGear = sfHeavyGliderVoice.currentGear
            }
        }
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
        const val OUTPUT_HPF_HZ = 75.0
        const val BUTTERWORTH_Q = 0.7071067811865476
    }
}
