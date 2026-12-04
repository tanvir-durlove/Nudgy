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
 * black text, and auto-dismisses after the short/long duration.
 * The clock is NOT auto-advanced in these tests: the auto-dismiss
 * timer is driven by explicit [mainClock] advances, so a slow CI
 * machine cannot dismiss the toast before the assertions run.
 * Show/dismiss calls go through `runOnIdle`: a StateFlow set from
 * the test thread never reaches the host's `collectAsState` under
 * Robolectric's paused main looper (same pattern as the Mark-done
 * test's state flip, PR #205).
 * The white Surface background itself cannot be asserted through
 * semantics — the black text colour is asserted here, and the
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

    @Test
    fun `show renders the toast with black text`() {
        composeRule.setContent { NudgyToastHost() }

        composeRule.runOnIdle { NudgyToast.show("Group code copied") }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nudgy_toast").assertExists()
        composeRule.onNodeWithText("Group code copied").assertExists()
        val colors = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("Group code copied", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(colors)
            }
        assertEquals(Color(0xFF111827), colors.first().layoutInput.style.color)
    }

    @Test
    fun `dismiss hides the toast`() {
        composeRule.setContent { NudgyToastHost() }

        composeRule.runOnIdle { NudgyToast.show("Hello") }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nudgy_toast").assertExists()

        composeRule.runOnIdle { NudgyToast.dismiss() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nudgy_toast").assertDoesNotExist()
    }

    @Test
    fun `a new message replaces the one on screen`() {
        composeRule.setContent { NudgyToastHost() }

        composeRule.runOnIdle { NudgyToast.show("First") }
        composeRule.waitForIdle()
        composeRule.runOnIdle { NudgyToast.show("Second") }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Second").assertExists()
        composeRule.onNodeWithText("First").assertDoesNotExist()
    }

    @Test
    fun `short toast auto-dismisses after its duration`() {
        composeRule.setContent { NudgyToastHost() }

        composeRule.runOnIdle { NudgyToast.show("Hello") }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nudgy_toast").assertExists()

        composeRule.mainClock.advanceTimeBy(NudgyToast.SHORT_MILLIS + 500)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nudgy_toast").assertDoesNotExist()
    }

    @Test
    fun `long toast survives the short duration and then dismisses`() {
        composeRule.setContent { NudgyToastHost() }

        composeRule.runOnIdle { NudgyToast.show("Hello", long = true) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nudgy_toast").assertExists()

        composeRule.mainClock.advanceTimeBy(NudgyToast.SHORT_MILLIS + 500)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nudgy_toast").assertExists()

        composeRule.mainClock.advanceTimeBy(NudgyToast.LONG_MILLIS)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nudgy_toast").assertDoesNotExist()
    }
}
