package com.evexhaust.android.audio

import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRouting
import android.os.Handler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArrayList

class AudioRoutingController(
    private val audioManager: AudioManager,
    private val callbackHandler: Handler? = null,
) {
    private val stateLock = Any()
    private val stateListeners = CopyOnWriteArrayList<(AudioRoutingState) -> Unit>()
    private val mutableState = MutableStateFlow(AudioRoutingState())

    private var started = false
    private var allowUsbHeadsetAsExternal = false
    private var preferredDevice: AudioDeviceInfo? = null
    private var attachedRouting: AudioRouting? = null

    val state: StateFlow<AudioRoutingState> = mutableState.asStateFlow()

    private val routingListener = AudioRouting.OnRoutingChangedListener { router ->
        evaluateRoutedDevice(router?.routedDevice, allowNullDuringProbe = false)
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refreshAvailableOutputs()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            handleDevicesRemoved(removedDevices)
        }
    }

    fun start() {
        synchronized(stateLock) {
            if (started) return
            started = true
        }
        audioManager.registerAudioDeviceCallback(deviceCallback, callbackHandler)
        refreshAvailableOutputs()
    }

    fun stop() {
        val wasStarted: Boolean
        synchronized(stateLock) {
            wasStarted = started
            started = false
        }
        detachRouting()
        if (wasStarted) {
            audioManager.unregisterAudioDeviceCallback(deviceCallback)
        }
    }

    fun addStateListener(listener: (AudioRoutingState) -> Unit) {
        stateListeners.addIfAbsent(listener)
    }

    fun removeStateListener(listener: (AudioRoutingState) -> Unit) {
        stateListeners.remove(listener)
    }

    fun listOutputDevices(): List<AudioDeviceInfo> =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()

    fun listExternalOutputDevices(): List<AudioDeviceInfo> {
        val allowUsbHeadset = synchronized(stateLock) { allowUsbHeadsetAsExternal }
        return listOutputDevices().filter { isAllowedExternalType(it.type, allowUsbHeadset) }
    }

    fun setAllowUsbHeadsetAsExternal(allowed: Boolean) {
        val routing: AudioRouting?
        synchronized(stateLock) {
            if (allowUsbHeadsetAsExternal == allowed) return
            allowUsbHeadsetAsExternal = allowed
            routing = attachedRouting
        }
        refreshAvailableOutputs()
        if (routing != null) {
            evaluateRoutedDevice(routing.routedDevice, allowNullDuringProbe = true)
        }
    }

    fun refreshAvailableOutputs(): List<AudioOutputDevice> {
        val externals = listExternalOutputDevices().map { it.toAudioOutputDevice() }
        updateState { it.copy(availableExternalOutputs = externals) }
        return externals
    }

    fun setPreferredDevice(device: AudioDeviceInfo?): Boolean {
        val routing: AudioRouting?
        synchronized(stateLock) {
            preferredDevice = device
            routing = attachedRouting
        }
        updateState { current ->
            current.copy(
                preferredDeviceId = device?.id,
                preferredDeviceName = device?.productName?.toString(),
                verificationState = RouteVerificationState.PROBING_SILENT,
                blockCause = RouteBlockCause.NONE,
            )
        }
        return routing?.setPreferredDevice(device) ?: true
    }

    fun attachRouting(routing: AudioRouting) {
        val pinned: AudioDeviceInfo?
        synchronized(stateLock) {
            attachedRouting?.removeOnRoutingChangedListener(routingListener)
            attachedRouting = routing
            pinned = preferredDevice
        }
        updateState { current ->
            current.copy(
                verificationState = RouteVerificationState.PROBING_SILENT,
                blockCause = RouteBlockCause.NONE,
            )
        }
        routing.addOnRoutingChangedListener(routingListener, callbackHandler)
        if (pinned != null) {
            routing.setPreferredDevice(pinned)
        }
        evaluateRoutedDevice(routing.routedDevice, allowNullDuringProbe = true)
    }

    fun detachRouting() {
        val previous: AudioRouting?
        synchronized(stateLock) {
            previous = attachedRouting
            attachedRouting = null
        }
        previous?.removeOnRoutingChangedListener(routingListener)
    }

    fun beginSilentProbe(evaluateAttachedRoute: Boolean = false) {
        val routing: AudioRouting?
        synchronized(stateLock) {
            routing = attachedRouting
        }
        updateState { current ->
            current.copy(
                verificationState = RouteVerificationState.PROBING_SILENT,
                blockCause = RouteBlockCause.NONE,
            )
        }
        if (evaluateAttachedRoute) {
            evaluateRoutedDevice(routing?.routedDevice, allowNullDuringProbe = true)
        }
    }

    private fun handleDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
        val removedIds = removedDevices.map { it.id }.toSet()
        val externals = listExternalOutputDevices().map { it.toAudioOutputDevice() }
        updateState { current ->
            val removedActiveRoute = current.routedDeviceId != null && current.routedDeviceId in removedIds
            val removedPinnedDevice = current.preferredDeviceId != null && current.preferredDeviceId in removedIds
            if (removedActiveRoute || removedPinnedDevice) {
                current.copy(
                    availableExternalOutputs = externals,
                    routedDeviceId = if (removedActiveRoute) null else current.routedDeviceId,
                    routedDeviceType = if (removedActiveRoute) null else current.routedDeviceType,
                    routedDeviceName = if (removedActiveRoute) null else current.routedDeviceName,
                    verificationState = RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH,
                    blockCause = RouteBlockCause.EXTERNAL_DEVICE_REMOVED,
                )
            } else {
                current.copy(availableExternalOutputs = externals)
            }
        }
    }

    private fun evaluateRoutedDevice(
        routedDevice: AudioDeviceInfo?,
        allowNullDuringProbe: Boolean,
    ) {
        updateState { current ->
            if (routedDevice == null) {
                if (allowNullDuringProbe && current.verificationState == RouteVerificationState.PROBING_SILENT) {
                    current.copy(
                        routedDeviceId = null,
                        routedDeviceType = null,
                        routedDeviceName = null,
                    )
                } else {
                    current.copy(
                        routedDeviceId = null,
                        routedDeviceType = null,
                        routedDeviceName = null,
                        verificationState = RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH,
                        blockCause = RouteBlockCause.UNVERIFIED_OR_MISMATCHED,
                    )
                }
            } else {
                val allowUsbHeadset = synchronized(stateLock) { allowUsbHeadsetAsExternal }
                val verified = isVerifiedExternalRoute(
                    routedDeviceId = routedDevice.id,
                    routedDeviceType = routedDevice.type,
                    preferredDeviceId = current.preferredDeviceId,
                    allowUsbHeadset = allowUsbHeadset,
                )
                current.copy(
                    routedDeviceId = routedDevice.id,
                    routedDeviceType = routedDevice.type,
                    routedDeviceName = routedDevice.productName?.toString(),
                    verificationState = if (verified) {
                        RouteVerificationState.VERIFIED_EXTERNAL
                    } else {
                        RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH
                    },
                    blockCause = if (verified) {
                        RouteBlockCause.NONE
                    } else {
                        RouteBlockCause.UNVERIFIED_OR_MISMATCHED
                    },
                )
            }
        }
    }

    private fun updateState(transform: (AudioRoutingState) -> AudioRoutingState) {
        val next: AudioRoutingState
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
            for (listener in stateListeners) {
                listener(next)
            }
        }
    }

    companion object {
        private val ALLOWED_EXTERNAL_TYPES: Set<Int> = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_AUX_LINE,
        )

        fun isAllowedExternalType(deviceType: Int, allowUsbHeadset: Boolean = false): Boolean =
            deviceType in ALLOWED_EXTERNAL_TYPES ||
                (allowUsbHeadset && deviceType == AudioDeviceInfo.TYPE_USB_HEADSET)

        fun isVerifiedExternalRoute(
            routedDeviceId: Int,
            routedDeviceType: Int,
            preferredDeviceId: Int?,
            allowUsbHeadset: Boolean = false,
        ): Boolean =
            isAllowedExternalType(routedDeviceType, allowUsbHeadset) &&
                (preferredDeviceId == null || routedDeviceId == preferredDeviceId)
    }
}
