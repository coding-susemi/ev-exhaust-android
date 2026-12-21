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

internal fun AudioDeviceInfo.toAudioOutputDevice(
    allowUsbHeadset: Boolean = AudioRoutingController.DEFAULT_ALLOW_USB_HEADSET,
): AudioOutputDevice =
    AudioOutputDevice(
        id = id,
        type = type,
        productName = productName?.toString().orEmpty(),
        isAllowedExternal = AudioRoutingController.isAllowedExternalType(type, allowUsbHeadset),
    )

fun audioDeviceTypeDiagnosticName(type: Int?): String = when (type) {
    null -> "NONE"
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "BT_A2DP"
    AudioDeviceInfo.TYPE_BLE_SPEAKER -> "BLE_SPEAKER"
    AudioDeviceInfo.TYPE_USB_DEVICE -> "USB_DEVICE"
    AudioDeviceInfo.TYPE_USB_HEADSET -> "USB_HEADSET"
    AudioDeviceInfo.TYPE_AUX_LINE -> "AUX_LINE"
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "WIRED_HEADPHONES"
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "WIRED_HEADSET"
    AudioDeviceInfo.TYPE_LINE_ANALOG -> "LINE_ANALOG"
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "BUILTIN_SPEAKER"
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "BUILTIN_EARPIECE"
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "BT_SCO"
    else -> "TYPE_$type"
}
