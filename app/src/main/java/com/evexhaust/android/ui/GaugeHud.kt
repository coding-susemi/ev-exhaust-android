package com.evexhaust.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.avas.core.telemetry.SoundPeak
import kotlin.math.ceil
import kotlin.math.roundToInt

private val PeakInk = Color(0xFFFFBD23)
private val LimitInk = Color(0xFFF4F8FF)
private val LimitCyberAccent = Color(0xFF36E0F6)
private val SteelEdge = Color(0xFF718B9A)
private val CyberPlateTop = Color(0xFF0B1522)
private val CyberPlateMid = Color(0xFF070E18)
private val CyberPlateBottom = Color(0xFF040910)
private val CyberControlTop = Color(0xFF101F30)
private val CyberControlMid = Color(0xFF0A1420)
private val CyberControlBottom = Color(0xFF060C14)
private val CyberPlateRim = Color(0xFF3E6378)
private val CyberControlRim = Color(0xFF5689A2)
private val CyberSwitchTrackOff = Color(0xFF050B12)
private val CyberSwitchRimOff = Color(0xFF4F7488)
private val CyberSwitchKnobOff = Color(0xFF96B2C4)
internal data class HudRowMetrics(
    val compact: Boolean,
    val gap: Dp,
    val launchWidth: Dp,
    val phoneWidth: Dp,
    val phoneInset: Dp,
    val keySpacing: Dp,
    val phoneSwitchGap: Dp,
    val switchWidth: Dp,
    val switchHeight: Dp,
    val lampSize: Dp,
) {
    val keyReserve: Dp = launchWidth + phoneWidth + gap * 3

    fun launchTextWidthPx(density: Density): Int = with(density) {
        (launchWidth.roundToPx() - keySpacing.roundToPx() * 2 - lampSize.roundToPx() - HudTokens.lampGap.roundToPx())
            .coerceAtLeast(0)
    }

    fun phoneTextWidthPx(density: Density): Int = with(density) {
        (phoneWidth.roundToPx() - phoneInset.roundToPx() * 2 - switchWidth.roundToPx() - phoneSwitchGap.roundToPx())
            .coerceAtLeast(0)
    }
}

internal data class HudTextSlot(
    val text: String,
    val maxWidthPx: Int,
    val maxHeightPx: Int,
    val tabularNumerals: Boolean = false,
)

internal object HudTokens {
    const val launchLabel = "출발"
    const val phoneLabel = "폰 출력"
    val limitLabel = "${SoundPeak.CAP_KMH} 상한"
    val launchAnnotated = AnnotatedString(launchLabel)
    val phoneAnnotated = AnnotatedString(phoneLabel)
    val limitAnnotated = AnnotatedString(limitLabel)
    val cut = CutCornerShape(CockpitSpacing.sm)
    val gap = CockpitSpacing.md
    val launchWidth = 60.dp
    val phoneWidth = 104.dp
    val keyReserve = launchWidth + phoneWidth + gap * 3
    val keySpacing = 5.dp
    val phoneSwitchGap = CockpitSpacing.xs
    val traceGap = 5.dp
    val traceWidth = 1.25.dp
    val contactWidth = 2.5.dp
    val plateInset = CockpitSpacing.xs
    val phoneInset = 5.dp
    val lampSize = CockpitSpacing.md
    val lampGap = 2.dp
    val switchWidth = 26.dp
    val switchHeight = CockpitSpacing.lg
    val compactGap = CockpitSpacing.sm
    val compactLaunchWidth = 56.dp
    val compactPhoneWidth = 96.dp
    val compactPhoneInset = CockpitSpacing.xs
    val compactKeySpacing = CockpitSpacing.xs
    val compactPhoneSwitchGap = 3.dp
    val compactSwitchWidth = 22.dp
    val compactSwitchHeight = 14.dp
    val compactLampSize = 10.dp
    val minCompactPlateWidth = 65.dp
    val minWidePlateWidth = 84.dp
    val focusStroke = 2.dp
    val highlightHalfWidth = 11.dp
    val plateHeight = 40.dp
    val stackedHeight = 30.dp
    val shortHeight = 26.dp
    val narrowPlateWidth = 90.dp
    val shortWidth = 86.dp
    val maxInlineWidth = 96.dp
    val gpsNarrowInset = 18.5.dp
    val gpsWideInset = 11.5.dp
    val gpsWideMargin = 1.dp
    val traceKnee = 6.dp
    val stackedMin = CockpitSpacing.controlTargetMin + gap + stackedHeight
    val stackedBand = stackedMin + MainInstruments.blockGap
    val shortMin = stackedMin - MainInstruments.blockGap
    val shortWindow = 540.dp
    val minRowFontSize = 8.sp
    val maxRowFontSize = 14.sp
    const val rowFontStepSp = 0.25f

