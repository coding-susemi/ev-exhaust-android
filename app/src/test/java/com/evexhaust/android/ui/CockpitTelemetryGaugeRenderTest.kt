package com.evexhaust.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.avas.core.telemetry.MotionState
import com.evexhaust.android.storage.CockpitAccentPreset
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class CockpitTelemetryGaugeRenderTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersEveryOledAccentAtEachSpeedWithLargeFontWithoutOverlap() {
        val accentState = mutableStateOf(CockpitAccentPreset.NEON_GREEN)
        val telemetryState = mutableStateOf(
            CockpitTelemetrySlice(
                speedKmh = 0f,
                currentRpm = 850f,
                currentGear = 1,
                motionState = MotionState.STOPPED_MUTED,
                isRunning = true,
                isIdleEngineSoundAudible = true,
            ),
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 1.3f)) {
                EvExhaustTheme(
                    accentPreset = accentState.value,
                    accentCustomHex = "#00FFCC",
                ) {
                    Box(Modifier.requiredSize(360.dp, 640.dp)) {
                        TelemetryHeroCard(telemetryState = telemetryState)
                    }
                }
            }
        }

        for (label in listOf("THROTTLE", "AUDIO\nOUTPUT")) {
            val layouts = mutableListOf<TextLayoutResult>()
            composeRule.onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
            val layout = layouts.single()
            assertTrue("$label clipped at ${layout.layoutInput.style.fontSize} in ${layout.size}", !layout.hasVisualOverflow)
        }
        val speeds = listOf(0f, 48f, 60f, 80f)
        for (speed in speeds) {
            for (preset in CockpitAccentPreset.entries) {
                composeRule.runOnIdle {
                    accentState.value = preset
                    telemetryState.value = telemetryState.value.copy(
                        speedKmh = speed,
                        currentRpm = 900f + speed * 75f,
                        currentGear = if (speed >= 55f) 4 else if (speed >= 30f) 3 else 1,
                        motionState = if (speed > 0f) MotionState.MOVING else MotionState.STOPPED_MUTED,
                    )
                }
                composeRule.waitForIdle()
                val gaugeNode = composeRule.onNodeWithTag(DashboardTestTags.COCKPIT_GAUGE_CANVAS)
                val speedNode = composeRule.onNodeWithTag(DashboardTestTags.SPEED_READOUT)
                val thrMeter = composeRule.onNodeWithTag(DashboardTestTags.THROTTLE_VERTICAL_METER)
                val outMeter = composeRule.onNodeWithTag(DashboardTestTags.AUDIO_OUTPUT_VERTICAL_METER)
                gaugeNode.assertIsDisplayed()
                speedNode.assertIsDisplayed()
                thrMeter.assertIsDisplayed()
                outMeter.assertIsDisplayed()
                speedNode.assertTextContains(String.format(java.util.Locale.US, "%.1f", speed))

                val gaugeBounds = gaugeNode.getUnclippedBoundsInRoot()
                val speedBounds = speedNode.getUnclippedBoundsInRoot()
                val thrBounds = thrMeter.getUnclippedBoundsInRoot()
                val outBounds = outMeter.getUnclippedBoundsInRoot()
                assertTrue(
                    "Throttle meter must flank left of gauge without overlap: $thrBounds vs $gaugeBounds",
                    thrBounds.right <= gaugeBounds.left + 1.dp,
                )
                assertTrue(
                    "Audio meter must flank right of gauge without overlap: $outBounds vs $gaugeBounds",
                    outBounds.left >= gaugeBounds.right - 1.dp,
                )
                assertTrue(
                    "Speed readout horizontally outside gauge for $speed/$preset: $speedBounds vs $gaugeBounds",
                    speedBounds.left >= gaugeBounds.left && speedBounds.right <= gaugeBounds.right,
                )
                assertTrue(
                    "Speed readout vertically outside gauge for $speed/$preset: $speedBounds vs $gaugeBounds",
                    speedBounds.top >= gaugeBounds.top && speedBounds.bottom <= gaugeBounds.bottom,
                )
            }
        }
    }
}
