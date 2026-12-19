package com.avas.core.telemetry

interface SpeedSource {
    val kind: SpeedSourceKind
    fun start(listener: SpeedSampleListener)
    fun stop()
    fun tick(nowNanos: Long): SpeedSample
    fun reset()
}
