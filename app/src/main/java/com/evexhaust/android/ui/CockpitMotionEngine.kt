package com.evexhaust.android.ui

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

internal const val COCKPIT_INTRO_DURATION_MS = 1_000
internal const val IGNITION_STARTUP_DURATION_MS = 550
internal const val IGNITION_SHUTDOWN_DURATION_MS = 350
internal const val STANDBY_BREATHE_PERIOD_SEC = 2.6f
internal const val TELEMETRY_SPRING_STIFFNESS = 180f
internal const val TELEMETRY_SPRING_DAMPING_RATIO = 0.86f
internal const val VU_PEAK_HOLD_DURATION_SEC = 0.65f
internal const val VU_PEAK_DECAY_PER_SEC = 0.55f
internal const val MAX_MOTION_FRAME_DT_SEC = 0.05f

internal val LocalCockpitReducedMotionOverride = staticCompositionLocalOf<Boolean?> { null }

internal data class CockpitIntroSample(
    val carbonAlpha: Float,
    val bezelAlpha: Float,
    val sweepFraction: Float,
    val lockIn: Float,
)

internal fun evaluateCockpitIntro(fraction: Float): CockpitIntroSample {
    val f = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 1f
    fun phase(start: Float, end: Float) = ((f - start) / (end - start)).coerceIn(0f, 1f)
    return CockpitIntroSample(
        carbonAlpha = phase(0f, 0.14f),
        bezelAlpha = phase(0.10f, 0.25f),
        sweepFraction = phase(0.22f, 0.86f),
        lockIn = phase(0.48f, 0.76f),
    )
}

internal enum class IgnitionCeremonyPhase {
    NONE,
    STARTUP,
    SHUTDOWN,
}

internal data class IgnitionCeremonySample(
    val arcProgress: Float,
    val pulseRadiusRatio: Float,
    val pulseAlpha: Float,
    val spinBoostDegPerSec: Float,
    val glowMultiplier: Float,
)

internal data class SpringScalarState(
    val value: Float = 0f,
    val velocity: Float = 0f,
)

internal data class VuPeakHoldState(
    val peakLevel: Float = 0f,
    val holdRemainingSec: Float = 0f,
)

internal fun evaluateIgnitionStartup(
    fraction: Float,
    liveTargetProgress: Float,
): IgnitionCeremonySample {
    val f = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 1f
    val target = if (liveTargetProgress.isFinite()) liveTargetProgress.coerceIn(0f, 1f) else 0f
    val split = 0.46f
    val arc = if (f <= split) {
        val u = (f / split).coerceIn(0f, 1f)
        (1.0 - (1.0 - u).pow(2.1)).toFloat()
    } else {
        val u = ((f - split) / (1f - split)).coerceIn(0f, 1f)
        val smooth = 0.5f - 0.5f * cos(u * PI).toFloat()
        1f + (target - 1f) * smooth
    }
    val waveProgress = (f / 0.78f).coerceIn(0f, 1f)
    val pulseRadius = 0.36f + (BEZEL_OUTER_RIM_RATIO - 0.36f) * waveProgress
    val pulseAlpha = if (waveProgress >= 1f) {
        0f
    } else {
        sin(waveProgress * PI).toFloat() * (1f - waveProgress * 0.42f)
    }
    val spinBoost = 240f * (1f - f).pow(1.6f)
    val glowMult = 1f + 0.55f * sin(f * PI).toFloat()
    return IgnitionCeremonySample(
        arcProgress = arc.coerceIn(0f, 1f),
        pulseRadiusRatio = pulseRadius,
        pulseAlpha = pulseAlpha.coerceIn(0f, 1f),
        spinBoostDegPerSec = spinBoost,
        glowMultiplier = glowMult,
    )
}

internal fun evaluateIgnitionShutdown(
    fraction: Float,
    startProgress: Float,
): IgnitionCeremonySample {
    val f = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 1f
    val start = if (startProgress.isFinite()) startProgress.coerceIn(0f, 1f) else 0f
    val decay = (1f - f).pow(1.8f)
    val arc = start * decay
    val pulseRadius = BEZEL_SPEED_TRACK_MID_RATIO - (BEZEL_SPEED_TRACK_MID_RATIO - BEZEL_INNER_CAVITY_RATIO) * f
    val pulseAlpha = 0.55f * sin(f * PI).toFloat() * (1f - f * 0.35f)
    return IgnitionCeremonySample(
        arcProgress = arc.coerceIn(0f, 1f),
        pulseRadiusRatio = pulseRadius,
        pulseAlpha = pulseAlpha.coerceIn(0f, 1f),
        spinBoostDegPerSec = 0f,
        glowMultiplier = decay.coerceIn(0f, 1f),
    )
}