    val wideMetrics = HudRowMetrics(
        compact = false,
        gap = gap,
        launchWidth = launchWidth,
        phoneWidth = phoneWidth,
        phoneInset = phoneInset,
        keySpacing = keySpacing,
        phoneSwitchGap = phoneSwitchGap,
        switchWidth = switchWidth,
        switchHeight = switchHeight,
        lampSize = lampSize,
    )

    val compactMetrics = HudRowMetrics(
        compact = true,
        gap = compactGap,
        launchWidth = compactLaunchWidth,
        phoneWidth = compactPhoneWidth,
        phoneInset = compactPhoneInset,
        keySpacing = compactKeySpacing,
        phoneSwitchGap = compactPhoneSwitchGap,
        switchWidth = compactSwitchWidth,
        switchHeight = compactSwitchHeight,
        lampSize = compactLampSize,
    )

    fun inlineMetrics(width: Dp): HudRowMetrics =
        if (width >= wideMetrics.keyReserve + minWidePlateWidth * 2) wideMetrics else compactMetrics

    fun stack(width: Dp) =
        width < compactMetrics.keyReserve + minCompactPlateWidth * 2

    fun plateText(peak: Int?): String =
        if (peak == null) limitLabel else "$peak 피크"

    fun plateTextWidthPx(density: Density, plateWidth: Dp, lampSize: Dp): Int = with(density) {
        (plateWidth.roundToPx() - plateInset.roundToPx() * 2 - lampSize.roundToPx() - lampGap.roundToPx())
            .coerceAtLeast(0)
    }

    @Composable
    fun label(): TextStyle {
        val base = MaterialTheme.typography.labelLarge
        return remember(base) {
            base.withKoreanPhraseWrap().copy(fontWeight = FontWeight.Bold, letterSpacing = 0.sp, lineHeight = 1.35.em)
        }
    }

    @Composable
    fun plateLabel(fontSize: TextUnit): TextStyle {
        val base = label()
        return remember(base, fontSize) {
            base.withTabularNumerals().copy(fontSize = fontSize)
        }
    }

    @Composable
    fun chipLabel(fontSize: TextUnit): TextStyle {
        val base = label()
        return remember(base, fontSize) {
            base.copy(fontSize = fontSize)
        }
    }
}

internal fun resolveUnifiedHudFontSize(
    textMeasurer: TextMeasurer,
    baseStyle: TextStyle,
    slots: List<HudTextSlot>,
): TextUnit {
    if (slots.isEmpty()) return HudTokens.maxRowFontSize
    if (slots.any { it.maxWidthPx <= 0 || it.maxHeightPx <= 0 }) return HudTokens.minRowFontSize
    val tabularStyle = baseStyle.withTabularNumerals()
    val stepCount = ((HudTokens.maxRowFontSize.value - HudTokens.minRowFontSize.value) / HudTokens.rowFontStepSp).roundToInt()
    for (step in stepCount downTo 0) {
        val candidate = (HudTokens.minRowFontSize.value + step * HudTokens.rowFontStepSp).sp
        val fitsAll = slots.all { slot ->
            val style = (if (slot.tabularNumerals) tabularStyle else baseStyle).copy(fontSize = candidate)
            val result = textMeasurer.measure(
                text = slot.text,
                style = style,
                overflow = TextOverflow.Clip,
                softWrap = true,
                maxLines = 1,
                constraints = Constraints(maxWidth = slot.maxWidthPx, maxHeight = slot.maxHeightPx),
            )
            result.lineCount == 1 &&
                !result.hasVisualOverflow &&
                !result.didOverflowWidth &&
                !result.didOverflowHeight &&
                !result.isLineEllipsized(0) &&
                result.getLineEnd(0, visibleEnd = true) == slot.text.length &&
                ceil(result.getLineRight(0) - result.getLineLeft(0)) <= slot.maxWidthPx &&
                result.size.width <= slot.maxWidthPx &&
                result.size.height <= slot.maxHeightPx
        }
        if (fitsAll) return candidate
    }
    return HudTokens.minRowFontSize
}

