package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.usecase.AddSubtaskUseCase
import com.nextgentool.nudgy.domain.usecase.CreateTaskUseCase
import com.nextgentool.nudgy.domain.usecase.DeleteTaskUseCase
import com.nextgentool.nudgy.domain.usecase.SaveViewUseCase
import com.nextgentool.nudgy.domain.usecase.ToggleTaskCompletionUseCase
import com.nextgentool.nudgy.domain.usecase.UpdateTaskUseCase
import com.nextgentool.nudgy.ui.components.TaskDetailSheet
import com.nextgentool.nudgy.ui.viewmodel.TaskDetailState
import com.nextgentool.nudgy.ui.viewmodel.TasksViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Sprint 1-1 fix — TasksScreen render smoke test.
 *
 * The S1-1 crash (hiltViewModel() with no @AndroidEntryPoint on
 * MainActivity) could only be caught by rendering the screen. This test
 * renders TasksScreen with a MANUALLY-constructed TasksViewModel (real
 * in-memory Room repository, no Hilt) and asserts the screen composes
 * without crashing. It does NOT test Hilt injection itself — that is
 * covered by the MainActivityEntryPointTest guard + the device test.
 *
 * Sprint 7 — the screen was rebuilt to the prototype (scr-tasks):
 * "All tasks" backbar, MY FILTERS label, "Project: / Tag: / Status:"
 * chip labels, a two-pill List | Board seg, and the NEW TASK card as
 * the LAST list item. The quick-add field is therefore composed only
 * after scrolling — the "list loaded" wait uses the search field
 * ("Search tasks…", top item), never "Add task". Below-fold assertions
 * use assertExists, and the bottom card is reached with
 * performScrollToIndex (the S14-proven LazyColumn pattern) — never
 * performScrollTo, which hangs this harness on non-lazy scrollables.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TasksScreenSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: NudgyDatabase
    private lateinit var repository: TaskRepository
    private lateinit var viewModel: TasksViewModel
    // Owns the ViewModels so tearDown can cancel their scopes before
    // the DB closes (same leak as DarkThemeTest, 2026-11-21).
    private val viewModelStore = ViewModelStore()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = TaskRepository(context, db)
        viewModel = TasksViewModel(
            repository = repository,
            createTaskUseCase = CreateTaskUseCase(repository),
            toggleCompletion = ToggleTaskCompletionUseCase(repository),
            updateTask = UpdateTaskUseCase(repository),
            deleteTaskUseCase = DeleteTaskUseCase(repository),
            addSubtaskUseCase = AddSubtaskUseCase(repository),
            saveView = SaveViewUseCase(repository)
        )
        viewModelStore.put("tasks", viewModel)
    }

    @After
    fun tearDown() {
        // Order matters: cancel the ViewModel scopes FIRST so no
        // viewModelScope coroutine can run Room work against the
        // DB once it is closed (same leak as DarkThemeTest).
        viewModelStore.clear()
        // S4-1 round 7 — drain in-flight Room IO before closing the DB.
        // clear() cancels the ViewModels' scopes, but a Room call already
        // running on a real IO thread (a ViewModel init sync, or a
        // never-ending Room Flow collection re-querying after a write)
        // does not notice the cancellation until it returns; closing the
        // DB first makes that call throw IllegalStateException, which the
        // global coroutines-test ExceptionCollector buffers and replays
        // into the next test's runTest enter() as UncaughtExceptionsBeforeTest
        // (the compose rule wraps every test method in runTest, so the
        // victim is the next compose test — BoardDragTest). 500ms is ample
        // for in-memory Room calls.
        Thread.sleep(500)
        db.close()
    }

    @Test
    fun `TasksScreen composes without crashing`() {
        composeRule.setContent {
            TasksScreen(viewModel = viewModel)
        }
        // Top bar renders immediately, even while the list is loading.
        composeRule.onNodeWithText("All tasks").assertIsDisplayed()
        // The list has loaded once the search field is up; wait for it
        // instead of asserting against the loading skeleton. (Sprint 7:
        // the quick-add moved to the bottom of the list, so "Add task"
        // no longer proves the list loaded — it is composed only after
        // scrolling to the last item.)
        waitForListLoaded()
        // The NEW TASK card is the last list item (index 5 with no
        // tasks: search, saved views, filters, seg, empty state, card).
        // Scroll to it by index and prove the field + Save are there.
        composeRule.onNodeWithTag("tasks_list").performScrollToIndex(5)
        composeRule.onNodeWithTag("quick_add_field").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_add_save_button").assertIsDisplayed()
        // Design fix 14 (K-4): the Tasks screen now has the
        // prototype's placeholder "Task title…" (Today keeps
        // "Add a task for today…" from fix 12).
        composeRule.onNodeWithText("Task title…").assertIsDisplayed()
    }

    @Test
    fun `completed tasks render inline with no Completed header`() {
        // Design fix 14 (K-5): the prototype's task list is flat —
        // done rows sit right after the active ones with no
        // "Completed (N)" header, still recognisable by the checked
        // checkbox + strikethrough title.
        seedTask("Active task")
        val doneId = seedTask("Done task")
        runBlocking {
            val done = repository.getAllTasksOnce(userId).first { it.id == doneId }
            // The repository invariant (TaskRepository.updateTask):
            // status and isCompleted are derived from each other —
            // isCompleted alone is resolved back to false. The status
            // must go to DONE too (the same pattern GroupRepositoryTest
            // uses when it seeds a completed task).
            repository.updateTask(done.copy(isCompleted = true, status = TaskStatus.DONE))
        }
        renderTasks()
        composeRule.onNodeWithText("Active task").assertExists()
        // The done row is the last row (index 5: search, saved views,
        // filters, seg, active row, done row) — scroll it into view.
        // The header, if it still existed, would sit at this same
        // index, so its absence here is meaningful, not below-fold.
        composeRule.onNodeWithTag("tasks_list").performScrollToIndex(5)
        composeRule.onNodeWithText("Completed (1)").assertDoesNotExist()
        composeRule.onNodeWithText("Done task").assertExists()
        // The completed title is still distinguishable: strikethrough.
        // The decoration is a text style, not a semantics property —
        // fetch it through the node's GetTextLayoutResult semantics
        // action (the same pattern Compose's own selection tests use).
        val textLayoutResults = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("Done task", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(textLayoutResults)
            }
        assertEquals(
            TextDecoration.LineThrough,
            textLayoutResults.first().layoutInput.style.textDecoration
        )
    }

    // ---- Sprint 7 — the prototype rebuild (scr-tasks) ----

    private val userId get() = repository.currentUserId()

    /** The list has loaded (the search field is up). */
    private fun waitForListLoaded() {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Search tasks…")
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun renderTasks() {
        composeRule.setContent {
            TasksScreen(viewModel = viewModel)
        }
        waitForListLoaded()
    }

    /**
     * Same as [renderTasks] but on a 1600dp-wide surface (test-only
     * layout; production code untouched). The filter chips live in a
     * LazyRow, which composes only what fits its viewport — on the
     * default narrow test surface the late chips ("Status: To do" and
     * friends, after All + project + tag + 3 priority chips) never
     * enter the semantics tree. The ReminderChipsTest pattern (step
     * 5c): widen the viewport so the whole row composes at once.
     * Used ONLY by the chip-prefix test; every other test keeps the
     * normal-width render.
     */
    private fun renderTasksWide() {
        composeRule.setContent {
            Box(Modifier.requiredWidth(1600.dp)) {
                TasksScreen(viewModel = viewModel)
            }
        }
        waitForListLoaded()
    }

    /** Seeds one task and returns its id. */
    private fun seedTask(title: String): String = runBlocking {
        repository.createTask(userId = userId, title = title)
        repository.getAllTasksOnce(userId).first { it.title == title }.id
    }

    @Test
    fun `backbar shows All tasks and the Templates soft button`() {
        renderTasks()
        composeRule.onNodeWithText("All tasks").assertIsDisplayed()
        composeRule.onNodeWithTag("templates_button").assertExists()
        composeRule.onNodeWithText("Templates").assertExists()
    }

    @Test
    fun `MY FILTERS label and the filters note render`() {
        renderTasks()
        composeRule.onNodeWithText("MY FILTERS").assertExists()
        composeRule.onNodeWithText(
            "“My filters” are views you saved. Tap a filter to narrow " +
                "the list — tap it again to clear it."
        ).assertExists()
    }

    @Test
    fun `filter chips carry Project Tag Status prefixes`() {
        runBlocking {
            repository.createProject(userId, "Home", "#0F766E")
            repository.createTag(userId, "Errands", "#0F766E")
        }
        // Wide render: "Status: To do" sits late in the filter
        // LazyRow and only composes on a wide viewport (see
        // renderTasksWide).
        renderTasksWide()
        composeRule.onNodeWithText("Project: Home").assertExists()
        composeRule.onNodeWithText("Tag: Errands").assertExists()
        composeRule.onNodeWithText("Status: To do").assertExists()
    }

    @Test
    fun `List Board seg has two pills and a mode hint`() {
        // Seeded so Board mode renders the board (with no tasks the
        // empty state replaces it and the in-board intro never
        // composes — Design Batch 5b pins the intro below).
        seedTask("Board task one")
        renderTasks()
        composeRule.onNodeWithTag("view_mode_list").assertExists()
        composeRule.onNodeWithTag("view_mode_board").assertExists()
        composeRule.onNodeWithText(
            "List view — every matching task in one list."
        ).assertExists()
        // Switch to Board (the S14-proven performClick on the pill):
        // the hint follows the mode. Design Batch 5b (D11) exact
        // placement: the seg hint is the short Board-view line, and
        // the long intro sits inside the board itself.
        composeRule.onNodeWithTag("view_mode_board").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "Board view — the same tasks grouped by status, so you " +
                "can see what is waiting, moving or done."
        ).assertExists()
        composeRule.onNodeWithText(
            "List view — every matching task in one list."
        ).assertDoesNotExist()
        // The in-board intro is in the board item below the fold —
        // scroll it into composition (index 4: search, saved views,
        // filters, seg, board) and pin it there.
        composeRule.onNodeWithTag("tasks_list").performScrollToIndex(4)
        composeRule.onNodeWithText(
            "The Board shows the same tasks grouped by status — To do, " +
                "In progress, Done — so you can see at a glance what is " +
                "waiting and what is stuck."
        ).assertExists()
    }

    @Test
    fun `NEW TASK card sits at the bottom with Save and the note`() {
        renderTasks()
        // Index 5 with no tasks: search, saved views, filters, seg,
        // empty state, card.
        composeRule.onNodeWithTag("tasks_list").performScrollToIndex(5)
        composeRule.onNodeWithText("NEW TASK").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_add_field").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_add_save_button").assertIsDisplayed()
        // Design Batch 7 (D9): the note now tells the no-date
        // truth (Tasks create is NO_DUE_DATE; the old copy claimed
        // today's date).
        composeRule.onNodeWithText(
            "Saved tasks start with no date — add one any time in the " +
                "task details."
        ).assertExists()
    }

    @Test
    fun `empty state shows the prototype copy when a filter matches nothing`() {
        renderTasks()
        // A search that matches nothing: a plain StateFlow set, safe
        // from a test; the empty card arrives via the Flow.
        viewModel.setSearchText("zzz-no-match")
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("No tasks match that view.")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("No tasks match that view.").assertExists()
        composeRule.onNodeWithText(
            "Try a different filter, or clear the search."
        ).assertExists()
        composeRule.onNodeWithText("Clear filter").assertExists()
    }

    @Test
    fun `board note sits below the columns`() {
        seedTask("Board task one")
        renderTasks()
        composeRule.onNodeWithTag("view_mode_board").performClick()
        composeRule.waitForIdle()
        // Index 4 with one task: search, saved views, filters, seg,
        // board. The note is inside the board item, below the columns.
        composeRule.onNodeWithTag("tasks_list").performScrollToIndex(4)
        composeRule.onNodeWithTag("task_board").assertExists()
        composeRule.onNodeWithText(
            "Tap a card to open it. In the app, drag cards between " +
                "columns to change status."
        ).assertExists()
    }

    // ---- Sprint 3-5 — the detail sheet's "Break down" button (feature 20) ----

    private fun detailTask(parentTaskId: String? = null) = TaskEntity(
        id = "t1",
        userId = "u1",
        title = "Plan Diwali party",
        dueDateEpochMillis = System.currentTimeMillis() + 86_400_000L,
        parentTaskId = parentTaskId
    )

    private fun renderDetailSheet(task: TaskEntity, onSplitTask: (String) -> Unit) {
        composeRule.setContent {
            TaskDetailSheet(
                detail = TaskDetailState(task = task),
                allTags = emptyList(),
                allProjects = emptyList(),
                onUpdateTask = {},
                onDeleteTask = {},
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
                onDismiss = {},
                onSplitTask = onSplitTask
            )
        }
    }

    @Test
    fun `detail sheet Break down button calls onSplitTask with the task id`() {
        var splitId: String? = null
        renderDetailSheet(detailTask()) { splitId = it }
        // The button lives in the Subtasks section (LazyColumn item 6
        // for a top-level personal task: header, kv block, Priority,
        // Project, Tags, Actual time, Subtasks) — below the fold, so
        // its row is not composed until the list is scrolled. Jump by
        // index (the S14SmokeTest pattern): deterministic, no swipe
        // physics.
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(6)
        composeRule.onNodeWithTag("split_task_button").assertIsDisplayed()
        composeRule.onNodeWithTag("split_task_button").performClick()
        assertEquals("t1", splitId)
    }

    @Test
    fun `detail sheet of a subtask shows no Break down button`() {
        // One level only: a subtask has no subtask section, so there
        // is nothing to split it into.
        renderDetailSheet(detailTask(parentTaskId = "parent-1")) {}
        composeRule.onNodeWithTag("split_task_button").assertDoesNotExist()
    }

    // ---- Phase 3 (issue 2) — the Task Details sheet, prototype shape ----

    private fun renderDetailSheetCapturing(
        task: TaskEntity,
        subtasks: List<TaskEntity> = emptyList(),
        onUpdateTask: (TaskEntity) -> Unit = {},
        onDeleteTask: (TaskEntity) -> Unit = {},
        onToggleSubtask: (TaskEntity) -> Unit = {},
        onDismiss: () -> Unit = {}
    ) {
        composeRule.setContent {
            TaskDetailSheet(
                detail = TaskDetailState(task = task, subtasks = subtasks),
                allTags = emptyList(),
                allProjects = emptyList(),
                onUpdateTask = onUpdateTask,
                onDeleteTask = onDeleteTask,
                onSetTags = { _, _ -> },
                onCreateTag = { _, _ -> },
                onDeleteTag = {},
                onRenameTag = { _, _ -> },
                onCreateProject = { _, _ -> },
                onDeleteProject = {},
                onRenameProject = { _, _ -> },
                onAddSubtask = { _, _ -> },
                onToggleSubtask = onToggleSubtask,
                onDeleteSubtask = {},
                onDismiss = onDismiss
            )
        }
    }

    @Test
    fun `detail sheet header shows title, priority dot, meta and close`() {
        renderDetailSheet(detailTask()) {}
        composeRule.onNodeWithTag("task_detail_title").assertIsDisplayed()
        composeRule.onNodeWithText("Plan Diwali party").assertIsDisplayed()
        composeRule.onNodeWithTag("task_detail_priority_dot").assertExists()
        // Medium priority, no project: the meta is just the priority.
        composeRule.onNodeWithText("Medium priority").assertIsDisplayed()
        composeRule.onNodeWithTag("task_detail_close").assertExists()
        // The old "Task details" header text is gone.
        composeRule.onNodeWithText("Task details").assertDoesNotExist()
    }

    @Test
    fun `detail sheet kv rows show Due, Estimate, Status and Repeat`() {
        renderDetailSheet(detailTask()) {}
        // Item 1 is the kv block: Due / Estimate / Status / Repeat.
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(1)
        composeRule.onNodeWithText("Due").assertIsDisplayed()
        composeRule.onNodeWithText("Estimate").assertIsDisplayed()
        composeRule.onNodeWithText("Status").assertIsDisplayed()
        composeRule.onNodeWithText("To do").assertIsDisplayed()
        composeRule.onNodeWithText("Repeat").assertIsDisplayed()
        composeRule.onNodeWithText("Does not repeat").assertIsDisplayed()
        // The estimate editor is collapsed until its kv row is tapped.
        composeRule.onNodeWithText("15 min").assertDoesNotExist()
    }

    @Test
    fun `detail sheet Mark done toggles status and leaves subtasks alone`() {
        val updates = mutableListOf<TaskEntity>()
        var toggles = 0
        val sub = TaskEntity(
            id = "s1", userId = "u1", title = "Buy candles", parentTaskId = "t1"
        )
        // State-driven task so the test can flip it to DONE without a
        // second setContent (createComposeRule forbids calling setContent
        // twice in one test).
        val taskState = mutableStateOf(detailTask())
        composeRule.setContent {
            TaskDetailSheet(
                detail = TaskDetailState(task = taskState.value, subtasks = listOf(sub)),
                allTags = emptyList(),
                allProjects = emptyList(),
                onUpdateTask = { updates.add(it) },
                onDeleteTask = {},
                onSetTags = { _, _ -> },
                onCreateTag = { _, _ -> },
                onDeleteTag = {},
                onRenameTag = { _, _ -> },
                onCreateProject = { _, _ -> },
                onDeleteProject = {},
                onRenameProject = { _, _ -> },
                onAddSubtask = { _, _ -> },
                onToggleSubtask = { toggles++ },
                onDeleteSubtask = {},
                onDismiss = {}
            )
        }
        // "Mark done" is item 10 (buttons) — below the fold, so scroll
        // to it first (the below-fold click never lands otherwise).
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(10)
        composeRule.onNodeWithText("Mark done").assertIsDisplayed()
        // Phase 3 (issue 3) — the teal pill's text is white (the
        // labelLarge trap: Button contentColor never reaches Text).
        val markDoneColors = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("Mark done", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(markDoneColors)
            }
        assertEquals(Color.White, markDoneColors.first().layoutInput.style.color)
        composeRule.onNodeWithText("Mark done").performClick()
        assertEquals(TaskStatus.DONE, updates.last().status)
        assertEquals(0, toggles)
        // Flip the task to DONE through state: the label becomes
        // "Mark not done" and the subtask is still there, unticked.
        composeRule.runOnIdle {
            taskState.value = detailTask().copy(status = TaskStatus.DONE, isCompleted = true)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(6)
        composeRule.onNodeWithText("Buy candles").assertIsDisplayed()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(10)
        composeRule.onNodeWithText("Mark not done").assertIsDisplayed()
    }

    @Test
    fun `detail sheet title tap edits and Save changes persists it`() {
        val updates = mutableListOf<TaskEntity>()
        var dismissed = false
        renderDetailSheetCapturing(
            detailTask(),
            onUpdateTask = { updates.add(it) },
            onDismiss = { dismissed = true }
        )
        composeRule.onNodeWithTag("task_detail_title").performClick()
        composeRule.onNodeWithTag("task_detail_title_field").assertIsDisplayed()
        composeRule.onNodeWithTag("task_detail_title_field").performTextClearance()
        composeRule.onNodeWithTag("task_detail_title_field")
            .performTextInput("Plan Diwali dinner")
        // Save changes is item 10 — below the fold, so scroll to it.
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(10)
        composeRule.onNodeWithTag("save_changes_button").performClick()
        assertEquals("Plan Diwali dinner", updates.last().title)
        assertEquals(true, dismissed)
    }

    @Test
    fun `detail sheet reminder summary opens the reminder sheet`() {
        renderDetailSheet(detailTask()) {}
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(9)
        composeRule.onNodeWithTag("reminder_summary_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reminder_summary_button").performClick()
        composeRule.waitForIdle()
        // The reminder sheet carries the timing chips + Save reminder.
        composeRule.onNodeWithText("2 hours before").assertExists()
        composeRule.onNodeWithTag("reminder_sheet_save").assertExists()
    }

    @Test
    fun `detail sheet subtask progress bar and empty state render`() {
        renderDetailSheetCapturing(detailTask())
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(6)
        composeRule.onNodeWithTag("subtask_progress_bar").assertExists()
        composeRule.onNodeWithText("0 of 0 done").assertExists()
        composeRule.onNodeWithText(
            "No subtasks yet — add one below. Subtasks are one level deep."
        ).assertExists()
        composeRule.onNodeWithText(
            "Completing the task itself does not auto-complete its " +
                "subtasks — each one is ticked on its own."
        ).assertExists()
        composeRule.onNodeWithTag("subtask_add_button").assertExists()
    }

    @Test
    fun `detail sheet subtask count shows done of total`() {
        val subs = listOf(
            TaskEntity(
                id = "s1", userId = "u1", title = "Buy candles",
                parentTaskId = "t1", status = TaskStatus.DONE, isCompleted = true
            ),
            TaskEntity(
                id = "s2", userId = "u1", title = "Send invites", parentTaskId = "t1"
            )
        )
        renderDetailSheetCapturing(detailTask(), subtasks = subs)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(6)
        composeRule.onNodeWithText("1 of 2 done").assertExists()
        composeRule.onNodeWithText("Buy candles").assertExists()
        composeRule.onNodeWithText("Send invites").assertExists()
    }

    @Test
    fun `detail sheet sections follow the prototype order`() {
        renderDetailSheet(detailTask()) {}
        composeRule.waitForIdle()
        // 1 kv block, 6 Subtasks, 7 Notes, 8 Attachments, 9 Reminder.
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(1)
        composeRule.onNodeWithText("Due").assertIsDisplayed()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(6)
        composeRule.onNodeWithText("Subtasks").assertIsDisplayed()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(7)
        composeRule.onNodeWithText("Notes").assertIsDisplayed()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(8)
        composeRule.onNodeWithText("Attachments").assertIsDisplayed()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(9)
        composeRule.onNodeWithText("Reminder").assertIsDisplayed()
    }
}
