package com.evexhaust.android.bootstrap

import android.app.Application
import android.content.Context

class EvExhaustApplication : Application() {
    private val containerLock = Any()

    @Volatile
    private var containerInstance: EvExhaustAppContainer? = null

    val container: EvExhaustAppContainer
        get() = containerOverride ?: containerInstance ?: synchronized(containerLock) {
            containerInstance ?: EvExhaustAppContainer.createDefault(this).also {
                containerInstance = it
            }
        }

    override fun onTerminate() {
        containerInstance?.close()
        containerInstance = null
        super.onTerminate()
    }

    companion object {
        @Volatile
        private var containerOverride: EvExhaustAppContainer? = null

        fun container(context: Context): EvExhaustAppContainer {
            containerOverride?.let { return it }
            val app = context.applicationContext as? EvExhaustApplication
            return requireNotNull(app) {
                "Application must be EvExhaustApplication or provide a test container override"
            }.container
        }

        internal fun installContainerForTesting(container: EvExhaustAppContainer?) {
            containerOverride = container
        }
    }
}
