package com.evexhaust.android.service

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import com.evexhaust.android.session.RideMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

fun interface ActivityVisibilityChecker {
    fun isVisibleAndResumed(activity: ComponentActivity): Boolean

    companion object {
        val Default = ActivityVisibilityChecker { activity ->
            activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                !activity.isFinishing &&
                !activity.isDestroyed
        }
    }
}

fun interface LocationPermissionChecker {
    fun hasFineLocation(context: Context): Boolean

    companion object {
        val Default = LocationPermissionChecker { context ->
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
        }
    }
}

fun interface ForegroundServiceStarter {
    fun startForegroundService(activity: ComponentActivity, intent: Intent): ComponentName?

    companion object {
        val Default = ForegroundServiceStarter { activity, intent ->
            activity.startForegroundService(intent)
        }
    }
}

data class ForegroundServiceGateConfig(
    val visibilityChecker: ActivityVisibilityChecker = ActivityVisibilityChecker.Default,
    val permissionChecker: LocationPermissionChecker = LocationPermissionChecker.Default,
    val serviceStarter: ForegroundServiceStarter = ForegroundServiceStarter.Default,
    val isMainThread: () -> Boolean = { Looper.myLooper() == Looper.getMainLooper() },
)

enum class ServiceErrorReason {
    NOT_ON_MAIN_THREAD,
    ACTIVITY_NOT_VISIBLE,
    LOCATION_PERMISSION_MISSING,
    FOREGROUND_START_NOT_ALLOWED,
    SECURITY_EXCEPTION,
    SERVICE_UNAVAILABLE,
    INVALID_START_REQUEST,
    GPS_PROVIDER_DISABLED,
    GPS_PROVIDER_UNAVAILABLE,
}

sealed interface ServiceLifecycleState {
    data object Idle : ServiceLifecycleState
    data class Starting(val mode: RideMode) : ServiceLifecycleState
    data class Running(val mode: RideMode) : ServiceLifecycleState
    data object Stopped : ServiceLifecycleState
    data class Error(
        val reason: ServiceErrorReason,
        val message: String? = null,
    ) : ServiceLifecycleState
}

sealed interface StartGateResult {
    data class Started(val mode: RideMode, val generation: Long) : StartGateResult
    data object NotOnMainThread : StartGateResult
    data object ActivityNotVisible : StartGateResult
    data object LocationPermissionMissing : StartGateResult
    data class StartDenied(
        val reason: ServiceErrorReason,
        val message: String? = null,
    ) : StartGateResult
}

/**
 * Main-thread foreground-service start gate enforcing visible-resumed Activity,
 * strict GPS_RIDE fine-location permission (zero SIMULATOR fallback), and typed failure handling.
 */
class ForegroundServiceGate(
    private val config: ForegroundServiceGateConfig = ForegroundServiceGateConfig(),
) {
    private val lock = Any()
    private val mutableLifecycleState = MutableStateFlow<ServiceLifecycleState>(ServiceLifecycleState.Idle)

    private var desiredRunning: Boolean = false
    private var currentGeneration: Long = 0L
    private var activeStopHandler: (() -> Unit)? = null

    val lifecycleState: StateFlow<ServiceLifecycleState> = mutableLifecycleState.asStateFlow()

    fun start(activity: ComponentActivity, mode: RideMode): StartGateResult {
        if (!config.isMainThread()) {
            recordError(ServiceErrorReason.NOT_ON_MAIN_THREAD, "ForegroundServiceGate.start requires main thread")
            return StartGateResult.NotOnMainThread
        }
        if (!config.visibilityChecker.isVisibleAndResumed(activity)) {
            recordError(ServiceErrorReason.ACTIVITY_NOT_VISIBLE, "Visible resumed Activity is required")
            return StartGateResult.ActivityNotVisible
        }
        if (mode == RideMode.GPS_RIDE && !config.permissionChecker.hasFineLocation(activity)) {
            recordError(ServiceErrorReason.LOCATION_PERMISSION_MISSING, "ACCESS_FINE_LOCATION is required for GPS_RIDE")
            return StartGateResult.LocationPermissionMissing
        }

        val generation = synchronized(lock) {
            desiredRunning = true
            ++currentGeneration
        }
        mutableLifecycleState.value = ServiceLifecycleState.Starting(mode)

        val intent = ExhaustServiceActions.createStartIntent(activity, mode, generation)
        return try {
            val component = config.serviceStarter.startForegroundService(activity, intent)
            if (component == null) {
                onServiceFailed(generation, ServiceErrorReason.SERVICE_UNAVAILABLE, "Foreground service unavailable")
                StartGateResult.StartDenied(ServiceErrorReason.SERVICE_UNAVAILABLE, "Foreground service unavailable")
            } else {
                StartGateResult.Started(mode, generation)
            }
        } catch (error: RuntimeException) {
            val reason = classifyStartFailure(error) ?: throw error
            onServiceFailed(generation, reason, error.message)
            StartGateResult.StartDenied(reason, error.message)
        }
    }

    fun stop() {
        val stopHandler = synchronized(lock) {
            desiredRunning = false
            val handler = activeStopHandler
            activeStopHandler = null
            handler
        }
        stopHandler?.invoke()
        synchronized(lock) {
            if (!desiredRunning && mutableLifecycleState.value !is ServiceLifecycleState.Error) {
                mutableLifecycleState.value = ServiceLifecycleState.Stopped
            }
        }
    }

    internal fun acceptServiceStart(generation: Long): Long? = synchronized(lock) {
        if (generation == ExhaustServiceActions.UNTRACKED_GENERATION) {
            desiredRunning = true
            ++currentGeneration
        } else if (desiredRunning && generation == currentGeneration) {
            generation
        } else {
            null
        }
    }

    internal fun onServiceRunning(
        generation: Long,
        mode: RideMode,
        stopHandler: () -> Unit,
    ): Boolean = synchronized(lock) {
        if (!desiredRunning || !isCurrentGenerationLocked(generation)) {
            return@synchronized false
        }
        activeStopHandler = stopHandler
        mutableLifecycleState.value = ServiceLifecycleState.Running(mode)
        true
    }

    internal fun onServiceFailed(
        generation: Long,
        reason: ServiceErrorReason,
        message: String? = null,
    ) {
        synchronized(lock) {
            if (!isCurrentGenerationLocked(generation)) return
            desiredRunning = false
            activeStopHandler = null
            mutableLifecycleState.value = ServiceLifecycleState.Error(reason, message)
        }
    }

    internal fun onServiceStopped(generation: Long) {
        synchronized(lock) {
            if (!isCurrentGenerationLocked(generation)) return
            desiredRunning = false
            activeStopHandler = null
            if (mutableLifecycleState.value !is ServiceLifecycleState.Error) {
                mutableLifecycleState.value = ServiceLifecycleState.Stopped
            }
        }
    }

    internal fun classifyStartFailure(error: RuntimeException): ServiceErrorReason? = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            error is ForegroundServiceStartNotAllowedException ->
            ServiceErrorReason.FOREGROUND_START_NOT_ALLOWED
        error is SecurityException -> ServiceErrorReason.SECURITY_EXCEPTION
        else -> null
    }

    private fun isCurrentGenerationLocked(generation: Long): Boolean =
        generation == ExhaustServiceActions.UNTRACKED_GENERATION || generation == currentGeneration

    private fun recordError(reason: ServiceErrorReason, message: String?) {
        mutableLifecycleState.value = ServiceLifecycleState.Error(reason, message)
    }
}
