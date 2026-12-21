package com.avas.core.telemetry

data class RawImuSample(
    val timestampNanos: Long,
    val ax: Float,
    val ay: Float,
    val az: Float,
    val isLinearAcceleration: Boolean,
    val hasRotation: Boolean = false,
    val qx: Float = 0f,
    val qy: Float = 0f,
    val qz: Float = 0f,
    val qw: Float = 1f,
)
