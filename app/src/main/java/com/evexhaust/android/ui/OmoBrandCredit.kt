package com.evexhaust.android.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.evexhaust.android.R
import kotlin.math.max
import kotlin.math.min

internal const val OMO_WEBSITE_URL = "https://omo.dev"
internal const val OMO_CREDIT_SECTION_LABEL = "앱 정보 · 제작 크레딧"
internal const val OMO_INTRO_WATERMARK_TEXT = "BUILT WITH OmO"
internal const val OMO_CREDIT_TITLE = "Built with OmO"
internal const val OMO_CREDIT_SUBTITLE = "omo.dev · coding-susemi 독립 제작"

internal val OmoEmblemShape = CutCornerShape(topEnd = 6.dp, bottomStart = 6.dp, topStart = 1.dp, bottomEnd = 1.dp)
internal val OmoArrowBadgeShape = CutCornerShape(topEnd = 5.dp, bottomStart = 5.dp, topStart = 1.dp, bottomEnd = 1.dp)

private val IntroOmoMarkTint = Color(0xFFD2FF78)
private val IntroOmoMetallicText = Color(0xFFA2B3BE)
private val OmoEmblemObsidianTop = Color(0xFF0A1116)
private val OmoEmblemObsidianBottom = Color(0xFF060B10)
private const val LightCardGradientTintAlpha = 0.13f

private fun wcagContrastRatio(a: Color, b: Color): Float {
    val l1 = a.luminance()
    val l2 = b.luminance()
    return (max(l1, l2) + 0.05f) / (min(l1, l2) + 0.05f)
}

internal fun resolveOmoForegroundAccent(accent: Color, surface: Color): Color {
    if (surface.luminance() < 0.5f) return accent
    val gradientEnd = accent.copy(alpha = LightCardGradientTintAlpha).compositeOver(surface)
    var candidate = if (accent.green > 0.85f && accent.red > 0.55f && accent.blue < 0.35f) {
        Color(
            red = (accent.red * 0.14f).coerceIn(0f, 1f),
            green = (accent.green * 0.46f).coerceIn(0f, 1f),
            blue = (accent.blue * 0.92f).coerceIn(0f, 1f),
            alpha = 1f,
        )
    } else {
        accent.copy(alpha = 1f)
    }
    var step = 0
    while (
        (wcagContrastRatio(candidate, surface) < 4.8f || wcagContrastRatio(candidate, gradientEnd) < 4.8f) &&
        step < 24
    ) {
        candidate = Color(
            red = candidate.red * 0.88f,
            green = candidate.green * 0.88f,
            blue = candidate.blue * 0.88f,
            alpha = 1f,
        )
        step++
    }
    return candidate
}

internal fun createOmoWebsiteIntent(url: String = OMO_WEBSITE_URL): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
    }

internal fun openOmoWebsiteSafely(
    context: Context,
    url: String = OMO_WEBSITE_URL,
): Boolean = runCatching {
    val intent = createOmoWebsiteIntent(url).apply {
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    context.startActivity(intent)
}.isSuccess

@Composable
internal fun IntroOmoWatermark(
    alpha: () -> Float,
    modifier: Modifier = Modifier,
) {
    val neonAccent = CockpitNightOledExtendedColors.accent
    Row(
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = CockpitSpacing.lg, vertical = 22.dp)
            .graphicsLayer { this.alpha = alpha().coerceIn(0f, 1f) }
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xB304080E), Color.Transparent),
                        center = center,
                        radius = size.width * 0.68f,
                    ),
                    radius = size.width * 0.68f,
                    center = center,
                )
            }
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .testTag(DashboardTestTags.INTRO_OMO_WATERMARK),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .drawBehind {
                    val glowRadius = size.minDimension * 0.72f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                neonAccent.copy(alpha = 0.34f),
                                neonAccent.copy(alpha = 0.09f),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = glowRadius,
                        ),
                        radius = glowRadius,
                        center = center,
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_omo_mark),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = IntroOmoMarkTint,
            )
        }
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = IntroOmoMetallicText, fontWeight = FontWeight.Medium)) {
                    append("BUILT WITH ")
                }
                withStyle(
                    SpanStyle(
                        color = neonAccent,
                        fontWeight = FontWeight.Bold,
                        shadow = Shadow(
                            color = neonAccent.copy(alpha = 0.48f),
                            offset = Offset.Zero,
                            blurRadius = 10f,
                        ),
                    ),
                ) {
                    append("OmO")
                }
            },
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                letterSpacing = 0.14.em,
            ),
            maxLines = 1,
        )
    }
}

