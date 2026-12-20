package com.evexhaust.android.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import com.evexhaust.android.storage.CockpitAccentPreset
import com.evexhaust.android.storage.CockpitThemeMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

object CockpitColors {
    val Background = Color(0xFF0B0E13)
    val Surface = Color(0xFF141922)
    val SurfaceElevated = Color(0xFF1C2330)
    val SurfaceHighest = Color(0xFF263042)
    val Outline = Color(0xFF334155)
    val OutlineSubtle = Color(0xFF253042)

    val TextPrimary = Color(0xFFF4F7FB)
    val TextSecondary = Color(0xFFA8B5C8)
    val TextMuted = Color(0xFF7D8DA4)

    val TelemetryAmber = Color(0xFFF5A623)
    val OnTelemetryAmber = Color(0xFF1A1100)
    val TelemetryAmberContainer = Color(0xFF38270D)
    val OnTelemetryAmberContainer = Color(0xFFFFE0A3)

    val VerifiedEmerald = Color(0xFF2ECC71)
    val OnVerifiedEmerald = Color(0xFF00210E)
    val VerifiedEmeraldContainer = Color(0xFF103321)
    val OnVerifiedEmeraldContainer = Color(0xFFA6F4C5)

    val AlertCoral = Color(0xFFFF6B6B)
    val OnAlertCoral = Color(0xFF2B0404)
    val AlertCoralContainer = Color(0xFF3B171A)
    val OnAlertCoralContainer = Color(0xFFFFD4D4)

    val ProbingSandContainer = Color(0xFF332914)
    val OnProbingSandContainer = Color(0xFFFDE09A)
}

object CockpitSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val thumbTargetMin = 56.dp
    val controlTargetMin = 48.dp
    val hairline = 1.dp
}

object CockpitShapes {
    val card = RoundedCornerShape(16.dp)
    val cutCard = CutCornerShape(topEnd = 10.dp, bottomStart = 10.dp, topStart = 2.dp, bottomEnd = 2.dp)
    val control = CutCornerShape(topEnd = 8.dp, bottomStart = 8.dp, topStart = 2.dp, bottomEnd = 2.dp)
    val pill = RoundedCornerShape(999.dp)
}

@Immutable
data class CockpitExtendedColors(
    val gaugeTrack: Color,
    val gaugePeak60: Color,
    val gaugeThrottle: Color,
    val gaugeDecel: Color,
    val resumeContainer: Color,
    val resumeContent: Color,
    val hudGrid: Color,
    val hudReticle: Color,
    val cutCornerStroke: Color,
    val accent: Color,
    val onAccent: Color,
    val accentContainer: Color,
    val stopContainer: Color,
    val onStop: Color,
    val bezelAccent: Color = accent,
)

@Immutable
internal data class ResolvedCockpitAccent(
    val accent: Color,
    val onAccent: Color,
    val accentContainer: Color,
    val onAccentContainer: Color,
)

val CockpitNightOledColorScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFBAFF30),
    onPrimary = Color(0xFF0A1A00),
    primaryContainer = Color(0xFF1A3800),
    onPrimaryContainer = Color(0xFFD6FF80),
    secondary = Color(0xFF00F392),
    onSecondary = Color(0xFF002112),
    secondaryContainer = Color(0xFF003B23),
    onSecondaryContainer = Color(0xFF7BFFBE),
    tertiary = Color(0xFFFEB300),
    onTertiary = Color(0xFF261800),
    tertiaryContainer = Color(0xFF3D2900),
    onTertiaryContainer = Color(0xFFFFDE99),
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF0E141A),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF161C24),
    onSurfaceVariant = Color(0xFF9BA8AB),
    surfaceContainerHigh = Color(0xFF161C24),
    surfaceContainerHighest = Color(0xFF1C242C),
    outline = Color(0xFF5C6C75),
    outlineVariant = Color(0xFF2A343E),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF2B0002),
    errorContainer = Color(0xFF5C0B10),
    onErrorContainer = Color(0xFFFFDAD6),
)

val CockpitDayHighContrastColorScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF006239),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC8F2DC),
    onPrimaryContainer = Color(0xFF002111),
    secondary = Color(0xFF006278),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCBEBF5),
    onSecondaryContainer = Color(0xFF001F28),
    tertiary = Color(0xFF995500),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE0B8),
    onTertiaryContainer = Color(0xFF2E1700),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF101921),
    surface = Color(0xFFF6F9FC),
    onSurface = Color(0xFF101921),
    surfaceVariant = Color(0xFFEDF2F6),
    onSurfaceVariant = Color(0xFF304254),
    surfaceContainerHigh = Color(0xFFEDF2F6),
    surfaceContainerHighest = Color(0xFFE1E9F0),
    outline = Color(0xFF56687A),
    outlineVariant = Color(0xFF97AABB),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

val CockpitNightOledExtendedColors = CockpitExtendedColors(
    gaugeTrack = Color(0xFF222C36),
    gaugePeak60 = Color(0xFFFEB300),
    gaugeThrottle = Color(0xFF00F392),
    gaugeDecel = Color(0xFF38BDF8),
    resumeContainer = Color(0xFF00B884),
    resumeContent = Color(0xFF001F16),
    hudGrid = Color(0xFF1E2933),
    hudReticle = Color(0xFF485966),
    cutCornerStroke = Color(0xFF5C6C75),
    accent = Color(0xFFBAFF30),
    onAccent = Color(0xFF0A1A00),
    accentContainer = Color(0xFF1A3800),
    stopContainer = Color(0xFFD9262B),
    onStop = Color(0xFFFFFFFF),
)

val CockpitDayHighContrastExtendedColors = CockpitExtendedColors(
    gaugeTrack = Color(0xFFCBD6E2),
    gaugePeak60 = Color(0xFF995500),
    gaugeThrottle = Color(0xFF007343),
    gaugeDecel = Color(0xFF005A8D),
    resumeContainer = Color(0xFF005C4B),
    resumeContent = Color(0xFFFFFFFF),
    hudGrid = Color(0xFFDCE5EE),
    hudReticle = Color(0xFF6E8296),
    cutCornerStroke = Color(0xFF56687A),
    accent = Color(0xFF006239),
    onAccent = Color(0xFFFFFFFF),
    accentContainer = Color(0xFFC8F2DC),
    stopContainer = Color(0xFFC61A1F),
    onStop = Color(0xFFFFFFFF),
)

val LocalCockpitExtendedColors = staticCompositionLocalOf<CockpitExtendedColors> {
    CockpitNightOledExtendedColors
}

fun TextStyle.withTabularNumerals(): TextStyle = copy(fontFeatureSettings = "tnum")

private val CUSTOM_HEX_REGEX = Regex("^#[0-9A-Fa-f]{6}$")
private const val MIN_ACCENT_UI_CONTRAST = 3.0
private const val CUSTOM_LIGHTNESS_STEP = 0.02f
private const val CUSTOM_LIGHTNESS_MAX_STEPS = 30

internal fun resolveCockpitAccent(
    darkTheme: Boolean,
    preset: CockpitAccentPreset,
    customHex: String?,
): ResolvedCockpitAccent = when (preset) {
    CockpitAccentPreset.NEON_GREEN -> neonGreenAccent(darkTheme)
    CockpitAccentPreset.CYBER_BLUE -> if (darkTheme) {
        ResolvedCockpitAccent(
            accent = Color(0xFF00E5FF),
            onAccent = Color(0xFF002026),
            accentContainer = Color(0xFF003640),
            onAccentContainer = Color(0xFF9CF0FF),
        )
    } else {
        ResolvedCockpitAccent(
            accent = Color(0xFF006278),
            onAccent = Color(0xFFFFFFFF),
            accentContainer = Color(0xFFCBEBF5),
            onAccentContainer = Color(0xFF001F28),
        )
    }

    CockpitAccentPreset.AMBER_ORANGE -> if (darkTheme) {
        ResolvedCockpitAccent(
            accent = Color(0xFFFF9222),
            onAccent = Color(0xFF261200),
            accentContainer = Color(0xFF3E2000),
            onAccentContainer = Color(0xFFFFDCBA),
        )
    } else {
        ResolvedCockpitAccent(
            accent = Color(0xFFA65200),
            onAccent = Color(0xFFFFFFFF),
            accentContainer = Color(0xFFFFE1C2),
            onAccentContainer = Color(0xFF331700),
        )
    }

    CockpitAccentPreset.CRIMSON_RED -> if (darkTheme) {
        ResolvedCockpitAccent(
            accent = Color(0xFFFF4D6D),
            onAccent = Color(0xFF290009),
            accentContainer = Color(0xFF470011),
            onAccentContainer = Color(0xFFFFD6DE),
        )
    } else {
        ResolvedCockpitAccent(
            accent = Color(0xFFB3002D),
            onAccent = Color(0xFFFFFFFF),
            accentContainer = Color(0xFFFFD9DF),
            onAccentContainer = Color(0xFF3D000D),
        )
    }

    CockpitAccentPreset.CUSTOM -> resolveCustomAccent(darkTheme, customHex)
}

