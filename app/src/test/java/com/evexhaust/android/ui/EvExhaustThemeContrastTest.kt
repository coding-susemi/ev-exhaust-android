package com.evexhaust.android.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.evexhaust.android.storage.CockpitAccentPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EvExhaustThemeContrastTest {

    private fun relativeLuminance(color: Color): Double {
        fun linearize(channel: Float): Double {
            val c = channel.toDouble().coerceIn(0.0, 1.0)
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)
    }

    private fun wcagContrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun assertContrast(label: String, fg: Color, bg: Color, minRatio: Double) {
        val ratio = wcagContrastRatio(fg, bg)
        assertTrue(
            "$label contrast %.2f:1 is below required %.1f:1".format(ratio, minRatio),
            ratio >= minRatio,
        )
    }

    private fun verifyBasePaletteContrast(
        label: String,
        scheme: ColorScheme,
        ext: CockpitExtendedColors,
    ) {
        // Body text pairs >= 4.5:1 (tokens doc section 2.3)
        assertContrast("$label onBackground/background", scheme.onBackground, scheme.background, 4.5)
        assertContrast("$label onSurface/surface", scheme.onSurface, scheme.surface, 4.5)
        assertContrast("$label onSurface/surfaceContainerHigh", scheme.onSurface, scheme.surfaceContainerHigh, 4.5)
        assertContrast("$label onSurface/surfaceContainerHighest", scheme.onSurface, scheme.surfaceContainerHighest, 4.5)
        assertContrast("$label onSurfaceVariant/background", scheme.onSurfaceVariant, scheme.background, 4.5)
        assertContrast("$label onSurfaceVariant/surface", scheme.onSurfaceVariant, scheme.surface, 4.5)
        assertContrast("$label onSurfaceVariant/surfaceContainerHigh", scheme.onSurfaceVariant, scheme.surfaceContainerHigh, 4.5)
        assertContrast("$label onPrimary/primary", scheme.onPrimary, scheme.primary, 4.5)
        assertContrast("$label onPrimaryContainer/primaryContainer", scheme.onPrimaryContainer, scheme.primaryContainer, 4.5)
        assertContrast("$label onSecondary/secondary", scheme.onSecondary, scheme.secondary, 4.5)
        assertContrast("$label onSecondaryContainer/secondaryContainer", scheme.onSecondaryContainer, scheme.secondaryContainer, 4.5)
        assertContrast("$label onTertiary/tertiary", scheme.onTertiary, scheme.tertiary, 4.5)
        assertContrast("$label onTertiaryContainer/tertiaryContainer", scheme.onTertiaryContainer, scheme.tertiaryContainer, 4.5)
        assertContrast("$label onError/error", scheme.onError, scheme.error, 4.5)
        assertContrast("$label onErrorContainer/errorContainer", scheme.onErrorContainer, scheme.errorContainer, 4.5)
        assertContrast("$label resumeContent/resumeContainer", ext.resumeContent, ext.resumeContainer, 4.5)
        assertContrast("$label onStop/stopContainer", ext.onStop, ext.stopContainer, 4.5)

        // Large text / non-text UI pairs >= 3.0:1
        assertContrast("$label primary/background", scheme.primary, scheme.background, 3.0)
        assertContrast("$label primary/surfaceContainerHigh", scheme.primary, scheme.surfaceContainerHigh, 3.0)
        assertContrast("$label gaugePeak60/background", ext.gaugePeak60, scheme.background, 3.0)
        assertContrast("$label gaugePeak60/surfaceContainerHigh", ext.gaugePeak60, scheme.surfaceContainerHigh, 3.0)
        assertContrast("$label gaugeThrottle/background", ext.gaugeThrottle, scheme.background, 3.0)
        assertContrast("$label gaugeDecel/background", ext.gaugeDecel, scheme.background, 3.0)
        assertContrast("$label outline/background", scheme.outline, scheme.background, 3.0)
        assertContrast("$label outline/surfaceContainerHigh", scheme.outline, scheme.surfaceContainerHigh, 3.0)
        assertContrast("$label cutCornerStroke/surface", ext.cutCornerStroke, scheme.surface, 3.0)
        assertContrast("$label stopContainer/background", ext.stopContainer, scheme.background, 3.0)
        assertContrast("$label stopContainer/surface", ext.stopContainer, scheme.surface, 3.0)
        assertContrast("$label resumeContainer/background", ext.resumeContainer, scheme.background, 3.0)
        assertContrast("$label resumeContainer/surface", ext.resumeContainer, scheme.surface, 3.0)

        // Non-red Resume safety rule
        assertNotEquals("$label resumeContainer must not equal error", scheme.error, ext.resumeContainer)
        assertNotEquals("$label resumeContainer must not equal stopContainer", ext.stopContainer, ext.resumeContainer)
    }

    @Test
    fun nightOledAndDayHighContrastPalettesPassAllWcagThresholds() {
        verifyBasePaletteContrast(
            label = "NIGHT_OLED",
            scheme = CockpitNightOledColorScheme,
            ext = CockpitNightOledExtendedColors,
        )
        verifyBasePaletteContrast(
            label = "DAY_HIGH_CONTRAST",
            scheme = CockpitDayHighContrastColorScheme,
            ext = CockpitDayHighContrastExtendedColors,
        )
    }

    @Test
    fun allBuiltInAccentPresetsPassContrastAndKeepStopAndPeak60Immutable() {
        val builtIns = listOf(
            CockpitAccentPreset.NEON_GREEN,
            CockpitAccentPreset.CYBER_BLUE,
            CockpitAccentPreset.AMBER_ORANGE,
            CockpitAccentPreset.CRIMSON_RED,
        )

        for (darkTheme in listOf(true, false)) {
            val baseScheme = if (darkTheme) CockpitNightOledColorScheme else CockpitDayHighContrastColorScheme
            val baseExt = if (darkTheme) CockpitNightOledExtendedColors else CockpitDayHighContrastExtendedColors
            val themeLabel = if (darkTheme) "NIGHT_OLED" else "DAY_HIGH_CONTRAST"

            for (preset in builtIns) {
                val scheme = resolveCockpitColorScheme(darkTheme = darkTheme, accentPreset = preset)
                val ext = resolveCockpitExtendedColors(darkTheme = darkTheme, accentPreset = preset)
                val tag = "$themeLabel/$preset"

                assertEquals("$tag scheme.primary matches ext.accent", ext.accent, scheme.primary)
                assertContrast("$tag accent/background", ext.accent, baseScheme.background, 3.0)
                assertContrast("$tag accent/surfaceContainerHigh", ext.accent, baseScheme.surfaceContainerHigh, 3.0)
                assertContrast("$tag speed arc/dark bezel track", ext.bezelAccent, Color(0xFF211614), 3.0)
                assertContrast("$tag onAccent/accent", ext.onAccent, ext.accent, 4.5)
                assertContrast("$tag onAccentContainer/accentContainer", scheme.onPrimaryContainer, scheme.primaryContainer, 4.5)

                // Accent must never mutate Stop fill, Resume fill, or 60 km/h peak marker
                assertEquals("$tag stopContainer immutable", baseExt.stopContainer, ext.stopContainer)
                assertEquals("$tag gaugePeak60 immutable", baseExt.gaugePeak60, ext.gaugePeak60)
                assertEquals("$tag resumeContainer immutable", baseExt.resumeContainer, ext.resumeContainer)
                assertNotEquals("$tag resumeContainer != error", scheme.error, ext.resumeContainer)
            }
        }
    }

    @Test
    fun customAccentHandlesInvalidLowContrastAndValidHexDeterministically() {
        val nightNeon = resolveCockpitAccent(darkTheme = true, preset = CockpitAccentPreset.NEON_GREEN, customHex = null)
        val dayNeon = resolveCockpitAccent(darkTheme = false, preset = CockpitAccentPreset.NEON_GREEN, customHex = null)

        // Invalid custom hex falls back to NEON_GREEN
        assertEquals(nightNeon, resolveCockpitAccent(true, CockpitAccentPreset.CUSTOM, null))
        assertEquals(nightNeon, resolveCockpitAccent(true, CockpitAccentPreset.CUSTOM, "bad-hex"))
        assertEquals(dayNeon, resolveCockpitAccent(false, CockpitAccentPreset.CUSTOM, "#12345"))

        // Low-contrast custom hex normalizes to passing contrast or falls back to NEON_GREEN
        val nightLow = resolveCockpitAccent(true, CockpitAccentPreset.CUSTOM, "#111111")
        assertContrast("NIGHT custom #111111 vs bg", nightLow.accent, CockpitNightOledColorScheme.background, 3.0)
        assertContrast("NIGHT custom #111111 vs surfHigh", nightLow.accent, CockpitNightOledColorScheme.surfaceContainerHigh, 3.0)
        assertContrast("NIGHT custom #111111 onAccent", nightLow.onAccent, nightLow.accent, 4.5)
        assertContrast("NIGHT custom #111111 onAccentContainer", nightLow.onAccentContainer, nightLow.accentContainer, 4.5)

        val dayLow = resolveCockpitAccent(false, CockpitAccentPreset.CUSTOM, "#FFFF00")
        assertContrast("DAY custom #FFFF00 vs bg", dayLow.accent, CockpitDayHighContrastColorScheme.background, 3.0)
        assertContrast("DAY custom #FFFF00 vs surfHigh", dayLow.accent, CockpitDayHighContrastColorScheme.surfaceContainerHigh, 3.0)
        assertContrast("DAY custom #FFFF00 onAccent", dayLow.onAccent, dayLow.accent, 4.5)
        assertContrast("DAY custom #FFFF00 onAccentContainer", dayLow.onAccentContainer, dayLow.accentContainer, 4.5)

        // Regular custom hex (#FF00AA) resolves and passes all thresholds on both themes
        for (darkTheme in listOf(true, false)) {
            val baseScheme = if (darkTheme) CockpitNightOledColorScheme else CockpitDayHighContrastColorScheme
            val resolved = resolveCockpitAccent(darkTheme, CockpitAccentPreset.CUSTOM, "#FF00AA")
            val tag = if (darkTheme) "NIGHT #FF00AA" else "DAY #FF00AA"
            assertContrast("$tag vs bg", resolved.accent, baseScheme.background, 3.0)
            assertContrast("$tag vs surfHigh", resolved.accent, baseScheme.surfaceContainerHigh, 3.0)
            assertContrast("$tag onAccent", resolved.onAccent, resolved.accent, 4.5)
            assertContrast("$tag onAccentContainer", resolved.onAccentContainer, resolved.accentContainer, 4.5)
        }
    }
}
