package com.evexhaust.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

internal val SettingsIconTileShape = CutCornerShape(
    topEnd = 6.dp,
    bottomStart = 6.dp,
    topStart = 1.dp,
    bottomEnd = 1.dp,
)

@Composable
internal fun SettingsMenuIconTile(page: EvSettingsPage, tint: Color) {
    val fill = tint.copy(alpha = 0.14f).compositeOver(CockpitColors.SurfaceElevated)
    val border = tint.copy(alpha = 0.45f)
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(SettingsIconTileShape)
            .background(fill)
            .border(CockpitSpacing.hairline, border, SettingsIconTileShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(18.dp)) {
            val stroke = 1.8.dp.toPx()
            val w = size.width
            val h = size.height
            when (page) {
                EvSettingsPage.SOUND_ENGINE -> {
                    drawLine(tint, Offset(w * 0.22f, h * 0.34f), Offset(w * 0.22f, h * 0.66f), stroke, StrokeCap.Round)
                    drawLine(tint, Offset(w * 0.50f, h * 0.16f), Offset(w * 0.50f, h * 0.84f), stroke, StrokeCap.Round)
                    drawLine(tint, Offset(w * 0.78f, h * 0.28f), Offset(w * 0.78f, h * 0.72f), stroke, StrokeCap.Round)
                }
                EvSettingsPage.OUTPUT_TUNING -> {
                    drawLine(tint, Offset(w * 0.14f, h * 0.34f), Offset(w * 0.86f, h * 0.34f), stroke, StrokeCap.Round)
                    drawCircle(tint, 2.6.dp.toPx(), Offset(w * 0.64f, h * 0.34f))
                    drawLine(tint, Offset(w * 0.14f, h * 0.68f), Offset(w * 0.86f, h * 0.68f), stroke, StrokeCap.Round)
                    drawCircle(tint, 2.6.dp.toPx(), Offset(w * 0.36f, h * 0.68f))
                }
                EvSettingsPage.ACCENT_COLOR -> {
                    drawCircle(tint, w * 0.38f, style = Stroke(stroke))
                    drawCircle(tint, w * 0.16f)
                }
                EvSettingsPage.RIDE_BLE -> {
                    drawCircle(tint, w * 0.36f, style = Stroke(stroke))
                    drawCircle(tint, w * 0.11f)
                    drawLine(tint, Offset(w * 0.50f, h * 0.14f), Offset(w * 0.50f, h * 0.34f), stroke, StrokeCap.Round)
                    drawLine(tint, Offset(w * 0.66f, h * 0.50f), Offset(w * 0.86f, h * 0.50f), stroke, StrokeCap.Round)
                }
                EvSettingsPage.AUDIO_ROUTING -> {
                    val cone = Path().apply {
                        moveTo(w * 0.14f, h * 0.38f)
                        lineTo(w * 0.32f, h * 0.38f)
                        lineTo(w * 0.52f, h * 0.22f)
                        lineTo(w * 0.52f, h * 0.78f)
                        lineTo(w * 0.32f, h * 0.62f)
                        lineTo(w * 0.14f, h * 0.62f)
                        close()
                    }
                    drawPath(cone, tint, style = Stroke(stroke, join = StrokeJoin.Round))
                    drawArc(tint, -42f, 84f, false, Offset(w * 0.44f, h * 0.28f), Size(w * 0.36f, h * 0.44f), style = Stroke(stroke, cap = StrokeCap.Round))
                    drawArc(tint, -46f, 92f, false, Offset(w * 0.52f, h * 0.18f), Size(w * 0.40f, h * 0.64f), style = Stroke(stroke, cap = StrokeCap.Round))
                }
                EvSettingsPage.SIMULATOR, EvSettingsPage.HUB -> {
                    drawArc(tint, 150f, 240f, false, Offset(w * 0.12f, h * 0.14f), Size(w * 0.76f, h * 0.76f), style = Stroke(stroke, cap = StrokeCap.Round))
                    drawLine(tint, center, Offset(w * 0.72f, h * 0.32f), stroke, StrokeCap.Round)
                    drawCircle(tint, w * 0.10f)
                }
            }
        }
    }
}

@Composable
internal fun SettingsBackArrow(tint: Color = CockpitColors.TextPrimary) {
    Canvas(Modifier.size(20.dp)) {
        val stroke = 2.dp.toPx()
        val cy = size.height / 2f
        val left = size.width * 0.18f
        val right = size.width * 0.84f
        drawLine(tint, Offset(left, cy), Offset(right, cy), stroke, StrokeCap.Round)
        drawLine(tint, Offset(left, cy), Offset(left + size.width * 0.28f, cy - size.height * 0.28f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(left, cy), Offset(left + size.width * 0.28f, cy + size.height * 0.28f), stroke, StrokeCap.Round)
    }
}

@Composable
internal fun SettingsCloseCross(tint: Color = CockpitColors.TextSecondary) {
    Canvas(Modifier.size(18.dp)) {
        val stroke = 2.dp.toPx()
        val inset = size.minDimension * 0.20f
        drawLine(tint, Offset(inset, inset), Offset(size.width - inset, size.height - inset), stroke, StrokeCap.Round)
        drawLine(tint, Offset(size.width - inset, inset), Offset(inset, size.height - inset), stroke, StrokeCap.Round)
    }
}
