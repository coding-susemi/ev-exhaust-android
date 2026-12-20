package com.evexhaust.android.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.MotionTelemetry
import com.evexhaust.android.session.OutputControlState
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.session.SessionError
import com.evexhaust.android.storage.ExhaustPreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private fun idleSlice(
    enabled: Boolean = true,
    running: Boolean = true,
    output: OutputControlState = OutputControlState(),
    error: SessionError = SessionError.NONE,
    speed: Float = 0f,
    stale: Boolean = false,
    motion: MotionState = MotionState.STOPPED_MUTED,
) = RiderDashboardUiState(
    preferences = ExhaustPreferences(idleEngineSoundEnabled = enabled),
    telemetry = RideUiTelemetry(
        isRunning = running,
        isUserMuted = output.isUserMuted,
        isSafetyMuted = output.isSafetyMuted,
        isExternalRouteAllowed = output.isExternalRouteAllowed,
        sessionError = error,
        isMasterOutputEnabled = output.isMasterOutputEnabled(running, error),
        motionTelemetry = MotionTelemetry.stopped().copy(speedKmh = speed, isStale = stale, motionState = motion),
    ),
).toCockpitTelemetrySlice()

class IdleEngineStatusTest {
    @Test
    fun idleRequiresPreferenceFreshMotionAndMasterOutput() {
        assertTrue(idleSlice().isIdleEngineSoundAudible)
        assertFalse(idleSlice(enabled = false).isIdleEngineSoundAudible)
        assertFalse(idleSlice(stale = true).isIdleEngineSoundAudible)
        assertFalse(idleSlice(running = false).isIdleEngineSoundAudible)
        assertFalse(idleSlice(output = OutputControlState(isUserMuted = true)).isIdleEngineSoundAudible)
        assertFalse(idleSlice(output = OutputControlState(isSafetyMuted = true)).isIdleEngineSoundAudible)
        assertFalse(idleSlice(output = OutputControlState(isExternalRouteAllowed = false)).isIdleEngineSoundAudible)
        assertFalse(idleSlice(error = SessionError.GPS_PROVIDER_DISABLED).isIdleEngineSoundAudible)
    }

    @Test
    fun idleUsesInclusiveSynthSpeedLimitAndSanitizesInvalidSpeeds() {
        for (speed in listOf(2f, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertTrue("speed=$speed", idleSlice(speed = speed).isIdleEngineSoundAudible)
        }
        assertFalse(idleSlice(speed = 2.01f).isIdleEngineSoundAudible)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IdleEnginePillTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun motionPillOnlyReplacesStoppedMutedWhenIdleIsAudible() {
        val telemetry = mutableStateOf(idleSlice())
        composeRule.setContent {
            EvExhaustTheme { TelemetryStatus(telemetry, simulator = false) {} }
        }
        val pill = composeRule.onNodeWithTag(DashboardTestTags.MOTION_STATE_PILL)
        pill.assertTextEquals("정차 아이들")

        fun checkLabel(slice: CockpitTelemetrySlice, expected: String) {
            composeRule.runOnIdle { telemetry.value = slice }
            pill.assertTextEquals(expected)
        }

        checkLabel(idleSlice(enabled = false), "정지 음소거")
        checkLabel(idleSlice(running = false), "정지 음소거")
        checkLabel(idleSlice(output = OutputControlState(isUserMuted = true)), "정지 음소거")
        checkLabel(idleSlice(output = OutputControlState(isSafetyMuted = true)), "정지 음소거")
        checkLabel(idleSlice(output = OutputControlState(isExternalRouteAllowed = false)), "정지 음소거")
        checkLabel(idleSlice(stale = true), "정지 음소거")
        checkLabel(idleSlice(speed = 2.01f), "정지 음소거")
        checkLabel(idleSlice(stale = true, motion = MotionState.STALE_FALLBACK), "GPS 신호 끊김")
        checkLabel(idleSlice(motion = MotionState.TAKEOFF_ANTICIPATION), "출발 보정")
        checkLabel(idleSlice(motion = MotionState.MOVING), "주행 중")
        checkLabel(idleSlice(motion = MotionState.COASTING_DECEL), "감속 버블")
        checkLabel(idleSlice(speed = 2f), "정차 아이들")
    }
}
