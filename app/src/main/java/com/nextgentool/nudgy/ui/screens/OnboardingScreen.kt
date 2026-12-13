package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ui.components.NudgyLogoMark
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCream
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgySwitchOff
import com.nextgentool.nudgy.ui.components.NudgyCheckbox
import com.nextgentool.nudgy.ui.components.NudgyIcons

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
 * state and isReView are all untouched. Two disclosed deviations
 * from the static prototype, both behaviour winning over design:
 * (1) the sample-offer checkbox stays on the last slide, first
 * launch only, checked by default — the prototype shows no
 * checkbox, but dropping it would silently change what finishing
 * seeds; (2) the slide illustrations (task rows, carry banner,
 * chat bubbles) are STATIC — they picture the feature, they are
 * not live data; the real seeded samples are unchanged.
 *
 * The whole column scrolls: slide 3 (bubbles + sample offer) is
 * taller than a short screen, and clipping it would hide the
 * checkbox that decides what finishing seeds. Each slide starts at
 * the top (LaunchedEffect resets the scroll on every page change) —
 * otherwise a user who scrolled down to reach Next would land
 * mid-way into the new slide.
 */
@Composable
fun OnboardingScreen(
    isReView: Boolean = false,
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
                when (page) {
                    0 -> OnboardingSlideOne()
                    1 -> OnboardingSlideTwo()
                    else -> OnboardingSlideThree(
                        isLastPage = isLastPage,
                        isReView = isReView,
                        includeSamples = includeSamples,
                        onIncludeSamplesChange = { includeSamples = it }
                    )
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

/** Slide 1 — two static illustrative task rows + the tiny note. */
@Composable
private fun OnboardingSlideOne() {
    Spacer(modifier = Modifier.height(16.dp))
    OnboardingTaskRow(
        checked = true,
        titleRes = R.string.onboarding_slide1_task1_title,
        metaRes = R.string.onboarding_slide1_task1_meta
    )
    Spacer(modifier = Modifier.height(10.dp))
    OnboardingTaskRow(
        checked = false,
        titleRes = R.string.onboarding_slide1_task2_title,
        metaRes = R.string.onboarding_slide1_task2_meta
    )
    Spacer(modifier = Modifier.height(6.dp))
    Text(
        text = stringResource(R.string.onboarding_slide1_note),
        fontSize = 12.sp,
        color = NudgyMuted
    )
}

/** One illustrative task row (prototype .task): 22px checkbox + title + meta. */
@Composable
private fun OnboardingTaskRow(checked: Boolean, titleRes: Int, metaRes: Int) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(22.dp)
                    .background(
                        color = if (checked) {
                            colorResource(R.color.nudgy_teal)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        shape = RoundedCornerShape(7.dp)
                    )
                    .then(
                        if (checked) {
                            Modifier
                        } else {
                            // Illustrative only (Batch 8a): 1.5dp
                            // switch-off border, matching the live
                            // checkbox's look without announcing as
                            // a control — never NudgyCheckbox here.
                            Modifier.border(
                                width = 1.5.dp,
                                color = NudgySwitchOff,
                                shape = RoundedCornerShape(7.dp)
                            )
                        }
                    )
            ) {
                if (checked) {
                    Icon(
                        imageVector = NudgyIcons.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            // Batch 9 01-41: ckbox footprint 28 + gap12 puts the
            // title at 54 (pad14 + 22 box + 18 spacer).
            Spacer(modifier = Modifier.width(18.dp))
            Column {
                Text(
                    text = stringResource(titleRes),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = NudgyCharcoal
                )
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = stringResource(metaRes),
                    fontSize = 12.5.sp,
                    color = NudgyMuted
                )
            }
        }
    }
}

/** Slide 2 — the static carry banner (prototype .banner, cream). */
@Composable
private fun OnboardingSlideTwo() {
    Spacer(modifier = Modifier.height(16.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                // Batch 8a: cream restored (B1 border migration had
                // turned the banner white on the white card — the
                // shell was invisible). Prototype .banner #FFF1E8.
                color = NudgyCream,
                shape = NudgyTokens.cardRadius
            )
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = NudgyIcons.Calendar,
            contentDescription = null,
            tint = colorResource(R.color.nudgy_teal),
            // Batch 9 01-43: prototype icon margin-top 2.
            modifier = Modifier.padding(top = 2.dp).size(22.dp)
        )
        Spacer(modifier = Modifier.size(12.dp))
        Column {
            Text(
                text = stringResource(R.string.onboarding_slide2_banner_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = NudgyCharcoal
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.onboarding_slide2_banner_sub),
                fontSize = 13.sp,
                color = NudgyMuted
            )
        }
    }
}

/**
 * Slide 3 — the two static chat bubbles (prototype .bubble.me / .ai)
 * plus the sample offer, which stays on the last slide, first launch
 * only, checked by default (a disclosed deviation — the prototype
 * shows no checkbox; dropping it would change what finishing seeds).
 */
@Composable
private fun OnboardingSlideThree(
    isLastPage: Boolean,
    isReView: Boolean,
    includeSamples: Boolean,
    onIncludeSamplesChange: (Boolean) -> Unit
) {
    Spacer(modifier = Modifier.height(16.dp))
    // "Me" bubble: teal, right-aligned, max-82% shrink-wrap
    // (Batch 8a — was fixed 82% width).
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .widthIn(max = maxWidth * 0.82f),
            shape = RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp),
            color = colorResource(R.color.nudgy_teal)
        ) {
            Text(
                text = stringResource(R.string.onboarding_slide3_user_bubble),
                fontSize = 14.5.sp,
                lineHeight = 21.sp,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
            )
        }
    }
    Spacer(modifier = Modifier.height(10.dp))
    // "AI" bubble: white card with the NUDGY who-label.
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier.widthIn(max = maxWidth * 0.82f),
            shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = NudgyTokens.cardElevation,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                Text(
                    text = "NUDGY",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.22.sp,
                    color = NudgyMuted
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.onboarding_slide3_ai_bubble),
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp,
                    color = NudgyCharcoal
                )
            }
        }
    }
    // The sample offer lives on the LAST page only, and only on the
    // first launch — never in a re-view (S6-3 behaviour, unchanged).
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
                onCheckedChange = onIncludeSamplesChange,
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

private data class OnboardingSlide(
    val pillRes: Int,
    val titleRes: Int,
    val bodyRes: Int
)

/** The three tutorial slides (prototype scr-onboarding). */
private val ONBOARDING_SLIDES = listOf(
    OnboardingSlide(
        pillRes = R.string.onboarding_slide1_pill,
        titleRes = R.string.onboarding_slide1_title,
        bodyRes = R.string.onboarding_slide1_body
    ),
    OnboardingSlide(
        pillRes = R.string.onboarding_slide2_pill,
        titleRes = R.string.onboarding_slide2_title,
        bodyRes = R.string.onboarding_slide2_body
    ),
    OnboardingSlide(
        pillRes = R.string.onboarding_slide3_pill,
        titleRes = R.string.onboarding_slide3_title,
        bodyRes = R.string.onboarding_slide3_body
    )
)
