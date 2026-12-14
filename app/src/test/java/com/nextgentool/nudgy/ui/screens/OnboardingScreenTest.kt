package com.nextgentool.nudgy.ui.screens

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Sprint 7 — the first-run tutorial rebuilt to the prototype
 * (scr-onboarding): hero (logo mark + "Nudgy" + tagline), one white
 * card holding one of 3 slides (pill "Step N of 3", h2 23sp,
 * illustration), dots, Next (teal) + a "Skip the tour" ghost button
 * at the bottom (the old top-right Skip is gone).
 *
 * The screen owns no data: the tests drive it through the onFinish
 * callback and assert the page flow (all three slides, Skip ghost on
 * every slide, the sample offer only on the last slide of a first
 * launch, never in a re-view). The seeding itself is
 * OnboardingViewModelTest's job; this file proves the UI hands it
 * the right choice.
 *
 * The column scrolls on a short screen (slide 3 is taller than the
 * small Robolectric window), so anything below the hero is asserted
 * with assertExists, never assertIsDisplayed — and never
 * performScrollTo: on this harness it hangs the test worker
 * (runs 851/852).
 *
 * The viewport is 1000 dp tall (w360dp-h1000dp) because boundsInRoot
 * reads ZERO for nodes below the fold in Robolectric — the dots sit
 * ~490 dp down and the slide card spans ~150–490 dp, so with the
 * default 470 dp viewport the OB-1/OB-2 bounds reads failed
 * (run 1223: dot width 0.0, card height clipped below 340).
 * The CalendarDragTest fix-5 precedent (runs 1142–1144): keep the
 * measured nodes in view and boundsInRoot reads true.
 *
 * The Next / Skip / Finish buttons and the sample checkbox sit below
 * the fold, so they are clicked with performSemanticsAction
 * (SemanticsActions.OnClick), never coordinate-based performClick:
 * PR run 45756654447 failed 8 tests exactly there — the touch
 * injection could not reach the below-fold buttons, so the page
 * never advanced (the screen itself was fine; slide 1 renders and
 * passes). The semantics OnClick action invokes the button directly,
 * no coordinates involved (the PrivacyPolicyScreenTest pattern).
 *
 * Lottie slides (2026-12-13): the story is Say it → Plan → Groups
 * and each slide loops a Lottie animation forever. An infinite
 * animation keeps the compose test clock busy, so waitForIdle
 * would never see idle (AppNotIdleException) — render() therefore
 * pauses the main clock (autoAdvance = false) before setContent.
 * But a paused clock also starves recomposition: a Next click
 * mutates page state and nothing re-renders until a frame runs
 * (proven: PR #252 run 49182321796, 8 navigation tests failed,
 * slide-1-only tests passed). idle() therefore advances the
 * clock, then waits. One frame was not reliably enough (run
 * 49184666636: 6 still failed — snapshot-apply/recomposer
 * invalidation can land after the single frame's callbacks), so
 * idle() advances a full second of virtual time; the loop just
 * plays 1s of animation and its next frame stays pending. The
 * tests
 * assert pill/title/body/animation-slot and the flow, never
 * animation pixels.
 *
 * Compose 1.7 traps, all proven in this repo: assertTextEquals and
 * the generic assert(matcher) do NOT resolve on this BOM — the page
 * title is read via fetchSemanticsNode (a member) +
 * SemanticsProperties.Text + a containment match; duplicate text
 * breaks onNodeWithText, so the title is asserted by testTag.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h1000dp")
class OnboardingScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun pageTitle(): String {
        val node = composeRule.onNodeWithTag("onboarding_page_title").fetchSemanticsNode()
        return node.config[SemanticsProperties.Text].toString()
    }

    /**
     * Advance + idle: advancing lets a state change (page++,
     * checkbox) recompose under the paused clock; waitForIdle then
     * settles everything that is not the infinite animation loop.
     */
    private fun idle() {
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
    }

    private fun render(isReView: Boolean = false, onFinish: (Boolean) -> Unit = {}) {
        // Pause the frame clock: the slide animation loops forever
        // and would keep waitForIdle from ever seeing idle.
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            NudgyTheme {
                OnboardingScreen(isReView = isReView, onFinish = onFinish)
            }
        }
        idle()
    }

    /** Walks to the given slide (0-based) from the first render. */
    private fun goToSlide(index: Int) {
        repeat(index) {
            composeRule.onNodeWithTag("onboarding_next").performSemanticsAction(SemanticsActions.OnClick)
            idle()
        }
    }

    @Test
    fun `all three slides render in order with Skip on every slide`() {
        render()
        val titles = listOf(
            "Just say it",
            "Your day, planned",
            "Plan together"
        )
        // Slide 1 renders first; the Skip ghost is on it.
        assertEquals(true, pageTitle().contains(titles[0]))
        composeRule.onNodeWithTag("onboarding_skip").assertExists()
        // Next walks through slides 2–3; Skip stays on every slide.
        for (index in 1..2) {
            composeRule.onNodeWithTag("onboarding_next").performSemanticsAction(SemanticsActions.OnClick)
            idle()
            assertEquals(true, pageTitle().contains(titles[index]))
            composeRule.onNodeWithTag("onboarding_skip").assertExists()
        }
        // On the last slide Next becomes Finish.
        composeRule.onNodeWithTag("onboarding_next").assertDoesNotExist()
        composeRule.onNodeWithTag("onboarding_finish").assertExists()
    }

    @Test
    fun `hero shows the logo mark, the name and the tagline`() {
        render()
        composeRule.onNodeWithContentDescription("Nudgy logo").assertExists()
        composeRule.onNodeWithText("Nudgy").assertIsDisplayed()
        composeRule.onNodeWithText("Your day, gently kept on track.").assertExists()
    }

    @Test
    fun `slide one shows the Chat pill, body and animation slot`() {
        render()
        composeRule.onNodeWithText("Step 1 of 3 · Chat").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Speak or type in English or Bangla. Nudgy turns it into tasks and reminders, and asks before it saves anything."
        ).assertExists()
        composeRule.onNodeWithTag("onboarding_animation").assertExists()
    }

    @Test
    fun `slide two shows the Plan pill, body and animation slot`() {
        render()
        goToSlide(1)
        composeRule.onNodeWithText("Step 2 of 3 · Plan").assertExists()
        composeRule.onNodeWithText(
            "See your schedule at a glance, find free slots, and get reminded right on time."
        ).assertExists()
        composeRule.onNodeWithTag("onboarding_animation").assertExists()
    }

    @Test
    fun `slide three shows the Groups pill, body and animation slot`() {
        render()
        goToSlide(2)
        composeRule.onNodeWithText("Step 3 of 3 · Groups").assertExists()
        composeRule.onNodeWithText(
            "Join a class group with a code. When your admin posts a task, it lands in everyone's list."
        ).assertExists()
        composeRule.onNodeWithTag("onboarding_animation").assertExists()
    }

    @Test
    fun `sample offer appears only on the last slide and is checked by default`() {
        render()
        // Slides 1–2: no sample offer.
        composeRule.onNodeWithTag("onboarding_sample_offer").assertDoesNotExist()
        composeRule.onNodeWithTag("onboarding_next").performSemanticsAction(SemanticsActions.OnClick)
        idle()
        composeRule.onNodeWithTag("onboarding_sample_offer").assertDoesNotExist()
        // Last slide: the offer is there, checked by default.
        // It sits below the fold on the small Robolectric window —
        // assert existence only, never performScrollTo.
        composeRule.onNodeWithTag("onboarding_next").performSemanticsAction(SemanticsActions.OnClick)
        idle()
        composeRule.onNodeWithTag("onboarding_sample_offer").assertExists()
        composeRule.onNodeWithText("Start with sample tasks").assertExists()
        composeRule.onNodeWithText("3 clearly-marked sample tasks you can delete in one tap.")
            .assertExists()
    }

    @Test
    fun `finish with the offer checked reports includeSamples true`() {
        var reported: Boolean? = null
        render(onFinish = { reported = it })
        goToSlide(2)
        composeRule.onNodeWithTag("onboarding_finish").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(true, reported)
    }

    @Test
    fun `unchecking the offer reports includeSamples false`() {
        var reported: Boolean? = null
        render(onFinish = { reported = it })
        goToSlide(2)
        composeRule.onNodeWithTag("onboarding_sample_checkbox").performSemanticsAction(SemanticsActions.OnClick)
        idle()
        composeRule.onNodeWithTag("onboarding_finish").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(false, reported)
    }

    @Test
    fun `skip on the first slide reports includeSamples false`() {
        var reported: Boolean? = null
        render(onFinish = { reported = it })
        composeRule.onNodeWithTag("onboarding_skip").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(false, reported)
    }

    @Test
    fun `re-view hides the sample offer and finish reports false`() {
        var reported: Boolean? = null
        render(isReView = true, onFinish = { reported = it })
        goToSlide(2)
        // Last slide in a re-view: no sample offer at all.
        composeRule.onNodeWithTag("onboarding_sample_offer").assertDoesNotExist()
        // Finish reads "Done" in a re-view, and reports false
        // (nothing to seed — re-viewing must never re-seed).
        composeRule.onNodeWithText("Done").assertExists()
        composeRule.onNodeWithTag("onboarding_finish").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(false, reported)
    }

    /** Design fix 25 (OB-1) — the active dot is a 24dp pill, the rest 8dp circles. */
    @Test
    fun `active dot is a long pill, inactive dots are small circles`() {
        render()
        val active = with(composeRule.density) { 24.dp.toPx() }
        val inactive = with(composeRule.density) { 8.dp.toPx() }
        // Slide 1: dot 0 is the active pill, dots 1–2 are small circles.
        assertEquals(active, dotWidth(0), 1f)
        assertEquals(inactive, dotWidth(1), 1f)
        assertEquals(inactive, dotWidth(2), 1f)
        // Slide 2: the pill moves to dot 1, dot 0 shrinks back.
        goToSlide(1)
        assertEquals(inactive, dotWidth(0), 1f)
        assertEquals(active, dotWidth(1), 1f)
        assertEquals(inactive, dotWidth(2), 1f)
    }

    /** Design fix 25 (OB-2) — the slide card keeps the prototype 340dp minimum height. */
    @Test
    fun `slide card keeps the prototype minimum height`() {
        render()
        goToSlide(1)
        // The card keeps the 340dp floor (OB-2). With the 220dp
        // animation the content now exceeds the floor on every
        // slide, so this pins the floor as a lower bound only.
        // assertTrue, not assertEquals: min-height is a floor,
        // content may be taller.
        val height = composeRule.onNodeWithTag("onboarding_slide_card")
            .fetchSemanticsNode().boundsInRoot.height
        val minimum = with(composeRule.density) { 340.dp.toPx() }
        assertTrue(height >= minimum - 1f)
    }

    /** Width of one page dot, in pixels (the GD-4 bounds pattern). */
    private fun dotWidth(index: Int): Float {
        return composeRule.onAllNodesWithTag("onboarding_dot_$index")
            .fetchSemanticsNodes().first().boundsInRoot.width
    }
}
