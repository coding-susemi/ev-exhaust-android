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

    private val scooterVoice = ScooterSingleVoice(sampleRateHz)
    private val streetBikeVoice = StreetBikeVoice(sampleRateHz)
    private val deepV8Voice = DeepV8Voice(sampleRateHz)
    private val inline4Voice = Inline4SupersportVoice(sampleRateHz)
    private val vTwinVoice = VTwinCruiserVoice(sampleRateHz)
    private val turboPopcornVoice = TurboPopcornVoice(sampleRateHz)
    private val sfEvTurbineVoice = SfEvTurbineVoice(sampleRateHz)
    private val chimeVoice = PedestrianChimeVoice(sampleRateHz)

    private val speedGainSmoother = OnePoleSmoother(SPEED_GAIN_TAU_SEC, sampleRateHz, 0f)
    private val masterGainSmoother = OnePoleSmoother(
        VOLUME_TAU_SEC,
        sampleRateHz,
        AvasControlCurves.initialMasterGain(config),
    )
    private val dcBlocker = DcBlocker(DcBlocker.DEFAULT_R)
    private val outputHpf = BiquadFilter(sampleRateHz)
    private val peakLimiter = PeakLimiter(sampleRateHz)

    private val controlRef = AtomicReference(
        SynthControlSnapshot(
            preset = config.preset,
            volumeMode = config.volumeMode,
            userVolume = AvasControlCurves.sanitizeUnit(config.userVolume),
            highSpeedTaperMode = config.highSpeedTaperMode,
            isExhaustMotionAudible = false,
            masterOutputEnabled = false,
        ),
    )

    private val exhaustAttackStep: Double = 1.0 / (EXHAUST_ATTACK_SEC * sampleRateHz.toDouble())
    private val exhaustReleaseStep: Double = 1.0 / (EXHAUST_RELEASE_SEC * sampleRateHz.toDouble())
    private val masterGateStep: Double = 1.0 / (MASTER_GATE_RAMP_SEC * sampleRateHz.toDouble())
    private val presetFadeStep: Double = 1.0 / (PRESET_CROSSFADE_SEC * sampleRateHz.toDouble())

    private var exhaustGateProgress: Double = 0.0
    private var masterGateProgress: Double = 0.0
    private var scooterWeight: Double = if (config.preset == ExhaustPreset.SCOOTER_SINGLE) 1.0 else 0.0
    private var streetBikeWeight: Double = if (config.preset == ExhaustPreset.STREET_BIKE) 1.0 else 0.0
    private var deepV8Weight: Double = if (config.preset == ExhaustPreset.DEEP_V8) 1.0 else 0.0
    private var inline4Weight: Double = if (config.preset == ExhaustPreset.INLINE4_SUPERSPORT) 1.0 else 0.0
    private var vTwinWeight: Double = if (config.preset == ExhaustPreset.V_TWIN_CRUISER) 1.0 else 0.0
    private var turboPopcornWeight: Double = if (config.preset == ExhaustPreset.TURBO_POPCORN) 1.0 else 0.0
    private var sfEvTurbineWeight: Double = if (config.preset == ExhaustPreset.SF_EV_TURBINE) 1.0 else 0.0

    @Volatile
    private var latestRpm: Float = 0f

    @Volatile
    private var latestGear: Int = 1

    val currentRpm: Float
        get() = latestRpm

    val currentGear: Int
        get() = latestGear

    val acceptedChimeCount: Int
        get() = chimeVoice.acceptedChimeCount

    init {
        outputHpf.setHighPass(OUTPUT_HPF_HZ, BUTTERWORTH_Q)
    }

    fun updateControl(snapshot: SynthControlSnapshot) {
        controlRef.set(AvasControlCurves.sanitizeSnapshot(snapshot))
    }

    fun triggerChime(): Boolean {
        if (!controlRef.get().masterOutputEnabled) return false
        return chimeVoice.trigger()
    }

    fun renderBlock(out: ShortArray, frameCount: Int) {
        val count = frameCount.coerceIn(0, out.size)
        if (count == 0) return
        val snapshot = controlRef.get()
        val targetSpeedGain = AvasControlCurves.computeSpeedGain(snapshot.speedKmh, snapshot.highSpeedTaperMode)
        val targetMasterVol = snapshot.volumeMode.gainLinear *
            snapshot.userVolume.pow(AvasControlCurves.VOLUME_CURVE_EXP)

        for (i in 0 until count) {
            val sample = renderSingleSample(snapshot, targetSpeedGain, targetMasterVol)
            out[i] = AvasControlCurves.floatToPcm16(sample)
        }
        chimeVoice.advanceCooldown(count)
        publishTelemetry(snapshot.preset)
    }

    fun renderBlockFloat(out: FloatArray, frameCount: Int) {
        val count = frameCount.coerceIn(0, out.size)
        if (count == 0) return
        val snapshot = controlRef.get()
        val targetSpeedGain = AvasControlCurves.computeSpeedGain(snapshot.speedKmh, snapshot.highSpeedTaperMode)
        val targetMasterVol = snapshot.volumeMode.gainLinear *
            snapshot.userVolume.pow(AvasControlCurves.VOLUME_CURVE_EXP)

        for (i in 0 until count) {
            out[i] = renderSingleSample(snapshot, targetSpeedGain, targetMasterVol)
        }
        chimeVoice.advanceCooldown(count)
        publishTelemetry(snapshot.preset)
    }

    fun reset() {
        scooterVoice.reset()
        streetBikeVoice.reset()
        deepV8Voice.reset()
        inline4Voice.reset()
        vTwinVoice.reset()
        turboPopcornVoice.reset()
        sfEvTurbineVoice.reset()
        chimeVoice.reset()
        speedGainSmoother.reset(0f)
        masterGainSmoother.reset(AvasControlCurves.initialMasterGain(config))
        dcBlocker.reset()
        outputHpf.reset()
        peakLimiter.reset()
        exhaustGateProgress = 0.0
        masterGateProgress = 0.0
        val preset = controlRef.get().preset
        scooterWeight = if (preset == ExhaustPreset.SCOOTER_SINGLE) 1.0 else 0.0
        streetBikeWeight = if (preset == ExhaustPreset.STREET_BIKE) 1.0 else 0.0
        deepV8Weight = if (preset == ExhaustPreset.DEEP_V8) 1.0 else 0.0
        inline4Weight = if (preset == ExhaustPreset.INLINE4_SUPERSPORT) 1.0 else 0.0
        vTwinWeight = if (preset == ExhaustPreset.V_TWIN_CRUISER) 1.0 else 0.0
        turboPopcornWeight = if (preset == ExhaustPreset.TURBO_POPCORN) 1.0 else 0.0
        sfEvTurbineWeight = if (preset == ExhaustPreset.SF_EV_TURBINE) 1.0 else 0.0
        latestRpm = 0f
        latestGear = 1
    }

    private fun renderSingleSample(
        snapshot: SynthControlSnapshot,
        targetSpeedGain: Float,
        targetMasterVol: Float,
    ): Float {
        advancePresetWeights(snapshot.preset)
        val exhaustGate = advanceExhaustGate(snapshot.isExhaustMotionAudible)
        val masterGate = advanceMasterGate(snapshot.masterOutputEnabled)
        val speedGain = speedGainSmoother.process(targetSpeedGain)
        val masterVol = masterGainSmoother.process(targetMasterVol)

        val exhaustRaw = renderBlendedVoices(snapshot)
        val chimeRaw = chimeVoice.renderSample()

        if (masterGate <= 0.0) {
            dcBlocker.process(0f)
            outputHpf.process(0f)
            peakLimiter.process(0f)
            return 0f
        }

        val mixed = (exhaustRaw * exhaustGate.toFloat() * speedGain + chimeRaw) * masterVol
        val dcCleaned = dcBlocker.process(mixed)
        val hpfOut = outputHpf.process(dcCleaned)
        val gated = hpfOut * masterGate.toFloat()
        return peakLimiter.process(gated)
    }

    private fun renderBlendedVoices(snapshot: SynthControlSnapshot): Float {
        val speed = snapshot.speedKmh
        val load = snapshot.throttleLoad
        val overrun = snapshot.decelOverrun

        var blended = 0.0
        var weightSum = 0.0
        if (scooterWeight > 0.0) {
            blended += scooterVoice.renderSample(speed, load, overrun) * scooterWeight
            weightSum += scooterWeight
        }
        if (streetBikeWeight > 0.0) {
            blended += streetBikeVoice.renderSample(speed, load, overrun) * streetBikeWeight
            weightSum += streetBikeWeight
        }
        if (deepV8Weight > 0.0) {
            blended += deepV8Voice.renderSample(speed, load, overrun) * deepV8Weight
            weightSum += deepV8Weight
        }
        if (inline4Weight > 0.0) {
            blended += inline4Voice.renderSample(speed, load, overrun) * inline4Weight
            weightSum += inline4Weight
        }
        if (vTwinWeight > 0.0) {
            blended += vTwinVoice.renderSample(speed, load, overrun) * vTwinWeight
            weightSum += vTwinWeight
        }
        if (turboPopcornWeight > 0.0) {
            blended += turboPopcornVoice.renderSample(speed, load, overrun) * turboPopcornWeight
            weightSum += turboPopcornWeight
        }
        if (sfEvTurbineWeight > 0.0) {
            blended += sfEvTurbineVoice.renderSample(speed, load, overrun) * sfEvTurbineWeight
            weightSum += sfEvTurbineWeight
        }
        if (weightSum <= 0.0) return 0f
        return flushSubnormal((blended / weightSum).toFloat())
    }

    private fun advancePresetWeights(targetPreset: ExhaustPreset) {
        scooterWeight = slewWeight(scooterWeight, if (targetPreset == ExhaustPreset.SCOOTER_SINGLE) 1.0 else 0.0)
        streetBikeWeight = slewWeight(streetBikeWeight, if (targetPreset == ExhaustPreset.STREET_BIKE) 1.0 else 0.0)
        deepV8Weight = slewWeight(deepV8Weight, if (targetPreset == ExhaustPreset.DEEP_V8) 1.0 else 0.0)
        inline4Weight = slewWeight(inline4Weight, if (targetPreset == ExhaustPreset.INLINE4_SUPERSPORT) 1.0 else 0.0)
        vTwinWeight = slewWeight(vTwinWeight, if (targetPreset == ExhaustPreset.V_TWIN_CRUISER) 1.0 else 0.0)
        turboPopcornWeight = slewWeight(turboPopcornWeight, if (targetPreset == ExhaustPreset.TURBO_POPCORN) 1.0 else 0.0)
        sfEvTurbineWeight = slewWeight(sfEvTurbineWeight, if (targetPreset == ExhaustPreset.SF_EV_TURBINE) 1.0 else 0.0)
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
            ExhaustPreset.SCOOTER_SINGLE -> {
                latestRpm = scooterVoice.currentRpm
                latestGear = scooterVoice.currentGear
            }
            ExhaustPreset.STREET_BIKE -> {
                latestRpm = streetBikeVoice.currentRpm
                latestGear = streetBikeVoice.currentGear
            }
            ExhaustPreset.DEEP_V8 -> {
                latestRpm = deepV8Voice.currentRpm
                latestGear = deepV8Voice.currentGear
            }
            ExhaustPreset.INLINE4_SUPERSPORT -> {
                latestRpm = inline4Voice.currentRpm
                latestGear = inline4Voice.currentGear
            }
            ExhaustPreset.V_TWIN_CRUISER -> {
                latestRpm = vTwinVoice.currentRpm
                latestGear = vTwinVoice.currentGear
            }
            ExhaustPreset.TURBO_POPCORN -> {
                latestRpm = turboPopcornVoice.currentRpm
                latestGear = turboPopcornVoice.currentGear
            }
            ExhaustPreset.SF_EV_TURBINE -> {
                latestRpm = sfEvTurbineVoice.currentRpm
                latestGear = sfEvTurbineVoice.currentGear
            }
        }
    }

    private companion object {
        const val EXHAUST_ATTACK_SEC = 0.180
        const val EXHAUST_RELEASE_SEC = 0.260
        const val MASTER_GATE_RAMP_SEC = 0.010
        const val PRESET_CROSSFADE_SEC = 0.040
        const val SPEED_GAIN_TAU_SEC = 0.030
        const val VOLUME_TAU_SEC = 0.025
        const val OUTPUT_HPF_HZ = 75.0
        const val BUTTERWORTH_Q = 0.7071067811865476
    }
}