internal fun evaluateStandbyPulse(
    elapsedSec: Float,
    reducedMotion: Boolean,
): Float {
    if (reducedMotion || !elapsedSec.isFinite()) return 0.5f
    val phase = ((elapsedSec % STANDBY_BREATHE_PERIOD_SEC) + STANDBY_BREATHE_PERIOD_SEC) % STANDBY_BREATHE_PERIOD_SEC
    return (0.5f - 0.5f * cos((2.0 * PI * phase / STANDBY_BREATHE_PERIOD_SEC)).toFloat()).coerceIn(0f, 1f)
}

internal fun computeGyroAngularVelocityDegPerSec(
    isEngineOn: Boolean,
    currentRpm: Float,
    speedKmh: Float,
    ceremonySpinBoostDegPerSec: Float = 0f,
    peakSpeedKmh: Int = SoundPeak.DEFAULT_KMH,
    responseCurve: SoundResponseCurve = SoundResponseCurve.RESPONSIVE,
): Float {
    val boost = if (ceremonySpinBoostDegPerSec.isFinite() && ceremonySpinBoostDegPerSec > 0f) {
        ceremonySpinBoostDegPerSec
    } else {
        0f
    }
    if (!isEngineOn) return boost
    val rpm = if (currentRpm.isFinite() && currentRpm > 0f) currentRpm else 0f
    val speed = if (speedKmh.isFinite() && speedKmh > 0f) speedKmh else 0f
    val rpmFactor = (rpm / 5500f).coerceIn(0f, 1.35f)
    val speedFactor = cockpitPeakFeelProgress(speed, peakSpeedKmh, responseCurve)
    val baseIdle = 12f
    return (baseIdle + rpmFactor * 155f + speedFactor * 48f + boost).coerceAtMost(420f)
}

internal fun computeScannerAngularVelocityDegPerSec(
    isEngineOn: Boolean,
    currentRpm: Float,
    speedKmh: Float,
    ceremonySpinBoostDegPerSec: Float = 0f,
    peakSpeedKmh: Int = SoundPeak.DEFAULT_KMH,
    responseCurve: SoundResponseCurve = SoundResponseCurve.RESPONSIVE,
): Float {
    if (!isEngineOn && ceremonySpinBoostDegPerSec <= 0.01f) return 0f
    return computeGyroAngularVelocityDegPerSec(
        isEngineOn = isEngineOn,
        currentRpm = currentRpm,
        speedKmh = speedKmh,
        ceremonySpinBoostDegPerSec = ceremonySpinBoostDegPerSec,
        peakSpeedKmh = peakSpeedKmh,
        responseCurve = responseCurve,
    ) * 0.68f
}

internal fun stepSpringScalar(
    state: SpringScalarState,
    target: Float,
    dtSec: Float,
    reducedMotion: Boolean = false,
    stiffness: Float = TELEMETRY_SPRING_STIFFNESS,
    dampingRatio: Float = TELEMETRY_SPRING_DAMPING_RATIO,
): SpringScalarState {
    val safeTarget = if (target.isFinite()) target.coerceIn(0f, 1f) else 0f
    if (reducedMotion || !dtSec.isFinite() || dtSec <= 0f) {
        return SpringScalarState(value = safeTarget, velocity = 0f)
    }
    val dt = dtSec.coerceAtMost(MAX_MOTION_FRAME_DT_SEC)
    val omega = kotlin.math.sqrt(stiffness.coerceAtLeast(1f))
    val damping = 2f * dampingRatio.coerceAtLeast(0.1f) * omega
    val curVal = if (state.value.isFinite()) state.value else safeTarget
    val curVel = if (state.velocity.isFinite()) state.velocity else 0f
    val accel = stiffness * (safeTarget - curVal) - damping * curVel
    val nextVel = curVel + accel * dt
    val nextVal = (curVal + nextVel * dt).coerceIn(0f, 1f)
    if (abs(safeTarget - nextVal) < 0.0005f && abs(nextVel) < 0.002f) {
        return SpringScalarState(value = safeTarget, velocity = 0f)
    }
    return SpringScalarState(value = nextVal, velocity = nextVel)
}

