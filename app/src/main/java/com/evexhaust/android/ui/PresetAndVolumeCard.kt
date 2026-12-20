package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.VolumeMode
import kotlin.math.roundToInt

@Composable
internal fun PresetAndVolumeCard(
    state: RiderDashboardUiState,
    actions: DashboardActions,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CockpitShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(CockpitSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.xs)) {
                Text(
                    text = "SF / EV 배기음 프리셋",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "60 km/h 부근에서 피크 속도감 · 상한 80 km/h",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm)) {
                ExhaustPreset.entries.forEach { preset ->
                    PresetRow(
                        preset = preset,
                        selected = state.activePreset == preset,
                        onSelect = { actions.onSelectPreset(preset) },
                    )
                }
            }

            HorizontalDivider(
                thickness = CockpitSpacing.hairline,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            ) {
                ModeOptionButton(
                    label = "주간",
                    selected = state.activeVolumeMode == VolumeMode.DAY,
                    testTag = DashboardTestTags.VOLUME_MODE_DAY_BUTTON,
                    onClick = { actions.onToggleVolumeMode(VolumeMode.DAY) },
                    modifier = Modifier.weight(1f),
                )
                ModeOptionButton(
                    label = "야간(-5dB)",
                    selected = state.activeVolumeMode == VolumeMode.NIGHT,
                    testTag = DashboardTestTags.VOLUME_MODE_NIGHT_BUTTON,
                    onClick = { actions.onToggleVolumeMode(VolumeMode.NIGHT) },
                    modifier = Modifier.weight(1f),
                )
            }

            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "출력 볼륨",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${(state.activeVolume * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Slider(
                    value = state.activeVolume.coerceIn(0f, 1f),
                    onValueChange = actions.onVolumeChange,
                    valueRange = 0f..1f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(DashboardTestTags.VOLUME_SLIDER),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm)) {
                Text(
                    text = "고속 감쇠 커브",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                ) {
                    HighSpeedTaperMode.entries.forEach { taper ->
                        ModeOptionButton(
                            label = taper.toKoreanLabel(),
                            selected = state.activeHighSpeedTaper == taper,
                            testTag = DashboardTestTags.taperChipTag(taper),
                            onClick = { actions.onHighSpeedTaperChange(taper) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PresetRow(
    preset: ExhaustPreset,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = CockpitSpacing.thumbTargetMin)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onSelect)
            .testTag(DashboardTestTags.presetCardTag(preset)),
        shape = CockpitShapes.control,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        border = BorderStroke(CockpitSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CockpitSpacing.lg, vertical = CockpitSpacing.md),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = preset.toKoreanTitle(),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                Text(
                    text = preset.toKoreanCaption(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            if (selected) {
                Text(
                    text = "선택됨",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
internal fun ModeOptionButton(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .heightIn(min = CockpitSpacing.controlTargetMin)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .testTag(testTag),
        shape = CockpitShapes.control,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        border = BorderStroke(CockpitSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.sm),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}
