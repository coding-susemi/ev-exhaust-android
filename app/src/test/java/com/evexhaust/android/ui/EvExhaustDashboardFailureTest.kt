package com.evexhaust.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.MotionTelemetry
import com.evexhaust.android.audio.AudioRoutingState
import com.evexhaust.android.audio.RouteBlockCause
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.audio.SafetyAudioState
import com.evexhaust.android.audio.SafetyMuteReason
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.session.SessionError
import com.evexhaust.android.storage.ExhaustPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    @Config(qualifiers = "w360dp-h800dp-mdpi")
    fun stackedBannersKeepTapGaugeIgnitionAndControlTargetsAccessibleAtLargeFont() {
        val state = RiderDashboardUiState(
            gpsPermissionDenied = true,
            notificationPermissionDenied = true,
            telemetry = RideUiTelemetry(isRunning = true),
            safetyState = SafetyAudioState(true, SafetyMuteReason.PHONE_CALL),
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1.3f)) {
                Box(Modifier.size(360.dp, 640.dp).testTag("viewport")) {
                    EvExhaustTheme {
                        EvExhaustDashboardScreen(state, DashboardActions())
                    }
                }
            }
        }
        val viewport = composeRule.onNodeWithTag("viewport").getUnclippedBoundsInRoot()
        assertEquals(360.dp, viewport.width)
        assertEquals(640.dp, viewport.height)
        composeRule.onNodeWithTag(DashboardTestTags.RIDER_ACTION_DOCK).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.GPS_PERMISSION_BANNER).assertExists()
        composeRule.onNodeWithTag(DashboardTestTags.SAFETY_ROUTE_BANNER).assertExists()
        val warning = composeRule.onNodeWithTag(DashboardTestTags.SAFETY_ROUTE_BANNER).getUnclippedBoundsInRoot()
        val resume = composeRule.onNodeWithTag(DashboardTestTags.SAFETY_RESUME_BUTTON)
            .assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Resume must fit above the dial", resume.bottom <= warning.top + 160.dp)
        val ignitionNode = composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            .assertIsDisplayed()
            .assertTextContains("터치 시 정지")
        val stopBounds = ignitionNode.getUnclippedBoundsInRoot()
        assertTrue("START_STOP_BUTTON: $stopBounds", stopBounds.height >= 150.dp && stopBounds.width >= 150.dp)
        listOf(
            DashboardTestTags.MUTE_BUTTON,
            DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH,
        ).forEach { tag ->
            val bounds = composeRule.onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("$tag: $bounds", bounds.height >= 48.dp)
        }
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.NOTIFICATION_PERMISSION_BANNER).assertDoesNotExist()
        composeRule.onNodeWithTag("r05_ride_tab").performClick()
        composeRule.onNodeWithTag(DashboardTestTags.NOTIFICATION_PERMISSION_BANNER).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun optionalAlertIsAbsentAcrossAllOutputStatesAndIgnitionStaysEnabled() {
        val running = RideUiTelemetry(isRunning = true, isExternalRouteAllowed = true)
        val allowed = RiderDashboardUiState(
            telemetry = running,
            routingState = AudioRoutingState(verificationState = RouteVerificationState.VERIFIED_EXTERNAL),
        )
        var state by mutableStateOf(allowed)
        composeRule.setContent {
            EvExhaustTheme {
                EvExhaustDashboardScreen(state, DashboardActions())
            }
        }
        val chime = composeRule.onNodeWithTag("chime_button")
        chime.assertDoesNotExist()
        listOf(
            allowed.copy(telemetry = running.copy(isRunning = false)),
            allowed.copy(telemetry = running.copy(isUserMuted = true)),
            allowed.copy(telemetry = running.copy(isSafetyMuted = true)),
            allowed.copy(routingState = AudioRoutingState(verificationState = RouteVerificationState.PROBING_SILENT)),
            allowed.copy(telemetry = running.copy(isExternalRouteAllowed = false)),
            allowed.copy(telemetry = running.copy(sessionError = SessionError.GPS_PROVIDER_DISABLED)),
        ).forEach { blocked ->
            state = blocked
            chime.assertDoesNotExist()
            composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON).assertIsDisplayed().assertIsEnabled()
        }
        state = allowed
        chime.assertDoesNotExist()
    }

    @Test
    fun stopImmediatelyAfterStartAndRepeatedStopsDispatchEveryTap() {
        var state by mutableStateOf(RiderDashboardUiState())
        var clicks = 0
        composeRule.setContent {
            EvExhaustTheme {
                EvExhaustDashboardScreen(
                    state,
                    DashboardActions(onToggleStartStop = {
                        clicks++
                        if (clicks == 1) {
                            state = state.copy(serviceLifecycleState = ServiceLifecycleState.Starting(state.selectedMode))
                        }
                    }),
                )
            }
        }
        val toggle = composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
        toggle.assertTextContains("시동 ON").performClick()
        assertEquals(1, clicks)
        toggle.assertTextContains("터치 시 정지").performClick()
        assertEquals(2, clicks)

        state = RiderDashboardUiState(telemetry = RideUiTelemetry(isRunning = true))
        toggle.assertTextContains("터치 시 정지").performClick().performClick()
        assertEquals(4, clicks)
    }

    @Test
    fun phoneCallOverridesSimulatorPreviewAndShowsSafetyBanner() {
        var state by mutableStateOf(
            RiderDashboardUiState(
                selectedMode = RideMode.SIMULATOR,
                allowPhoneSpeakerPreview = true,
                telemetry = RideUiTelemetry(mode = RideMode.SIMULATOR, isRunning = true, isExternalRouteAllowed = true),
            ),
        )
        composeRule.setContent {
            EvExhaustTheme {
                EvExhaustDashboardScreen(state, DashboardActions())
            }
        }
        val chip = composeRule.onNodeWithTag(DashboardTestTags.ROUTE_STATUS_CHIP)
        val banner = composeRule.onNodeWithTag(DashboardTestTags.SAFETY_ROUTE_BANNER)
        chip.assertTextContains("실내 미리듣기(폰 스피커)")
        banner.assertDoesNotExist()
        state = state.copy(safetyState = SafetyAudioState(true, SafetyMuteReason.PHONE_CALL))
        chip.assertTextContains("출력 차단됨")
        banner.assertIsDisplayed()
        composeRule.onNodeWithTag("chime_button").assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag("r05_ride_tab").performClick()
        composeRule.onNodeWithText("고급 설정").performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.ROUTING_STATUS_TEXT).performScrollTo().assertTextContains("출력 차단됨")
    }

    @Test
    fun permissionAndSafetyBannersRequireExplicitResume() {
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

        // GPS_PERMISSION_DENIED + notification denied: banners visible, Stop/Start unobstructed.
        composeRule.onNodeWithTag(DashboardTestTags.GPS_PERMISSION_BANNER).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.SETTINGS_BUTTON).performClick()
        composeRule.onNodeWithTag("r05_ride_tab").performClick()
        composeRule.onNodeWithTag(DashboardTestTags.NOTIFICATION_PERMISSION_BANNER).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.CLOSE_SETTINGS).performClick()
        composeRule.onNodeWithTag(DashboardTestTags.GPS_PERMISSION_REQUEST_BUTTON).performScrollTo().performClick()
        composeRule.onNodeWithTag(DashboardTestTags.BANNER_SWITCH_SIMULATOR_BUTTON).performScrollTo().performClick()
        assertEquals(1, gpsPermissionClicks)
        assertEquals(1, switchSimClicks)
        composeRule.onNodeWithTag("chime_button").assertDoesNotExist()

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
        composeRule.onNodeWithTag("chime_button").assertDoesNotExist()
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
        composeRule.onNodeWithTag("chime_button").assertDoesNotExist()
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
        composeRule.onNodeWithTag("chime_button").assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SAFETY_RESUME_BUTTON).performScrollTo().performClick()
        assertEquals(3, resumeClicks)

        // User mute keeps Stop visible.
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
            .assertIsDisplayed()
            .assertTextContains("터치 시 정지")
        composeRule.onNodeWithTag(DashboardTestTags.MUTE_BUTTON)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("음소거 해제")
        composeRule.onNodeWithTag("chime_button").assertDoesNotExist()
    }
}
