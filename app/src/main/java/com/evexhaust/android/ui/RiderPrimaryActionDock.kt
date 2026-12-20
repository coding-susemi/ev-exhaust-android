package com.evexhaust.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun RiderPrimaryActionDock(
    dockState: RiderDockSlice,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
) {
    LocalCockpitRecompositionObserver.current?.invoke("RiderPrimaryActionDock")
    val colors = MaterialTheme.colorScheme
    val extended = LocalCockpitExtendedColors.current
    val night = colors.background.luminance() < 0.5f

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .testTag(DashboardTestTags.RIDER_ACTION_DOCK),
        color = if (night) Color(0xFF070C14) else colors.surface,
        border = BorderStroke(
            width = CockpitSpacing.hairline,
            color = if (dockState.isActiveOrStarting) {
                extended.stopContainer.copy(alpha = if (night) 0.55f else 0.38f)
            } else {
                extended.cutCornerStroke
            },
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.sm),
        ) {
            RiderStartStopButton(
                dockState = dockState,
                actions = actions,
                night = night,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun RiderStartStopButton(
    dockState: RiderDockSlice,
    actions: DashboardActions,
    night: Boolean,
    modifier: Modifier,
) {
    val active = dockState.isActiveOrStarting
    val extended = LocalCockpitExtendedColors.current
    val borderColor = if (active) {
        if (night) Color(0xFFFF6B70).copy(alpha = 0.72f) else extended.stopContainer
    } else {
        extended.accent
    }
    Button(
        onClick = actions.onToggleStartStop,
        modifier = modifier
            .heightIn(min = CockpitSpacing.thumbTargetMin)
            .testTag(DashboardTestTags.START_STOP_BUTTON),
        shape = CockpitShapes.control,
        border = BorderStroke(1.25.dp, borderColor),
        contentPadding = PaddingValues(horizontal = CockpitSpacing.md, vertical = CockpitSpacing.sm),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (active) extended.stopContainer else MaterialTheme.colorScheme.primary,
            contentColor = if (active) extended.onStop else MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(
                modifier = Modifier
                    .width(4.dp)
                    .height(18.dp)
                    .background(
                        color = if (active) extended.onStop.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                    ),
            )
            Spacer(Modifier.width(CockpitSpacing.sm))
            if (active) {
                Spacer(Modifier.size(10.dp).background(extended.onStop))
                Spacer(Modifier.width(CockpitSpacing.sm))
            }
            Text(
                text = if (active) "주행 정지" else "주행 시작",
                style = MaterialTheme.typography.labelLarge.withKoreanPhraseWrap(),
                textAlign = TextAlign.Center,
            )
        }
    }
}
