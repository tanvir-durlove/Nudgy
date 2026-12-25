package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Coach-mark tour (2026-12-24, spec §2): step order/copy/counter,
 * Next+Skip on every step, the overlay swallowing taps meant for
 * the screen behind it, and the pure card-placement rule. Ring
 * position on a real device is NOT proven here — anchors are
 * measured from layout, but only a device test can confirm the
 * ring sits exactly on each element.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp")
class CoachMarkTourTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `steps run quick add, chat, groups, settings then end`() {
        assertEquals(
            listOf(
                CoachTourStep.QUICK_ADD,
                CoachTourStep.CHAT,
                CoachTourStep.GROUPS,
                CoachTourStep.SETTINGS
            ),
            CoachTourStep.entries.toList()
        )
        assertEquals(CoachTourStep.CHAT, CoachTourStep.QUICK_ADD.next())
        assertEquals(CoachTourStep.GROUPS, CoachTourStep.CHAT.next())
        assertEquals(CoachTourStep.SETTINGS, CoachTourStep.GROUPS.next())
        assertNull(CoachTourStep.SETTINGS.next())
    }

    @Test
    fun `card placement follows the anchor half, centred without one`() {
        val viewport = Size(1080f, 2400f)
        // Quick Add near the top -> card below it.
        assertEquals(
            CoachCardPlacement.BELOW_ANCHOR,
            coachCardPlacement(Rect(40f, 300f, 1040f, 560f), viewport)
        )
        // Bottom-nav anchor -> card above it.
        assertEquals(
            CoachCardPlacement.ABOVE_ANCHOR,
            coachCardPlacement(Rect(800f, 2200f, 1000f, 2360f), viewport)
        )
        // No anchor yet (first frame) -> centred, no ring.
        assertEquals(
            CoachCardPlacement.CENTERED,
            coachCardPlacement(null, viewport)
        )
        // Anchor scrolled off-screen (replay with Today scrolled
        // down) -> centred instead of ringing empty space.
        assertEquals(
            CoachCardPlacement.CENTERED,
            coachCardPlacement(Rect(40f, -900f, 1040f, -600f), viewport)
        )
    }

    @Test
    fun `overlay shows step copy counter next and skip, next advances`() {
        var step by mutableStateOf(CoachTourStep.QUICK_ADD)
        var skips = 0
        composeRule.setContent {
            NudgyTheme {
                CoachMarkTourOverlay(
                    step = step,
                    anchorInRoot = Rect(16f, 40f, 344f, 100f),
                    onNext = { step = step.next() ?: step },
                    onSkip = { skips++ }
                )
            }
        }
        composeRule.onNodeWithTag("coach_tour_counter")
            .assertIsDisplayed()
        composeRule.onNodeWithText("1 of 4").assertIsDisplayed()
        val textBounds = composeRule.onNodeWithTag("coach_tour_text")
            .fetchSemanticsNode().boundsInRoot
        val cardBounds = composeRule.onNodeWithTag("coach_tour_card")
            .fetchSemanticsNode().boundsInRoot
        val rootBounds = composeRule.onRoot()
            .fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue(
            "root=$rootBounds card=$cardBounds text=$textBounds",
            textBounds.width > 100f && textBounds.height > 20f &&
                textBounds.bottom <= cardBounds.bottom
        )
        composeRule.onNodeWithText(
            "Type a task here. Try \"Buy milk tomorrow at 9 am\" — " +
                "Nudgy schedules it for you."
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("coach_tour_skip").assertIsDisplayed()

        composeRule.onNodeWithTag("coach_tour_next").performClick()
        composeRule.onNodeWithText("2 of 4").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Or just say it. Tap here and tell Nudgy what to do."
        ).assertIsDisplayed()

        composeRule.onNodeWithTag("coach_tour_skip").performClick()
        assertEquals(1, skips)
    }

    @Test
    fun `last step still offers next and skip`() {
        var nexts = 0
        composeRule.setContent {
            NudgyTheme {
                CoachMarkTourOverlay(
                    step = CoachTourStep.SETTINGS,
                    anchorInRoot = Rect(270f, 380f, 344f, 450f),
                    onNext = { nexts++ },
                    onSkip = {}
                )
            }
        }
        composeRule.onNodeWithText("4 of 4").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Language, reminders and more live here."
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("coach_tour_skip").assertIsDisplayed()
        composeRule.onNodeWithTag("coach_tour_next").performClick()
        assertEquals(1, nexts)
    }

    @Test
    fun `overlay swallows taps meant for the screen behind it`() {
        var behindClicks = 0
        var showOverlay by mutableStateOf(false)
        composeRule.setContent {
            NudgyTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Rectangular clickable: the corner tap must be
                    // receivable, or the control tap proves nothing
                    // (CodeRabbit PR #282).
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable {
                                behindClicks++
                            }
                    )
                    if (showOverlay) {
                        CoachMarkTourOverlay(
                            step = CoachTourStep.GROUPS,
                            anchorInRoot = null,
                            onNext = {},
                            onSkip = {}
                        )
                    }
                }
            }
        }
        // Control: the same corner tap lands without the overlay.
        composeRule.onRoot().performTouchInput { click(Offset(20f, 20f)) }
        composeRule.waitForIdle()
        assertEquals(1, behindClicks)
        // With the overlay up, the identical tap is swallowed.
        showOverlay = true
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput { click(Offset(20f, 20f)) }
        composeRule.waitForIdle()
        assertEquals(1, behindClicks)
    }

}