@Composable
internal fun rememberUnifiedHudFontSize(
    peakSpeedKmh: Int?,
    includeLimit: Boolean,
    plateWidth: Dp,
    plateHeight: Dp,
    plateLamp: Dp,
    chipMetrics: HudRowMetrics?,
    onRecompute: (() -> Unit)? = null,
): TextUnit {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val baseStyle = HudTokens.label()
    val includePlates = peakSpeedKmh != null || includeLimit
    val plateWidthPx = if (includePlates) HudTokens.plateTextWidthPx(density, plateWidth, plateLamp) else 0
    val plateHeightPx = with(density) { plateHeight.roundToPx() }
    val includeChips = chipMetrics != null
    val launchWidthPx = chipMetrics?.launchTextWidthPx(density) ?: 0
    val phoneWidthPx = chipMetrics?.phoneTextWidthPx(density) ?: 0
    val chipHeightPx = with(density) { HudTokens.plateHeight.roundToPx() }
    return remember(
        textMeasurer,
        baseStyle,
        peakSpeedKmh,
        includeLimit,
        plateWidthPx,
        plateHeightPx,
        includeChips,
        launchWidthPx,
        phoneWidthPx,
        chipHeightPx,
    ) {
        onRecompute?.invoke()
        val slots = buildList(4) {
            if (peakSpeedKmh != null) add(HudTextSlot(HudTokens.plateText(peakSpeedKmh), plateWidthPx, plateHeightPx, tabularNumerals = true))
            if (includeLimit) add(HudTextSlot(HudTokens.limitLabel, plateWidthPx, plateHeightPx, tabularNumerals = true))
            if (includeChips) {
                add(HudTextSlot(HudTokens.launchLabel, launchWidthPx, chipHeightPx))
                add(HudTextSlot(HudTokens.phoneLabel, phoneWidthPx, chipHeightPx))
            }
        }
        resolveUnifiedHudFontSize(textMeasurer, baseStyle, slots)
    }
}

private fun chamferedPolygonPath(
    width: Float,
    height: Float,
    cut: Float,
    inset: Float,
): Path {
    val l = inset
    val t = inset
    val r = (width - inset).coerceAtLeast(l)
    val b = (height - inset).coerceAtLeast(t)
    val c = (cut - inset * 0.42f).coerceIn(0f, minOf(r - l, b - t) / 2f)
    return Path().apply {
        moveTo(l + c, t)
        lineTo(r - c, t)
        lineTo(r, t + c)
        lineTo(r, b - c)
        lineTo(r - c, b)
        lineTo(l + c, b)
        lineTo(l, b - c)
        lineTo(l, t + c)
        close()
    }
}

internal enum class HudFaceStyle {
    PLATE,
    CONTROL,
}

internal fun hudCyberRimColor(
    style: HudFaceStyle,
    accent: Color,
    active: Boolean = false,
    pressed: Boolean = false,
): Color = when {
    pressed -> lerp(accent, Color.White, 0.45f)
    style == HudFaceStyle.CONTROL && active -> lerp(CyberControlRim, accent, 0.72f)
    style == HudFaceStyle.CONTROL -> lerp(CyberControlRim, accent, 0.28f)
    else -> lerp(CyberPlateRim, accent, 0.28f)
}