internal fun stepVuPeakHold(
    state: VuPeakHoldState,
    currentLevel: Float,
    isMutedOrOff: Boolean,
    dtSec: Float,
    reducedMotion: Boolean = false,
): VuPeakHoldState {
    val safeLevel = if (currentLevel.isFinite()) currentLevel.coerceIn(0f, 1f) else 0f
    if (isMutedOrOff || safeLevel < 0f) {
        return VuPeakHoldState(peakLevel = 0f, holdRemainingSec = 0f)
    }
    if (reducedMotion || !dtSec.isFinite() || dtSec <= 0f) {
        return VuPeakHoldState(peakLevel = safeLevel, holdRemainingSec = 0f)
    }
    val dt = dtSec.coerceAtMost(MAX_MOTION_FRAME_DT_SEC)
    val prevPeak = if (state.peakLevel.isFinite()) state.peakLevel.coerceIn(0f, 1f) else 0f
    val prevHold = if (state.holdRemainingSec.isFinite()) state.holdRemainingSec.coerceAtLeast(0f) else 0f
    return when {
        safeLevel >= prevPeak -> VuPeakHoldState(
            peakLevel = safeLevel,
            holdRemainingSec = if (safeLevel > 0.001f) VU_PEAK_HOLD_DURATION_SEC else 0f,
        )
        prevHold > 0f -> VuPeakHoldState(
            peakLevel = prevPeak,
            holdRemainingSec = (prevHold - dt).coerceAtLeast(0f),
        )
        else -> {
            val decayed = (prevPeak - VU_PEAK_DECAY_PER_SEC * dt).coerceAtLeast(safeLevel)
            VuPeakHoldState(
                peakLevel = if (decayed <= 0.001f) 0f else decayed,
                holdRemainingSec = 0f,
            )
        }
    }
}

internal fun vuPeakCapSegmentIndex(
    peakLevel: Float,
    segmentCount: Int = VERTICAL_METER_SEGMENT_COUNT,
): Int? {
    val active = activeVerticalMeterSegments(peakLevel, segmentCount)
    return if (active <= 0) null else (active - 1).coerceIn(0, segmentCount - 1)
}

internal fun readAnimatorDurationScale(context: Context): Float = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
}.getOrDefault(1f)

internal fun isReducedMotionEnabled(
    animatorDurationScale: Float,
    isRobolectricRuntime: Boolean = isRobolectricTestRuntime(),
    override: Boolean? = null,
): Boolean {
    if (override != null) return override
    if (!animatorDurationScale.isFinite() || animatorDurationScale <= 0f) return true
    return isRobolectricRuntime
}

private fun isRobolectricTestRuntime(): Boolean =
    Build.FINGERPRINT?.equals("robolectric", ignoreCase = true) == true

