package com.evexhaust.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.avas.core.telemetry.SpeakerProfile
import com.evexhaust.android.session.RideMode

internal enum class EvSettingsPage(val title: String) {
    HUB("설정"),
    SOUND_ENGINE("사운드 엔진 · 음색"),
    OUTPUT_TUNING("출력 · 음량 조정"),
    ACCENT_COLOR("강조 컬러"),
    RIDE_BLE("주행 · BLE 속도 센서"),
    AUDIO_ROUTING("오디오 라우팅 · 삼성 가이드"),
    SIMULATOR("시뮬레이터 · 테스트"),
}

@Composable
internal fun DashboardSettings(
    state: RiderDashboardUiState,
    actions: DashboardActions,
    modifier: Modifier,
    onClose: () -> Unit,
) {
    var currentPage by rememberSaveable { mutableStateOf(EvSettingsPage.HUB) }
    val stateHolder = rememberSaveableStateHolder()
    BackHandler(enabled = currentPage != EvSettingsPage.HUB) {
        currentPage = EvSettingsPage.HUB
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsTopBar(
            page = currentPage,
            onBack = { currentPage = EvSettingsPage.HUB },
            onClose = onClose,
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            stateHolder.SaveableStateProvider(currentPage) {
                if (currentPage == EvSettingsPage.HUB) {
                    SettingsHubBody(
                        state = state,
                        actions = actions,
                        onOpenPage = { currentPage = it },
                    )
                } else {
                    SettingsSubPageBody(
                        page = currentPage,
                        state = state,
                        actions = actions,
                    )
                }
            }
        }
    }
}

internal val SettingsTopBarActionShape = CockpitShapes.control

@Composable
private fun SettingsTopBarActionButton(
    onClick: () -> Unit,
    tag: String,
    description: String,
    icon: @Composable () -> Unit,
) {
    val extended = LocalCockpitExtendedColors.current
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(CockpitSpacing.controlTargetMin)
            .testTag(tag)
            .semantics { contentDescription = description },
        shape = SettingsTopBarActionShape,
        color = CockpitColors.SurfaceElevated,
        contentColor = CockpitColors.TextPrimary,
        border = BorderStroke(CockpitSpacing.hairline, extended.cutCornerStroke.copy(alpha = 0.78f)),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            icon()
        }
    }
}

@Composable
private fun SettingsTopBar(
    page: EvSettingsPage,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val isHub = page == EvSettingsPage.HUB
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SettingsTopBarActionButton(
            onClick = if (isHub) onClose else onBack,
            tag = if (isHub) DashboardTestTags.CLOSE_SETTINGS else DashboardTestTags.SETTINGS_BACK_BUTTON,
            description = if (isHub) "닫기" else "설정 목록으로",
        ) {
            SettingsBackArrow()
        }
        Text(
            text = page.title,
            modifier = Modifier
                .weight(1f)
                .then(if (isHub) Modifier else Modifier.testTag(DashboardTestTags.SETTINGS_SUBPAGE_TITLE)),
            color = CockpitColors.TextPrimary,
            style = MaterialTheme.typography.titleLarge.withKoreanPhraseWrap().copy(
                fontWeight = FontWeight.Bold,
                lineHeight = 1.35.em,
            ),
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(14.sp, 20.sp),
        )
        if (!isHub) {
            SettingsTopBarActionButton(
                onClick = onClose,
                tag = DashboardTestTags.CLOSE_SETTINGS,
                description = "닫기",
            ) {
                SettingsCloseCross()
            }
        }
    }
}

@Composable
private fun SettingsHubBody(
    state: RiderDashboardUiState,
    actions: DashboardActions,
    onOpenPage: (EvSettingsPage) -> Unit,
) {
    val scroll = rememberScrollState()
    val primaryRows = buildPrimarySettingsRows(state)
    val deviceRows = buildDeviceSettingsRows(state)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag(DashboardTestTags.SETTINGS_HUB_LIST)
            .settingsScrollbar(scroll)
            .verticalScroll(scroll)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.notificationPermissionDenied) {
            NotificationPermissionBanner(actions)
        }
        Column(
            modifier = Modifier.fillMaxWidth().testTag(DashboardTestTags.SETTINGS_HUB_GROUPS),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsMenuGroup(items = primaryRows, onSelect = onOpenPage)
            SettingsMenuGroup(items = deviceRows, onSelect = onOpenPage)
        }
        OmoCreditSettingsCard()
    }
}

