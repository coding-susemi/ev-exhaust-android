package com.avas.core.telemetry

data class MotionTelemetry(
    val timestampNanos: Long,
    val speedMps: Float,
    val speedKmh: Float,
    val accelMps2: Float,
    val motionState: MotionState,
    val throttleLoad: Float,
    val decelOverrun: Float,
    val isExhaustMotionAudible: Boolean,
    val isTakeoffActive: Boolean,
    val isStale: Boolean,
    val confidence: Float,
    val sourceKind: SpeedSourceKind,
) {
    companion object {
        fun stopped(
            sourceKind: SpeedSourceKind = SpeedSourceKind.GPS_IMU,
            timestampNanos: Long = 0L,
        ): MotionTelemetry = MotionTelemetry(
            timestampNanos = timestampNanos,
            speedMps = 0f,
            speedKmh = 0f,
            accelMps2 = 0f,
            motionState = MotionState.STOPPED_MUTED,
            throttleLoad = 0f,
            decelOverrun = 0f,
            isExhaustMotionAudible = false,
            isTakeoffActive = false,
            isStale = false,
            confidence = 0f,
            sourceKind = sourceKind,
        )
    }
}