@Composable
internal fun OmoCreditSettingsCard(
    modifier: Modifier = Modifier,
    onOpenWebsite: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val extended = LocalCockpitExtendedColors.current
    val fontScale = LocalDensity.current.fontScale
    val isLightSurface = colors.surface.luminance() >= 0.5f
    val signatureAccent = remember(extended.accent, colors.surface) {
        resolveOmoForegroundAccent(extended.accent, colors.surface)
    }
    val cardGradient = if (isLightSurface) {
        Brush.linearGradient(
            colors = listOf(
                colors.surface,
                extended.accent.copy(alpha = LightCardGradientTintAlpha).compositeOver(colors.surface),
            ),
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                colors.surface,
                extended.accentContainer.copy(alpha = 0.36f).compositeOver(colors.surface),
            ),
        )
    }
    val emblemGradient = Brush.verticalGradient(
        colors = listOf(
            extended.accentContainer.copy(alpha = 0.52f).compositeOver(OmoEmblemObsidianTop),
            OmoEmblemObsidianBottom,
        ),
    )
    val cardBorderColor = if (isLightSurface) {
        signatureAccent.copy(alpha = 0.36f)
    } else {
        extended.accent.copy(alpha = 0.52f)
    }
    val dividerColor = if (isLightSurface) {
        signatureAccent.copy(alpha = 0.22f)
    } else {
        extended.accent.copy(alpha = 0.24f)
    }
    val emblemBorderColor = if (isLightSurface) {
        signatureAccent.copy(alpha = 0.52f)
    } else {
        extended.accent.copy(alpha = 0.62f)
    }
    val headerTextColor = if (isLightSurface) {
        colors.onSurface
    } else {
        colors.onSurface.copy(alpha = 0.92f)
    }
    val subtitleFontSize = if (fontScale >= 1.25f) 10.8.sp else 12.sp

    Surface(
        onClick = { onOpenWebsite?.invoke() ?: openOmoWebsiteSafely(context) },
        modifier = modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD),
        shape = CockpitShapes.cutCard,
        color = colors.surface,
        border = BorderStroke(CockpitSpacing.hairline, cardBorderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(cardGradient)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 28.dp)
                    .testTag(DashboardTestTags.SETTINGS_OMO_CREDIT_HEADER),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .drawBehind {
                                val haloRadius = size.minDimension * 1.5f
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            signatureAccent.copy(alpha = if (isLightSurface) 0.34f else 0.56f),
                                            Color.Transparent,
                                        ),
                                        center = center,
                                        radius = haloRadius,
                                    ),
                                    radius = haloRadius,
                                    center = center,
                                )
                            }
                            .clip(CircleShape)
                            .background(signatureAccent),
                    )
                    Text(
                        text = OMO_CREDIT_SECTION_LABEL,
                        style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap().copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 18.sp,
                        ),
                        color = headerTextColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                OmoExternalLinkArrowBadge(
                    accentColor = signatureAccent,
                    isLightSurface = isLightSurface,
                )
            }

            Spacer(modifier = Modifier.height(7.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(dividerColor)
                    .testTag(DashboardTestTags.SETTINGS_OMO_CREDIT_DIVIDER),
            )
            Spacer(modifier = Modifier.height(7.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(OmoEmblemShape)
                        .background(emblemGradient)
                        .border(
                            width = CockpitSpacing.hairline,
                            color = emblemBorderColor,
                            shape = OmoEmblemShape,
                        )
                        .drawBehind {
                            val glowRadius = size.minDimension * 0.56f
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        extended.accent.copy(alpha = 0.24f),
                                        Color.Transparent,
                                    ),
                                    center = center,
                                    radius = glowRadius,
                                ),
                                radius = glowRadius,
                                center = center,
                            )
                        }
                        .testTag(DashboardTestTags.SETTINGS_OMO_CREDIT_EMBLEM),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_omo_mark),
                        contentDescription = null,
                        modifier = Modifier.size(26.dp),
                        tint = extended.accent,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = colors.onSurface, fontWeight = FontWeight.Bold)) {
                                append("Built with ")
                            }
                            withStyle(SpanStyle(color = signatureAccent, fontWeight = FontWeight.ExtraBold)) {
                                append("OmO")
                            }
                        },
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 20.sp,
                        ),
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = OMO_CREDIT_SUBTITLE,
                        style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap().copy(
                            fontSize = subtitleFontSize,
                            lineHeight = (subtitleFontSize.value * 1.40f).sp,
                            letterSpacing = if (fontScale >= 1.25f) (-0.12).sp else 0.sp,
                        ),
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(
                            minFontSize = 9.sp,
                            maxFontSize = subtitleFontSize,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun OmoExternalLinkArrowBadge(
    accentColor: Color,
    isLightSurface: Boolean,
    modifier: Modifier = Modifier,
) {
    val capsuleFill = accentColor.copy(alpha = if (isLightSurface) 0.11f else 0.14f)
    val capsuleBorder = accentColor.copy(alpha = if (isLightSurface) 0.34f else 0.38f)
    val arrowHeadPath = remember { Path() }

    Box(
        modifier = modifier
            .size(28.dp)
            .clip(OmoArrowBadgeShape)
            .background(capsuleFill)
            .border(1.dp, capsuleBorder, OmoArrowBadgeShape)
            .testTag(DashboardTestTags.SETTINGS_OMO_CREDIT_ARROW),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(13.dp)) {
            val strokePx = 2.dp.toPx()
            val w = size.width
            val h = size.height
            val start = Offset(w * (4f / 16f), h * (12f / 16f))
            val tip = Offset(w * (12f / 16f), h * (4f / 16f))

            drawLine(
                color = accentColor,
                start = start,
                end = tip,
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )

            arrowHeadPath.rewind()
            arrowHeadPath.moveTo(w * (6.5f / 16f), h * (4f / 16f))
            arrowHeadPath.lineTo(w * (12f / 16f), h * (4f / 16f))
            arrowHeadPath.lineTo(w * (12f / 16f), h * (9.5f / 16f))
            drawPath(
                path = arrowHeadPath,
                color = accentColor,
                style = Stroke(
                    width = strokePx,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}
