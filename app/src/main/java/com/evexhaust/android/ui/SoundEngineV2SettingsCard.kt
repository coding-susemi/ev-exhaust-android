package com.evexhaust.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SpeakerProfile

@Composable
internal fun SoundEngineV2SettingsCard(
    slice: SoundEngineV2Slice,
    actions: DashboardActions,
    compact: Boolean,
    outputSettings: @Composable () -> Unit,
) {
    LocalCockpitRecompositionObserver.current?.invoke("SoundEngineV2SettingsCard")
    SettingsSection(
        "사운드 엔진 v2", Modifier.testTag(DashboardTestTags.SOUND_ENGINE_V2_CARD),
        trailing = {
            if (compact) {
                Row(
                    Modifier.heightIn(min = CockpitSpacing.controlTargetMin)
                        .testTag(DashboardTestTags.VIRTUAL_SHIFT_SWITCH)
                        .toggleable(slice.virtualShiftEnabled, role = Role.Switch, onValueChange = actions.onVirtualShiftEnabledChange),
                    horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("e-Shift", style = MaterialTheme.typography.labelLarge)
                    SettingsSwitch(slice.virtualShiftEnabled, onCheckedChange = null)
                }
            }
        },
    ) {
        if (compact) {
            outputSettings()
        } else {
            SettingsSwitchRow(
                label = "기어 변속 (e-Shift)",
                caption = if (slice.virtualShiftEnabled) "" else "변속 없이 연속 EV 사운드로 출력해요.",
                checked = slice.virtualShiftEnabled,
                tag = DashboardTestTags.VIRTUAL_SHIFT_SWITCH,
                onChange = actions.onVirtualShiftEnabledChange,
            )
        }
        if (slice.virtualShiftEnabled) {
            Text("변속감", style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap())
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
            if (!compact) Text(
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
            label = "스로틀 반응",
            caption = if (slice.throttleResponseEnabled) {
                "가속·감속에 따라 배기음이 역동적으로 반응해요."
            } else {
                "스로틀을 끄고 순수 속도에 따라서만 배기음이 높아져요."
            },
            checked = slice.throttleResponseEnabled,
            tag = DashboardTestTags.THROTTLE_RESPONSE_SWITCH,
            onChange = actions.onThrottleResponseEnabledChange,
        )
        val ceremony = if (slice.ignitionCeremonyEnabled) "켜짐" else "꺼짐"
        SettingsDisclosure("세부 조정", "시동음 $ceremony · ${slice.speakerProfile.label()}") {
            SettingsSwitchRow(
                label = "시동 사운드 세리머니",
                caption = "시동을 켜면 시작음이 울려요.",
                checked = slice.ignitionCeremonyEnabled,
                tag = DashboardTestTags.IGNITION_CEREMONY_SWITCH,
                onChange = actions.onIgnitionCeremonyEnabledChange,
            )
            SettingsHeading("스피커 프로파일")
            SettingsChoiceRow(
                choices = SpeakerProfile.entries,
                selected = slice.speakerProfile,
                label = { it.label() },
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
}

private fun SpeakerProfile.label() = when (this) {
    SpeakerProfile.COMPACT_EXTERNAL -> "소형 BT"
    SpeakerProfile.CAR_AUDIO -> "차량 오디오"
    SpeakerProfile.HEADPHONES_HELMET -> "헬멧·이어폰"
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
            if (caption.isNotEmpty()) Text(
                caption,
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SettingsSwitch(checked = checked, onCheckedChange = null)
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
    val dense = choices.size >= 3 && choices.any { label(it).length >= 5 }
    Row(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
    ) {
        choices.forEach { choice ->
            SettingsKey(
                label = label(choice),
                selected = choice == selected,
                dense = dense,
                onClick = { onSelect(choice) },
                modifier = Modifier.weight(1f).testTag(tag(choice)),
            )
        }
    }
}
