package com.avas.core.telemetry

fun interface MonotonicClock {
    fun nowNanos(): Long
}
