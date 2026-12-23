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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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

internal const val OMO_WEBSITE_URL = "https://omo.dev"
internal const val OMO_CREDIT_SECTION_LABEL = "앱 정보 · 제작 크레딧"
internal const val OMO_INTRO_WATERMARK_TEXT = "BUILT WITH OmO"
internal const val OMO_CREDIT_TITLE = "Built with OmO"
internal const val OMO_CREDIT_SUBTITLE = "omo.dev · coding-susemi 독립 제작"

private val IntroOmoMarkTint = Color(0xFFD2FF78)
private val IntroOmoMetallicText = Color(0xFFA2B3BE)
private val OmoEmblemObsidianTop = Color(0xFF0A1116)
private val OmoEmblemObsidianBottom = Color(0xFF060B10)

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
    val largeFont = LocalDensity.current.fontScale > 1.1f
    val cardGradient = Brush.linearGradient(
        colors = listOf(
            colors.surface,
            extended.accentContainer.copy(alpha = 0.30f).compositeOver(colors.surface),
        ),
    )
    val emblemGradient = Brush.verticalGradient(
        colors = listOf(
            extended.accentContainer.copy(alpha = 0.50f).compositeOver(OmoEmblemObsidianTop),
            OmoEmblemObsidianBottom,
        ),
    )

    Surface(
        onClick = { onOpenWebsite?.invoke() ?: openOmoWebsiteSafely(context) },
        modifier = modifier
            .fillMaxWidth()
            .testTag(DashboardTestTags.SETTINGS_OMO_CREDIT_CARD),
        shape = CockpitShapes.cutCard,
        color = colors.surface,
        border = BorderStroke(CockpitSpacing.hairline, extended.accent.copy(alpha = 0.50f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(cardGradient)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = OMO_CREDIT_SECTION_LABEL,
                style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                color = colors.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(10.sp, 14.sp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = CockpitSpacing.controlTargetMin),
                horizontalArrangement = Arrangement.spacedBy(if (largeFont) 10.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CockpitShapes.control)
                        .background(emblemGradient)
                        .border(
                            width = CockpitSpacing.hairline,
                            color = extended.accent.copy(alpha = 0.62f),
                            shape = CockpitShapes.control,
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
                        },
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
                            withStyle(SpanStyle(color = extended.accent, fontWeight = FontWeight.ExtraBold)) {
                                append("OmO")
                            }
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = OMO_CREDIT_SUBTITLE,
                        style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap().copy(
                            fontSize = if (largeFont) 10.2.sp else 12.sp,
                            lineHeight = if (largeFont) 15.sp else 18.sp,
                            letterSpacing = if (largeFont) (-0.15).sp else 0.sp,
                        ),
                        color = colors.onSurfaceVariant,
                    )
                }
                OmoExternalLinkArrowBadge(accentColor = extended.accent)
            }
        }
    }
}

@Composable
private fun OmoExternalLinkArrowBadge(
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val capsuleFill = accentColor.copy(alpha = 0.14f)
    val capsuleBorder = accentColor.copy(alpha = 0.34f)
    val arrowHeadPath = remember { Path() }

    Box(
        modifier = modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(capsuleFill)
            .border(1.dp, capsuleBorder, CircleShape)
            .testTag(DashboardTestTags.SETTINGS_OMO_CREDIT_ARROW),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(16.dp)) {
            val halfSpan = 6.dp.toPx()
            val headLen = 8.dp.toPx()
            val strokePx = 2.dp.toPx()
            val cx = size.width / 2f
            val cy = size.height / 2f
            val start = Offset(cx - halfSpan, cy + halfSpan)
            val tip = Offset(cx + halfSpan, cy - halfSpan)

            drawLine(
                color = accentColor,
                start = start,
                end = tip,
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )

            arrowHeadPath.rewind()
            arrowHeadPath.moveTo(tip.x - headLen, tip.y)
            arrowHeadPath.lineTo(tip.x, tip.y)
            arrowHeadPath.lineTo(tip.x, tip.y + headLen)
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
