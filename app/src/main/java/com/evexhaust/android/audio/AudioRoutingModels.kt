package com.evexhaust.android.audio

import android.media.AudioDeviceInfo

enum class RouteVerificationState {
    PROBING_SILENT,
    VERIFIED_EXTERNAL,
    BLOCKED_UNVERIFIED_OR_MISMATCH,
}

enum class RouteBlockCause {
    NONE,
    EXTERNAL_DEVICE_REMOVED,
    UNVERIFIED_OR_MISMATCHED,
}

data class AudioOutputDevice(
    val id: Int,
    val type: Int,
    val productName: String,
    val isAllowedExternal: Boolean,
) {
    val deviceKey: String
        get() = "$type:${productName.trim()}"
}

data class AudioRoutingState(
    val availableExternalOutputs: List<AudioOutputDevice> = emptyList(),
    val preferredDeviceId: Int? = null,
    val preferredDeviceName: String? = null,
    val routedDeviceId: Int? = null,
    val routedDeviceType: Int? = null,
    val routedDeviceName: String? = null,
    val verificationState: RouteVerificationState = RouteVerificationState.PROBING_SILENT,
    val blockCause: RouteBlockCause = RouteBlockCause.NONE,
)

internal fun AudioDeviceInfo.toAudioOutputDevice(): AudioOutputDevice =
    AudioOutputDevice(
        id = id,
        type = type,
        productName = productName?.toString().orEmpty(),
        isAllowedExternal = AudioRoutingController.isAllowedExternalType(type),
    )
