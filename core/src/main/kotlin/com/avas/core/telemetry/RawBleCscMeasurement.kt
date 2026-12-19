package com.avas.core.telemetry

data class RawBleCscMeasurement(
    val timestampNanos: Long,
    val cumulativeWheelRevolutions: Long,
    val lastWheelEventTime1024: Int,
)
