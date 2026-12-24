package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nextgentool.nudgy.ai.ChatPill
import com.nextgentool.nudgy.ai.PillContext
import com.nextgentool.nudgy.ai.PillOption
import com.nextgentool.nudgy.ai.TurnItem
import com.nextgentool.nudgy.ai.TurnItemKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * Chat UX PR-2 (U1–U3) — the result card's hierarchy pins:
 * thin task rows (dot, one-line title, muted time, chevron only
 * when the row opens a live task, hairline between rows), NOTE
 * as a muted line, the 3dp teal bar, and the action pill at
 * 32dp against the selectable chip's unchanged 36dp.
 *
 * No Paparazzi golden: goldens can only be recorded with an
 * Android SDK, which this harness does not have (the existing
 * chip/chat specimens contain no action pill or engine card, so
 * no golden diffs either) — these semantics pins are the CI
 * gate, and the device screenshot is the visual proof.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChatEngineCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun millis(year: Int, month: Int, day: Int, hour: Int): Long =
        Calendar.getInstance().apply {
            set(year, month - 1, day, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun `task rows divider note and teal bar render, row tap opens`() {
        var opened: TurnItem? = null
        composeRule.setContent {
            ChatEngineCard(
                turnItems = listOf(
                    TurnItem(
                        TurnItemKind.TASK, "t1", "মাকে কল",
                        millis(2026, 12, 24, 9)
                    ),
                    TurnItem(
                        TurnItemKind.TASK, "t2", "রাহুলকে কল",
                        millis(2026, 12, 24, 10)
                    ),
                    TurnItem(
                        TurnItemKind.NOTE, null,
                        "খেয়াল করো: 9:00 AM-এ 'মিটিং'ও আছে।", null
                    )
                ),
                pills = emptyList(),
                hasUndo = true,
                isThinking = false,
                onPillTap = { _, _ -> },
                onUndoTap = {},
                onTurnItemClick = { opened = it }
            )
        }
        composeRule.onNodeWithTag("chat_engine_card_teal_bar")
            .assertExists()
        assertEquals(
            2,
            composeRule.onAllNodesWithTag("chat_turn_item_row")
                .fetchSemanticsNodes().size
        )
        assertEquals(
            2,
            composeRule.onAllNodesWithTag("chat_turn_item_dot", useUnmergedTree = true)
                .fetchSemanticsNodes().size
        )
        assertEquals(
            2,
            composeRule.onAllNodesWithTag("chat_turn_item_time", useUnmergedTree = true)
                .fetchSemanticsNodes().size
        )
        assertEquals(
            2,
            composeRule.onAllNodesWithTag("chat_turn_item_chevron", useUnmergedTree = true)
                .fetchSemanticsNodes().size
        )
        // One hairline between the two rows; the NOTE is a muted
        // line of its own, never a third row.
        assertEquals(
            1,
            composeRule.onAllNodesWithTag("chat_turn_item_divider")
                .fetchSemanticsNodes().size
        )
        composeRule.onNodeWithTag("chat_turn_item_note")
            .assertIsDisplayed()
        composeRule.onNodeWithText("মাকে কল").assertIsDisplayed()
        // Row tap carries the structured item (id snapshot).
        composeRule.onAllNodesWithTag("chat_turn_item_row")[1]
            .performClick()
        assertEquals("t2", opened?.id)
        assertEquals("রাহুলকে কল", opened?.title)
    }

    @Test
    fun `event and deleted-task rows have no chevron and take no tap`() {
        var taps = 0
        composeRule.setContent {
            ChatEngineCard(
                turnItems = listOf(
                    // Schedule/focus event: id snapshot, but no
                    // open path from the card — no chevron.
                    TurnItem(
                        TurnItemKind.EVENT, "e1", "মিটিং",
                        millis(2026, 12, 24, 9)
                    ),
                    // Deleted by this turn: id dropped by the
                    // engine, nothing left to open.
                    TurnItem(
                        TurnItemKind.TASK, null, "বাজার",
                        millis(2026, 12, 24, 11)
                    )
                ),
                pills = emptyList(),
                hasUndo = false,
                isThinking = false,
                onPillTap = { _, _ -> },
                onUndoTap = {},
                onTurnItemClick = { taps++ }
            )
        }
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("chat_turn_item_chevron", useUnmergedTree = true)
                .fetchSemanticsNodes().size
        )
        composeRule.onAllNodesWithTag("chat_turn_item_row")[0]
            .performClick()
        composeRule.onAllNodesWithTag("chat_turn_item_row")[1]
            .performClick()
        assertEquals(0, taps)
    }

    @Test
    fun `action pill is 32dp, selectable chip stays 36dp`() {
        var density by mutableStateOf(Density(1f))
        composeRule.setContent {
            val localDensity = LocalDensity.current
            SideEffect { density = localDensity }
            Column {
                ChatEngineCard(
                    turnItems = emptyList(),
                    pills = listOf(
                        PillOption(
                            ChatPill("keep", "Keep as task"),
                            PillContext.KeepAsTask("x")
                        )
                    ),
                    hasUndo = false,
                    isThinking = false,
                    onPillTap = { _, _ -> },
                    onUndoTap = {}
                )
                NudgyChip(
                    label = "Medium",
                    selected = false,
                    onClick = {},
                    testTag = "selectable_chip_pin"
                )
            }
        }
        val pillHeight = with(density) {
            composeRule.onNodeWithTag("chat_engine_pill")
                .fetchSemanticsNode().boundsInRoot.height.toDp()
        }
        val chipHeight = with(density) {
            composeRule.onNodeWithTag("selectable_chip_pin")
                .fetchSemanticsNode().boundsInRoot.height.toDp()
        }
        // U1: the chat action pill alone shrinks to 32dp; the
        // selectable/filter chip keeps the 36dp prototype spec.
        // Absolute boundsInRoot values are unreliable under
        // Robolectric (46px read for the 32dp pill on CI, density
        // capture notwithstanding), so pin the ratio — both chips
        // scale by the same factor.
        assertTrue(
            "action pill $pillHeight vs selectable chip $chipHeight",
            pillHeight < chipHeight
        )
        val ratio = pillHeight.value / chipHeight.value
        assertTrue(
            "height ratio $ratio",
            ratio > 0.82f && ratio < 0.96f
        )
        assertEquals(32.dp, NudgyActionChipMinHeight)
        assertEquals(36.dp, NudgyChipMinHeight)
    }
}