private fun neonGreenAccent(darkTheme: Boolean): ResolvedCockpitAccent = if (darkTheme) {
    ResolvedCockpitAccent(
        accent = Color(0xFFBAFF30),
        onAccent = Color(0xFF0A1A00),
        accentContainer = Color(0xFF1A3800),
        onAccentContainer = Color(0xFFD6FF80),
    )
} else {
    ResolvedCockpitAccent(
        accent = Color(0xFF006239),
        onAccent = Color(0xFFFFFFFF),
        accentContainer = Color(0xFFC8F2DC),
        onAccentContainer = Color(0xFF002111),
    )
}

private fun resolveCustomAccent(darkTheme: Boolean, customHex: String?): ResolvedCockpitAccent {
    val trimmed = customHex?.trim() ?: return neonGreenAccent(darkTheme)
    if (!CUSTOM_HEX_REGEX.matches(trimmed)) {
        return neonGreenAccent(darkTheme)
    }
    val rgb = trimmed.substring(1).toLong(16)
    var candidate = Color(0xFF000000L or rgb)

    val background = if (darkTheme) {
        CockpitNightOledColorScheme.background
    } else {
        CockpitDayHighContrastColorScheme.background
    }
    val surfaceContainerHigh = if (darkTheme) {
        CockpitNightOledColorScheme.surfaceContainerHigh
    } else {
        CockpitDayHighContrastColorScheme.surfaceContainerHigh
    }

    if (!passesAccentContrast(candidate, background, surfaceContainerHigh)) {
        val hsl = rgbToHsl(candidate.red, candidate.green, candidate.blue)
        val delta = if (darkTheme) CUSTOM_LIGHTNESS_STEP else -CUSTOM_LIGHTNESS_STEP
        var l = hsl[2]
        var normalized: Color? = null
        for (step in 1..CUSTOM_LIGHTNESS_MAX_STEPS) {
            l = (l + delta).coerceIn(0.05f, 0.95f)
            val adjusted = hslToColor(hsl[0], hsl[1], l)
            if (passesAccentContrast(adjusted, background, surfaceContainerHigh)) {
                normalized = adjusted
                break
            }
        }
        candidate = normalized ?: return neonGreenAccent(darkTheme)
    }

    val onAccent = pickBestOnColor(candidate)
    val accentContainer = if (darkTheme) {
        candidate.copy(alpha = 0.18f).compositeOver(surfaceContainerHigh)
    } else {
        candidate.copy(alpha = 0.16f).compositeOver(background)
    }
    val onAccentContainer = pickBestOnColor(accentContainer)

    return ResolvedCockpitAccent(
        accent = candidate,
        onAccent = onAccent,
        accentContainer = accentContainer,
        onAccentContainer = onAccentContainer,
    )
}

private fun passesAccentContrast(candidate: Color, background: Color, surfaceContainerHigh: Color): Boolean =
    wcagContrastRatio(candidate, background) >= MIN_ACCENT_UI_CONTRAST &&
        wcagContrastRatio(candidate, surfaceContainerHigh) >= MIN_ACCENT_UI_CONTRAST

private fun pickBestOnColor(background: Color): Color {
    val blackContrast = wcagContrastRatio(Color.Black, background)
    val whiteContrast = wcagContrastRatio(Color.White, background)
    return if (blackContrast >= whiteContrast) Color.Black else Color.White
}

private fun wcagContrastRatio(fg: Color, bg: Color): Double {
    val l1 = relativeLuminance(fg)
    val l2 = relativeLuminance(bg)
    val hi = max(l1, l2)
    val lo = min(l1, l2)
    return (hi + 0.05) / (lo + 0.05)
}

