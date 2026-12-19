package com.evexhaust.android.service

import android.app.Notification
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import androidx.activity.ComponentActivity
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowService

@Implements(Service::class)
class OrderedServiceShadow : ShadowService() {
    val order = mutableListOf<String>()
    val foregroundTypes = mutableListOf<Int>()
    val stopForegroundFlags = mutableListOf<Int>()
    var startForegroundError: RuntimeException? = null

    @Implementation
    override fun startForeground(id: Int, notification: Notification, foregroundServiceType: Int) {
        startForegroundError?.let { throw it }
        super.startForeground(id, notification, foregroundServiceType)
        foregroundTypes.add(foregroundServiceType)
        order.add("promote:$foregroundServiceType")
    }

    @Implementation
    override fun stopForeground(flags: Int) {
        stopForegroundFlags.add(flags)
        order.add("stopForeground:$flags")
        super.stopForeground(flags)
    }

    @Implementation
    override fun stopSelf() {
        order.add("stop:self")
        super.stopSelf()
    }

    @Implementation
    override fun stopSelf(startId: Int) {
        order.add("stop:$startId")
        super.stopSelf(startId)
    }

    @Implementation
    override fun stopSelfResult(startId: Int): Boolean {
        order.add("stopResult:$startId")
        return super.stopSelfResult(startId)
    }
}

class GateTestActivity : ComponentActivity() {
    var startDenial: RuntimeException? = null
    var returnNullComponent: Boolean = false

    override fun startForegroundService(service: Intent): ComponentName? {
        startDenial?.let { throw it }
        if (returnNullComponent) return null
        return super.startForegroundService(service)
    }
}
