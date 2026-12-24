package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

@Composable
internal fun compactSettings(): Boolean =
    LocalWindowInfo.current.containerSize.height < with(LocalDensity.current) { 760.dp.roundToPx() }

@Composable
internal fun SettingsKey(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
    value: String = "",
    role: Role = if (selected == null || value.isNotEmpty()) Role.Button else Role.RadioButton,
    dense: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val active = selected == true
    Surface(
        modifier = modifier.clip(CockpitShapes.control)
            .semantics { if (selected != null) this.selected = selected }
            .clickable(enabled = enabled, role = role, onClick = onClick),
        shape = CockpitShapes.control,
        color = when {
            primary -> colors.primary
            active -> colors.primaryContainer
            else -> colors.surfaceContainerHigh
        },
        contentColor = when {
            !enabled -> colors.onSurfaceVariant
            primary -> colors.onPrimary
            active -> colors.primary
            else -> CockpitColors.TextPrimary
        },
        border = BorderStroke(1.dp, if (active || primary) colors.primary else MainInstruments.steel),
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = if (dense) 3.dp else 6.dp),
            horizontalArrangement = Arrangement.spacedBy(if (dense) 2.dp else 4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (active && value.isEmpty()) {
                SettingsCheck(Modifier.size(if (dense) 11.dp else 13.dp))
            }
            val type = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap().copy(lineHeight = 1.4.em)
            val denseSize = (14f / LocalDensity.current.fontScale).coerceIn(10f, 14f).sp
            Text(
                label, modifier = if (dense) Modifier.weight(1f) else Modifier,
                style = if (dense) type.copy(fontSize = denseSize) else type,
                autoSize = if (dense) null else TextAutoSize.StepBased(9.sp, 15.sp), maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
            )
            if (value.isNotEmpty()) {
                Text(
                    value, Modifier.weight(1f), color = MainInstruments.output, textAlign = TextAlign.End,
                    style = MaterialTheme.typography.titleMedium.withTabularNumerals(),
                    autoSize = TextAutoSize.StepBased(10.sp, 16.sp), maxLines = 1, softWrap = false,
                )
                SettingsChevron(if (active) 180f else -90f)
            }
        }
    }
}

@Composable
private fun SettingsCheck(modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val bend = Offset(size.width * 0.38f, size.height * 0.8f)
        drawLine(ink, Offset(0f, center.y), bend, 2.dp.toPx())
        drawLine(ink, bend, Offset(size.width, size.height * 0.15f), 2.dp.toPx())
    }
}

@Composable
internal fun SettingsSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        thumbContent = if (checked) {
            { SettingsCheck(Modifier.size(14.dp)) }
        } else null,
    )
}

@Composable
internal fun SettingsChevron(rotation: Float, tint: Color = CockpitColors.TextSecondary) {
    Canvas(Modifier.size(14.dp)) {
        rotate(rotation) {
            val tip = center + Offset(0f, 2.dp.toPx())
            for (side in listOf(-1, 1)) {
                val end = tip + Offset(side * 4.dp.toPx(), -4.dp.toPx())
                drawLine(tint, tip, end, 2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun FittedLabel(text: String, style: TextStyle, modifier: Modifier, align: TextAlign) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val width = measurer.measure(text, style = style, maxLines = 1, softWrap = false).size.width
        Text(
            text, Modifier.fillMaxWidth(), style = style, maxLines = 1,
            autoSize = if (width > constraints.maxWidth) TextAutoSize.StepBased(9.sp, style.fontSize) else null,
            softWrap = false, textAlign = align,
        )
    }
}

@Composable
internal fun SettingsHeading(
    title: String,
    modifier: Modifier = Modifier,
    detail: String = "",
    trailing: @Composable () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier.fillMaxWidth().heightIn(min = if (compactSettings()) 22.dp else 26.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(3.dp, 15.dp).background(MaterialTheme.colorScheme.primary))
            FittedLabel(
                title, MaterialTheme.typography.titleMedium.withKoreanPhraseWrap().copy(color = CockpitColors.TextPrimary),
                Modifier.weight(1f), TextAlign.Start,
            )
            if (detail.isNotEmpty()) {
                Text(detail, style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(), color = MainInstruments.output)
            }
            trailing()
        }
        HorizontalDivider(color = LocalCockpitExtendedColors.current.hudReticle)
    }
}

@Composable
internal fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    detail: String = "",
    trailing: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val extended = LocalCockpitExtendedColors.current
    Surface(
        modifier.fillMaxWidth(),
        shape = CockpitShapes.cutCard,
        color = MaterialTheme.colorScheme.surface,
        contentColor = CockpitColors.TextPrimary,
        border = BorderStroke(CockpitSpacing.hairline, extended.cutCornerStroke.copy(alpha = 0.78f)),
    ) {
        val compact = compactSettings()
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
        ) {
            SettingsHeading(title, detail = detail, trailing = trailing)
            content()
        }
    }
}

@Composable
internal fun SettingsDisclosure(
    label: String,
    summary: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clip(CockpitShapes.control)
                .semantics { stateDescription = if (expanded) "펼쳐짐" else "접힘" }
                .clickable(role = Role.Button) { expanded = !expanded },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(), color = CockpitColors.TextPrimary)
            FittedLabel(
                summary, MaterialTheme.typography.bodySmall.withKoreanPhraseWrap().copy(color = CockpitColors.TextSecondary),
                Modifier.weight(1f), TextAlign.End,
            )
            SettingsChevron(if (expanded) 180f else 0f)
        }
        if (expanded) content()
    }
}

internal fun Modifier.settingsScrollbar(scroll: ScrollState): Modifier = drawBehind {
    if (scroll.maxValue > 0) {
        val x = size.width + 8.dp.toPx()
        val track = (size.height - 20.dp.toPx()).coerceAtLeast(0f)
        val length = track * size.height / (size.height + scroll.maxValue)
        val y = (track - length) * scroll.value / scroll.maxValue
        drawLine(MainInstruments.steel, Offset(x, y), Offset(x, y + length), 2.dp.toPx(), StrokeCap.Round)
        if (scroll.canScrollForward) {
            val tip = Offset(x, size.height - 5.dp.toPx())
            for (side in -1..1 step 2) {
                drawLine(CockpitColors.TextPrimary, tip + Offset(side * 4.dp.toPx(), -4.dp.toPx()), tip, 2.dp.toPx())
            }
        }
    }
}
