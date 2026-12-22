package com.evexhaust.android.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import com.evexhaust.android.storage.CockpitAccentPreset
import com.evexhaust.android.storage.ExhaustPreferences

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

val LocalCockpitExtendedColors = staticCompositionLocalOf<CockpitExtendedColors> {
    CockpitNightOledExtendedColors
}

fun TextStyle.withTabularNumerals(): TextStyle = copy(fontFeatureSettings = "tnum")

private val neonGreenAccent = ResolvedCockpitAccent(
    accent = CockpitNightOledColorScheme.primary,
    onAccent = CockpitNightOledColorScheme.onPrimary,
    accentContainer = CockpitNightOledColorScheme.primaryContainer,
    onAccentContainer = CockpitNightOledColorScheme.onPrimaryContainer,
)

internal fun resolveCockpitAccent(
    preset: CockpitAccentPreset,
): ResolvedCockpitAccent = when (preset) {
    CockpitAccentPreset.NEON_GREEN -> neonGreenAccent
    CockpitAccentPreset.CYBER_BLUE -> ResolvedCockpitAccent(
        accent = Color(0xFF00E5FF),
        onAccent = Color(0xFF002026),
        accentContainer = Color(0xFF003640),
        onAccentContainer = Color(0xFF9CF0FF),
    )
    CockpitAccentPreset.AMBER_ORANGE -> ResolvedCockpitAccent(
        accent = Color(0xFFFF9222),
        onAccent = Color(0xFF261200),
        accentContainer = Color(0xFF3E2000),
        onAccentContainer = Color(0xFFFFDCBA),
    )
    CockpitAccentPreset.CRIMSON_RED -> ResolvedCockpitAccent(
        accent = Color(0xFFFF4D6D),
        onAccent = Color(0xFF290009),
        accentContainer = Color(0xFF470011),
        onAccentContainer = Color(0xFFFFD6DE),
    )
}

internal fun resolveCockpitColorScheme(
    accentPreset: CockpitAccentPreset = ExhaustPreferences.DEFAULT_ACCENT_PRESET,
): ColorScheme {
    val resolvedAccent = resolveCockpitAccent(accentPreset)
    return CockpitNightOledColorScheme.copy(
        primary = resolvedAccent.accent,
        onPrimary = resolvedAccent.onAccent,
        primaryContainer = resolvedAccent.accentContainer,
        onPrimaryContainer = resolvedAccent.onAccentContainer,
    )
}

internal fun resolveCockpitExtendedColors(
    accentPreset: CockpitAccentPreset = ExhaustPreferences.DEFAULT_ACCENT_PRESET,
): CockpitExtendedColors {
    val resolvedAccent = resolveCockpitAccent(accentPreset)
    return CockpitNightOledExtendedColors.copy(
        accent = resolvedAccent.accent,
        onAccent = resolvedAccent.onAccent,
        accentContainer = resolvedAccent.accentContainer,
        bezelAccent = resolvedAccent.accent,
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
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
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
    accentPreset: CockpitAccentPreset = ExhaustPreferences.DEFAULT_ACCENT_PRESET,
    content: @Composable () -> Unit,
) {
    val colorScheme = resolveCockpitColorScheme(
        accentPreset = accentPreset,
    )
    val extendedColors = resolveCockpitExtendedColors(
        accentPreset = accentPreset,
    )

    val view = LocalView.current
    SideEffect {
        if (!view.isInEditMode) {
            val window = view.context.findActivity()?.window
            if (window != null) {
                WindowInsetsControllerCompat(window, view).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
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
