package com.nextgentool.nudgy.ui.components

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.ui.viewmodel.TaskDetailState
import org.junit.Assert.assertEquals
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
                    allTags = emptyList(),
                    allProjects = emptyList(),
                    onUpdateTask = {},
                    onDeleteTask = { calls += "delete:${it.id}" },
                    onSetTags = { _, _ -> },
                    onCreateTag = { _, _ -> },
                    onDeleteTag = {},
                    onRenameTag = { _, _ -> },
                    onCreateProject = { _, _ -> },
                    onDeleteProject = {},
                    onRenameProject = { _, _ -> },
                    onAddSubtask = { _, _ -> },
                    onToggleSubtask = {},
                    onDeleteSubtask = {},
                    onDismiss = { calls += "dismiss" }
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("task_detail_delete")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("task_detail_delete")
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("delete:t1", "dismiss"), calls)
    }
}
