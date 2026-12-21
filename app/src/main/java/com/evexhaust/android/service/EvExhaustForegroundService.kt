package com.evexhaust.android.service

import android.Manifest
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.evexhaust.android.bootstrap.EvExhaustAppContainer
import com.evexhaust.android.bootstrap.EvExhaustApplication
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.SessionError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Android 14/15 dynamic-type ForegroundService for EV exhaust audio synthesis.
 * Always returns START_NOT_STICKY, never falls back from GPS_RIDE to SIMULATOR,
 * and acquires/releases PARTIAL_WAKE_LOCK after promotion and inside try/finally.
 */
class EvExhaustForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notificationFactory: ExhaustNotificationFactory
    internal lateinit var mediaSessionController: HandlebarMediaSessionController
    private var wakeLock: PowerManager.WakeLock? = null
    private var notificationObserverJob: Job? = null
    private var handlebarRemoteObserverJob: Job? = null
    private var lastNotificationStatus: NotificationStatusSnapshot? = null
    private var isPromotedForeground: Boolean = false
    private var isSessionActive: Boolean = false
    private var activeGeneration: Long = NO_ACTIVE_GENERATION

    private val container: EvExhaustAppContainer
        get() = EvExhaustApplication.container(this)

    override fun onCreate() {
        super.onCreate()
        notificationFactory = ExhaustNotificationFactory(this)
        mediaSessionController = container.createHandlebarMediaSessionController(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ExhaustServiceActions.ACTION_START -> handleStart(intent, startId)
            ExhaustServiceActions.ACTION_TOGGLE_MUTE -> handleToggleMute(startId)
            ExhaustServiceActions.ACTION_STOP -> {
                shutdown(reportStopped = true, generation = ExhaustServiceActions.UNTRACKED_GENERATION)
                stopSelf()
            }
            else -> if (!isSessionActive) stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        shutdown(reportStopped = isSessionActive || isPromotedForeground, generation = activeGeneration)
        serviceScope.cancel()
        super.onDestroy()
    }

    internal fun shutdown(reportStopped: Boolean = true, generation: Long = activeGeneration) {
        val gate = container.foregroundServiceGate
        try {
            notificationObserverJob?.cancel()
            notificationObserverJob = null
            handlebarRemoteObserverJob?.cancel()
            handlebarRemoteObserverJob = null
            lastNotificationStatus = null
            isSessionActive = false
            activeGeneration = NO_ACTIVE_GENERATION
        } finally {
            try {
                if (::mediaSessionController.isInitialized) {
                    mediaSessionController.deactivate()
                }
            } finally {
                try {
                    container.stopSession()
                } finally {
                    try {
                        releaseWakeLockSafely()
                    } finally {
                        try {
                            if (isPromotedForeground) {
                                isPromotedForeground = false
                                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                            }
                        } finally {
                            if (reportStopped) gate.onServiceStopped(generation)
                        }
                    }
                }
            }
        }
    }

    private fun handleStart(intent: Intent, startId: Int) {
        val gate = container.foregroundServiceGate
        val requestGeneration = ExhaustServiceActions.readGeneration(intent)
        val mode = ExhaustServiceActions.parseRideMode(intent)
        if (mode == null) {
            gate.onServiceFailed(requestGeneration, ServiceErrorReason.INVALID_START_REQUEST, "Missing or invalid ride mode")
            if (!isSessionActive) stopSelf(startId)
            return
        }
        if (mode == RideMode.GPS_RIDE && !hasFineLocationPermission()) {
            gate.onServiceFailed(requestGeneration, ServiceErrorReason.LOCATION_PERMISSION_MISSING, "ACCESS_FINE_LOCATION missing")
            if (!isSessionActive || requestGeneration == ExhaustServiceActions.UNTRACKED_GENERATION) {
                shutdown(reportStopped = false, generation = requestGeneration)
                stopSelf(startId)
            }
            return
        }

        if (isSessionActive && isPromotedForeground) {
            val acceptedGeneration = gate.acceptServiceStart(requestGeneration) ?: return
            if (promoteForeground(acceptedGeneration, mode, startId)) {
                startAcceptedSession(acceptedGeneration, mode, startId)
            }
            return
        }

        if (!promoteForeground(requestGeneration, mode, startId)) return
        val acceptedGeneration = gate.acceptServiceStart(requestGeneration)
        if (acceptedGeneration == null) {
            shutdown(reportStopped = true, generation = requestGeneration)
            stopSelf(startId)
            return
        }
        startAcceptedSession(acceptedGeneration, mode, startId)
    }

    private fun promoteForeground(generation: Long, mode: RideMode, startId: Int): Boolean {
        val gate = container.foregroundServiceGate
        notificationFactory.ensureChannel()
        val notification = notificationFactory.buildNotification(container.currentNotificationStatus().copy(mode = mode))
        return try {
            ServiceCompat.startForeground(this, ExhaustNotificationFactory.NOTIFICATION_ID, notification, foregroundServiceTypeFor(mode))
            isPromotedForeground = true
            true
        } catch (error: RuntimeException) {
            val reason = gate.classifyStartFailure(error) ?: throw error
            gate.onServiceFailed(generation, reason, error.message)
            shutdown(reportStopped = false, generation = generation)
            stopSelf(startId)
            false
        }
    }

    private fun startAcceptedSession(generation: Long, mode: RideMode, startId: Int) {
        val gate = container.foregroundServiceGate
        activeGeneration = generation
        try {
            acquireWakeLock()
            val sessionError = container.startSession(mode)
            if (sessionError != SessionError.NONE) {
                gate.onServiceFailed(generation, sessionError.toServiceErrorReason(), "Session start failed: $sessionError")
                shutdown(reportStopped = false, generation = generation)
                stopSelf(startId)
                return
            }
            isSessionActive = true
            startNotificationObserver()
            val registered = gate.onServiceRunning(generation, mode) {
                shutdown(reportStopped = true, generation = generation)
                stopSelf()
            }
            if (!registered) {
                shutdown(reportStopped = true, generation = generation)
                stopSelf(startId)
                return
            }
            startHandlebarRemoteObserver()
            refreshNotification()
        } catch (error: Throwable) {
            shutdown(reportStopped = false, generation = generation)
            throw error
        }
    }

    private fun handleToggleMute(startId: Int) {
        if (!isSessionActive) {
            stopSelf(startId)
            return
        }
        container.toggleUserMute()
        refreshNotification()
    }

    private fun acquireWakeLock() {
        val existing = wakeLock
        if (existing != null && existing.isHeld) return
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLockSafely() {
        val lock = wakeLock
        wakeLock = null
        if (lock != null && lock.isHeld) lock.release()
    }

    private fun startNotificationObserver() {
        notificationObserverJob?.cancel()
        notificationObserverJob = serviceScope.launch {
            combine(container.telemetry, container.routingState, container.safetyState) { _, _, _ ->
                container.currentNotificationStatus()
            }.collect { status ->
                if (isSessionActive && status != lastNotificationStatus) postNotification(status)
            }
        }
    }

    private fun startHandlebarRemoteObserver() {
        handlebarRemoteObserverJob?.cancel()
        val callbacks = HandlebarMediaSessionController.Callbacks(
            onToggleMuteOrResume = {
                if (isSessionActive) {
                    container.handlebarRemoteToggleMuteOrResume()
                    refreshNotification()
                }
            },
            onCyclePreset = { delta ->
                if (isSessionActive) {
                    container.cyclePreset(delta)
                    refreshNotification()
                }
            },
            onManualShift = { delta ->
                if (isSessionActive) {
                    container.triggerManualShift(delta)
                }
            },
            onStopSession = {
                if (isSessionActive) {
                    shutdown(reportStopped = true, generation = activeGeneration)
                    stopSelf()
                }
            },
        )
        mediaSessionController.activate(container.handlebarRemoteMode.value, callbacks)
        handlebarRemoteObserverJob = serviceScope.launch {
            container.handlebarRemoteMode.collect { mode ->
                if (isSessionActive) {
                    mediaSessionController.updateMode(mode)
                }
            }
        }
    }

    private fun refreshNotification() {
        if (!isPromotedForeground) return
        val status = container.currentNotificationStatus()
        postNotification(status)
    }

    private fun postNotification(status: NotificationStatusSnapshot) {
        lastNotificationStatus = status
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        if (needsPermission &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        try {
            getSystemService(NotificationManager::class.java)
                ?.notify(ExhaustNotificationFactory.NOTIFICATION_ID, notificationFactory.buildNotification(status))
        } catch (_: SecurityException) {
            // Notification permission revoked between check and notify.
        }
    }

    private fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun foregroundServiceTypeFor(mode: RideMode): Int = when (mode) {
        RideMode.SIMULATOR -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        RideMode.GPS_RIDE ->
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
    }

    private fun SessionError.toServiceErrorReason(): ServiceErrorReason = when (this) {
        SessionError.NONE -> ServiceErrorReason.INVALID_START_REQUEST
        SessionError.GPS_PERMISSION_MISSING -> ServiceErrorReason.LOCATION_PERMISSION_MISSING
        SessionError.GPS_PROVIDER_DISABLED -> ServiceErrorReason.GPS_PROVIDER_DISABLED
        SessionError.GPS_PROVIDER_UNAVAILABLE -> ServiceErrorReason.GPS_PROVIDER_UNAVAILABLE
    }

    companion object {
        const val WAKE_LOCK_TAG = "EvExhaust:RideSession"
        private const val NO_ACTIVE_GENERATION = 0L
    }
}
