package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SpeakerProfile

@Composable
internal fun SoundEngineV2SettingsCard(slice: SoundEngineV2Slice, actions: DashboardActions) {
    LocalCockpitRecompositionObserver.current?.invoke("SoundEngineV2SettingsCard")
    V2SettingsSurface(DashboardTestTags.SOUND_ENGINE_V2_CARD) {
        Text("사운드 엔진 v2", style = MaterialTheme.typography.titleMedium.withKoreanPhraseWrap())
        SettingsSwitchRow(
            label = "가상 다단 변속 (e-Shift)",
            caption = "속도에 따라 4단까지 변속해요.",
            checked = slice.virtualShiftEnabled,
            tag = DashboardTestTags.VIRTUAL_SHIFT_SWITCH,
            onChange = actions.onVirtualShiftEnabledChange,
        )
        if (slice.virtualShiftEnabled) {
            SettingsChoiceRow(
                choices = ShiftFeelMode.entries,
                selected = slice.shiftFeelMode,
                label = {
                    when (it) {
                        ShiftFeelMode.SOFT -> "부드럽게"
                        ShiftFeelMode.SPORTY -> "스포티"
                        ShiftFeelMode.HARD -> "하드"
                    }
                },
                tag = DashboardTestTags::shiftFeelTag,
                onSelect = actions.onShiftFeelModeChange,
            )
            Text(
                when (slice.shiftFeelMode) {
                    ShiftFeelMode.SOFT -> "짧고 부드럽게 이어져요."
                    ShiftFeelMode.SPORTY -> "탁 끊긴 뒤 힘차게 밀어줘요."
                    ShiftFeelMode.HARD -> "길게 끊기고 강하게 울려요."
                },
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SettingsSwitchRow(
            label = "시동 사운드 세리머니",
            caption = "시동을 켜면 시작음이 울려요.",
            checked = slice.ignitionCeremonyEnabled,
            tag = DashboardTestTags.IGNITION_CEREMONY_SWITCH,
            onChange = actions.onIgnitionCeremonyEnabledChange,
        )
        HorizontalDivider(thickness = CockpitSpacing.hairline, color = MaterialTheme.colorScheme.outlineVariant)
        Text("스피커 프로파일", style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap())
        SettingsChoiceRow(
            choices = SpeakerProfile.entries,
            selected = slice.speakerProfile,
            label = {
                when (it) {
                    SpeakerProfile.COMPACT_EXTERNAL -> "소형 BT"
                    SpeakerProfile.CAR_AUDIO -> "차량 오디오"
                    SpeakerProfile.HEADPHONES_HELMET -> "헬멧·이어폰"
                }
            },
            tag = DashboardTestTags::speakerProfileTag,
            onSelect = actions.onSpeakerProfileChange,
            modifier = Modifier.testTag(DashboardTestTags.SPEAKER_PROFILE_SELECTOR),
        )
        Text(
            "출력 기기에 맞춰 음색을 조절해요.",
            style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun V2SettingsSurface(tag: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag(tag),
        shape = CockpitShapes.cutCard,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(CockpitSpacing.hairline, LocalCockpitExtendedColors.current.cutCornerStroke),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(CockpitSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            content = content,
        )
    }
}

@Composable
internal fun SettingsSwitchRow(
    label: String,
    caption: String,
    checked: Boolean,
    tag: String,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = CockpitSpacing.controlTargetMin)
            .testTag(tag).toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CockpitSpacing.xs)) {
            Text(label, style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap())
            Text(
                caption,
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun <T> SettingsChoiceRow(
    choices: List<T>,
    selected: T?,
    label: (T) -> String,
    tag: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCockpitExtendedColors.current
    val colors = MaterialTheme.colorScheme
    FlowRow(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
    ) {
        choices.forEach { choice ->
            val active = choice == selected
            Surface(
                selected = active,
                onClick = { onSelect(choice) },
                modifier = Modifier.testTag(tag(choice)),
                shape = CockpitShapes.control,
                color = if (active) extended.accentContainer else colors.surfaceContainerHigh,
                contentColor = if (active) extended.accent else colors.onSurface,
                border = if (active) BorderStroke(CockpitSpacing.hairline * 2, extended.accent)
                else BorderStroke(CockpitSpacing.hairline, extended.cutCornerStroke),
            ) {
                Box(
                    modifier = Modifier.sizeIn(
                        minWidth = CockpitSpacing.controlTargetMin,
                        minHeight = CockpitSpacing.controlTargetMin,
                    ).padding(CockpitSpacing.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label(choice),
                        style = MaterialTheme.typography.labelMedium.withKoreanPhraseWrap(),
                    )
                }
            }
        }
    }
}
