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
    fun oledDefaultsToNeonGreenAndPassesAllWcagThresholds() {
        assertEquals(Color.Black, resolveCockpitColorScheme().background)
        assertEquals(Color(0xFFBAFF30), resolveCockpitColorScheme().primary)
        assertEquals(Color(0xFFBAFF30), resolveCockpitExtendedColors().bezelAccent)
        verifyBasePaletteContrast(
            label = "NIGHT_OLED",
            scheme = CockpitNightOledColorScheme,
            ext = CockpitNightOledExtendedColors,
        )
    }

    @Test
    fun allAccentPresetsPassContrastAndKeepStopAndPeak60Immutable() {
        val baseExt = CockpitNightOledExtendedColors
        assertEquals(
            listOf(
                CockpitAccentPreset.NEON_GREEN,
                CockpitAccentPreset.CYBER_BLUE,
                CockpitAccentPreset.AMBER_ORANGE,
                CockpitAccentPreset.CRIMSON_RED,
            ),
            CockpitAccentPreset.entries,
        )
        for (preset in CockpitAccentPreset.entries) {
            val scheme = resolveCockpitColorScheme(preset)
            val ext = resolveCockpitExtendedColors(preset)
            val tag = "OLED/$preset"

            verifyBasePaletteContrast(tag, scheme, ext)
            assertEquals("$tag background", Color.Black, scheme.background)
            assertEquals("$tag scheme.primary matches ext.accent", ext.accent, scheme.primary)
            assertEquals("$tag bezel matches accent", ext.accent, ext.bezelAccent)
            assertContrast("$tag speed arc/dark bezel track", ext.bezelAccent, Color(0xFF211614), 3.0)
            assertContrast("$tag onAccent/accent", ext.onAccent, ext.accent, 4.5)
            assertEquals("$tag stopContainer immutable", baseExt.stopContainer, ext.stopContainer)
            assertEquals("$tag gaugePeak60 immutable", baseExt.gaugePeak60, ext.gaugePeak60)
            assertEquals("$tag resumeContainer immutable", baseExt.resumeContainer, ext.resumeContainer)
        }
    }

    @Test
    fun fourPresetAccentsResolveToDistinctHighContrastTokens() {
        val baseScheme = CockpitNightOledColorScheme
        val resolvedAccents = CockpitAccentPreset.entries.map { preset ->
            val resolved = resolveCockpitAccent(preset)
            val tag = "OLED preset $preset"
            assertContrast("$tag vs bg", resolved.accent, baseScheme.background, 3.0)
            assertContrast("$tag vs surfHigh", resolved.accent, baseScheme.surfaceContainerHigh, 3.0)
            assertContrast("$tag onAccent", resolved.onAccent, resolved.accent, 4.5)
            assertContrast("$tag onAccentContainer", resolved.onAccentContainer, resolved.accentContainer, 4.5)
            resolved.accent
        }
        assertEquals(4, resolvedAccents.size)
        assertEquals(4, resolvedAccents.toSet().size)
    }
}
