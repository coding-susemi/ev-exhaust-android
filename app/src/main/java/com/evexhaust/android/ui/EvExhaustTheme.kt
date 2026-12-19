package com.evexhaust.android.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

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
    val control = RoundedCornerShape(12.dp)
    val pill = RoundedCornerShape(999.dp)
}

fun TextStyle.withTabularNumerals(): TextStyle = copy(fontFeatureSettings = "tnum")

private val CockpitDarkColorScheme = darkColorScheme(
    primary = CockpitColors.TelemetryAmber,
    onPrimary = CockpitColors.OnTelemetryAmber,
    primaryContainer = CockpitColors.TelemetryAmberContainer,
    onPrimaryContainer = CockpitColors.OnTelemetryAmberContainer,
    secondary = CockpitColors.VerifiedEmerald,
    onSecondary = CockpitColors.OnVerifiedEmerald,
    secondaryContainer = CockpitColors.VerifiedEmeraldContainer,
    onSecondaryContainer = CockpitColors.OnVerifiedEmeraldContainer,
    tertiary = CockpitColors.OnProbingSandContainer,
    onTertiary = CockpitColors.OnTelemetryAmber,
    tertiaryContainer = CockpitColors.ProbingSandContainer,
    onTertiaryContainer = CockpitColors.OnProbingSandContainer,
    background = CockpitColors.Background,
    onBackground = CockpitColors.TextPrimary,
    surface = CockpitColors.Surface,
    onSurface = CockpitColors.TextPrimary,
    surfaceVariant = CockpitColors.SurfaceElevated,
    onSurfaceVariant = CockpitColors.TextSecondary,
    surfaceContainerHigh = CockpitColors.SurfaceElevated,
    surfaceContainerHighest = CockpitColors.SurfaceHighest,
    outline = CockpitColors.Outline,
    outlineVariant = CockpitColors.OutlineSubtle,
    error = CockpitColors.AlertCoral,
    onError = CockpitColors.OnAlertCoral,
    errorContainer = CockpitColors.AlertCoralContainer,
    onErrorContainer = CockpitColors.OnAlertCoralContainer,
)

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
    medium = CockpitShapes.card,
    large = CockpitShapes.card,
)

@Composable
fun EvExhaustTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = CockpitDarkColorScheme,
        typography = CockpitTypography,
        shapes = CockpitMaterialShapes,
        content = content,
    )
}