@Stable
internal class CockpitMotionState(
    initialReducedMotion: Boolean,
) {
    var reducedMotion by mutableStateOf(initialReducedMotion)
    var ceremonyPhase by mutableStateOf(IgnitionCeremonyPhase.NONE)
    var ceremonyFraction by mutableFloatStateOf(1f)
    var shutdownStartProgress by mutableFloatStateOf(0f)

    var gyroAngleDeg by mutableFloatStateOf(0f)
    var scannerAngleDeg by mutableFloatStateOf(0f)
    var standbyPulse by mutableFloatStateOf(0.5f)

    var springProgress by mutableFloatStateOf(0f)
    var springGlow by mutableFloatStateOf(0f)
    var throttleSpringLevel by mutableFloatStateOf(0f)
    var throttlePeakLevel by mutableFloatStateOf(0f)
    var audioSpringLevel by mutableFloatStateOf(0f)
    var audioPeakLevel by mutableFloatStateOf(0f)

    private var elapsedStandbySec = 0f
    private var progressSpring = SpringScalarState()
    private var glowSpring = SpringScalarState()
    private var thrSpring = SpringScalarState()
    private var outSpring = SpringScalarState()
    private var thrPeak = VuPeakHoldState()
    private var outPeak = VuPeakHoldState()

    fun syncStatic(slice: CockpitTelemetrySlice) {
        val isEngineOn = slice.isActiveOrStarting
        val targetProgress = if (isEngineOn) {
            cockpitPeakFeelProgress(slice.speedKmh, slice.peakSpeedKmh, slice.soundResponseCurve)
        } else 0f
        val targetGlow = when {
            !isEngineOn -> 0f
            targetProgress >= 0.45f -> 1f
            slice.isRunning || slice.isIdleEngineSoundAudible -> 0.55f
            else -> 0.35f
        }
        val targetThr = computeThrottleMeterLevel(
            peakSpeedKmh = slice.peakSpeedKmh,
            responseCurve = slice.soundResponseCurve,
            speedKmh = slice.speedKmh,
            throttleLoad = slice.throttleLoad,
            currentRpm = slice.currentRpm,
            isRunning = slice.isRunning,
            throttleResponseEnabled = slice.throttleResponseEnabled,
        )
        val targetOut = computeAudioOutputMeterLevel(
            peakSpeedKmh = slice.peakSpeedKmh,
            responseCurve = slice.soundResponseCurve,
            activeVolume = slice.activeVolume,
            isRunning = slice.isRunning,
            isUserMuted = slice.isUserMuted,
            isSafetyMuted = slice.isSafetyMuted,
            speedKmh = slice.speedKmh,
            isIdleEngineSoundAudible = slice.isIdleEngineSoundAudible,
            volumeMode = slice.activeVolumeMode,
        )
        ceremonyPhase = IgnitionCeremonyPhase.NONE
        ceremonyFraction = 1f
        standbyPulse = 0.5f
        gyroAngleDeg = if (isEngineOn) gyroCounterRotationDeg(slice.speedKmh, slice.currentRpm) else 0f
        scannerAngleDeg = 0f
        progressSpring = SpringScalarState(targetProgress, 0f)
        glowSpring = SpringScalarState(targetGlow, 0f)
        thrSpring = SpringScalarState(targetThr, 0f)
        outSpring = SpringScalarState(targetOut, 0f)
        thrPeak = VuPeakHoldState(if (slice.isRunning && slice.throttleResponseEnabled) targetThr else 0f, 0f)
        val outMutedOrOff = !slice.isRunning || slice.isUserMuted || slice.isSafetyMuted
        outPeak = VuPeakHoldState(if (outMutedOrOff) 0f else targetOut, 0f)
        springProgress = targetProgress
        springGlow = targetGlow
        throttleSpringLevel = targetThr
        throttlePeakLevel = thrPeak.peakLevel
        audioSpringLevel = targetOut
        audioPeakLevel = outPeak.peakLevel
    }

    fun stepFrame(
        slice: CockpitTelemetrySlice,
        ceremonyProgress: Float,
        dtSec: Float,
    ) {
        ceremonyFraction = ceremonyProgress.coerceIn(0f, 1f)
        val isEngineOn = slice.isActiveOrStarting
        val rawTargetProgress = if (isEngineOn) {
            cockpitPeakFeelProgress(slice.speedKmh, slice.peakSpeedKmh, slice.soundResponseCurve)
        } else 0f
        val targetGlow = when {
            !isEngineOn -> 0f
            rawTargetProgress >= 0.45f -> 1f
            slice.isRunning || slice.isIdleEngineSoundAudible -> 0.58f
            else -> 0.35f
        }
        val targetThr = computeThrottleMeterLevel(
            peakSpeedKmh = slice.peakSpeedKmh,
            responseCurve = slice.soundResponseCurve,
            speedKmh = slice.speedKmh,
            throttleLoad = slice.throttleLoad,
            currentRpm = slice.currentRpm,
            isRunning = slice.isRunning,
            throttleResponseEnabled = slice.throttleResponseEnabled,
        )
        val targetOut = computeAudioOutputMeterLevel(
            peakSpeedKmh = slice.peakSpeedKmh,
            responseCurve = slice.soundResponseCurve,
            activeVolume = slice.activeVolume,
            isRunning = slice.isRunning,
            isUserMuted = slice.isUserMuted,
            isSafetyMuted = slice.isSafetyMuted,
            speedKmh = slice.speedKmh,
            isIdleEngineSoundAudible = slice.isIdleEngineSoundAudible,
            volumeMode = slice.activeVolumeMode,
        )

        progressSpring = stepSpringScalar(progressSpring, rawTargetProgress, dtSec, reducedMotion = false)
        glowSpring = stepSpringScalar(glowSpring, targetGlow, dtSec, reducedMotion = false)
        thrSpring = stepSpringScalar(thrSpring, targetThr, dtSec, reducedMotion = false)
        outSpring = stepSpringScalar(outSpring, targetOut, dtSec, reducedMotion = false)

        val outMutedOrOff = !slice.isRunning || slice.isUserMuted || slice.isSafetyMuted
        val thrMutedOrOff = !slice.isRunning || !slice.throttleResponseEnabled
        thrPeak = stepVuPeakHold(thrPeak, targetThr, isMutedOrOff = thrMutedOrOff, dtSec = dtSec, reducedMotion = false)
        outPeak = stepVuPeakHold(outPeak, targetOut, isMutedOrOff = outMutedOrOff, dtSec = dtSec, reducedMotion = false)

        val ceremonySample = currentCeremonySample(progressSpring.value)
        val spinBoost = ceremonySample?.spinBoostDegPerSec ?: 0f

        val gyroVel = computeGyroAngularVelocityDegPerSec(
            peakSpeedKmh = slice.peakSpeedKmh,
            responseCurve = slice.soundResponseCurve,
            isEngineOn = isEngineOn,
            currentRpm = slice.currentRpm,
            speedKmh = slice.speedKmh,
            ceremonySpinBoostDegPerSec = spinBoost,
        )
        val scannerVel = computeScannerAngularVelocityDegPerSec(
            peakSpeedKmh = slice.peakSpeedKmh,
            responseCurve = slice.soundResponseCurve,
            isEngineOn = isEngineOn,
            currentRpm = slice.currentRpm,
            speedKmh = slice.speedKmh,
            ceremonySpinBoostDegPerSec = spinBoost,
        )
        gyroAngleDeg = (gyroAngleDeg + gyroVel * dtSec) % 360f
        scannerAngleDeg = (scannerAngleDeg + scannerVel * dtSec) % 360f

        if (!isEngineOn) {
            elapsedStandbySec = (elapsedStandbySec + dtSec) % STANDBY_BREATHE_PERIOD_SEC
            standbyPulse = evaluateStandbyPulse(elapsedStandbySec, reducedMotion = false)
        } else {
            elapsedStandbySec = 0f
            standbyPulse = 0.5f
        }

        springProgress = ceremonySample?.arcProgress ?: progressSpring.value
        springGlow = (glowSpring.value * (ceremonySample?.glowMultiplier ?: 1f)).coerceIn(0f, 1.5f)
        throttleSpringLevel = thrSpring.value
        throttlePeakLevel = thrPeak.peakLevel
        audioSpringLevel = outSpring.value
        audioPeakLevel = outPeak.peakLevel
    }

    fun currentCeremonySample(liveProgress: Float = progressSpring.value): IgnitionCeremonySample? = when (ceremonyPhase) {
        IgnitionCeremonyPhase.STARTUP -> evaluateIgnitionStartup(ceremonyFraction, liveProgress)
        IgnitionCeremonyPhase.SHUTDOWN -> evaluateIgnitionShutdown(ceremonyFraction, shutdownStartProgress)
        IgnitionCeremonyPhase.NONE -> null
    }
}

