package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.ui.viewmodel.TaskListItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Sprint 1-4b — Board drag gesture tests (Feature 5); Design Batch 5b
 * — ported to the stacked sections (the horizontal columns and their
 * 284dp pitch are gone).
 *
 * The S1-4 tests only covered grouping, so CI passed while the drop
 * could never land on a real device. These tests drive the actual
 * gesture — long-press a card, drag it, release — and assert the
 * onMoveTask callback fires with the moved task and the new status.
 * The drop decision itself is pinned pure in TaskBoardTest
 * (resolveBoardDrop / boardSectionAt); this pins the gesture wiring.
 *
 * Distances are computed from measured card centres, never assumed
 * section heights: section heights are content-driven, so a fixed-dp
 * drop would be a lie. The tall viewport keeps all three sections
 * on-screen (the CalendarDragTest qualifier pattern); dragging to a
 * below-fold section through page auto-scroll is BoardScrollReproTest
 * q's job.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h1200dp")
class BoardDragTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun item(id: String, status: TaskStatus, completed: Boolean = false) =
        TaskListItem(
            task = TaskEntity(
                id = id,
                userId = "u1",
                title = id,
                status = status,
                isCompleted = completed
            )
        )

    private val items = listOf(
        item("a", TaskStatus.TODO),
        item("b", TaskStatus.IN_PROGRESS),
        item("c", TaskStatus.DONE, completed = true)
    )

    private fun centerOf(tag: String): Offset =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.center

    private fun setBoard(moved: MutableList<Pair<TaskEntity, TaskStatus>>) {
        composeRule.setContent {
            Box(modifier = Modifier.fillMaxSize()) {
                TaskBoard(
                    items = items,
                    onMoveTask = { task, status, _, _ -> moved.add(task to status) },
                    onTaskClick = {}
                )
            }
        }
    }

    private fun dragCard(tag: String, delta: Offset) {
        composeRule.onNodeWithTag(tag).performTouchInput {
            down(center)
            // Past the long-press timeout, so the drag starts.
            advanceEventTime(1000)
            moveBy(delta)
            up()
        }
    }

    @Test
    fun `long-press drag one section down moves the task`() {
        val moved = mutableListOf<Pair<TaskEntity, TaskStatus>>()
        setBoard(moved)
        // Land on the In progress card's centre: inside its Y-band.
        val delta = Offset(0f, centerOf("board_card_b").y - centerOf("board_card_a").y)
        dragCard("board_card_a", delta)
        composeRule.runOnIdle {
            assertEquals(
                listOf(items[0].task to TaskStatus.IN_PROGRESS),
                moved
            )
        }
    }

    @Test
    fun `long-press drag two sections down moves the task to Done`() {
        val moved = mutableListOf<Pair<TaskEntity, TaskStatus>>()
        setBoard(moved)
        // Land on the Done card's centre. This is the drop-to-Done
        // path: onMoveTask with DONE is what the repository turns into
        // completion + the interstitial emission.
        val delta = Offset(0f, centerOf("board_card_c").y - centerOf("board_card_a").y)
        dragCard("board_card_a", delta)
        composeRule.runOnIdle {
            assertEquals(
                listOf(items[0].task to TaskStatus.DONE),
                moved
            )
        }
    }

    @Test
    fun `drag released inside the source section does nothing`() {
        val moved = mutableListOf<Pair<TaskEntity, TaskStatus>>()
        setBoard(moved)
        val small = with(composeRule.density) { 20.dp.toPx() }
        dragCard("board_card_a", Offset(0f, small))
        composeRule.runOnIdle {
            assertTrue(moved.isEmpty())
        }
    }
}
