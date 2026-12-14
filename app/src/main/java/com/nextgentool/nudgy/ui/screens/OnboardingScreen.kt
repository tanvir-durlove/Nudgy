package com.nextgentool.nudgy.ui.screens

import androidx.annotation.RawRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ui.components.NudgyCheckbox
import com.nextgentool.nudgy.ui.components.NudgyLogoMark
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgySwitchOff
import com.nextgentool.nudgy.ui.theme.NudgyTokens

/**
 * Sprint 7 — the first-run tutorial rebuilt to the prototype
 * (scr-onboarding): centred hero (logo mark 64px + "Nudgy" 30sp +
 * tagline), one white card holding one of 3 slides (pill
 * "Step N of 3", h2 23sp, illustration), dots, Next (teal) + a
 * "Skip the tour" ghost button. The S6-3 four-page layout (icon in
 * a teal circle + top-right Skip) is gone.
 *
 * Design-only: the behaviour is unchanged — OnboardingViewModel,
 * the MainActivity gate, finish() semantics, rememberSaveable page
 * state and isReView are all untouched. One disclosed deviation
 * from the static prototype, behaviour winning over design: the
 * sample-offer checkbox stays on the last slide, first launch
 * only, checked by default — the prototype shows no checkbox, but
 * dropping it would silently change what finishing seeds.
 *
 * Lottie slides (2026-12-13, brief D1–D8): the story is now
 * Say it → Plan → Groups and each slide's illustration slot holds
 * a looping Lottie animation (res/raw/onboarding_*, coral remapped
 * to the teal scale per-occurrence before commit — zero coral).
 * The chrome (hero, card, pill, title, body, dots, bottom-pinned
 * buttons, insets) is the PR-B form unchanged. The animation
 * lettering is baked vector shapes (English in both locales —
 * disclosed, D7); the animation itself is decorative for
 * TalkBack (D6: pill/title/body carry the content).
 *
 * The whole column scrolls: a slide (220dp animation + sample
 * offer on the last) is taller than a short screen, and clipping
 * it would hide the checkbox that decides what finishing seeds.
 * Each slide starts at the top (LaunchedEffect resets the scroll on every page change) —
 * otherwise a user who scrolled down to reach Next would land
 * mid-way into the new slide.
 */
@Composable
fun OnboardingScreen(
    isReView: Boolean = false,
    // Loop forever in the app (the last frame is a fade-to-blank
    // loop point). Tests pass 1: an infinite animation keeps the
    // compose test clock busy forever, so waitForIdle can never
    // see idle — and pausing the clock instead starves
    // recomposition (PR #252 runs 49182321796/49184666636/
    // 49187137514). Call sites use the default.
    animationIterations: Int = LottieConstants.IterateForever,
    onFinish: (includeSamples: Boolean) -> Unit
) {
    var page by rememberSaveable { mutableStateOf(0) }
    var includeSamples by rememberSaveable { mutableStateOf(true) }
    val isLastPage = page == ONBOARDING_SLIDES.size - 1
    val scrollState = rememberScrollState()
    // Each slide starts at the top: without this, a user who scrolled
    // down to reach Next would land mid-way into the new slide (its
    // pill and heading scrolled out of view) instead of at its top.
    LaunchedEffect(page) {
        scrollState.scrollTo(0)
    }

    // PR-B (item 7): status/navigation insets (logo was clipped
    // under the status bar, edge-to-edge targetSdk 36) and the
    // dots/buttons pinned to the bottom (D7.1 weight distribution
    // — the scroll area takes the slack, no large empty bottom).
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            // Batch 8a: prototype pad 6/18 (P:86); bottom stays
            // 18 + the 16dp trailing spacer = 34 total (D5 — the
            // prototype's 110 is nav-overlay leakage, partial).
            .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 18.dp)
    ) {
      Column(
        modifier = Modifier
            .weight(1f)
            .verticalScroll(scrollState)
      ) {
        // Hero (prototype scr-onboarding): centred logo + name + tagline.
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Hero pad-top 26 (P:385); logo drawn 44x19 (D1
            // proto-exact — the 64px box draws ~43.5x19).
            Spacer(modifier = Modifier.height(26.dp))
            // PR-B: prototype 64px logo box restored, mark centred
            // (D1 shrank the box with the mark and shifted the
            // screen up; the box whitespace is layout).
            Box(
                modifier = Modifier.size(64.dp),
                contentAlignment = Alignment.Center
            ) {
                NudgyLogoMark(width = 44.dp, height = 19.dp)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.app_name),
                fontSize = 30.sp,
                fontWeight = FontWeight.Black,
                color = NudgyCharcoal
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.onboarding_tagline),
                fontSize = 13.sp,
                lineHeight = 19.5.sp,
                color = NudgyMuted
            )
        }
        // Hero bottom pad 6 (P:385) before the card.
        Spacer(modifier = Modifier.height(6.dp))
        // The slide card: one slide at a time (prototype .card, 18px padding,
        // min-height 340px — design fix 25, OB-2).
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 340.dp)
                .testTag("onboarding_slide_card"),
            shape = NudgyTokens.cardRadius,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = NudgyTokens.cardElevation,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                val slide = ONBOARDING_SLIDES[page]
                // Pill "Step N of 3 · …" (prototype .pill-note).
                Box(
                    modifier = Modifier.background(
                        color = colorResource(R.color.nudgy_teal_soft),
                        shape = CircleShape
                    )
                ) {
                    Text(
                        text = stringResource(slide.pillRes),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = colorResource(R.color.nudgy_teal_dark),
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = stringResource(slide.titleRes),
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = NudgyCharcoal,
                    modifier = Modifier.testTag("onboarding_page_title")
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(slide.bodyRes),
                    fontSize = 13.sp,
                    lineHeight = 19.5.sp,
                    color = NudgyMuted
                )
                Spacer(modifier = Modifier.height(16.dp))
                // Illustration slot: the slide's looping animation,
                // capped at 220dp square centred in the card (D5 —
                // full card width would push the card to ~470dp and
                // scroll on most phones). key(page) restarts the
                // loop from frame 0 on every slide change.
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    key(page) {
                        OnboardingAnimation(
                            animRes = slide.animRes,
                            iterations = animationIterations
                        )
                    }
                }
                // The sample offer lives on the LAST page only, and
                // only on the first launch — never in a re-view
                // (S6-3 behaviour, unchanged; it moved from the old
                // Chat slide to the new Groups slide, still last).
                if (isLastPage && !isReView) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_sample_offer")
                    ) {
                        // Batch 7 (D3): shared checkbox system; the
                        // onboarding_sample_checkbox tag is preserved.
                        NudgyCheckbox(
                            checked = includeSamples,
                            onCheckedChange = { includeSamples = it },
                            testTag = "onboarding_sample_checkbox",
                            contentDescription = stringResource(R.string.onboarding_sample_title)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.onboarding_sample_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = NudgyCharcoal
                            )
                            Text(
                                text = stringResource(R.string.onboarding_sample_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = NudgyMuted
                            )
                        }
                    }
                }
            }
        }
      }
        // Page dots (prototype .ob-dots: 8dp circles, the active one a
        // 24dp pill — design fix 25, OB-1).
        Spacer(modifier = Modifier.height(18.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            ONBOARDING_SLIDES.indices.forEach { index ->
                Box(
                    modifier = Modifier
                        .then(
                            if (index == page) Modifier.size(width = 24.dp, height = 8.dp)
                            else Modifier.size(8.dp)
                        )
                        .testTag("onboarding_dot_$index")
                        .background(
                            color = if (index == page) {
                                colorResource(R.color.nudgy_teal)
                            } else {
                                NudgySwitchOff
                            },
                            shape = CircleShape
                        )
                )
            }
        }
        Spacer(modifier = Modifier.height(18.dp))
        // Batch 8a: prototype .btn / .btn-ghost via NudgyPillButton
        // (min-height 44; Skip white + 1px line). testTags and
        // onClick verbatim — flow logic untouched.
        NudgyPillButton(
            text = stringResource(
                when {
                    !isLastPage -> R.string.onboarding_next
                    isReView -> R.string.onboarding_done
                    else -> R.string.onboarding_finish
                }
            ),
            onClick = {
                if (isLastPage) {
                    onFinish(if (isReView) false else includeSamples)
                } else {
                    page++
                }
            },
            variant = NudgyPillButtonVariant.Teal,
            modifier = Modifier.fillMaxWidth(),
            testTag = if (isLastPage) "onboarding_finish" else "onboarding_next"
        )
        // "Skip the tour" ghost (prototype .btn-ghost) — this replaces
        // the old top-right Skip TextButton; the prototype has none.
        Spacer(modifier = Modifier.height(10.dp))
        NudgyPillButton(
            text = stringResource(R.string.onboarding_skip_tour),
            onClick = { onFinish(false) },
            variant = NudgyPillButtonVariant.Ghost,
            modifier = Modifier.fillMaxWidth(),
            testTag = "onboarding_skip"
        )
        Spacer(modifier = Modifier.height(16.dp))
    }
}

