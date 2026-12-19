package com.avas.core.telemetry

data class RawImuSample(
    val timestampNanos: Long,
    val ax: Float,
    val ay: Float,
    val az: Float,
    val isLinearAcceleration: Boolean,
)
