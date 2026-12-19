package com.avas.core.telemetry

data class SpeedSample(
    val timestampNanos: Long,
    val speedMps: Float,
    val accelMps2: Float,
    val confidence: Float,
    val isTakeoffActive: Boolean,
    val isStale: Boolean,
    val sourceKind: SpeedSourceKind,
) {
    val speedKmh: Float
        get() = speedMps * 3.6f

    companion object {
        fun zero(
            sourceKind: SpeedSourceKind = SpeedSourceKind.GPS_IMU,
            timestampNanos: Long = 0L,
        ): SpeedSample = SpeedSample(
            timestampNanos = timestampNanos,
            speedMps = 0f,
            accelMps2 = 0f,
            confidence = 0f,
            isTakeoffActive = false,
            isStale = false,
            sourceKind = sourceKind,
        )
    }
}
