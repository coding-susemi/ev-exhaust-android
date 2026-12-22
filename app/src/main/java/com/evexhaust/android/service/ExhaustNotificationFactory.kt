package com.evexhaust.android.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.avas.core.telemetry.ExhaustPreset
import com.evexhaust.android.R
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.audio.SafetyMuteReason
import com.evexhaust.android.session.RideMode
import java.util.Locale

object ExhaustServiceActions {
    const val ACTION_START = "com.evexhaust.android.action.START"
    const val ACTION_TOGGLE_MUTE = "com.evexhaust.android.action.TOGGLE_MUTE"
    const val ACTION_STOP = "com.evexhaust.android.action.STOP"

    const val EXTRA_RIDE_MODE = "com.evexhaust.android.extra.RIDE_MODE"
    const val EXTRA_GENERATION = "com.evexhaust.android.extra.GENERATION"
    const val UNTRACKED_GENERATION = -1L

    fun createStartIntent(
        context: Context,
        mode: RideMode,
        generation: Long = UNTRACKED_GENERATION,
    ): Intent = Intent(context, EvExhaustForegroundService::class.java)
        .setAction(ACTION_START)
        .putExtra(EXTRA_RIDE_MODE, mode.name)
        .putExtra(EXTRA_GENERATION, generation)

    fun createActionIntent(context: Context, action: String): Intent =
        Intent(context, EvExhaustForegroundService::class.java).setAction(action)

    fun parseRideMode(intent: Intent): RideMode? {
        val raw = intent.getStringExtra(EXTRA_RIDE_MODE) ?: return null
        return RideMode.entries.firstOrNull { it.name == raw }
    }

    fun readGeneration(intent: Intent): Long =
        intent.getLongExtra(EXTRA_GENERATION, UNTRACKED_GENERATION)
}

data class NotificationStatusSnapshot(
    val mode: RideMode = RideMode.GPS_RIDE,
    val speedKmh: Float = 0f,
    val preset: ExhaustPreset = ExhaustPreset.SF_EV_TURBINE,
    val routeVerificationState: RouteVerificationState = RouteVerificationState.PROBING_SILENT,
    val isUserMuted: Boolean = false,
    val isSafetyMuted: Boolean = false,
    val safetyMuteReason: SafetyMuteReason = SafetyMuteReason.NONE,
    val isMasterOutputEnabled: Boolean = false,
)

class ExhaustNotificationFactory(
    private val context: Context,
) {
    private val notificationManager: NotificationManager? =
        context.getSystemService(NotificationManager::class.java)

    fun ensureChannel() {
        val manager = notificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_running_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notification_channel_running_description)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun buildNotification(status: NotificationStatusSnapshot): Notification {
        val modeLabel = formatMode(status.mode)
        val speedValue = String.format(Locale.US, "%.1f", status.speedKmh.coerceAtLeast(0f))
        val presetLabel = formatPreset(status.preset)
        val routeLabel = formatRoute(status.routeVerificationState)
        val muteLabel = formatMuteStatus(status)

        val title = context.getString(R.string.notification_title_format, modeLabel, speedValue)
        val body = context.getString(R.string.notification_body_format, presetLabel, routeLabel, muteLabel)
        val muteActionTitle = if (status.isUserMuted) {
            context.getString(R.string.notification_action_unmute)
        } else {
            context.getString(R.string.notification_action_mute)
        }

        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(buildAction(REQ_TOGGLE_MUTE, ExhaustServiceActions.ACTION_TOGGLE_MUTE, muteActionTitle))
            .addAction(
                buildAction(
                    REQ_STOP,
                    ExhaustServiceActions.ACTION_STOP,
                    context.getString(R.string.notification_action_stop),
                ),
            )
            .build()
    }

    private fun buildAction(requestCode: Int, action: String, title: String): Notification.Action {
        val intent = ExhaustServiceActions.createActionIntent(context, action)
        val pendingIntent = PendingIntent.getService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Action.Builder(null, title, pendingIntent).build()
    }

    private fun formatMode(mode: RideMode): String = when (mode) {
        RideMode.GPS_RIDE -> context.getString(R.string.notification_mode_gps)
        RideMode.SIMULATOR -> context.getString(R.string.notification_mode_simulator)
    }

    private fun formatPreset(preset: ExhaustPreset): String = when (preset) {
        ExhaustPreset.SF_EV_TURBINE -> context.getString(R.string.notification_preset_sf_ev_turbine)
        ExhaustPreset.SF_HYPER_ION -> context.getString(R.string.notification_preset_sf_hyper_ion)
        ExhaustPreset.SF_CYBER_PULSE -> context.getString(R.string.notification_preset_sf_cyber_pulse)
        ExhaustPreset.SF_ORBITAL_WARP -> context.getString(R.string.notification_preset_sf_orbital_warp)
        ExhaustPreset.SF_MECHA_SERVO -> context.getString(R.string.notification_preset_sf_mecha_servo)
        ExhaustPreset.SF_STEALTH_GLIDE -> context.getString(R.string.notification_preset_sf_stealth_glide)
        ExhaustPreset.SF_HEAVY_GLIDER -> context.getString(R.string.notification_preset_sf_heavy_glider)
    }

    private fun formatRoute(state: RouteVerificationState): String = when (state) {
        RouteVerificationState.PROBING_SILENT -> context.getString(R.string.notification_route_probing)
        RouteVerificationState.VERIFIED_EXTERNAL -> context.getString(R.string.notification_route_verified_external)
        RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH -> context.getString(R.string.notification_route_blocked)
    }

    private fun formatMuteStatus(status: NotificationStatusSnapshot): String = when {
        status.isSafetyMuted -> {
            val reasonLabel = formatSafetyMuteReason(status.safetyMuteReason)
            if (reasonLabel != null) {
                context.getString(R.string.notification_status_safety_muted, reasonLabel)
            } else {
                context.getString(R.string.notification_status_safety_muted_generic)
            }
        }
        status.isUserMuted -> context.getString(R.string.notification_status_muted)
        status.isMasterOutputEnabled -> context.getString(R.string.notification_status_output_active)
        else -> context.getString(R.string.notification_status_standby)
    }

    private fun formatSafetyMuteReason(reason: SafetyMuteReason): String? = when (reason) {
        SafetyMuteReason.NONE -> null
        SafetyMuteReason.BT_DISCONNECTED ->
            context.getString(R.string.notification_safety_reason_bt_disconnected)
        SafetyMuteReason.UNVERIFIED_OR_MISMATCHED_ROUTE ->
            context.getString(R.string.notification_safety_reason_unverified_route)
        SafetyMuteReason.PHONE_CALL ->
            context.getString(R.string.notification_safety_reason_phone_call)
    }

    companion object {
        const val CHANNEL_ID = "ev_exhaust_running"
        const val NOTIFICATION_ID = 2001

        private const val REQ_TOGGLE_MUTE = 101
        private const val REQ_STOP = 103
    }
}