@Composable
internal fun HudFace(
    ink: Color,
    modifier: Modifier,
    style: HudFaceStyle = HudFaceStyle.PLATE,
    accent: Color = ink,
    active: Boolean = false,
    pressed: Boolean = false,
    content: @Composable () -> Unit,
) {
    val interactive = style == HudFaceStyle.CONTROL
    Box(
        modifier
            .clip(HudTokens.cut)
            .drawWithCache {
                val w = size.width
                val h = size.height
                val strokePx = CockpitSpacing.hairline.toPx()
                if (w <= strokePx || h <= strokePx) {
                    return@drawWithCache onDrawBehind {}
                }
                val cutPx = CockpitSpacing.sm.toPx().coerceAtMost(minOf(w, h) / 2f)
                val halfStroke = strokePx / 2f
                val outerPath = chamferedPolygonPath(w, h, cutPx, halfStroke)
                val innerInset = strokePx + 2.25.dp.toPx()
                val innerPath = if (innerInset * 2f < minOf(w, h)) {
                    chamferedPolygonPath(w, h, cutPx, innerInset)
                } else null

                val baseTop = if (interactive) {
                    if (pressed) lerp(CyberControlTop, accent, 0.16f)
                    else if (active) lerp(CyberControlTop, accent, 0.06f)
                    else CyberControlTop
                } else {
                    CyberPlateTop
                }
                val baseMid = if (interactive) {
                    if (pressed) lerp(CyberControlMid, accent, 0.10f) else CyberControlMid
                } else {
                    CyberPlateMid
                }
                val baseBottom = if (interactive) {
                    if (pressed) lerp(CyberControlBottom, accent, 0.14f)
                    else if (active) lerp(CyberControlBottom, accent, 0.07f)
                    else CyberControlBottom
                } else {
                    CyberPlateBottom
                }
                val bodyBrush = Brush.verticalGradient(
                    0f to baseTop,
                    0.46f to baseMid,
                    1f to baseBottom,
                )
                val sheenBrush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (interactive) 0.08f else 0.045f),
                        Color.Transparent,
                        accent.copy(alpha = when {
                            pressed -> 0.16f
                            active -> 0.07f
                            interactive -> 0.05f
                            else -> 0.04f
                        }),
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(w, h),
                )
                val topEdgeGlow = Brush.verticalGradient(
                    colors = listOf(
                        accent.copy(alpha = when {
                            pressed -> 0.28f
                            active -> 0.17f
                            interactive -> 0.09f
                            else -> 0.16f
                        }),
                        Color.Transparent,
                    ),
                    startY = 0f,
                    endY = h * 0.34f,
                )
                val bottomEdgeGlow = if (interactive) {
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            accent.copy(alpha = if (pressed) 0.30f else if (active) 0.20f else 0.09f),
                        ),
                        startY = h * 0.66f,
                        endY = h,
                    )
                } else null

                val rimColor = hudCyberRimColor(style, accent, active, pressed)
                val cornerColor = when {
                    pressed -> Color.White
                    interactive && active -> accent
                    interactive -> accent.copy(alpha = 0.88f)
                    else -> accent.copy(alpha = 0.80f)
                }
                val flatSpan = (w - cutPx * 2f).coerceAtLeast(0f)
                val barHalf = minOf(HudTokens.highlightHalfWidth.toPx(), flatSpan * 0.25f)
                val cornerWing = minOf(3.dp.toPx(), flatSpan * 0.11f)
                val cornerStroke = 1.25.dp.toPx()
                val cornerInset = cornerStroke / 2f
                val cornerCut = (cutPx - cornerInset * 0.42f).coerceAtLeast(cornerInset)
                val cornerPaths = if (w > cornerCut * 2f && h > cornerCut * 2f) {
                    listOf(
                        Path().apply {
                            moveTo(cornerInset, cornerCut + cornerWing * 0.65f)
                            lineTo(cornerInset, cornerCut)
                            lineTo(cornerCut, cornerInset)
                            lineTo(cornerCut + cornerWing, cornerInset)
                        },
                        Path().apply {
                            moveTo(w - cornerCut - cornerWing, cornerInset)
                            lineTo(w - cornerCut, cornerInset)
                            lineTo(w - cornerInset, cornerCut)
                            lineTo(w - cornerInset, cornerCut + cornerWing * 0.65f)
                        },
                        Path().apply {
                            moveTo(w - cornerInset, h - cornerCut - cornerWing * 0.65f)
                            lineTo(w - cornerInset, h - cornerCut)
                            lineTo(w - cornerCut, h - cornerInset)
                            lineTo(w - cornerCut - cornerWing, h - cornerInset)
                        },
                        Path().apply {
                            moveTo(cornerCut + cornerWing, h - cornerInset)
                            lineTo(cornerCut, h - cornerInset)
                            lineTo(cornerInset, h - cornerCut)
                            lineTo(cornerInset, h - cornerCut - cornerWing * 0.65f)
                        },
                    )
                } else emptyList()
                val innerBevelBrush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (interactive) 0.14f else 0.09f),
                    0.45f to Color.Transparent,
                    1f to accent.copy(alpha = if (interactive && active) 0.24f else if (interactive) 0.13f else 0.09f),
                )
                val outerStroke = Stroke(width = strokePx, join = StrokeJoin.Miter)
                val innerStroke = Stroke(width = 0.6.dp.toPx(), join = StrokeJoin.Miter)
                val cornerBracketStroke = Stroke(width = cornerStroke, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
                val topBarHeight = 1.75.dp.toPx()
                val bottomLipHeight = 1.65.dp.toPx()
                val specularY = strokePx + 0.75.dp.toPx()
                val specularStroke = 0.75.dp.toPx()
                val specularStartX = cutPx + cornerWing
                val specularEndX = w - cutPx - cornerWing
                val specularColor = Color.White.copy(alpha = if (interactive) 0.22f else 0.14f)
                val controlTopStroke = 1.25.dp.toPx()
                val controlTopColor = accent.copy(alpha = if (pressed) 0.95f else if (active) 0.85f else 0.42f)
                val controlBottomColor = if (pressed) Color.White else accent.copy(alpha = if (active) 0.96f else 0.60f)

                onDrawBehind {
                    drawRect(bodyBrush)
                    drawRect(sheenBrush)
                    drawRect(topEdgeGlow)
                    if (bottomEdgeGlow != null) drawRect(bottomEdgeGlow)
                    if (innerPath != null) drawPath(innerPath, innerBevelBrush, style = innerStroke)
                    if (specularEndX > specularStartX && specularY < h) {
                        drawLine(
                            color = specularColor,
                            start = Offset(specularStartX, specularY),
                            end = Offset(specularEndX, specularY),
                            strokeWidth = specularStroke,
                        )
                    }
                    drawPath(outerPath, rimColor, style = outerStroke)
                    for (corner in cornerPaths) {
                        drawPath(corner, cornerColor, style = cornerBracketStroke)
                    }
                    if (barHalf > 0f) {
                        if (!interactive) {
                            drawLine(
                                color = ink,
                                start = Offset(center.x - barHalf, topBarHeight / 2f),
                                end = Offset(center.x + barHalf, topBarHeight / 2f),
                                strokeWidth = topBarHeight,
                                cap = StrokeCap.Butt,
                            )
                        } else {
                            drawLine(
                                color = controlTopColor,
                                start = Offset(center.x - barHalf * 0.85f, topBarHeight / 2f),
                                end = Offset(center.x + barHalf * 0.85f, topBarHeight / 2f),
                                strokeWidth = controlTopStroke,
                                cap = StrokeCap.Butt,
                            )
                            drawLine(
                                color = controlBottomColor,
                                start = Offset(center.x - barHalf * 1.1f, h - bottomLipHeight / 2f),
                                end = Offset(center.x + barHalf * 1.1f, h - bottomLipHeight / 2f),
                                strokeWidth = bottomLipHeight,
                                cap = StrokeCap.Butt,
                            )
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
internal fun HudLamp(ink: Color, size: Dp = HudTokens.lampSize) {
    Spacer(
        Modifier.size(size).drawWithCache {
            val minDim = this.size.minDimension
            val glow = (size * (2f / 3f)).toPx().coerceAtMost(minDim)
            val core = (size.toPx() / 4f).coerceAtMost(minDim / 2f)
            if (minDim <= 0f || glow <= 0f || core <= 0f) {
                return@drawWithCache onDrawBehind {}
            }
            val point = Offset(this.size.width / 2f, this.size.height / 2f)
            val glowBrush = Brush.radialGradient(listOf(ink, Color.Transparent), point, glow)
            val hotCore = Color.White.copy(alpha = 0.85f)
            val hotRadius = core * 0.42f
            onDrawBehind {
                drawCircle(glowBrush, glow, point, alpha = 0.70f)
                drawCircle(ink, core, point)
                drawCircle(hotCore, hotRadius, point)
            }
        },
    )
}

@Composable
internal fun HudNeonSwitch(
    checked: Boolean,
    accent: Color,
    pressed: Boolean,
    width: Dp,
    height: Dp,
) {
    Spacer(
        Modifier.size(width, height).drawWithCache {
            val w = size.width
            val h = size.height
            val strokePx = CockpitSpacing.hairline.toPx()
            if (w <= strokePx * 2f || h <= strokePx * 2f) {
                return@drawWithCache onDrawBehind {}
            }
            val halfStroke = strokePx / 2f
            val corner = h / 2f
            val trackTopLeft = Offset(halfStroke, halfStroke)
            val trackSize = Size(w - strokePx, h - strokePx)
            val trackRadius = CornerRadius(corner, corner)
            val trackFill = if (checked) lerp(CyberSwitchTrackOff, accent, 0.14f) else CyberSwitchTrackOff
            val trackRim = when {
                pressed -> Color.White
                checked -> accent
                else -> CyberSwitchRimOff
            }
            val knobRadius = (h - strokePx * 2f) * 0.33f
            val knobPad = (h * 0.5f).coerceAtMost(w * 0.5f)
            val knobCenter = Offset(if (checked) w - knobPad else knobPad, h * 0.5f)
            val knobGlowRadius = (h * 0.54f).coerceAtLeast(knobRadius * 1.65f)
            val knobColor = when {
                pressed -> Color.White
                checked -> accent
                else -> CyberSwitchKnobOff
            }
            val knobGlowBrush = if ((checked || pressed) && knobGlowRadius > 0f) {
                Brush.radialGradient(
                    colors = listOf(knobColor.copy(alpha = 0.62f), Color.Transparent),
                    center = knobCenter,
                    radius = knobGlowRadius,
                )
            } else null
            val activeRailStart = Offset(knobPad * 0.62f, h * 0.5f)
            val activeRailEnd = Offset(knobCenter.x - knobRadius - 1.5.dp.toPx(), h * 0.5f)
            val activeRailColor = accent.copy(alpha = 0.68f)
            val activeRailStroke = 1.5.dp.toPx()
            val trackStroke = Stroke(width = strokePx)
            val specularColor = Color.White.copy(alpha = if (checked || pressed) 0.90f else 0.45f)
            val specularRadius = knobRadius * 0.36f

            onDrawBehind {
                drawRoundRect(
                    color = trackFill,
                    topLeft = trackTopLeft,
                    size = trackSize,
                    cornerRadius = trackRadius,
                )
                if (checked && activeRailEnd.x > activeRailStart.x) {
                    drawLine(
                        color = activeRailColor,
                        start = activeRailStart,
                        end = activeRailEnd,
                        strokeWidth = activeRailStroke,
                        cap = StrokeCap.Round,
                    )
                }
                drawRoundRect(
                    color = trackRim,
                    topLeft = trackTopLeft,
                    size = trackSize,
                    cornerRadius = trackRadius,
                    style = trackStroke,
                )
                if (knobGlowBrush != null) {
                    drawCircle(
                        brush = knobGlowBrush,
                        radius = knobGlowRadius,
                        center = knobCenter,
                    )
                }
                drawCircle(knobColor, knobRadius, knobCenter)
                drawCircle(
                    color = specularColor,
                    radius = specularRadius,
                    center = knobCenter,
                )
            }
        },
    )
}

@Composable
internal fun GaugePlate(
    peak: Int?,
    modifier: Modifier,
    lampSize: Dp = HudTokens.lampSize,
    fontSize: TextUnit = HudTokens.maxRowFontSize,
) {
    val ink = if (peak == null) LimitInk else PeakInk
    val accent = if (peak == null) LimitCyberAccent else PeakInk
    val annotatedText = if (peak == null) {
        HudTokens.limitAnnotated
    } else {
        remember(peak) { AnnotatedString(HudTokens.plateText(peak)) }
    }
    val textStyle = HudTokens.plateLabel(fontSize)
    HudFace(
        ink = ink,
        modifier = modifier.testTag(if (peak == null) "hud_limit" else "hud_peak"),
        style = HudFaceStyle.PLATE,
        accent = accent,
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = HudTokens.plateInset),
            horizontalArrangement = Arrangement.spacedBy(HudTokens.lampGap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HudLamp(ink, lampSize)
            Text(
                annotatedText,
                color = ink,
                maxLines = 1,
                softWrap = true,
                modifier = Modifier.weight(1f, fill = false),
                style = textStyle,
            )
        }
    }
}

internal data class GaugeHud(
    val diameter: Dp,
    val plateOffset: Dp,
    val plateTop: Dp,
    val stacked: Boolean,
)

private fun peakContactDegrees(peakSpeedKmh: Int, simulator: Boolean): Float {
    val progress = if (simulator) peakSpeedKmh.toFloat() / SoundPeak.CAP_KMH else GAUGE_PEAK_PROGRESS
    return GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE * progress
}

private fun DrawScope.lamp(point: Offset, ink: Color, lampSize: Dp = HudTokens.lampSize) {
    val glow = (lampSize * (2f / 3f)).toPx()
    drawCircle(Brush.radialGradient(listOf(ink, Color.Transparent), point, glow), glow, point, alpha = 0.65f)
    drawCircle(ink, lampSize.toPx() / 4, point)
}

@Composable
internal fun GaugeTraces(hud: GaugeHud, peak: Int, simulator: Boolean) {
    Spacer(Modifier.size(hud.diameter).drawWithCache {
        val radius = size.minDimension / 2
        val origin = Offset(size.width / 2, size.height / 2)
        val peakAngle = peakContactDegrees(peak, simulator)
        val limitAngle = GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE
        val outer = radius + HudTokens.traceGap.toPx()
        val rim = Rect(origin, outer)
        val peakUnit = radialUnit(peakAngle)
        val limitUnit = radialUnit(limitAngle)
        val peakLamp = origin + peakUnit * (radius * 0.917f)
        val bypassHint = simulator && hud.diameter in 220.dp..260.dp
        val limitRatio = when {
            bypassHint -> 0.853f
            hud.stacked -> 0.98f
            else -> 0.917f
        }
        val limitLamp = origin + limitUnit * (radius * limitRatio)
        val top = origin.y + hud.plateTop.toPx()
        val kneeY = top - HudTokens.traceKnee.toPx()
        val exit = if (bypassHint) 137f else 134f
        val left = origin.x - hud.plateOffset.toPx()
        val right = origin.x + hud.plateOffset.toPx()
        val amber = Path().apply {
            moveTo(peakLamp.x, peakLamp.y)
            if (peakAngle < 270f) {
                arcTo(rim, peakAngle, exit - peakAngle, false)
            } else if (bypassHint) {
                // A's narrow stop-hint bypass, normalized to the 240 px reference radius.
                val unit = radius / 240f
                val lower = 274f * unit
                val join = origin + radialUnit(36f) * lower
                if (peakAngle < 372f) {
                    arcTo(rim, peakAngle, 372f - peakAngle, false)
                    val control = origin + Offset(247f, 110f) * unit
                    quadraticTo(control.x, control.y, join.x, join.y)
                } else {
                    val outerPoint = origin + peakUnit * outer
                    lineTo(outerPoint.x, outerPoint.y)
                    lineTo(join.x, join.y)
                }
                arcTo(Rect(origin, lower), 36f, exit - 36f, false)
            } else {
                arcTo(rim, peakAngle, 360f + exit - peakAngle, false)
            }
            lineTo(left, kneeY)
            lineTo(left, top)
        }
        val white = Path().apply {
            moveTo(limitLamp.x, limitLamp.y)
            if (bypassHint) {
                val unit = radius / 240f
                val shoulder = origin.x + 179f * unit
                lineTo(shoulder, limitLamp.y)
                lineTo(right, minOf(kneeY, origin.y + 210f * unit))
            } else {
                lineTo(right, minOf(kneeY, origin.y + hud.plateOffset.toPx()))
            }
            lineTo(right, top)
        }
        val wire = Stroke(HudTokens.traceWidth.toPx())
        val sleeve = Stroke(HudTokens.contactWidth.toPx())
        val base = Stroke(sleeve.width + 2 * CockpitSpacing.hairline.toPx())
        val peakStart = origin + peakUnit * (radius * if (simulator) 0.865f else 0.795f)
        val limitStart = origin + limitUnit * (radius * 0.795f)
        val limitEnd = if (bypassHint) limitLamp else origin + limitUnit * (radius * 0.917f)
        onDrawBehind {
            drawPath(amber, CockpitColors.Background, style = base)
            drawPath(amber, SteelEdge.copy(alpha = 0.55f), style = sleeve)
            drawPath(amber, PeakInk, style = wire)
            drawPath(white, CockpitColors.Background, style = base)
            drawPath(white, SteelEdge.copy(alpha = 0.55f), style = sleeve)
            drawPath(white, LimitInk, style = wire)
            drawLine(PeakInk, peakStart, peakLamp, sleeve.width)
            drawLine(LimitInk, limitStart, limitEnd, sleeve.width)
            lamp(peakLamp, PeakInk)
            lamp(limitLamp, LimitInk)
        }
    })
}