@Composable
private fun SettingsSubPageBody(
    page: EvSettingsPage,
    state: RiderDashboardUiState,
    actions: DashboardActions,
) {
    val scroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme
    val extended = LocalCockpitExtendedColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .settingsScrollbar(scroll)
            .verticalScroll(scroll)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (page) {
            EvSettingsPage.SOUND_ENGINE -> {
                SoundEngineV2SettingsCard(state.toSoundEngineV2Slice(), actions, compact = false) {}
            }
            EvSettingsPage.OUTPUT_TUNING -> {
                SettingsSection("출력 조정") {
                    OutputSettings(state, actions)
                }
                OutdoorMaxLoudnessSection(
                    enabled = state.activeOutdoorMaxLoudnessEnabled,
                    speakerProfile = state.preferences.speakerProfile,
                    onToggle = actions.onOutdoorMaxLoudnessEnabledChange,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = CockpitShapes.cutCard,
                    color = colors.surface,
                    border = BorderStroke(CockpitSpacing.hairline, extended.cutCornerStroke),
                ) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                        AudioTuningOptions(state.toPresetAndTuningSlice(), actions)
                    }
                }
            }
            EvSettingsPage.ACCENT_COLOR -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = CockpitShapes.cutCard,
                    color = colors.surface,
                    border = BorderStroke(CockpitSpacing.hairline, extended.cutCornerStroke),
                ) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                        AccentColorSelector(state.toPresetAndTuningSlice(), actions)
                    }
                }
            }
            EvSettingsPage.RIDE_BLE -> {
                ScooterBleAndRemoteCard(state.toScooterConnectionSlice(), actions)
            }
            EvSettingsPage.AUDIO_ROUTING -> {
                AudioRoutingSamsungCard(state.toAudioRoutingSlice(), actions)
                DrivingSafetyNoticeCard()
            }
            EvSettingsPage.SIMULATOR -> {
                val tunnel = state.telemetry.simulatorTunnelStale
                val simActive = state.selectedMode == RideMode.SIMULATOR
                SettingsSection("시뮬레이터 · 테스트") {
                    Text(
                        text = if (simActive) {
                            "시뮬레이터 모드가 활성화되어 있습니다. 계기판 링과 하단 버튼으로 속도와 출발 펀치를 제어하며, 아래 버튼으로 터널 신호 끊김을 시험할 수 있습니다."
                        } else {
                            "현재 GPS 실주행 모드입니다. 메인 화면에서 주행 모드를 시뮬레이터로 바꾸면 터널 테스트를 실행할 수 있습니다."
                        },
                        style = MaterialTheme.typography.bodyMedium.withKoreanPhraseWrap().copy(lineHeight = 1.4.em),
                        color = colors.onSurfaceVariant,
                    )
                    SettingsKey(
                        label = if (tunnel) "터널 끊김 해제" else "터널 테스트",
                        onClick = { actions.onSimulatorTunnelToggle(!tunnel) },
                        modifier = Modifier.fillMaxWidth().testTag(DashboardTestTags.SIMULATOR_TUNNEL_BUTTON),
                        selected = tunnel,
                        enabled = simActive,
                        role = Role.Button,
                    )
                }
            }
            EvSettingsPage.HUB -> Unit
        }
    }
}

@Composable
private fun OutdoorMaxLoudnessSection(
    enabled: Boolean,
    speakerProfile: SpeakerProfile,
    onToggle: (Boolean) -> Unit,
) {
    val helmetLimited = enabled && speakerProfile == SpeakerProfile.HEADPHONES_HELMET
    SettingsSection(
        title = "야외 최대 음압",
        modifier = Modifier.testTag(DashboardTestTags.OUTDOOR_MAX_LOUDNESS_CARD),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = CockpitSpacing.controlTargetMin)
                .testTag(DashboardTestTags.OUTDOOR_MAX_LOUDNESS_SWITCH)
                .toggleable(value = enabled, role = Role.Switch, onValueChange = onToggle),
            horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            ) {
                Text(
                    text = "야외 최대 음압 모드",
                    style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap().copy(lineHeight = 1.4.em),
                    color = CockpitColors.TextPrimary,
                )
                Text(
                    text = "야외 킥보드·소형 스피커용 고음압과 중고역 관통 부스트를 적용해요. 이어폰·헬멧 프로파일에서는 청력 보호로 자동 제한돼요.",
                    style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap().copy(lineHeight = 1.45.em),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SettingsSwitch(checked = enabled, onCheckedChange = null)
        }
        if (helmetLimited) {
            Text(
                text = "헬멧·이어폰 프로파일에서는 청력 보호를 위해 자동 제한 중이에요.",
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(DashboardTestTags.OUTDOOR_MAX_LOUDNESS_HELMET_NOTICE),
                style = MaterialTheme.typography.bodySmall.withKoreanPhraseWrap().copy(lineHeight = 1.45.em),
                color = CockpitColors.TelemetryAmber,
            )
        }
    }
}
