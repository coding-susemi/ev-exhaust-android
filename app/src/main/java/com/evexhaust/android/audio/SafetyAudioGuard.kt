package com.evexhaust.android.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor

enum class SafetyMuteReason {
    NONE,
    BT_DISCONNECTED,
    UNVERIFIED_OR_MISMATCHED_ROUTE,
    PHONE_CALL,
}

data class SafetyAudioState(
    val isSafetyMuted: Boolean = false,
    val reason: SafetyMuteReason = SafetyMuteReason.NONE,
)

class SafetyAudioGuard(
    private val context: Context,
    private val audioManager: AudioManager,
    private val routingController: AudioRoutingController,
) {
    private val stateLock = Any()
    private val listeners = CopyOnWriteArrayList<(SafetyAudioState) -> Unit>()
    private val mutableState = MutableStateFlow(SafetyAudioState())
    private val directExecutor = Executor { command -> command.run() }

    @Volatile
    private var externalRouteRequiredProvider: () -> Boolean = { true }

    private var started = false
    private var modeChangedListener: AudioManager.OnModeChangedListener? = null
    private var lastVerifiedExternalDeviceId: Int? = null
    private var latchedBtDisconnectedDeviceId: Int? = null

    val state: StateFlow<SafetyAudioState> = mutableState.asStateFlow()

    val isSafetyMuted: Boolean
        get() = mutableState.value.isSafetyMuted

    val muteReason: SafetyMuteReason
        get() = mutableState.value.reason

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                latchMute(SafetyMuteReason.BT_DISCONNECTED)
            }
        }
    }

    private val routingStateListener: (AudioRoutingState) -> Unit = { routeState ->
        handleRoutingState(routeState)
    }

    fun setExternalRouteRequired(provider: () -> Boolean) {
        externalRouteRequiredProvider = provider
    }

    fun addStateListener(listener: (SafetyAudioState) -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeStateListener(listener: (SafetyAudioState) -> Unit) {
        listeners.remove(listener)
    }

    fun start() {
        synchronized(stateLock) {
            if (started) return
            started = true
        }
        ContextCompat.registerReceiver(
            context,
            becomingNoisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        routingController.addStateListener(routingStateListener)
        registerAudioModeListener()

        onAudioModeChanged(audioManager.mode)
        handleRoutingState(routingController.state.value)
    }

    fun stop() {
        val listenerToRemove: AudioManager.OnModeChangedListener?
        synchronized(stateLock) {
            if (!started) return
            started = false
            listenerToRemove = modeChangedListener
            modeChangedListener = null
        }
        routingController.removeStateListener(routingStateListener)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && listenerToRemove != null) {
            audioManager.removeOnModeChangedListener(listenerToRemove)
        }
        context.unregisterReceiver(becomingNoisyReceiver)
    }

    fun requestResume(): Boolean {
        if (isCallAudioMode(audioManager.mode)) {
            latchMute(SafetyMuteReason.PHONE_CALL, overwriteExisting = true)
            return false
        }
        routingController.beginSilentProbe(evaluateAttachedRoute = false)
        clearLatch()
        routingController.beginSilentProbe(evaluateAttachedRoute = true)
        val currentRoute = routingController.state.value
        handleRoutingState(currentRoute)
        return !isSafetyMuted &&
            (!externalRouteRequiredProvider() ||
                currentRoute.verificationState == RouteVerificationState.VERIFIED_EXTERNAL)
    }

    fun clearNonCallLatchIfRouteReady(): Boolean {
        if (isCallAudioMode(audioManager.mode)) {
            latchMute(SafetyMuteReason.PHONE_CALL, overwriteExisting = true)
            return false
        }
        val current = mutableState.value
        if (!current.isSafetyMuted) return true
        if (current.reason == SafetyMuteReason.PHONE_CALL) return false
        val currentRoute = routingController.state.value
        val routeReady = !externalRouteRequiredProvider() ||
            currentRoute.verificationState == RouteVerificationState.VERIFIED_EXTERNAL ||
            currentRoute.verificationState == RouteVerificationState.PROBING_SILENT
        if (routeReady) {
            clearLatch()
        }
        return routeReady
    }

    internal fun reevaluateCurrentRoute() {
        handleRoutingState(routingController.state.value)
    }

    internal fun onAudioModeChanged(mode: Int) {
        if (isCallAudioMode(mode)) {
            latchMute(SafetyMuteReason.PHONE_CALL)
        }
    }

    private fun registerAudioModeListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val listener = AudioManager.OnModeChangedListener { mode ->
            onAudioModeChanged(mode)
        }
        synchronized(stateLock) {
            modeChangedListener = listener
        }
        audioManager.addOnModeChangedListener(directExecutor, listener)
    }

    private fun handleRoutingState(routeState: AudioRoutingState) {
        when (routeState.verificationState) {
            RouteVerificationState.PROBING_SILENT -> Unit
            RouteVerificationState.VERIFIED_EXTERNAL -> {
                if (isCallAudioMode(audioManager.mode)) {
                    latchMute(SafetyMuteReason.PHONE_CALL, overwriteExisting = true)
                    return
                }
                val routedId = routeState.routedDeviceId
                val shouldAutoClear = synchronized(stateLock) {
                    val current = mutableState.value
                    val canClear = when {
                        !current.isSafetyMuted -> false
                        current.reason == SafetyMuteReason.PHONE_CALL -> false
                        current.reason == SafetyMuteReason.UNVERIFIED_OR_MISMATCHED_ROUTE -> true
                        current.reason == SafetyMuteReason.BT_DISCONNECTED ->
                            routedId != null && routedId != latchedBtDisconnectedDeviceId
                        else -> false
                    }
                    if (routedId != null) {
                        lastVerifiedExternalDeviceId = routedId
                    }
                    if (canClear) {
                        latchedBtDisconnectedDeviceId = null
                    }
                    canClear
                }
                if (shouldAutoClear) {
                    clearLatch()
                }
            }
            RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH -> {
                when (routeState.blockCause) {
                    RouteBlockCause.EXTERNAL_DEVICE_REMOVED ->
                        latchMute(SafetyMuteReason.BT_DISCONNECTED)
                    RouteBlockCause.UNVERIFIED_OR_MISMATCHED,
                    RouteBlockCause.NONE -> {
                        if (externalRouteRequiredProvider()) {
                            latchMute(SafetyMuteReason.UNVERIFIED_OR_MISMATCHED_ROUTE)
                        }
                    }
                }
            }
        }
    }

    private fun latchMute(reason: SafetyMuteReason, overwriteExisting: Boolean = false) {
        updateState { current ->
            if (current.isSafetyMuted && !overwriteExisting) {
                current
            } else {
                if (reason == SafetyMuteReason.BT_DISCONNECTED) {
                    latchedBtDisconnectedDeviceId =
                        lastVerifiedExternalDeviceId ?: routingController.state.value.routedDeviceId
                } else {
                    latchedBtDisconnectedDeviceId = null
                }
                SafetyAudioState(isSafetyMuted = true, reason = reason)
            }
        }
    }

    private fun clearLatch() {
        updateState {
            latchedBtDisconnectedDeviceId = null
            SafetyAudioState(isSafetyMuted = false, reason = SafetyMuteReason.NONE)
        }
    }

    private fun updateState(transform: (SafetyAudioState) -> SafetyAudioState) {
        val next: SafetyAudioState
        val changed: Boolean
        synchronized(stateLock) {
            val previous = mutableState.value
            next = transform(previous)
            changed = next != previous
            if (changed) {
                mutableState.value = next
            }
        }
        if (changed) {
            for (listener in listeners) {
                listener(next)
            }
        }
    }

    companion object {
        fun isCallAudioMode(mode: Int): Boolean =
            mode == AudioManager.MODE_IN_CALL ||
                mode == AudioManager.MODE_IN_COMMUNICATION ||
                mode == AudioManager.MODE_RINGTONE
    }
}
