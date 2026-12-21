package com.evexhaust.android.service

import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.view.KeyEvent
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.MonotonicClock
import com.evexhaust.android.sensors.AndroidMonotonicClock
import java.util.EnumMap

/**
 * Platform [MediaSession] controller for Bluetooth handlebar media remote controls.
 *
 * Uses Android platform `android.media.session.MediaSession` exclusively with zero external
 * dependencies, never registers a static `MEDIA_BUTTON` receiver, and never requests audio focus.
 * When [HandlebarRemoteMode.OFF] is active, no [MediaSession] is held so music apps such as
 * Spotify keep uninterrupted control over hardware media buttons.
 */
class HandlebarMediaSessionController(
    context: Context,
    private val clock: MonotonicClock = AndroidMonotonicClock(),
    debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val sessionFactory: (Context, String) -> MediaSession = { ctx, tag -> MediaSession(ctx, tag) },
) {
    /**
     * Action callbacks invoked when handlebar media remote events are accepted.
     */
    data class Callbacks(
        /**
         * Toggles user mute during normal playback, or requests resume during safety mute.
         * Callers must invoke `SafetyAudioGuard.requestResume()` while safety-muted and must
         * never bypass `SafetyAudioGuard`.
         */
        val onToggleMuteOrResume: () -> Unit = {},
        /**
         * Cycles the exhaust sound preset by [delta] (`+1` for Next, `-1` for Previous)
         * across the 7-preset wrap-around list when in [HandlebarRemoteMode.PRESET_SWITCH].
         */
        val onCyclePreset: (delta: Int) -> Unit = {},
        /**
         * Triggers a manual virtual shift by [delta] (`+1` for Next, `-1` for Previous)
         * when in [HandlebarRemoteMode.MANUAL_SHIFT].
         */
        val onManualShift: (delta: Int) -> Unit = {},
        /**
         * Stops the active foreground ride session.
         */
        val onStopSession: () -> Unit = {},
    )

    private enum class MediaAction {
        TOGGLE_MUTE_OR_RESUME,
        NEXT,
        PREVIOUS,
        STOP,
    }

    private val appContext: Context = context.applicationContext ?: context
    private val debounceNanos: Long = debounceMs.coerceAtLeast(0L) * NANOS_PER_MILLI
    private val lock = Any()

    private var mediaSession: MediaSession? = null
    private var activeSessionCallback: MediaSession.Callback? = null
    private var currentPlaybackState: PlaybackState? = null
    private var registeredCallbacks: Callbacks? = null
    private var mode: HandlebarRemoteMode = HandlebarRemoteMode.OFF
    private val lastActionNanos = EnumMap<MediaAction, Long>(MediaAction::class.java)

    val isActive: Boolean
        get() = synchronized(lock) { mediaSession != null && mode != HandlebarRemoteMode.OFF }

    val currentMode: HandlebarRemoteMode
        get() = synchronized(lock) { mode }

    internal val activeMediaSession: MediaSession?
        get() = synchronized(lock) { mediaSession }

    internal val sessionCallback: MediaSession.Callback?
        get() = synchronized(lock) { activeSessionCallback }

    internal val activePlaybackState: PlaybackState?
        get() = synchronized(lock) { currentPlaybackState }

    /**
     * Activates handlebar remote handling for [mode] with [callbacks].
     *
     * If [mode] is [HandlebarRemoteMode.OFF], no [MediaSession] is created and any active session
     * is immediately released while retaining [callbacks] so live [updateMode] calls during the
     * ride can activate immediately without restarting the ride.
     */
    fun activate(mode: HandlebarRemoteMode, callbacks: Callbacks) {
        val sessionToRelease: MediaSession?
        synchronized(lock) {
            registeredCallbacks = callbacks
            if (mode == HandlebarRemoteMode.OFF) {
                this.mode = HandlebarRemoteMode.OFF
                sessionToRelease = detachSessionLocked()
            } else {
                this.mode = mode
                ensureActiveSessionLocked()
                sessionToRelease = null
            }
        }
        releaseSession(sessionToRelease)
    }

    /**
     * Live-switches handlebar remote behavior during an active ride.
     *
     * - Switching to [HandlebarRemoteMode.OFF] releases the [MediaSession] immediately so music
     *   apps reclaim hardware media buttons, while keeping callbacks registered for live re-entry.
     * - Switching from [HandlebarRemoteMode.OFF] to [HandlebarRemoteMode.PRESET_SWITCH] or
     *   [HandlebarRemoteMode.MANUAL_SHIFT] activates immediately if callbacks are registered.
     * - Switching between [HandlebarRemoteMode.PRESET_SWITCH] and
     *   [HandlebarRemoteMode.MANUAL_SHIFT] updates the active mode in place without recreating
     *   the [MediaSession].
     */
    fun updateMode(mode: HandlebarRemoteMode) {
        val sessionToRelease: MediaSession?
        synchronized(lock) {
            if (mode == HandlebarRemoteMode.OFF) {
                this.mode = HandlebarRemoteMode.OFF
                sessionToRelease = detachSessionLocked()
            } else if (registeredCallbacks == null) {
                this.mode = HandlebarRemoteMode.OFF
                sessionToRelease = detachSessionLocked()
            } else {
                this.mode = mode
                ensureActiveSessionLocked()
                sessionToRelease = null
            }
        }
        releaseSession(sessionToRelease)
    }

    /**
     * Idempotently deactivates and releases any active [MediaSession] and clears registered
     * callbacks. Safe to call repeatedly or before [activate].
     */
    fun deactivate() {
        val sessionToRelease: MediaSession?
        synchronized(lock) {
            registeredCallbacks = null
            mode = HandlebarRemoteMode.OFF
            sessionToRelease = detachSessionLocked()
        }
        releaseSession(sessionToRelease)
    }

    private fun ensureActiveSessionLocked() {
        val existing = mediaSession
        val playbackState = buildActivePlaybackState()
        if (existing != null) {
            existing.setPlaybackState(playbackState)
            existing.isActive = true
            currentPlaybackState = playbackState
            return
        }
        val session = sessionFactory(appContext, SESSION_TAG)
        val callback = createSessionCallback()
        try {
            session.setCallback(callback)
            session.setPlaybackState(playbackState)
            session.isActive = true
        } catch (error: Throwable) {
            try {
                releaseSession(session)
            } catch (releaseError: Throwable) {
                error.addSuppressed(releaseError)
            }
            throw error
        }
        mediaSession = session
        activeSessionCallback = callback
        currentPlaybackState = playbackState
    }

    private fun detachSessionLocked(): MediaSession? {
        val session = mediaSession
        mediaSession = null
        activeSessionCallback = null
        currentPlaybackState = null
        lastActionNanos.clear()
        return session
    }

    private fun releaseSession(session: MediaSession?) {
        if (session == null) return
        try {
            session.isActive = false
        } finally {
            try {
                session.setCallback(null)
            } finally {
                session.release()
            }
        }
    }

    private fun buildActivePlaybackState(): PlaybackState =
        PlaybackState.Builder()
            .setActions(SUPPORTED_PLAYBACK_ACTIONS)
            .setState(
                PlaybackState.STATE_PLAYING,
                PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                1.0f,
            )
            .build()

    private fun createSessionCallback(): MediaSession.Callback =
        object : MediaSession.Callback() {
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                if (!isCallbackCurrent(this)) return false
                val keyEvent = extractKeyEvent(mediaButtonIntent) ?: return false
                if (keyEvent.action != KeyEvent.ACTION_DOWN || keyEvent.repeatCount > 0) {
                    return false
                }
                val action = mapKeyCodeToAction(keyEvent.keyCode) ?: return false
                dispatchAction(action, this)
                return true
            }

            override fun onPlay() {
                dispatchAction(MediaAction.TOGGLE_MUTE_OR_RESUME, this)
            }

            override fun onPause() {
                dispatchAction(MediaAction.TOGGLE_MUTE_OR_RESUME, this)
            }

            override fun onSkipToNext() {
                dispatchAction(MediaAction.NEXT, this)
            }

            override fun onSkipToPrevious() {
                dispatchAction(MediaAction.PREVIOUS, this)
            }

            override fun onStop() {
                dispatchAction(MediaAction.STOP, this)
            }
        }

    private fun isCallbackCurrent(callback: MediaSession.Callback): Boolean =
        synchronized(lock) {
            mediaSession != null &&
                activeSessionCallback === callback &&
                mode != HandlebarRemoteMode.OFF &&
                registeredCallbacks != null
        }

    private fun dispatchAction(action: MediaAction, sourceCallback: MediaSession.Callback): Boolean {
        val invocation: (() -> Unit)? = synchronized(lock) {
            if (mediaSession == null || activeSessionCallback !== sourceCallback) {
                return@synchronized null
            }
            val activeMode = mode
            if (activeMode == HandlebarRemoteMode.OFF) {
                return@synchronized null
            }
            val callbacks = registeredCallbacks ?: return@synchronized null
            val nowNanos = clock.nowNanos()
            val previousNanos = lastActionNanos[action]
            if (previousNanos != null) {
                val elapsedNanos = nowNanos - previousNanos
                if (elapsedNanos in 0L until debounceNanos) {
                    return@synchronized null
                }
            }
            lastActionNanos[action] = nowNanos
            when (action) {
                MediaAction.TOGGLE_MUTE_OR_RESUME -> callbacks.onToggleMuteOrResume
                MediaAction.NEXT -> when (activeMode) {
                    HandlebarRemoteMode.PRESET_SWITCH -> ({ callbacks.onCyclePreset(+1) })
                    HandlebarRemoteMode.MANUAL_SHIFT -> ({ callbacks.onManualShift(+1) })
                    HandlebarRemoteMode.OFF -> null
                }
                MediaAction.PREVIOUS -> when (activeMode) {
                    HandlebarRemoteMode.PRESET_SWITCH -> ({ callbacks.onCyclePreset(-1) })
                    HandlebarRemoteMode.MANUAL_SHIFT -> ({ callbacks.onManualShift(-1) })
                    HandlebarRemoteMode.OFF -> null
                }
                MediaAction.STOP -> callbacks.onStopSession
            }
        }
        invocation?.invoke()
        return invocation != null
    }

    private fun extractKeyEvent(intent: Intent): KeyEvent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        }

    private fun mapKeyCodeToAction(keyCode: Int): MediaAction? = when (keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_HEADSETHOOK,
        -> MediaAction.TOGGLE_MUTE_OR_RESUME
        KeyEvent.KEYCODE_MEDIA_NEXT -> MediaAction.NEXT
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> MediaAction.PREVIOUS
        KeyEvent.KEYCODE_MEDIA_STOP -> MediaAction.STOP
        else -> null
    }

    companion object {
        const val SESSION_TAG = "EvExhaustHandlebarRemote"
        const val DEFAULT_DEBOUNCE_MS = 120L
        const val SUPPORTED_PLAYBACK_ACTIONS: Long =
            PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or
                PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_STOP

        private const val NANOS_PER_MILLI = 1_000_000L
    }
}