private fun relativeLuminance(color: Color): Double {
    fun linearize(channel: Float): Double {
        val c = channel.toDouble().coerceIn(0.0, 1.0)
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * linearize(color.red) +
        0.7152 * linearize(color.green) +
        0.0722 * linearize(color.blue)
}

private fun rgbToHsl(r: Float, g: Float, b: Float): FloatArray {
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC
    val l = (maxC + minC) / 2f
    val s = if (delta == 0f) {
        0f
    } else {
        (delta / (1f - abs(2f * l - 1f))).coerceIn(0f, 1f)
    }
    val h = when {
        delta == 0f -> 0f
        maxC == r -> 60f * (((g - b) / delta) % 6f)
        maxC == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    return floatArrayOf(h, s, l)
}

private fun hslToColor(h: Float, s: Float, l: Float): Color {
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = l - c / 2f
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
        alpha = 1f,
    )
}

internal fun resolveCockpitColorScheme(
    darkTheme: Boolean,
    accentPreset: CockpitAccentPreset = CockpitAccentPreset.NEON_GREEN,
    accentCustomHex: String? = null,
): ColorScheme {
    val base = if (darkTheme) CockpitNightOledColorScheme else CockpitDayHighContrastColorScheme
    val resolvedAccent = resolveCockpitAccent(darkTheme, accentPreset, accentCustomHex)
    return base.copy(
        primary = resolvedAccent.accent,
        onPrimary = resolvedAccent.onAccent,
        primaryContainer = resolvedAccent.accentContainer,
        onPrimaryContainer = resolvedAccent.onAccentContainer,
    )
}

internal fun resolveCockpitExtendedColors(
    darkTheme: Boolean,
    accentPreset: CockpitAccentPreset = CockpitAccentPreset.NEON_GREEN,
    accentCustomHex: String? = null,
): CockpitExtendedColors {
    val base = if (darkTheme) CockpitNightOledExtendedColors else CockpitDayHighContrastExtendedColors
    val resolvedAccent = resolveCockpitAccent(darkTheme, accentPreset, accentCustomHex)
    return base.copy(
        accent = resolvedAccent.accent,
        onAccent = resolvedAccent.onAccent,
        accentContainer = resolvedAccent.accentContainer,
        bezelAccent = if (darkTheme) resolvedAccent.accent else resolveCockpitAccent(true, accentPreset, accentCustomHex).accent,
    )
}

private val CockpitTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 64.sp,
        lineHeight = 68.sp,
        letterSpacing = (-0.02).em,
        fontFeatureSettings = "tnum",
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        fontFeatureSettings = "tnum",
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 23.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.08.em,
        fontFeatureSettings = "tnum",
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
    ),
)

private val CockpitMaterialShapes = Shapes(
    small = CockpitShapes.control,
    medium = CockpitShapes.cutCard,
    large = CockpitShapes.cutCard,
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun EvExhaustTheme(
    themeMode: CockpitThemeMode = CockpitThemeMode.NIGHT_OLED,
    accentPreset: CockpitAccentPreset = CockpitAccentPreset.NEON_GREEN,
    accentCustomHex: String? = null,
    content: @Composable () -> Unit,
) {
    val effectiveDark = when (themeMode) {
        CockpitThemeMode.NIGHT_OLED -> true
        CockpitThemeMode.DAY_HIGH_CONTRAST -> false
        CockpitThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = resolveCockpitColorScheme(
        darkTheme = effectiveDark,
        accentPreset = accentPreset,
        accentCustomHex = accentCustomHex,
    )
    val extendedColors = resolveCockpitExtendedColors(
        darkTheme = effectiveDark,
        accentPreset = accentPreset,
        accentCustomHex = accentCustomHex,
    )

    val view = LocalView.current
    SideEffect {
        if (!view.isInEditMode) {
            val window = view.context.findActivity()?.window
            if (window != null) {
                WindowInsetsControllerCompat(window, view).apply {
                    isAppearanceLightStatusBars = !effectiveDark
                    isAppearanceLightNavigationBars = !effectiveDark
                }
            }
        }
    }

    CompositionLocalProvider(
        LocalCockpitExtendedColors provides extendedColors,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CockpitTypography,
            shapes = CockpitMaterialShapes,
            content = content,
        )
    }
}
