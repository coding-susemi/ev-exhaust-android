package com.evexhaust.android.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.MotionTelemetry
import com.evexhaust.android.R
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.storage.ExhaustPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class Nano3CockpitLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun clusterIdleAndInlineVolumeAreAlignedAndActionableWithoutScrolling() {
        var state by mutableStateOf(
            RiderDashboardUiState(
                telemetry = RideUiTelemetry(isRunning = false, isUserMuted = false),
                preferences = ExhaustPreferences(userVolume = 0.8f, idleEngineSoundEnabled = false),
            ),
        )
        var muteClicks = 0
        var idleToggled: Boolean? = null
        var ignitionToggles = 0

        composeRule.setContent {
            EvExhaustTheme {
                Box(Modifier.requiredSize(360.dp, 640.dp)) {
                    EvExhaustDashboardScreen(
                        state = state,
                        actions = DashboardActions(
                            onToggleStartStop = {
                                ignitionToggles++
                                val nextRunning = !state.telemetry.isRunning
                                state = state.copy(
                                    telemetry = state.telemetry.copy(
                                        isRunning = nextRunning,
                                        motionTelemetry = MotionTelemetry.stopped().copy(
                                            speedKmh = if (nextRunning) 52.8f else 0f,
                                            motionState = if (nextRunning) MotionState.MOVING else MotionState.STOPPED_MUTED,
                                        ),
                                    ),
                                )
                            },
                            onToggleMute = {
                                muteClicks++
                                state = state.copy(
                                    telemetry = state.telemetry.copy(isUserMuted = !state.telemetry.isUserMuted),
                                )
                            },
                            onToggleIdleEngineSound = { enabled ->
                                idleToggled = enabled
                                state = state.copy(
                                    preferences = state.preferences.copy(idleEngineSoundEnabled = enabled),
                                )
                            },
                        ),
                    )
                }
            }
        }

        composeRule.onNodeWithTag(DashboardTestTags.RIDER_ACTION_DOCK).assertDoesNotExist()

        val ignitionNode = composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            .assert(hasAnyAncestor(hasTestTag(DashboardTestTags.TELEMETRY_HERO_CARD)))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertContentDescriptionEquals("시동 켜기")
            .assertIsDisplayed()
            .assertTextContains("터치하여 시작")
        composeRule.onNodeWithText("시동 ON", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.IGNITION_POWER_GLYPH, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(DashboardTestTags.IGNITION_STATUS_PILL).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT).assertDoesNotExist()

        val ignitionBounds = ignitionNode.getUnclippedBoundsInRoot()
        assertTrue("Gauge ignition dial must be large tactile target: $ignitionBounds", ignitionBounds.width >= 150.dp && ignitionBounds.height >= 150.dp)

        ignitionNode.performClick()
        assertEquals(1, ignitionToggles)
        ignitionNode.assertContentDescriptionEquals("시동 끄기")
        composeRule.onNodeWithTag(DashboardTestTags.IGNITION_POWER_GLYPH, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.IGNITION_STOP_HINT_PILL).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT)
            .assertIsDisplayed()
            .assertTextContains("52.8")

        ignitionNode.performClick()
        assertEquals(2, ignitionToggles)
        ignitionNode
            .assertContentDescriptionEquals("시동 켜기")
            .assertTextContains("터치하여 시작")
        composeRule.onNodeWithText("시동 ON", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT).assertDoesNotExist()

        val volRowNode = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_MUTE_ROW)
        val muteNode = composeRule.onNodeWithTag(DashboardTestTags.MUTE_BUTTON)
            .assert(hasAnyAncestor(hasTestTag(DashboardTestTags.VOLUME_MUTE_ROW)))
        val sliderNode = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_SLIDER)
            .assert(hasAnyAncestor(hasTestTag(DashboardTestTags.VOLUME_MUTE_ROW)))
        val pctNode = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_PERCENT_TEXT)
            .assert(hasAnyAncestor(hasTestTag(DashboardTestTags.VOLUME_MUTE_ROW)))
            .assertTextContains("80%")

        val volRowBounds = volRowNode.getUnclippedBoundsInRoot()
        val muteBounds = muteNode.getUnclippedBoundsInRoot()
        val sliderBounds = sliderNode.getUnclippedBoundsInRoot()
        val pctBounds = pctNode.getUnclippedBoundsInRoot()
        val idleRowNode = composeRule.onNodeWithTag(DashboardTestTags.IDLE_ENGINE_ROW)
        val idleSwitchNode = composeRule.onNodeWithTag(DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH)
            .assert(hasAnyAncestor(hasTestTag(DashboardTestTags.IDLE_ENGINE_ROW)))
            .assert(hasAnyAncestor(hasTestTag(DashboardTestTags.TELEMETRY_HERO_CARD)))
            .assert(!hasAnyAncestor(hasTestTag(DashboardTestTags.START_STOP_BUTTON)))
            .assertContentDescriptionEquals("정차 배기음")
            .assertIsOff()
        val idleRowBounds = idleRowNode.getUnclippedBoundsInRoot()
        val idleSwitchBounds = idleSwitchNode.getUnclippedBoundsInRoot()

        val muteCenterY = (muteBounds.top.value + muteBounds.bottom.value) / 2f
        val sliderCenterY = (sliderBounds.top.value + sliderBounds.bottom.value) / 2f
        val pctCenterY = (pctBounds.top.value + pctBounds.bottom.value) / 2f
        assertTrue("Mute and slider must share 1 row: $muteBounds vs $sliderBounds", abs(muteCenterY - sliderCenterY) <= 10f)
        assertTrue("Percent and slider must share 1 row: $pctBounds vs $sliderBounds", abs(pctCenterY - sliderCenterY) <= 10f)
        assertTrue("Horizontal order mute -> slider -> pct", muteBounds.right <= sliderBounds.left + 2.dp && sliderBounds.right <= pctBounds.left + 2.dp)
        val preset = composeRule.onNodeWithTag("preset_selector").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Idle is below gauge", idleRowBounds.top >= ignitionBounds.bottom)
        assertTrue("Selector is between cluster and volume", ignitionBounds.bottom <= preset.top && preset.bottom <= volRowBounds.top)
        assertTrue("Idle follows volume", volRowBounds.bottom <= idleRowBounds.top)
        assertTrue("Idle target", idleSwitchBounds.height >= 48.dp && idleSwitchBounds.width >= 48.dp)
        assertTrue("Mute target", muteBounds.height >= 48.dp && muteBounds.width >= 48.dp)
        assertTrue("Idle switch inside idle row", idleSwitchBounds.top >= idleRowBounds.top && idleSwitchBounds.bottom <= idleRowBounds.bottom)

        muteNode.assertIsDisplayed().assertContentDescriptionEquals("음소거").performClick()
        assertEquals(1, muteClicks)
        muteNode.assertContentDescriptionEquals("음소거 해제")

        idleSwitchNode.assertIsDisplayed().performClick().assertIsOn()
        assertEquals(true, idleToggled)
    }

    @Test
    fun mutedLargeFontKeepsSingleRowAlignmentZeroOverlapAndClearStopHint() {
        val state = RiderDashboardUiState(
            telemetry = RideUiTelemetry(
                isRunning = true,
                isUserMuted = true,
                motionTelemetry = MotionTelemetry.stopped().copy(speedKmh = 52.8f, motionState = MotionState.MOVING),
            ),
            preferences = ExhaustPreferences(userVolume = 0.75f, idleEngineSoundEnabled = true),
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 1.3f)) {
                EvExhaustTheme {
                    Box(Modifier.requiredSize(360.dp, 640.dp)) {
                        EvExhaustDashboardScreen(state = state, actions = DashboardActions())
                    }
                }
            }
        }

        composeRule.onNodeWithTag(DashboardTestTags.RIDER_ACTION_DOCK).assertDoesNotExist()

        val muteBounds = composeRule.onNodeWithTag(DashboardTestTags.MUTE_BUTTON).getUnclippedBoundsInRoot()
        val sliderBounds = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_SLIDER).getUnclippedBoundsInRoot()
        val pctBounds = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_PERCENT_TEXT).getUnclippedBoundsInRoot()
        val idleRowBounds = composeRule.onNodeWithTag(DashboardTestTags.IDLE_ENGINE_ROW).getUnclippedBoundsInRoot()
        val volRowBounds = composeRule.onNodeWithTag(DashboardTestTags.VOLUME_MUTE_ROW).getUnclippedBoundsInRoot()

        assertTrue("Mute >= 48dp at 1.3x: $muteBounds", muteBounds.height >= 48.dp)
        assertTrue("Slider remains usable width at 1.3x: $sliderBounds", sliderBounds.width >= 90.dp)
        assertTrue("Mute right <= slider left at 1.3x", muteBounds.right <= sliderBounds.left + 2.dp)
        assertTrue("Slider right <= pct left at 1.3x", sliderBounds.right <= pctBounds.left + 2.dp)
        assertTrue("Volume and idle rows do not overlap at 1.3x", volRowBounds.bottom <= idleRowBounds.top)
        assertTrue("All controls visible at 1.3x", volRowBounds.bottom <= 640.dp && idleRowBounds.bottom <= 640.dp)
        composeRule.onNodeWithTag(DashboardTestTags.IDLE_ENGINE_SOUND_SWITCH).assertIsDisplayed().assertIsOn()

        val gaugeBounds = composeRule.onNodeWithTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS).getUnclippedBoundsInRoot()
        val speedBounds = composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT).getUnclippedBoundsInRoot()
        val gearBounds = composeRule.onNodeWithTag(DashboardTestTags.GEAR_SHIFT_SLOT, useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        composeRule.onNodeWithTag(DashboardTestTags.IGNITION_STOP_HINT_PILL, useUnmergedTree = true).assertDoesNotExist()
        assertTrue(
            "Gear shift slot must sit cleanly above speed readout at 1.3x: $gearBounds vs $speedBounds",
            gearBounds.bottom <= speedBounds.top + 1.dp,
        )
        assertTrue(
            "Gear shift slot must remain inside gauge bounds at 1.3x: $gearBounds vs $gaugeBounds",
            gearBounds.top >= gaugeBounds.top && gearBounds.bottom <= gaugeBounds.bottom,
        )

        composeRule.onNodeWithTag(DashboardTestTags.AUDIO_OUTPUT_VERTICAL_METER)
            .assertIsDisplayed()
            .assertTextContains("MUTE")
        composeRule.onNodeWithTag(DashboardTestTags.START_STOP_BUTTON)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("시동 끄기")
    }

    @Test
    fun hybridArtWebpDrawableResourcesResolveCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val resources = context.resources

        fun readWebpSize(resId: Int): Pair<Int, Int> {
            val drawable = ContextCompat.getDrawable(context, resId)
            assertNotNull("Drawable $resId must resolve", drawable)
            val bytes = resources.openRawResource(resId).use { it.readBytes() }
            assertTrue("WebP header RIFF", bytes.size >= 30 && String(bytes, 0, 4) == "RIFF")
            assertEquals("WEBP", String(bytes, 8, 4))
            val chunk = String(bytes, 12, 4)
            return when (chunk) {
                "VP8X" -> {
                    val w = 1 + ((bytes[24].toInt() and 0xFF) or ((bytes[25].toInt() and 0xFF) shl 8) or ((bytes[26].toInt() and 0xFF) shl 16))
                    val h = 1 + ((bytes[27].toInt() and 0xFF) or ((bytes[28].toInt() and 0xFF) shl 8) or ((bytes[29].toInt() and 0xFF) shl 16))
                    w to h
                }
                "VP8 " -> {
                    val w = ((bytes[26].toInt() and 0xFF) or ((bytes[27].toInt() and 0xFF) shl 8)) and 0x3FFF
                    val h = ((bytes[28].toInt() and 0xFF) or ((bytes[29].toInt() and 0xFF) shl 8)) and 0x3FFF
                    w to h
                }
                "VP8L" -> {
                    val bits = (bytes[21].toInt() and 0xFF) or
                        ((bytes[22].toInt() and 0xFF) shl 8) or
                        ((bytes[23].toInt() and 0xFF) shl 16) or
                        ((bytes[24].toInt() and 0xFF) shl 24)
                    val w = (bits and 0x3FFF) + 1
                    val h = ((bits ushr 14) and 0x3FFF) + 1
                    w to h
                }
                else -> throw AssertionError("Unsupported WebP chunk: $chunk")
            }
        }

        val (bezelW, bezelH) = readWebpSize(R.drawable.cockpit_gauge_bezel)
        val (bgW, bgH) = readWebpSize(R.drawable.cockpit_bg_carbon)
        val (cardW, cardH) = readWebpSize(R.drawable.cockpit_metal_card_bg)
        listOf(
            R.drawable.cockpit_idle_wide, R.drawable.cockpit_key_on, R.drawable.cockpit_key_on_wide,
            R.drawable.cockpit_metal_card_bg_wide, R.drawable.cockpit_mute,
        ).forEach { id ->
            val (width, height) = readWebpSize(id)
            assertTrue("Empty cockpit key: $id", width > 0 && height > 0)
        }

        assertTrue("bezel square 1:1 >= 768px: ${bezelW}x$bezelH", bezelW == bezelH && bezelW >= 768)
        assertTrue("carbon portrait 9:16: ${bgW}x$bgH", bgH > bgW && bgW >= 720)
        assertTrue("metal card landscape: ${cardW}x$cardH", cardW > cardH && cardW >= 512)
    }
}
