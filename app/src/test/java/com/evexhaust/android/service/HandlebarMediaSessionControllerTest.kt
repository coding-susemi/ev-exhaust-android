package com.evexhaust.android.service

import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.MonotonicClock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric unit tests for [HandlebarMediaSessionController].
 *
 * Scope note (Plan-Reviewer Round 2 Non-blocking Note 3):
 * Robolectric validates platform [MediaSession] lifecycle, `PlaybackState` configuration,
 * `KeyEvent` / `MediaSession.Callback` dispatch, debounce timing, and mode transitions in JVM.
 * Physical Bluetooth AVRCP handlebar remote hardware behavior and real-world Spotify / music app
 * media-button coexistence belong to future physical-device verification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HandlebarMediaSessionControllerTest {
    private lateinit var context: Context
    private lateinit var clock: MutableTestClock
    private lateinit var controller: HandlebarMediaSessionController
    private var createdSessionCount: Int = 0
    private val createdSessions = mutableListOf<MediaSession>()

    private var toggleMuteCount: Int = 0
    private val presetDeltas = mutableListOf<Int>()
    private val shiftDeltas = mutableListOf<Int>()
    private var stopSessionCount: Int = 0

    private val callbacks = HandlebarMediaSessionController.Callbacks(
        onToggleMuteOrResume = { toggleMuteCount += 1 },
        onCyclePreset = { delta -> presetDeltas += delta },
        onManualShift = { delta -> shiftDeltas += delta },
        onStopSession = { stopSessionCount += 1 },
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        clock = MutableTestClock(initialMs = 0L)
        createdSessionCount = 0
        createdSessions.clear()
        toggleMuteCount = 0
        presetDeltas.clear()
        shiftDeltas.clear()
        stopSessionCount = 0
        controller = HandlebarMediaSessionController(
            context = context,
            clock = clock,
            sessionFactory = { ctx, tag ->
                createdSessionCount += 1
                MediaSession(ctx, tag).also { createdSessions += it }
            },
        )
    }

    @After
    fun tearDown() {
        controller.deactivate()
    }

    @Test
    fun presetSwitchModeMapsMediaButtonEventsAndConfiguresPlaybackState() {
        controller.activate(HandlebarRemoteMode.PRESET_SWITCH, callbacks)

        assertTrue(controller.isActive)
        assertEquals(HandlebarRemoteMode.PRESET_SWITCH, controller.currentMode)
        assertEquals(1, createdSessionCount)

        val session = requireNotNull(controller.activeMediaSession)
        assertTrue(session.isActive)
        val playbackState = requireNotNull(controller.activePlaybackState)
        assertEquals(PlaybackState.STATE_PLAYING, playbackState.state)
        assertEquals(
            HandlebarMediaSessionController.SUPPORTED_PLAYBACK_ACTIONS,
            playbackState.actions,
        )
        assertTrue((playbackState.actions and PlaybackState.ACTION_PLAY_PAUSE) != 0L)
        assertTrue((playbackState.actions and PlaybackState.ACTION_PLAY) != 0L)
        assertTrue((playbackState.actions and PlaybackState.ACTION_PAUSE) != 0L)
        assertTrue((playbackState.actions and PlaybackState.ACTION_SKIP_TO_NEXT) != 0L)
        assertTrue((playbackState.actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0L)
        assertTrue((playbackState.actions and PlaybackState.ACTION_STOP) != 0L)

        val callback = requireNotNull(controller.sessionCallback)

        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_NEXT)))
        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_PREVIOUS)))
        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)))
        clock.advanceMs(120L)
        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_PLAY)))
        clock.advanceMs(120L)
        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_PAUSE)))
        clock.advanceMs(120L)
        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_HEADSETHOOK)))
        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_STOP)))

        assertEquals(listOf(+1, -1), presetDeltas)
        assertTrue(shiftDeltas.isEmpty())
        assertEquals(4, toggleMuteCount)
        assertEquals(1, stopSessionCount)
    }

    @Test
    fun manualShiftModeMapsNextAndPrevToManualShiftWithoutPresetCycle() {
        controller.activate(HandlebarRemoteMode.MANUAL_SHIFT, callbacks)

        assertTrue(controller.isActive)
        assertEquals(HandlebarRemoteMode.MANUAL_SHIFT, controller.currentMode)

        val callback = requireNotNull(controller.sessionCallback)

        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_NEXT)))
        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_PREVIOUS)))

        clock.advanceMs(120L)
        callback.onSkipToNext()
        callback.onSkipToPrevious()

        assertEquals(listOf(+1, -1, +1, -1), shiftDeltas)
        assertTrue(presetDeltas.isEmpty())
    }

    @Test
    fun standardCallbackOverridesWorkAndDoNotDoubleFireWithMediaButtonEvent() {
        controller.activate(HandlebarRemoteMode.PRESET_SWITCH, callbacks)
        val callback = requireNotNull(controller.sessionCallback)

        // Direct MediaSession.Callback transport invocations
        callback.onPlay()
        clock.advanceMs(120L)
        callback.onPause()
        callback.onSkipToNext()
        callback.onSkipToPrevious()
        callback.onStop()

        assertEquals(2, toggleMuteCount)
        assertEquals(listOf(+1, -1), presetDeltas)
        assertEquals(1, stopSessionCount)

        // Combined KeyEvent + Callback within debounce window must not double-fire
        clock.advanceMs(120L)
        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_NEXT)))
        callback.onSkipToNext()
        assertEquals(listOf(+1, -1, +1), presetDeltas)
    }

    @Test
    fun liveUpdateModeSwitchesBetweenActiveModesReleasesOnOffAndReactivatesCleanly() {
        controller.activate(HandlebarRemoteMode.PRESET_SWITCH, callbacks)
        val firstSession = requireNotNull(controller.activeMediaSession)
        val firstCallback = requireNotNull(controller.sessionCallback)

        // Switch PRESET_SWITCH -> MANUAL_SHIFT in place without tearing down session
        controller.updateMode(HandlebarRemoteMode.MANUAL_SHIFT)
        assertTrue(controller.isActive)
        assertEquals(HandlebarRemoteMode.MANUAL_SHIFT, controller.currentMode)
        assertEquals(1, createdSessionCount)
        assertSame(firstSession, controller.activeMediaSession)

        assertTrue(firstCallback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_NEXT)))
        assertEquals(listOf(+1), shiftDeltas)
        assertTrue(presetDeltas.isEmpty())

        // Switch -> OFF immediately releases session so Spotify/music apps reclaim buttons
        controller.updateMode(HandlebarRemoteMode.OFF)
        assertFalse(controller.isActive)
        assertEquals(HandlebarRemoteMode.OFF, controller.currentMode)
        assertNull(controller.activeMediaSession)
        assertNull(controller.activePlaybackState)
        assertFalse(firstSession.isActive)

        // Stale callback from released session is ignored
        clock.advanceMs(200L)
        assertFalse(firstCallback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_NEXT)))
        firstCallback.onPlay()
        assertEquals(listOf(+1), shiftDeltas)
        assertEquals(0, toggleMuteCount)

        // Switch OFF -> PRESET_SWITCH re-activates cleanly with a new session
        controller.updateMode(HandlebarRemoteMode.PRESET_SWITCH)
        assertTrue(controller.isActive)
        assertEquals(HandlebarRemoteMode.PRESET_SWITCH, controller.currentMode)
        assertEquals(2, createdSessionCount)
        val secondSession = requireNotNull(controller.activeMediaSession)
        assertNotSame(firstSession, secondSession)
        assertTrue(secondSession.isActive)

        val secondCallback = requireNotNull(controller.sessionCallback)
        assertTrue(secondCallback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_PREVIOUS)))
        assertEquals(listOf(-1), presetDeltas)
    }

    @Test
    fun activateOffCreatesNoSessionAndAllowsLiveUpdateModeLater() {
        controller.activate(HandlebarRemoteMode.OFF, callbacks)

        assertFalse(controller.isActive)
        assertEquals(HandlebarRemoteMode.OFF, controller.currentMode)
        assertEquals(0, createdSessionCount)
        assertNull(controller.activeMediaSession)
        assertNull(controller.sessionCallback)

        // Live switch from OFF -> MANUAL_SHIFT activates using registered callbacks
        controller.updateMode(HandlebarRemoteMode.MANUAL_SHIFT)
        assertTrue(controller.isActive)
        assertEquals(HandlebarRemoteMode.MANUAL_SHIFT, controller.currentMode)
        assertEquals(1, createdSessionCount)

        val callback = requireNotNull(controller.sessionCallback)
        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_NEXT)))
        assertEquals(listOf(+1), shiftDeltas)

        // Re-activating with OFF releases the active session
        val activeSession = requireNotNull(controller.activeMediaSession)
        controller.activate(HandlebarRemoteMode.OFF, callbacks)
        assertFalse(controller.isActive)
        assertFalse(activeSession.isActive)
        assertNull(controller.activeMediaSession)
    }

    @Test
    fun actionUpRepeatAndUnsupportedEventsAreIgnored() {
        controller.activate(HandlebarRemoteMode.PRESET_SWITCH, callbacks)
        val callback = requireNotNull(controller.sessionCallback)

        val actionUp = mediaKeyIntent(
            keyCode = KeyEvent.KEYCODE_MEDIA_NEXT,
            action = KeyEvent.ACTION_UP,
            repeatCount = 0,
        )
        val repeatedDown = mediaKeyIntent(
            keyCode = KeyEvent.KEYCODE_MEDIA_NEXT,
            action = KeyEvent.ACTION_DOWN,
            repeatCount = 2,
        )
        val unsupportedKey = mediaKeyIntent(
            keyCode = KeyEvent.KEYCODE_VOLUME_UP,
            action = KeyEvent.ACTION_DOWN,
            repeatCount = 0,
        )
        val missingExtra = Intent(Intent.ACTION_MEDIA_BUTTON)

        assertFalse(callback.onMediaButtonEvent(actionUp))
        assertFalse(callback.onMediaButtonEvent(repeatedDown))
        assertFalse(callback.onMediaButtonEvent(unsupportedKey))
        assertFalse(callback.onMediaButtonEvent(missingExtra))

        assertTrue(presetDeltas.isEmpty())
        assertTrue(shiftDeltas.isEmpty())
        assertEquals(0, toggleMuteCount)
        assertEquals(0, stopSessionCount)
    }

    @Test
    fun rapid50msDoublePressIsDebouncedToSingleCallbackAndFiresAfter120ms() {
        controller.activate(HandlebarRemoteMode.PRESET_SWITCH, callbacks)
        val callback = requireNotNull(controller.sessionCallback)

        // Initial press at t = 0 ms fires
        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_NEXT)))
        assertEquals(listOf(+1), presetDeltas)

        // Rapid bounce at t = 50 ms is debounced (consumed so it doesn't leak, but no 2nd dispatch)
        clock.advanceMs(50L)
        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_NEXT)))
        assertEquals(listOf(+1), presetDeltas)

        // Still inside 120 ms window at t = 119 ms -> still debounced
        clock.advanceMs(69L)
        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_NEXT)))
        assertEquals(listOf(+1), presetDeltas)

        // Exactly at 120 ms -> fires again
        clock.advanceMs(1L)
        assertTrue(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_NEXT)))
        assertEquals(listOf(+1, +1), presetDeltas)
    }

    @Test
    fun eventsAfterDeactivateAreIgnoredAndRepeatedDeactivateIsIdempotent() {
        // Calling deactivate before ever activating must not crash
        controller.deactivate()
        controller.deactivate()
        assertFalse(controller.isActive)
        assertEquals(0, createdSessionCount)

        controller.activate(HandlebarRemoteMode.PRESET_SWITCH, callbacks)
        val session = requireNotNull(controller.activeMediaSession)
        val callback = requireNotNull(controller.sessionCallback)

        controller.deactivate()
        // Calling deactivate multiple times after active session must remain idempotent
        controller.deactivate()
        controller.deactivate()

        assertFalse(controller.isActive)
        assertEquals(HandlebarRemoteMode.OFF, controller.currentMode)
        assertFalse(session.isActive)
        assertNull(controller.activeMediaSession)
        assertNull(controller.sessionCallback)
        assertNull(controller.activePlaybackState)

        // Stale KeyEvents and transport callbacks after deactivate are ignored
        assertFalse(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_NEXT)))
        assertFalse(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_PREVIOUS)))
        assertFalse(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)))
        assertFalse(callback.onMediaButtonEvent(mediaKeyIntent(KeyEvent.KEYCODE_MEDIA_STOP)))
        callback.onPlay()
        callback.onPause()
        callback.onSkipToNext()
        callback.onSkipToPrevious()
        callback.onStop()

        // updateMode after deactivate must not resurrect a session without a fresh activate()
        controller.updateMode(HandlebarRemoteMode.PRESET_SWITCH)
        assertFalse(controller.isActive)
        assertEquals(1, createdSessionCount)

        assertTrue(presetDeltas.isEmpty())
        assertTrue(shiftDeltas.isEmpty())
        assertEquals(0, toggleMuteCount)
        assertEquals(0, stopSessionCount)
    }

    private fun mediaKeyIntent(
        keyCode: Int,
        action: Int = KeyEvent.ACTION_DOWN,
        repeatCount: Int = 0,
    ): Intent {
        val event = KeyEvent(0L, 0L, action, keyCode, repeatCount)
        return Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, event)
    }

    private class MutableTestClock(initialMs: Long) : MonotonicClock {
        private var currentNanos: Long = initialMs * 1_000_000L

        override fun nowNanos(): Long = currentNanos

        fun advanceMs(deltaMs: Long) {
            currentNanos += deltaMs * 1_000_000L
        }
    }
}