/**
 * One slide's looping Lottie illustration (220dp square, D5).
 *
 * Loop forever (brief §4): the last frame of each animation is a
 * fade-to-blank loop point, so play-once-and-hold would end on an
 * empty card. Only the current slide is composed, so only one
 * composition is parsed at a time.
 *
 * Decorative for TalkBack (D6): clearAndSetSemantics removes the
 * node — pill/title/body already convey the slide. The testTag
 * sits before clearAndSetSemantics in the chain so it survives.
 *
 * Inspection mode (Paparazzi / preview) renders a static box of
 * identical size instead: an animation clock in a snapshot is
 * non-deterministic, and the golden pins the chrome, not a frame
 * of the animation (disclosed in the PR).
 */
@Composable
private fun OnboardingAnimation(@RawRes animRes: Int, iterations: Int) {
    val modifier = Modifier
        .size(220.dp)
        .testTag("onboarding_animation")
        .clearAndSetSemantics {}
    if (LocalInspectionMode.current) {
        Box(modifier = modifier)
        return
    }
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(animRes))
    val progress by animateLottieCompositionAsState(
        composition = composition,
        iterations = iterations
    )
    LottieAnimation(
        composition = composition,
        progress = { progress },
        modifier = modifier
    )
}

private data class OnboardingSlide(
    val pillRes: Int,
    val titleRes: Int,
    val bodyRes: Int,
    @RawRes val animRes: Int
)

/** The three tutorial slides: Say it → Plan → Groups (D1). */
private val ONBOARDING_SLIDES = listOf(
    OnboardingSlide(
        pillRes = R.string.onboarding_slide1_pill,
        titleRes = R.string.onboarding_slide1_title,
        bodyRes = R.string.onboarding_slide1_body,
        animRes = R.raw.onboarding_1_say_it
    ),
    OnboardingSlide(
        pillRes = R.string.onboarding_slide2_pill,
        titleRes = R.string.onboarding_slide2_title,
        bodyRes = R.string.onboarding_slide2_body,
        animRes = R.raw.onboarding_2_plan
    ),
    OnboardingSlide(
        pillRes = R.string.onboarding_slide3_pill,
        titleRes = R.string.onboarding_slide3_title,
        bodyRes = R.string.onboarding_slide3_body,
        animRes = R.raw.onboarding_3_groups
    )
)
