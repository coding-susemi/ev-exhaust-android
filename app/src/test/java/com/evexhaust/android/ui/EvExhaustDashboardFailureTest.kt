package com.evexhaust.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.MotionTelemetry
import com.evexhaust.android.audio.AudioRoutingState
import com.evexhaust.android.audio.RouteBlockCause
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.audio.SafetyAudioState
import com.evexhaust.android.audio.SafetyMuteReason
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.session.SessionError
import com.evexhaust.android.storage.ExhaustPreferences
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EvExhaustDashboardFailureTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun permissionAndSafetyBannersBlockChimeAndRequireExplicitResume() {
        var state by mutableStateOf(
            RiderDashboardUiState(
                selectedMode = RideMode.GPS_RIDE,
                gpsPermissionDenied = true,
                notificationPermissionDenied = true,
                telemetry = RideUiTelemetry(
                    mode = RideMode.GPS_RIDE,
                    isRunning = false,
                    sessionError = SessionError.GPS_PERMISSION_MISSING,
                ),
            ),
        )
        var gpsPermissionClicks = 0
        var switchSimClicks = 0
        var resumeClicks = 0

        composeRule.setContent {
            EvExhaustTheme {
                EvExhaustDashboardScreen(
                    state = state,
                    actions = DashboardActions(
                        onRequestGpsPermission = { gpsPermissionClicks++ },
                        onSwitchToSimulatorFromBanner = { switchSimClicks++ },
                        onRequestResume = { resumeClicks++ },
                    ),
                )
            }
        }

        // GPS_PERMISSION_DENIED + notification denied: banners visible, chime disabled, Stop/Start unobstructed.
        composeRule.onNodeWithTag(DashboardTestTags.GPS_PERMISSION_BANNER).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.NOTIFICATION_PERMISSION_BANNER).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.GPS_PERMISSION_REQUEST_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.BANNER_SWITCH_SIMULATOR_BUTTON).performClick()
        assertEquals(1, gpsPermissionClicks)
        assertEquals(1, switchSimClicks)
        composeRule.onNodeWithTag(DashboardTestTags.CHIME_BUTTON).performScrollTo().assertIsNotEnabled()

        // UNVERIFIED_OR_MISMATCHED_ROUTE
        state = RiderDashboardUiState(
            selectedMode = RideMode.GPS_RIDE,
            telemetry = RideUiTelemetry(isRunning = true, isExternalRouteAllowed = false),
            routingState = AudioRoutingState(
                verificationState = RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH,
                blockCause = RouteBlockCause.UNVERIFIED_OR_MISMATCHED,
            ),
            safetyState = SafetyAudioState(true, SafetyMuteReason.UNVERIFIED_OR_MISMATCHED_ROUTE),
        )
        composeRule.onNodeWithTag(DashboardTestTags.SAFETY_ROUTE_BANNER)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.CHIME_BUTTON).performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag(DashboardTestTags.SAFETY_RESUME_BUTTON)
            .performScrollTo()
            .assertTextContains("다시 켜기(경로 재확인)")
            .performClick()
        assertEquals(1, resumeClicks)

        // BT_DISCONNECTED
        state = state.copy(
            safetyState = SafetyAudioState(true, SafetyMuteReason.BT_DISCONNECTED),
            routingState = AudioRoutingState(
                verificationState = RouteVerificationState.BLOCKED_UNVERIFIED_OR_MISMATCH,
                blockCause = RouteBlockCause.EXTERNAL_DEVICE_REMOVED,
            ),
        )
        composeRule.onNodeWithTag(DashboardTestTags.SAFETY_ROUTE_BANNER).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.CHIME_BUTTON).performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag(DashboardTestTags.SAFETY_RESUME_BUTTON).performScrollTo().performClick()
        assertEquals(2, resumeClicks)

        // Post-call PHONE_CALL latch (even after MODE_NORMAL)
        state = state.copy(
            safetyState = SafetyAudioState(true, SafetyMuteReason.PHONE_CALL),
            routingState = AudioRoutingState(verificationState = RouteVerificationState.VERIFIED_EXTERNAL),
            telemetry = RideUiTelemetry(isRunning = true, isExternalRouteAllowed = true, isSafetyMuted = true),
            preferences = ExhaustPreferences(),
        )
        composeRule.onNodeWithTag(DashboardTestTags.SAFETY_ROUTE_BANNER).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.CHIME_BUTTON).performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag(DashboardTestTags.SAFETY_RESUME_BUTTON).performScrollTo().performClick()
        assertEquals(3, resumeClicks)

        // User-muted state also disables chime while keeping Stop visible (no modal blocking).
        state = RiderDashboardUiState(
            selectedMode = RideMode.GPS_RIDE,
            telemetry = RideUiTelemetry(
                isRunning = true,
                isUserMuted = true,
                isExternalRouteAllowed = true,
                motionTelemetry = MotionTelemetry.stopped().copy(
                    speedMps = 5f,
                    speedKmh = 18f,
                    throttleLoad = 0.4f,
                    motionState = MotionState.MOVING,
                    isExhaustMotionAudible = true,
                    timestampNanos = 1L,
                ),
            ),
            routingState = AudioRoutingState(verificationState = RouteVerificationState.VERIFIED_EXTERNAL),
        )
        composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("주행 정지")
        composeRule.onNodeWithTag(DashboardTestTags.MUTE_BUTTON)
            .performScrollTo()
            .assertTextContains("음소거 해제")
        composeRule.onNodeWithTag(DashboardTestTags.CHIME_BUTTON).performScrollTo().assertIsNotEnabled()
    }
}
