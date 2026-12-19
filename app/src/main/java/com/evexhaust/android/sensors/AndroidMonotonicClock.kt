package com.evexhaust.android.sensors

import android.os.SystemClock
import com.avas.core.telemetry.MonotonicClock

class AndroidMonotonicClock : MonotonicClock {
    override fun nowNanos(): Long = SystemClock.elapsedRealtimeNanos()
}
