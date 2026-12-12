package com.nextgentool.nudgy.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase 3 (issue 3) — the shared in-app toast ([NudgyToastHost]).
 *
 * The host renders whatever [NudgyToast.show] posts, white bg +
 * white text on ink, and auto-dismisses after the short/long duration.
 * The clock is NOT auto-advanced in these tests: the auto-dismiss
 * timer is driven by explicit [mainClock] advances, so a slow CI
 * machine cannot dismiss the toast before the assertions run.
 * Show/dismiss calls go through `runOnIdle` + a 100ms clock
 * advance: with autoAdvance off, `waitForIdle` does NOT move the
 * paused clock, so the StateFlow emission only reaches the host's
 * `collectAsState` (and the recomposition only runs) once the clock
 * advances — the repo pattern (BoardReorderTest advances 100ms
 * after a state change). The Mark-done test (PR #205) did not need
 * this because it flips a snapshot-state `mutableStateOf`, which
 * the Recomposer picks up without a clock advance.
 * The white Surface background itself cannot be asserted through
 * semantics — the white text on ink colour is asserted here, and the
 * background is verified by device test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NudgyToastTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        composeRule.mainClock.autoAdvance = false
        NudgyToast.dismiss()
    }

    @After
    fun tearDown() {
        NudgyToast.dismiss()
    }

    /** Posts a toast and pumps the paused clock so the host recomposes. */
    private fun postToast(text: String, long: Boolean = false) {
        composeRule.runOnIdle { NudgyToast.show(text, long) }
        composeRule.mainClock.advanceTimeBy(100)
        composeRule.waitForIdle()
    }

    /** Dismisses and pumps the paused clock so the host recomposes. */
    private fun dismissToast() {
        composeRule.runOnIdle { NudgyToast.dismiss() }
        composeRule.mainClock.advanceTimeBy(100)
        composeRule.waitForIdle()
    }

    @Test
    fun `show renders the toast with white text on ink`() {
        composeRule.setContent { NudgyToastHost() }

        postToast("Group code copied")

        composeRule.onNodeWithTag("nudgy_toast").assertExists()
        composeRule.onNodeWithText("Group code copied").assertExists()
        val colors = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("Group code copied", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(colors)
            }
        assertEquals(Color.White, colors.first().layoutInput.style.color)
    }

    @Test
    fun `dismiss hides the toast`() {
        composeRule.setContent { NudgyToastHost() }

        postToast("Hello")
        composeRule.onNodeWithTag("nudgy_toast").assertExists()

        dismissToast()
        composeRule.onNodeWithTag("nudgy_toast").assertDoesNotExist()
    }

    @Test
    fun `a new message replaces the one on screen`() {
        composeRule.setContent { NudgyToastHost() }

        postToast("First")
        postToast("Second")

        composeRule.onNodeWithText("Second").assertExists()
        composeRule.onNodeWithText("First").assertDoesNotExist()
    }

    @Test
    fun `short toast auto-dismisses after its duration`() {
        composeRule.setContent { NudgyToastHost() }

        postToast("Hello")
        composeRule.onNodeWithTag("nudgy_toast").assertExists()

        composeRule.mainClock.advanceTimeBy(NudgyToast.SHORT_MILLIS + 500)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nudgy_toast").assertDoesNotExist()
    }

    @Test
    fun `long toast survives the short duration and then dismisses`() {
        composeRule.setContent { NudgyToastHost() }

        postToast("Hello", long = true)
        composeRule.onNodeWithTag("nudgy_toast").assertExists()

        composeRule.mainClock.advanceTimeBy(NudgyToast.SHORT_MILLIS + 500)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nudgy_toast").assertExists()

        composeRule.mainClock.advanceTimeBy(NudgyToast.LONG_MILLIS)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nudgy_toast").assertDoesNotExist()
    }
}
