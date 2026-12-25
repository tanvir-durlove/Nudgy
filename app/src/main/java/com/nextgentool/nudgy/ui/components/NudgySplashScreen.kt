package com.nextgentool.nudgy.ui.components

import com.nextgentool.nudgy.ui.theme.NudgyPrimary

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Animated launch splash, shown after the system splash is dismissed.
 * Teal background (option B, Tanvir 2026-12-24 — same teal as the
 * launcher icon and the system splash, both modes), the big brand
 * logo mark (coral bar + two white bars) at the centre. Takes
 * ~950ms, then [onFinished] hands over to the main flow.
 *
 * Entrance: the three bars rise into place one after another —
 * coral, tilted, upright — staggered 120ms apart, each rising over
 * 360ms, so the whole mark settles in ~600ms; then a short hold.
 * The "NUDGY" text is NOT here (step 5a-wire decision stands).
 * Wired into the launch flow by MainActivity (once per cold start —
 * see shouldShowSplash).
 */
@Composable
fun NudgySplashScreen(
    onFinished: () -> Unit
) {
    var started by remember { mutableStateOf(false) }
    // One progress per bar, staggered by tween delay: bar i starts
    // at i*120ms and rises over 360ms (last bar settles at 600ms).
    val barProgress = List(3) { index ->
        val progress by animateFloatAsState(
            targetValue = if (started) 1f else 0f,
            animationSpec = tween(
                durationMillis = 360,
                delayMillis = index * 120,
                easing = FastOutSlowInEasing
            ),
            label = "splash_bar_$index"
        )
        progress
    }
    LaunchedEffect(Unit) {
        started = true
        delay(600)
        delay(350)
        onFinished()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyPrimary)
            .testTag("splash_screen"),
        contentAlignment = Alignment.Center
    ) {
        NudgyLogoMark(
            width = 220.dp,
            height = 96.dp,
            barColor = Color.White,
            barProgress = barProgress
        )
    }
}
