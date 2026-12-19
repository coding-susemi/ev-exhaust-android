package com.avas.core.telemetry

data class RawGpsFix(
    val timestampNanos: Long,
    val hasSpeed: Boolean,
    val speedMps: Float,
    val horizontalAccuracyM: Float,
    val hasSpeedAccuracy: Boolean = false,
    val speedAccuracyMps: Float = Float.NaN,
)
