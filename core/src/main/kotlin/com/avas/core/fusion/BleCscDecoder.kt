package com.avas.core.fusion

import com.avas.core.telemetry.RawBleCscMeasurement
import com.avas.core.telemetry.SpeedSample
import com.avas.core.telemetry.SpeedSampleListener
import com.avas.core.telemetry.SpeedSource
import com.avas.core.telemetry.SpeedSourceKind
import kotlin.math.abs
import kotlin.math.max

class BleCscDecoder(
    wheelCircumferenceM: Float = DEFAULT_WHEEL_CIRCUMFERENCE_M,
) : SpeedSource {

    private var activeWheelCircumferenceM: Float = wheelCircumferenceM

    val wheelCircumferenceM: Float
        get() = activeWheelCircumferenceM

    init {
        require(wheelCircumferenceM.isFinite() && wheelCircumferenceM in MIN_WHEEL_CIRCUMFERENCE_M..MAX_WHEEL_CIRCUMFERENCE_M) {
            "wheelCircumferenceM must be finite and within $MIN_WHEEL_CIRCUMFERENCE_M..$MAX_WHEEL_CIRCUMFERENCE_M, got $wheelCircumferenceM"
        }
    }

    override val kind: SpeedSourceKind = SpeedSourceKind.BLE_CSC

    private var listener: SpeedSampleListener? = null
    private var isRunning: Boolean = false

    // Trusted anchor A
    private var aHasAnchor: Boolean = false
    private var aWheelRevolutions: Long = 0L
    private var aWheelEventTime1024: Int = 0
    private var aWallNanos: Long = 0L

    // Provisional anchor Q for abnormal delta / sensor reboot recovery
    private var qHasAnchor: Boolean = false
    private var qWheelRevolutions: Long = 0L
    private var qWheelEventTime1024: Int = 0
    private var qWallNanos: Long = 0L
    private var qFirstSeenNanos: Long = 0L

    private var validDeltaObserved: Boolean = false
    private var lastPacketNanos: Long = 0L
    private var lastRevChangeNanos: Long = 0L
    private var lastDecayNanos: Long = 0L

    // Fixed-capacity sliding window (up to 4 valid intervals, targeting >= 96 ticks)
    private val windowRevs = LongArray(MAX_WINDOW_INTERVALS)
    private val windowTicks = IntArray(MAX_WINDOW_INTERVALS)
    private val windowWallNanos = LongArray(MAX_WINDOW_INTERVALS)
    private var windowHead: Int = 0
    private var windowCount: Int = 0
    private var windowTotalRevs: Long = 0L
    private var windowTotalTicks: Int = 0

    private var speedMps: Float = 0f
    private var accelMps2: Float = 0f

    val hasBaseline: Boolean
        get() = aHasAnchor

    val hasValidDelta: Boolean
        get() = validDeltaObserved

    fun isFreshAt(nowNanos: Long): Boolean {
        if (!aHasAnchor) return false
        val packetAgeSec = max(0f, nanosToSeconds(nowNanos - lastPacketNanos))
        return packetAgeSec <= DISCONNECT_STALE_SEC
    }

    fun setWheelCircumferenceM(meters: Float) {
        require(meters.isFinite() && meters in MIN_WHEEL_CIRCUMFERENCE_M..MAX_WHEEL_CIRCUMFERENCE_M) {
            "wheelCircumferenceM must be finite and within $MIN_WHEEL_CIRCUMFERENCE_M..$MAX_WHEEL_CIRCUMFERENCE_M, got $meters"
        }
        if (meters == activeWheelCircumferenceM) return
        activeWheelCircumferenceM = meters
        reset()
    }

    override fun start(listener: SpeedSampleListener) {
        this.listener = listener
        this.isRunning = true
    }

    override fun stop() {
        isRunning = false
        listener = null
    }

    override fun reset() {
        aHasAnchor = false
        aWheelRevolutions = 0L
        aWheelEventTime1024 = 0
        aWallNanos = 0L
        clearProvisionalAnchor()
        validDeltaObserved = false
        lastPacketNanos = 0L
        lastRevChangeNanos = 0L
        lastDecayNanos = 0L
        clearWindow()
        speedMps = 0f
        accelMps2 = 0f
    }

    fun onMeasurement(measurement: RawBleCscMeasurement): SpeedSample {
        if (!aHasAnchor) {
            establishBaseline(measurement)
            return buildSample(measurement.timestampNanos, isStale = false, confidence = 1f)
        }

        if (measurement.timestampNanos <= lastPacketNanos) {
            return buildSample(lastPacketNanos, isStale = false, confidence = 1f)
        }

        val packetGapSec = nanosToSeconds(measurement.timestampNanos - lastPacketNanos)
        if (packetGapSec > DISCONNECT_STALE_SEC) {
            establishBaseline(measurement)
            return buildSample(measurement.timestampNanos, isStale = false, confidence = 1f)
        }

        val nowNanos = measurement.timestampNanos
        val deltaRevsA = (measurement.cumulativeWheelRevolutions - aWheelRevolutions) and UINT32_MASK
        val deltaTicksA = (measurement.lastWheelEventTime1024 - aWheelEventTime1024) and UINT16_MASK

        // Normal stationary / no-revolution packet consistent with trusted anchor A
        if (deltaRevsA == 0L && deltaTicksA == 0) {
            clearProvisionalAnchor()
            lastPacketNanos = nowNanos
            applyNoRevDecay(nowNanos)
            val noRevAgeSec = max(0f, nanosToSeconds(nowNanos - lastRevChangeNanos))
            if (noRevAgeSec >= NO_REV_DECAY_SEC) {
                clearWindow()
                validDeltaObserved = true
            }
            return buildSample(nowNanos, isStale = false, confidence = 1f)
        }

        // Try normal transition from trusted anchor A
        val speedFromA = evaluateTransitionSpeed(
            anchorRevs = aWheelRevolutions,
            anchorEventTime1024 = aWheelEventTime1024,
            anchorWallNanos = aWallNanos,
            measurement = measurement,
            checkRelativeJump = validDeltaObserved,
        )
        if (speedFromA.isFinite()) {
            clearProvisionalAnchor()
            pushWindowInterval(deltaRevsA, deltaTicksA, nowNanos)
            val aggregatedSpeedMps = computeWindowSpeedMps(fallbackSpeedMps = speedFromA)
            val dtEventSec = (deltaTicksA.toDouble() / TICKS_PER_SECOND).toFloat()
            val prevSpeed = speedMps
            speedMps = aggregatedSpeedMps
            accelMps2 = ((aggregatedSpeedMps - prevSpeed) / dtEventSec).coerceIn(MIN_ACCEL_MPS2, MAX_ACCEL_MPS2)

            aWheelRevolutions = measurement.cumulativeWheelRevolutions
            aWheelEventTime1024 = measurement.lastWheelEventTime1024
            aWallNanos = nowNanos
            lastPacketNanos = nowNanos
            lastRevChangeNanos = nowNanos
            lastDecayNanos = nowNanos
            validDeltaObserved = true
            return buildSample(nowNanos, isStale = false, confidence = 1f)
        }

        // Abnormal delta from A: preserve A and evaluate/update provisional anchor Q
        lastPacketNanos = nowNanos
        if (qHasAnchor) {
            val deltaRevsQ = (measurement.cumulativeWheelRevolutions - qWheelRevolutions) and UINT32_MASK
            val deltaTicksQ = (measurement.lastWheelEventTime1024 - qWheelEventTime1024) and UINT16_MASK

            // Stationary recovery on Q after >= 2 s at Q's constant revolution count
            if (deltaRevsQ == 0L && deltaTicksQ == 0) {
                applyNoRevDecay(nowNanos)
                val qStationarySec = max(0f, nanosToSeconds(nowNanos - qFirstSeenNanos))
                if (qStationarySec >= STATIONARY_RECOVERY_SEC) {
                    aWheelRevolutions = qWheelRevolutions
                    aWheelEventTime1024 = qWheelEventTime1024
                    aWallNanos = qWallNanos
                    clearProvisionalAnchor()
                    clearWindow()
                    speedMps = 0f
                    accelMps2 = 0f
                    lastRevChangeNanos = qWallNanos
                    lastDecayNanos = nowNanos
                    validDeltaObserved = true
                }
                return buildSample(nowNanos, isStale = false, confidence = 1f)
            }

            // Moving recovery: promote Q -> measurement to new trusted anchor A
            val speedFromQ = evaluateTransitionSpeed(
                anchorRevs = qWheelRevolutions,
                anchorEventTime1024 = qWheelEventTime1024,
                anchorWallNanos = qWallNanos,
                measurement = measurement,
                checkRelativeJump = false,
            )
            if (speedFromQ.isFinite()) {
                clearWindow()
                pushWindowInterval(deltaRevsQ, deltaTicksQ, nowNanos)
                val dtEventSec = (deltaTicksQ.toDouble() / TICKS_PER_SECOND).toFloat()
                val prevSpeed = speedMps
                speedMps = speedFromQ
                accelMps2 = ((speedFromQ - prevSpeed) / dtEventSec).coerceIn(MIN_ACCEL_MPS2, MAX_ACCEL_MPS2)

                aWheelRevolutions = measurement.cumulativeWheelRevolutions
                aWheelEventTime1024 = measurement.lastWheelEventTime1024
                aWallNanos = nowNanos
                clearProvisionalAnchor()
                lastRevChangeNanos = nowNanos
                lastDecayNanos = nowNanos
                validDeltaObserved = true
                return buildSample(nowNanos, isStale = false, confidence = 1f)
            }
        }

        // Record new provisional anchor candidate Q while keeping trusted anchor A intact
        qHasAnchor = true
        qWheelRevolutions = measurement.cumulativeWheelRevolutions
        qWheelEventTime1024 = measurement.lastWheelEventTime1024
        qWallNanos = nowNanos
        qFirstSeenNanos = nowNanos
        applyNoRevDecay(nowNanos)
        return buildSample(nowNanos, isStale = false, confidence = 1f)
    }

    override fun tick(nowNanos: Long): SpeedSample {
        if (!aHasAnchor) {
            val zero = SpeedSample.zero(kind, nowNanos)
            if (isRunning) {
                listener?.onSpeedSample(zero)
            }
            return zero
        }

        val packetAgeSec = max(0f, nanosToSeconds(nowNanos - lastPacketNanos))
        val isDisconnected = packetAgeSec > DISCONNECT_STALE_SEC
        if (isDisconnected) {
            clearWindow()
            applyDisconnectDecay(nowNanos)
        } else {
            val noRevAgeSec = max(0f, nanosToSeconds(nowNanos - lastRevChangeNanos))
            if (noRevAgeSec > NO_REV_DECAY_SEC) {
                clearWindow()
            }
            applyNoRevDecay(nowNanos)
        }

        val sample = buildSample(
            timestampNanos = nowNanos,
            isStale = isDisconnected,
            confidence = if (isDisconnected) 0f else 1f,
        )
        if (isRunning) {
            listener?.onSpeedSample(sample)
        }
        return sample
    }

    private fun establishBaseline(measurement: RawBleCscMeasurement) {
        aHasAnchor = true
        aWheelRevolutions = measurement.cumulativeWheelRevolutions
        aWheelEventTime1024 = measurement.lastWheelEventTime1024
        aWallNanos = measurement.timestampNanos
        clearProvisionalAnchor()
        clearWindow()
        validDeltaObserved = false
        lastPacketNanos = measurement.timestampNanos
        lastRevChangeNanos = measurement.timestampNanos
        lastDecayNanos = measurement.timestampNanos
        speedMps = 0f
        accelMps2 = 0f
    }

    private fun clearProvisionalAnchor() {
        qHasAnchor = false
        qWheelRevolutions = 0L
        qWheelEventTime1024 = 0
        qWallNanos = 0L
        qFirstSeenNanos = 0L
    }

    private fun evaluateTransitionSpeed(
        anchorRevs: Long,
        anchorEventTime1024: Int,
        anchorWallNanos: Long,
        measurement: RawBleCscMeasurement,
        checkRelativeJump: Boolean,
    ): Float {
        val wallDtNanos = measurement.timestampNanos - anchorWallNanos
        if (wallDtNanos <= 0L) return Float.NaN

        val wallDtSec = wallDtNanos.toDouble() / NANOS_PER_SECOND
        // Guard 64 s uint16 wrap aliasing and long stationary rev gaps
        if (wallDtSec >= ALIASING_WALL_GUARD_SEC || wallDtSec > MAX_REV_GAP_SEC) {
            return Float.NaN
        }

        val deltaRevs = (measurement.cumulativeWheelRevolutions - anchorRevs) and UINT32_MASK
        val deltaTicks = (measurement.lastWheelEventTime1024 - anchorEventTime1024) and UINT16_MASK
        if (deltaRevs <= 0L || deltaRevs > MAX_PLAUSIBLE_REV_DELTA || deltaTicks <= 0) {
            return Float.NaN
        }

        val dtEventSec = deltaTicks.toDouble() / TICKS_PER_SECOND
        if (dtEventSec > MAX_REV_GAP_SEC) {
            return Float.NaN
        }
        if (abs(wallDtSec - dtEventSec) > MAX_WALL_EVENT_MISMATCH_SEC) {
            return Float.NaN
        }

        val instSpeedMps = ((deltaRevs.toDouble() * activeWheelCircumferenceM.toDouble()) / dtEventSec).toFloat()
        if (!instSpeedMps.isFinite() || instSpeedMps !in 0f..MAX_PLAUSIBLE_SPEED_MPS) {
            return Float.NaN
        }

        if (checkRelativeJump) {
            val dtFloat = dtEventSec.toFloat()
            val deltaSpeed = instSpeedMps - speedMps
            val maxIncrease = MAX_PLAUSIBLE_ACCEL_MPS2 * dtFloat + SPEED_JUMP_SLACK_MPS
            val maxDecrease = MAX_PLAUSIBLE_DECEL_MPS2 * dtFloat + SPEED_JUMP_SLACK_MPS
            if (deltaSpeed > maxIncrease || -deltaSpeed > maxDecrease) {
                return Float.NaN
            }
        }

        return instSpeedMps
    }

    private fun pushWindowInterval(deltaRevs: Long, deltaTicks: Int, wallNanos: Long) {
        if (windowCount == MAX_WINDOW_INTERVALS) {
            popOldestWindowInterval()
        }
        val tail = (windowHead + windowCount) % MAX_WINDOW_INTERVALS
        windowRevs[tail] = deltaRevs
        windowTicks[tail] = deltaTicks
        windowWallNanos[tail] = wallNanos
        windowCount++
        windowTotalRevs += deltaRevs
        windowTotalTicks += deltaTicks

        while (windowCount > 1) {
            val oldestTicks = windowTicks[windowHead]
            val oldestAgeSec = nanosToSeconds(wallNanos - windowWallNanos[windowHead])
            val remainsAboveTargetTicks = (windowTotalTicks - oldestTicks) >= WINDOW_TARGET_TICKS
            if (remainsAboveTargetTicks || oldestAgeSec > MAX_WINDOW_AGE_SEC) {
                popOldestWindowInterval()
            } else {
                break
            }
        }
    }

    private fun popOldestWindowInterval() {
        if (windowCount <= 0) return
        windowTotalRevs -= windowRevs[windowHead]
        windowTotalTicks -= windowTicks[windowHead]
        windowHead = (windowHead + 1) % MAX_WINDOW_INTERVALS
        windowCount--
    }

    private fun clearWindow() {
        windowHead = 0
        windowCount = 0
        windowTotalRevs = 0L
        windowTotalTicks = 0
    }

    private fun computeWindowSpeedMps(fallbackSpeedMps: Float): Float {
        if (windowCount <= 0 || windowTotalTicks <= 0 || windowTotalRevs <= 0L) {
            return fallbackSpeedMps
        }
        val dtWindowSec = windowTotalTicks.toDouble() / TICKS_PER_SECOND
        val speed = ((windowTotalRevs.toDouble() * activeWheelCircumferenceM.toDouble()) / dtWindowSec).toFloat()
        return if (speed.isFinite() && speed >= 0f) speed else fallbackSpeedMps
    }

    private fun applyNoRevDecay(nowNanos: Long) {
        if (nowNanos <= lastDecayNanos) return
        val decayStartNanos = lastRevChangeNanos + NO_REV_DECAY_NANOS
        if (nowNanos <= decayStartNanos) {
            lastDecayNanos = nowNanos
            return
        }
        val effectiveStart = max(lastDecayNanos, decayStartNanos)
        val dtSec = nanosToSeconds(nowNanos - effectiveStart)
        lastDecayNanos = nowNanos
        decaySpeed(dtSec, NO_REV_DECAY_TAU_SEC)
    }

    private fun applyDisconnectDecay(nowNanos: Long) {
        if (nowNanos <= lastDecayNanos) return
        val disconnectStartNanos = lastPacketNanos + DISCONNECT_STALE_NANOS
        if (nowNanos <= disconnectStartNanos) {
            lastDecayNanos = nowNanos
            return
        }
        val effectiveStart = max(lastDecayNanos, disconnectStartNanos)
        val dtSec = nanosToSeconds(nowNanos - effectiveStart)
        lastDecayNanos = nowNanos
        decaySpeed(dtSec, STALE_DECAY_TAU_SEC)
    }

    private fun decaySpeed(dtSec: Float, tauSec: Float) {
        if (dtSec <= 0f) return
        val prevSpeed = speedMps
        speedMps *= expDecayFactor(dtSec, tauSec)
        if (speedMps < STOP_SNAP_MPS) speedMps = 0f
        accelMps2 = if (prevSpeed == 0f && speedMps == 0f) {
            0f
        } else {
            ((speedMps - prevSpeed) / dtSec).coerceIn(MIN_ACCEL_MPS2, MAX_ACCEL_MPS2)
        }
    }

    private fun buildSample(timestampNanos: Long, isStale: Boolean, confidence: Float): SpeedSample = SpeedSample(
        timestampNanos = timestampNanos,
        speedMps = sanitizeFinite(speedMps).coerceAtLeast(0f),
        accelMps2 = sanitizeFinite(accelMps2),
        confidence = sanitizeFinite(confidence).coerceIn(0f, 1f),
        isTakeoffActive = false,
        isStale = isStale,
        sourceKind = kind,
    )

    companion object {
        const val DEFAULT_WHEEL_CIRCUMFERENCE_M = 2.096f
        const val MIN_WHEEL_CIRCUMFERENCE_M = 0.40f
        const val MAX_WHEEL_CIRCUMFERENCE_M = 2.60f
        const val NO_REV_DECAY_SEC = 2.0f
        const val DISCONNECT_STALE_SEC = 2.5f

        private const val FLAG_WHEEL_REV_PRESENT = 0x01
        private const val FLAG_CRANK_REV_PRESENT = 0x02
        private const val FLAG_RESERVED_MASK = 0xFC
        private const val WHEEL_ONLY_PAYLOAD_BYTES = 7
        private const val WHEEL_AND_CRANK_PAYLOAD_BYTES = 11

        private const val UINT16_MASK = 0xFFFF
        private const val UINT32_MASK = 0xFFFF_FFFFL
        private const val TICKS_PER_SECOND = 1024.0
        private const val MAX_PLAUSIBLE_REV_DELTA = 1_000L
        private const val MAX_PLAUSIBLE_SPEED_MPS = 50f
        private const val MAX_REV_GAP_SEC = 4.0
        private const val MAX_WALL_EVENT_MISMATCH_SEC = 1.25
        private const val ALIASING_WALL_GUARD_SEC = 60.0
        private const val STATIONARY_RECOVERY_SEC = 2.0f
        private const val MAX_PLAUSIBLE_ACCEL_MPS2 = 15.0f
        private const val MAX_PLAUSIBLE_DECEL_MPS2 = 20.0f
        private const val SPEED_JUMP_SLACK_MPS = 4.0f
        private const val WINDOW_TARGET_TICKS = 96
        private const val MAX_WINDOW_INTERVALS = 4
        private const val MAX_WINDOW_AGE_SEC = 2.0f
        private const val NO_REV_DECAY_NANOS = 2_000_000_000L
        private const val DISCONNECT_STALE_NANOS = 2_500_000_000L
        private const val NO_REV_DECAY_TAU_SEC = 0.35f
        private const val STALE_DECAY_TAU_SEC = 1.50f
        private const val STOP_SNAP_MPS = 0.02f
        private const val MIN_ACCEL_MPS2 = -15f
        private const val MAX_ACCEL_MPS2 = 15f

        @JvmStatic
        fun parseCscMeasurementPayload(
            bytes: ByteArray,
            timestampNanos: Long,
        ): RawBleCscMeasurement? {
            if (bytes.isEmpty()) return null
            val flags = bytes[0].toInt() and 0xFF
            if ((flags and FLAG_RESERVED_MASK) != 0) return null
            if ((flags and FLAG_WHEEL_REV_PRESENT) == 0) return null

            val hasCrank = (flags and FLAG_CRANK_REV_PRESENT) != 0
            val requiredSize = if (hasCrank) WHEEL_AND_CRANK_PAYLOAD_BYTES else WHEEL_ONLY_PAYLOAD_BYTES
            if (bytes.size < requiredSize) return null

            val cumulativeWheelRevolutions =
                (bytes[1].toLong() and 0xFFL) or
                    ((bytes[2].toLong() and 0xFFL) shl 8) or
                    ((bytes[3].toLong() and 0xFFL) shl 16) or
                    ((bytes[4].toLong() and 0xFFL) shl 24)
            val lastWheelEventTime1024 =
                (bytes[5].toInt() and 0xFF) or
                    ((bytes[6].toInt() and 0xFF) shl 8)

            return RawBleCscMeasurement(
                timestampNanos = timestampNanos,
                cumulativeWheelRevolutions = cumulativeWheelRevolutions,
                lastWheelEventTime1024 = lastWheelEventTime1024,
            )
        }
    }
}
