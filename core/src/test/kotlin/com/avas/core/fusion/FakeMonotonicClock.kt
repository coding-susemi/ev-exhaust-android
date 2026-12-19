package com.avas.core.fusion

import com.avas.core.telemetry.MonotonicClock

internal class FakeMonotonicClock(
    initialNanos: Long = 1_000_000_000L,
) : MonotonicClock {
    private var currentNanos: Long = initialNanos

    override fun nowNanos(): Long = currentNanos

    fun advanceMillis(millis: Long): Long {
        currentNanos += millis * 1_000_000L
        return currentNanos
    }

    fun advanceNanos(nanos: Long): Long {
        currentNanos += nanos
        return currentNanos
    }
}
