package com.nextgentool.nudgy.ui.components

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.ui.viewmodel.TaskDetailState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Device findings 2026-12-13 (item 1) — the detail sheet's Delete
 * button: no test had ever clicked `task_detail_delete`. This pins
 * the wiring (delete callback with the open task, then dismiss)
 * without a ViewModel — the VM's Main-launched delete hangs
 * Robolectric (SampleTaskDeleteTest KDoc); the failure path is
 * proven pure-JVM in DeleteSafelyTest.
 *
 * The viewport is 2400dp tall so the sheet's 88% cap fits the whole
 * content and the below-fold Delete item composes (the
 * CalendarDragTest w360dp-h2400dp pattern). The click goes through
 * the semantics OnClick action, not performClick (below-fold
 * performClick does not land in this harness).
 *
 * Package A clean (2026-12-13): Delete sits under the collapsed
 * "More" row — expand More first, then click `task_detail_delete`.
 * The second test pins the clean default view: no Priority / Actual
 * time sections, no "No files attached yet" line, and More expands
 * to Break down + Delete.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h2400dp")
class TaskDetailDeleteTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `delete button fires delete then dismiss`() {
        val task = TaskEntity(
            id = "t1",
            userId = "u1",
            title = "Dentist",
            dueDateEpochMillis = System.currentTimeMillis() + 3_600_000L
        )
        val calls = mutableListOf<String>()
        composeRule.setContent {
            NudgyTheme {
                TaskDetailSheet(
                    detail = TaskDetailState(task = task),
                    onUpdateTask = {},
                    onDeleteTask = { calls += "delete:${it.id}" },
                    onAddSubtask = { _, _ -> },
                    onToggleSubtask = {},
                    onDeleteSubtask = {},
                    onDismiss = { calls += "dismiss" }
                )
            }
        }
        // Collapsed by default: Delete is not composed until More
        // expands.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("task_detail_more")
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            composeRule.onAllNodesWithTag("task_detail_delete")
                .fetchSemanticsNodes().isEmpty()
        )
        composeRule.onNodeWithTag("task_detail_more")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("task_detail_delete")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("task_detail_delete")
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("delete:t1", "dismiss"), calls)
    }

    @Test
    fun `default sheet has no Priority or Actual sections and More expands`() {
        val task = TaskEntity(
            id = "t1",
            userId = "u1",
            title = "Dentist",
            dueDateEpochMillis = System.currentTimeMillis() + 3_600_000L
        )
        composeRule.setContent {
            NudgyTheme {
                TaskDetailSheet(
                    detail = TaskDetailState(task = task),
                    onUpdateTask = {},
                    onDeleteTask = {},
                    onAddSubtask = { _, _ -> },
                    onToggleSubtask = {},
                    onDeleteSubtask = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("task_detail_more")
                .fetchSemanticsNodes().isNotEmpty()
        }
        // Priority survives only as the header dot + meta line
        // ("Medium priority"); the section title is gone. Actual
        // time is gone entirely, as is the empty-files line (D7).
        assertTrue(
            composeRule.onAllNodesWithText("Priority")
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithText("Actual time")
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithText("No files attached yet")
                .fetchSemanticsNodes().isEmpty()
        )
        // Collapsed: neither Break down nor Delete is composed.
        assertTrue(
            composeRule.onAllNodesWithTag("split_task_button")
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithTag("task_detail_delete")
                .fetchSemanticsNodes().isEmpty()
        )
        composeRule.onNodeWithTag("task_detail_more")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("task_detail_delete")
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            composeRule.onAllNodesWithTag("split_task_button")
                .fetchSemanticsNodes().isNotEmpty()
        )
    }
}
