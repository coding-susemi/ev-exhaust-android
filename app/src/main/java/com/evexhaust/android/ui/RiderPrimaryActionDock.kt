package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign

@Composable
fun RiderPrimaryActionDock(
    dockState: RiderDockSlice,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    LocalCockpitRecompositionObserver.current?.invoke("RiderPrimaryActionDock")
    val compact = LocalConfiguration.current.screenHeightDp < 480
    val colors = MaterialTheme.colorScheme
    val outline = BorderStroke(CockpitSpacing.hairline, LocalCockpitExtendedColors.current.cutCornerStroke)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .testTag(DashboardTestTags.RIDER_ACTION_DOCK),
        color = colors.surface,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
        ) {
            if (!compact) {
                RiderStartStopButton(dockState, actions, Modifier.fillMaxWidth())
            }
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(CockpitSpacing.sm),
            ) {
                if (compact) {
                    RiderStartStopButton(dockState, actions, Modifier.weight(1.4f).fillMaxHeight())
                }
                FilledTonalButton(
                    onClick = actions.onToggleMute,
                    modifier = Modifier
                        .weight(if (compact) 0.9f else 1f)
                        .fillMaxHeight()
                        .heightIn(min = CockpitSpacing.thumbTargetMin)
                        .testTag(DashboardTestTags.MUTE_BUTTON),
                    shape = CockpitShapes.control,
                    border = outline,
                    contentPadding = PaddingValues(CockpitSpacing.sm),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (dockState.isUserMuted) colors.surfaceContainerHighest else colors.surfaceVariant,
                        contentColor = colors.onSurface,
                    ),
                ) {
                    Text(
                        text = if (dockState.isUserMuted) "음소거 해제" else "음소거",
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                    )
                }
                FilledTonalButton(
                    onClick = actions.onTriggerChime,
                    enabled = dockState.isChimeEnabled,
                    modifier = Modifier
                        .weight(if (compact) 1.1f else 1.25f)
                        .fillMaxHeight()
                        .heightIn(min = CockpitSpacing.thumbTargetMin)
                        .testTag(DashboardTestTags.CHIME_BUTTON),
                    shape = CockpitShapes.control,
                    border = if (dockState.isChimeEnabled) outline else null,
                    contentPadding = PaddingValues(CockpitSpacing.sm),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                        disabledContainerColor = colors.surfaceVariant,
                        disabledContentColor = colors.onSurfaceVariant,
                    ),
                ) {
                    Text(
                        text = "양해 알림(\"띠-링\")",
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun RiderStartStopButton(
    dockState: RiderDockSlice,
    actions: DashboardActions,
    modifier: Modifier,
) {
    val active = dockState.isActiveOrStarting
    val extended = LocalCockpitExtendedColors.current
    Button(
        onClick = actions.onToggleStartStop,
        modifier = modifier
            .heightIn(min = CockpitSpacing.thumbTargetMin)
            .testTag(DashboardTestTags.START_STOP_BUTTON),
        shape = CockpitShapes.control,
        contentPadding = PaddingValues(CockpitSpacing.sm),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (active) extended.stopContainer else MaterialTheme.colorScheme.primary,
            contentColor = if (active) extended.onStop else MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        if (active) {
            Spacer(Modifier.size(CockpitSpacing.md).background(extended.onStop))
            Spacer(Modifier.size(CockpitSpacing.sm))
        }
        Text(
            text = if (active) "주행 정지" else "주행 시작",
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
        )
    }
}
