package com.avas.core.telemetry

fun interface SpeedSampleListener {
    fun onSpeedSample(sample: SpeedSample)
}
