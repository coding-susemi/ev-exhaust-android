package com.avas.core.fusion

import com.avas.core.telemetry.GpsImuFusionConfig
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.RawGpsFix
import com.avas.core.telemetry.RawImuSample
import com.avas.core.telemetry.SpeedSample
import com.avas.core.telemetry.SpeedSampleListener
import com.avas.core.telemetry.SpeedSource
import com.avas.core.telemetry.SpeedSourceKind
import kotlin.math.max
import kotlin.math.min

class GpsImuFusionSource(
    private val clock: MonotonicClock,
    private val config: GpsImuFusionConfig = GpsImuFusionConfig.LEGACY,
) : SpeedSource {

    override val kind: SpeedSourceKind = SpeedSourceKind.GPS_IMU

    private val takeoffTracker = ImuTakeoffTracker()
    private var kalman = if (config.kalmanFusionEnabled) KalmanSpeedFusionEngine(config) else null
    private var listener: SpeedSampleListener? = null
    private var isRunning: Boolean = false

    private var lastAcceptedGpsNanos: Long? = null
    private var lastAcceptedGpsSpeedMps: Float = 0f
    private var hasPendingAccelJump: Boolean = false
    private var lastGpsQuality: Float = 0f

    private var vGpsFilteredMps: Float = 0f
    private var vGpsAtFixMps: Float = 0f
    private var vGpsEffectiveMps: Float = 0f
    private var gpsAccelMps2: Float = 0f

    private var lastTickNanos: Long? = null
    private var fusedSpeedMps: Float = 0f
    private var accelMps2: Float = 0f

    override fun start(listener: SpeedSampleListener) {
        this.listener = listener
        this.isRunning = true
        if (lastTickNanos == null) {
            lastTickNanos = clock.nowNanos()
        }
    }

    override fun stop() {
        isRunning = false
        listener = null
    }

    override fun reset() {
        takeoffTracker.reset()
        if (config.kalmanFusionEnabled) kalman = KalmanSpeedFusionEngine(config)
        lastAcceptedGpsNanos = null
        lastAcceptedGpsSpeedMps = 0f
        hasPendingAccelJump = false
        lastGpsQuality = 0f
        vGpsFilteredMps = 0f
        vGpsAtFixMps = 0f
        vGpsEffectiveMps = 0f
        gpsAccelMps2 = 0f
        lastTickNanos = null
        fusedSpeedMps = 0f
        accelMps2 = 0f
    }

    fun onGpsFix(fix: RawGpsFix): Boolean {
        if (!isValidFix(fix)) return false

        val prevNanos = lastAcceptedGpsNanos
        if (prevNanos != null && fix.timestampNanos <= prevNanos) return false

        val dtSec = if (prevNanos != null) nanosToSeconds(fix.timestampNanos - prevNanos) else null
        if (dtSec != null && shouldRejectAccelJump(fix.speedMps, dtSec)) {
            return false
        }

        kalman?.let { engine ->
            engine.onGpsFix(fix, clock.nowNanos())
            lastAcceptedGpsNanos = fix.timestampNanos
            lastAcceptedGpsSpeedMps = fix.speedMps
            lastGpsQuality = computeGpsQuality(fix)
            takeoffTracker.onGpsConfirmed(fix.speedMps >= GPS_CONFIRM_SPEED_MPS)
            return true
        }

        val vMeasured = applyStationaryDeadband(fix)
        val quality = computeGpsQuality(fix)
        val alpha = if (vMeasured >= vGpsFilteredMps) {
            ACCEL_ALPHA_SLOPE * quality + ALPHA_BASE
        } else {
            DECEL_ALPHA_SLOPE * quality + ALPHA_BASE
        }

        val rawGpsAccel = if (dtSec != null && dtSec in ACCEL_JUMP_MIN_DT_SEC..TUNNEL_STALE_SEC) {
            ((vMeasured - lastAcceptedGpsSpeedMps) / dtSec).coerceIn(MIN_GPS_ACCEL_MPS2, MAX_GPS_ACCEL_MPS2)
        } else {
            0f
        }

        vGpsFilteredMps = (vGpsFilteredMps + alpha * (vMeasured - vGpsFilteredMps)).coerceAtLeast(0f)
        if (vMeasured == 0f && vGpsFilteredMps < STOP_SNAP_MPS) {
            vGpsFilteredMps = 0f
        }

        lastAcceptedGpsNanos = fix.timestampNanos
        lastAcceptedGpsSpeedMps = fix.speedMps
        lastGpsQuality = quality
        vGpsAtFixMps = vGpsFilteredMps
        vGpsEffectiveMps = vGpsFilteredMps
        gpsAccelMps2 = rawGpsAccel
        takeoffTracker.onGpsConfirmed(vGpsFilteredMps >= GPS_CONFIRM_SPEED_MPS)
        return true
    }

    fun onImuSample(sample: RawImuSample) {
        kalman?.let { engine ->
            engine.onImuSample(sample)
            if (!engine.predicting) {
                takeoffTracker.onImuSample(sample, lastAcceptedGpsSpeedMps >= GPS_CONFIRM_SPEED_MPS)
            }
            return
        }
        takeoffTracker.onImuSample(sample, vGpsFilteredMps >= GPS_CONFIRM_SPEED_MPS)
    }

    fun tick(): SpeedSample = tick(clock.nowNanos())

    override fun tick(nowNanos: Long): SpeedSample {
        val prevTick = lastTickNanos
        val dtSec = if (prevTick != null && nowNanos > prevTick) {
            nanosToSeconds(nowNanos - prevTick).coerceAtMost(MAX_TICK_DT_SEC)
        } else {
            0f
        }
        if (prevTick == null || nowNanos >= prevTick) {
            lastTickNanos = nowNanos
        }

        kalman?.let { engine ->
            val sample = tickKalman(engine, nowNanos, dtSec)
            if (isRunning) listener?.onSpeedSample(sample)
            return sample
        }

        val gpsAgeSec = lastAcceptedGpsNanos?.let { max(0f, nanosToSeconds(nowNanos - it)) }
        val isStale = gpsAgeSec != null && gpsAgeSec > TUNNEL_STALE_SEC

        updateGpsTrack(dtSec, gpsAgeSec, isStale)
        takeoffTracker.advanceTime(dtSec, vGpsFilteredMps >= GPS_CONFIRM_SPEED_MPS, isStale)

        val takeoffActive = !isStale && takeoffTracker.isTakeoffActive(vGpsEffectiveMps)
        val boostMps = if (isStale) 0f else takeoffTracker.boostMps
        val targetSpeedMps = max(vGpsEffectiveMps, boostMps)

        val prevFused = fusedSpeedMps
        val fuseAlpha = expSmoothingAlpha(dtSec, FUSION_SMOOTH_TAU_SEC)
        fusedSpeedMps = (fusedSpeedMps + fuseAlpha * (targetSpeedMps - fusedSpeedMps)).coerceAtLeast(0f)
        if (isStale && targetSpeedMps == 0f && fusedSpeedMps < STOP_SNAP_MPS) {
            fusedSpeedMps = 0f
        }

        if (dtSec > 0f) {
            val instAccel = ((fusedSpeedMps - prevFused) / dtSec).coerceIn(MIN_OUTPUT_ACCEL_MPS2, MAX_OUTPUT_ACCEL_MPS2)
            val accelAlpha = expSmoothingAlpha(dtSec, ACCEL_SMOOTH_TAU_SEC)
            accelMps2 += accelAlpha * (instAccel - accelMps2)
        }

        val confidence = when {
            isStale -> 0f
            lastAcceptedGpsNanos != null -> lastGpsQuality
            takeoffActive -> IMU_ONLY_CONFIDENCE
            else -> 0f
        }

        val sample = SpeedSample(
            timestampNanos = nowNanos,
            speedMps = sanitizeFinite(fusedSpeedMps).coerceAtLeast(0f),
            accelMps2 = sanitizeFinite(accelMps2),
            confidence = sanitizeFinite(confidence).coerceIn(0f, 1f),
            isTakeoffActive = takeoffActive,
            isStale = isStale,
            sourceKind = kind,
        )
        if (isRunning) {
            listener?.onSpeedSample(sample)
        }
        return sample
    }

    private fun tickKalman(engine: KalmanSpeedFusionEngine, now: Long, dt: Float): SpeedSample {
        engine.advanceTime(now, dt)
        val confirmed = lastAcceptedGpsSpeedMps >= GPS_CONFIRM_SPEED_MPS
        takeoffTracker.advanceTime(dt, confirmed || engine.predicting, engine.isStale)
        val speed = engine.estimatedSpeedMps
        val takeoff = !engine.isStale && !engine.predicting && takeoffTracker.isTakeoffActive(speed)
        val confidence = when {
            engine.isStale -> 0f
            engine.isCoasting -> MIN_GPS_QUALITY
            lastAcceptedGpsNanos != null -> lastGpsQuality
            takeoff -> IMU_ONLY_CONFIDENCE
            else -> 0f
        }
        return SpeedSample(
            timestampNanos = now,
            speedMps = if (takeoff) max(speed, takeoffTracker.boostMps) else speed,
            accelMps2 = engine.accelerationMps2,
            confidence = confidence,
            isTakeoffActive = takeoff,
            isStale = engine.isStale,
            sourceKind = kind,
        )
    }

    private fun isValidFix(fix: RawGpsFix): Boolean {
        if (!fix.hasSpeed || (kalman != null && fix.timestampNanos < 0L)) return false
        if (!fix.speedMps.isFinite() || fix.speedMps !in MIN_GPS_SPEED_MPS..MAX_GPS_SPEED_MPS) return false
        if (!fix.horizontalAccuracyM.isFinite() || fix.horizontalAccuracyM !in MIN_HORIZ_ACC_M..MAX_HORIZ_ACC_M) {
            return false
        }
        if (kalman == null && fix.hasSpeedAccuracy) {
            if (!fix.speedAccuracyMps.isFinite() || fix.speedAccuracyMps !in 0f..MAX_SPEED_ACC_MPS) {
                return false
            }
        }
        return true
    }

    private fun shouldRejectAccelJump(speedMps: Float, dtSec: Float): Boolean {
        if (dtSec !in ACCEL_JUMP_MIN_DT_SEC..ACCEL_JUMP_MAX_DT_SEC) {
            hasPendingAccelJump = false
            return false
        }
        val accel = (speedMps - lastAcceptedGpsSpeedMps) / dtSec
        val isJump = accel > MAX_GPS_ACCEL_MPS2 || accel < MIN_GPS_ACCEL_MPS2
        if (!isJump) {
            hasPendingAccelJump = false
            return false
        }
        if (!hasPendingAccelJump) {
            hasPendingAccelJump = true
            return true
        }
        hasPendingAccelJump = false
        return false
    }

    private fun applyStationaryDeadband(fix: RawGpsFix): Float {
        if (vGpsFilteredMps >= STATIONARY_THRESHOLD_MPS) return fix.speedMps
        val deadband = if (fix.hasSpeedAccuracy) {
            min(DEADBAND_MAX_MPS, max(DEADBAND_MIN_MPS, DEADBAND_SACC_GAIN * fix.speedAccuracyMps))
        } else {
            DEADBAND_DEFAULT_MPS
        }
        return if (fix.speedMps < deadband) 0f else fix.speedMps
    }

    private fun computeGpsQuality(fix: RawGpsFix): Float =
        if (fix.hasSpeedAccuracy && fix.speedAccuracyMps.isFinite()) {
            (1f - (fix.speedAccuracyMps - 0.5f) / 4.5f).coerceIn(MIN_GPS_QUALITY, 1.0f)
        } else {
            DEFAULT_GPS_QUALITY
        }

    private fun updateGpsTrack(dtSec: Float, gpsAgeSec: Float?, isStale: Boolean) {
        if (isStale) {
            val decay = expDecayFactor(dtSec, TUNNEL_DECAY_TAU_SEC)
            vGpsFilteredMps *= decay
            vGpsEffectiveMps *= decay
            if (vGpsFilteredMps < STOP_SNAP_MPS) vGpsFilteredMps = 0f
            if (vGpsEffectiveMps < STOP_SNAP_MPS) vGpsEffectiveMps = 0f
            return
        }
        if (gpsAgeSec != null && gpsAccelMps2 < BRAKING_EXTRAP_THRESHOLD_MPS2) {
            val extrapDt = gpsAgeSec.coerceIn(0f, BRAKING_EXTRAP_MAX_SEC)
            val extrapTarget = (vGpsAtFixMps + gpsAccelMps2 * extrapDt).coerceAtLeast(0f)
            val alpha = expSmoothingAlpha(dtSec, BRAKING_EXTRAP_TAU_SEC)
            vGpsEffectiveMps = (vGpsEffectiveMps + alpha * (extrapTarget - vGpsEffectiveMps))
                .coerceIn(0f, vGpsFilteredMps)
        } else {
            vGpsEffectiveMps = vGpsFilteredMps
        }
    }

    private companion object {
        const val MIN_GPS_SPEED_MPS = 0f
        const val MAX_GPS_SPEED_MPS = 25f
        const val MIN_HORIZ_ACC_M = 0.001f
        const val MAX_HORIZ_ACC_M = 35f
        const val MAX_SPEED_ACC_MPS = 5f
        const val ACCEL_JUMP_MIN_DT_SEC = 0.1f
        const val ACCEL_JUMP_MAX_DT_SEC = 5.0f
        const val MAX_GPS_ACCEL_MPS2 = 8.5f
        const val MIN_GPS_ACCEL_MPS2 = -13.0f
        const val STATIONARY_THRESHOLD_MPS = 0.55f
        const val DEADBAND_MIN_MPS = 0.25f
        const val DEADBAND_MAX_MPS = 0.45f
        const val DEADBAND_DEFAULT_MPS = 0.35f
        const val DEADBAND_SACC_GAIN = 0.35f
        const val MIN_GPS_QUALITY = 0.25f
        const val DEFAULT_GPS_QUALITY = 0.70f
        const val ACCEL_ALPHA_SLOPE = 0.55f
        const val DECEL_ALPHA_SLOPE = 0.65f
        const val ALPHA_BASE = 0.25f
        const val GPS_CONFIRM_SPEED_MPS = 0.65f
        const val BRAKING_EXTRAP_THRESHOLD_MPS2 = -0.3f
        const val BRAKING_EXTRAP_MAX_SEC = 0.55f
        const val BRAKING_EXTRAP_TAU_SEC = 0.09f
        const val TUNNEL_STALE_SEC = 2.50f
        const val TUNNEL_DECAY_TAU_SEC = 1.50f
        const val FUSION_SMOOTH_TAU_SEC = 0.08f
        const val ACCEL_SMOOTH_TAU_SEC = 0.06f
        const val STOP_SNAP_MPS = 0.02f
        const val MAX_TICK_DT_SEC = 0.25f
        const val MIN_OUTPUT_ACCEL_MPS2 = -15.0f
        const val MAX_OUTPUT_ACCEL_MPS2 = 15.0f
        const val IMU_ONLY_CONFIDENCE = 0.50f
    }
}
