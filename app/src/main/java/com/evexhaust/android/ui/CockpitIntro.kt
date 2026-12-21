package com.evexhaust.android.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.evexhaust.android.R

@Composable
internal fun CockpitIntro() {
    val context = LocalContext.current
    val override = LocalCockpitReducedMotionOverride.current
    var finished by remember {
        mutableStateOf(isReducedMotionEnabled(readAnimatorDurationScale(context), override = override))
    }
    if (finished) return

    // Drive the real bezel in isolation; the dashboard's telemetry and ignition remain untouched.
    val silent = remember { mutableStateOf(CockpitTelemetrySlice()) }
    val motion = remember {
        CockpitMotionState(initialReducedMotion = false).apply {
            ceremonyPhase = IgnitionCeremonyPhase.STARTUP
            ceremonyFraction = 0f
        }
    }
    var frame by remember { mutableStateOf(evaluateCockpitIntro(0f)) }
    LaunchedEffect(Unit) {
        // Compose applies the system duration scale to the tween, so don't multiply it again.
        animate(0f, 1f, animationSpec = tween(COCKPIT_INTRO_DURATION_MS, easing = LinearEasing)) { t, _ ->
            frame = evaluateCockpitIntro(t)
            motion.ceremonyFraction = frame.sweepFraction
            val ignition = evaluateIgnitionStartup(frame.sweepFraction, liveTargetProgress = 0f)
            motion.springProgress = ignition.arcProgress
            motion.springGlow = ignition.glowMultiplier
            motion.gyroAngleDeg = 60f * frame.sweepFraction
            motion.scannerAngleDeg = GAUGE_START_ANGLE + GAUGE_SWEEP_ANGLE * ignition.arcProgress - 56f
        }
        finished = true
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black).testTag("cockpit_intro")
            .clickable(onClickLabel = "시작 애니메이션 건너뛰기") { finished = true },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(R.drawable.cockpit_bg_carbon),
            contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = frame.carbonAlpha },
            contentScale = ContentScale.Crop,
        )
        Box(
            Modifier.widthIn(max = 360.dp).aspectRatio(1f),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalCockpitExtendedColors provides CockpitNightOledExtendedColors) {
                CockpitTelemetryGauge(silent, motion, Modifier.fillMaxSize().graphicsLayer {
                    alpha = frame.bezelAlpha
                })
            }
            Column(
                Modifier.fillMaxWidth(0.44f).graphicsLayer {
                    alpha = frame.bezelAlpha
                    scaleX = 0.92f + 0.08f * frame.lockIn
                    scaleY = scaleX
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "EV EXHAUST", color = Color.White,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black, lineHeight = 1.1.em),
                    maxLines = 1, autoSize = TextAutoSize.StepBased(8.sp, 24.sp),
                )
                Text(
                    "// LIVE", Modifier.graphicsLayer { alpha = frame.lockIn },
                    color = CockpitNightOledExtendedColors.accent,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.16.em),
                    maxLines = 1, autoSize = TextAutoSize.StepBased(8.sp, 16.sp),
                )
            }
        }
        IntroOmoWatermark(
            alpha = { frame.bezelAlpha * 0.92f },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