@Composable
internal fun rememberCockpitMotionState(
    telemetryState: State<CockpitTelemetrySlice>,
): CockpitMotionState {
    val context = LocalContext.current
    val override = LocalCockpitReducedMotionOverride.current
    val reducedMotion = remember(context, override) {
        isReducedMotionEnabled(
            animatorDurationScale = readAnimatorDurationScale(context),
            override = override,
        )
    }
    val motionState = remember { CockpitMotionState(initialReducedMotion = reducedMotion) }
    val ceremonyAnim = remember { Animatable(1f) }
    var previousEngineOn by remember { mutableStateOf<Boolean?>(null) }

    motionState.reducedMotion = reducedMotion

    val isEngineOn by remember(telemetryState) {
        derivedStateOf { telemetryState.value.isActiveOrStarting }
    }
    LaunchedEffect(isEngineOn, reducedMotion) {
        val prev = previousEngineOn
        previousEngineOn = isEngineOn
        if (reducedMotion || prev == null || prev == isEngineOn) {
            if (reducedMotion) {
                motionState.ceremonyPhase = IgnitionCeremonyPhase.NONE
                motionState.ceremonyFraction = 1f
            }
            return@LaunchedEffect
        }
        if (isEngineOn) {
            motionState.ceremonyPhase = IgnitionCeremonyPhase.STARTUP
            ceremonyAnim.snapTo(0f)
            ceremonyAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = IGNITION_STARTUP_DURATION_MS,
                    easing = FastOutSlowInEasing,
                ),
            )
            motionState.ceremonyPhase = IgnitionCeremonyPhase.NONE
        } else {
            motionState.shutdownStartProgress = motionState.springProgress.coerceAtLeast(0.28f)
            motionState.ceremonyPhase = IgnitionCeremonyPhase.SHUTDOWN
            ceremonyAnim.snapTo(0f)
            ceremonyAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = IGNITION_SHUTDOWN_DURATION_MS,
                    easing = FastOutSlowInEasing,
                ),
            )
            motionState.ceremonyPhase = IgnitionCeremonyPhase.NONE
            motionState.springProgress = 0f
        }
    }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            return@LaunchedEffect
        }
        var lastFrameNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                val dtSec = if (lastFrameNanos == 0L) {
                    1f / 60f
                } else {
                    ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, MAX_MOTION_FRAME_DT_SEC)
                }
                lastFrameNanos = frameNanos
                motionState.stepFrame(
                    slice = telemetryState.value,
                    ceremonyProgress = ceremonyAnim.value,
                    dtSec = dtSec,
                )
            }
        }
    }

    return motionState
}
