package com.nextgentool.nudgy.ui.screens

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.TaskAttachmentEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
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
import com.nextgentool.nudgy.ui.viewmodel.TemplatesViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Sprint 1-4 — smoke tests for Board + Templates + detail-sheet
 * attachments (Features 5, 13, 10).
 *
 * Manually-constructed ViewModels over real in-memory Room (no Hilt),
 * following the S1-1 TasksScreenSmokeTest pattern. These pin that the
 * new screens compose without crashing and that the toggle, the
 * seeded templates and the attachment rows actually render. The drag
 * gesture itself is a device-test item.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class S14SmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var repository: TaskRepository
    private lateinit var tasksViewModel: TasksViewModel
    // Owns the ViewModels so tearDown can cancel their scopes before
    // the DB closes (same leak as DarkThemeTest, 2026-11-21).
    private val viewModelStore = ViewModelStore()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = TaskRepository(context, db)
        tasksViewModel = TasksViewModel(
            repository = repository,
            createTaskUseCase = CreateTaskUseCase(repository),
            toggleCompletion = ToggleTaskCompletionUseCase(repository),
            updateTask = UpdateTaskUseCase(repository),
            deleteTaskUseCase = DeleteTaskUseCase(repository),
            addSubtaskUseCase = AddSubtaskUseCase(repository),
            saveView = SaveViewUseCase(repository)
        )
        viewModelStore.put("tasks", tasksViewModel)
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

    private val userId get() = repository.currentUserId()

    /**
     * Drive the paused Main looper until [condition] holds (the
     * PlanScreenTest pattern). The ViewModel's Room Flow resumes on
     * Dispatchers.Main after its IO hops, and a waitUntil whose
     * condition never touches the Compose tree does not pump the
     * looper, so the coroutine stalls until the timeout. Idling
     * the looper between short sleeps drives it to completion.
     * (Do NOT add waitForIdle here — run 1191 proved each call
     * blocks long enough to starve the loop of looper idles and
     * made the failures worse, 6 -> 9.)
     */
    private fun pumpMainLooperUntil(
        timeoutMillis: Long = 10_000,
        condition: () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(50)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(condition())
    }

    @Test
    fun `Board toggle renders the Kanban with three columns`() {
        runBlocking {
            repository.createTask(userId, "Board task one")
            repository.createTask(userId, "Board task two")
        }
        composeRule.setContent {
            TasksScreen(viewModel = tasksViewModel)
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Board task one")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("view_mode_board").performScrollTo()
        composeRule.onNodeWithTag("view_mode_board").performClick()
        composeRule.onNodeWithTag("task_board").assertExists()
        // The column headers share their labels with the status filter
        // chips ("To do" / "In progress" / "Done"), so onNodeWithText
        // throws on multiple matches — pin the columns by testTag.
        composeRule.onNodeWithTag("board_column_TODO").assertExists()
        composeRule.onNodeWithTag("board_column_IN_PROGRESS").assertExists()
        composeRule.onNodeWithTag("board_column_DONE").assertExists()
        composeRule.onNodeWithText("Board task one").assertExists()
    }

    @Test
    fun `Templates screen renders the 3 seeded built-ins, read-only`() {
        runBlocking { repository.seedBuiltInTemplates(userId) }
        // Warm the Room Flow path in real time before building the
        // ViewModel (the TemplatesScreenTest pattern, run 1192):
        // repeated real-time collections, not a single .first()
        // (which returns at once because the rows are already there
        // and warms nothing). Each iteration runs a fresh Flow
        // collection and sleeps, giving the IO threads real time to
        // settle before the ViewModel subscribes — then its initial
        // collection lands during setContent.
        repeat(6) {
            runBlocking {
                repository.observeTemplates(userId)
                    .first { list -> list.any { it.name == "কাজ" } }
            }
            Thread.sleep(50)
        }
        // S4-1 round 9 — this ViewModel MUST be owned by the store:
        // its init launches a never-ending observeTemplates Flow
        // collection in viewModelScope. Constructed bare, its scope was
        // never cancelled, so the collection was still alive when
        // tearDown closed the DB; its next query threw
        // IllegalStateException against the closed DB, which the global
        // coroutines-test ExceptionCollector buffered and replayed into
        // the next runTest enter() as UncaughtExceptionsBeforeTest
        // (the BoardDragTest victim). The store's clear() + drain in
        // tearDown now cancels it first.
        val templatesViewModel = TemplatesViewModel(repository)
            .also { viewModelStore.put("templates", it) }
        composeRule.setContent {
            TemplatesScreen(onBack = {}, viewModel = templatesViewModel)
        }
        // The DAO orders by name ASC (কাজ, দৈনিক রুটিন, পড়াশোনা) —
        // card indices 0, 1, 2. Jump by index: deterministic, no swipe
        // physics (a swipe's start position decides what scrolls, and
        // LazyColumn uncomposes items that leave the viewport, so check
        // each card's contents before scrolling past it).
        // Design fix 15 — same render race as TemplatesScreenTest
        // (runs 1184-1189): the ViewModel's Room Flow resumes on
        // Dispatchers.Main after its IO hops, and neither waitUntil
        // nor waitForIdle pumps the paused Main looper. Use
        // PlanScreenTest's pumpMainLooperUntil — idle the looper
        // between short sleeps until the tree shows the card.
        // Harness sync only.
        pumpMainLooperUntil {
            composeRule.onAllNodesWithText("কাজ")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("কাজ").assertIsDisplayed()
        composeRule.onNodeWithTag("templates_list").performScrollToIndex(1)
        composeRule.onNodeWithText("দৈনিক রুটিন").assertIsDisplayed()
        // The card renders "• Morning routine" (bullet prefix), so the
        // match must be a substring, not exact.
        composeRule.onNodeWithText("Morning routine", substring = true).assertExists()
        composeRule.onNodeWithTag("use_template_builtin-daily-routine").assertExists()
        composeRule.onNodeWithTag("templates_list").performScrollToIndex(2)
        composeRule.onNodeWithText("পড়াশোনা").assertIsDisplayed()
        // Built-ins are read-only: no edit/delete affordance on them.
        composeRule.onNodeWithContentDescription("Delete template").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Edit template").assertDoesNotExist()
    }

    @Test
    fun `detail sheet renders the attachments section with the file name`() {
        val task = TaskEntity(id = "t1", userId = "u1", title = "With file")
        val attachment = TaskAttachmentEntity(
            id = "a1",
            taskId = "t1",
            userId = "u1",
            fileName = "photo.jpg",
            mimeType = "image/jpeg",
            localPath = "/tmp/photo.jpg",
            sizeBytes = 12_345L
        )
        composeRule.setContent {
            TaskDetailSheet(
                detail = TaskDetailState(task = task),
                onUpdateTask = {},
                onDeleteTask = {},
                onAddSubtask = { _, _ -> },
                onToggleSubtask = {},
                onDeleteSubtask = {},
                onDismiss = {},
                attachments = listOf(attachment)
            )
        }
        // The Attachments section sits mid-sheet in the sheet's
        // LazyColumn — below the fold in the Robolectric viewport, so
        // its rows are not composed until the sheet is scrolled. Jump
        // by index (item 4 for a top-level personal task: header, kv
        // block, Subtasks, Notes, Attachments — Package A clean
        // removed Priority / Actual time) — deterministic, no swipe
        // physics: a
        // swipe's start position decides what scrolls, and swipeUp
        // spans the target node's bounds, which made swipes miss
        // twice. The whole AttachmentSection is one LazyColumn item,
        // so once its header is composed the file rows are too.
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(4)
        composeRule.onNodeWithText("Attachments").assertIsDisplayed()
        composeRule.onNodeWithText("photo.jpg").assertIsDisplayed()
        composeRule.onNodeWithText("Attach a file").assertIsDisplayed()
    }

    @Test
    fun `attachment delete asks first - cancel keeps, confirm deletes`() {
        val task = TaskEntity(id = "t1", userId = "u1", title = "With file")
        val attachment = TaskAttachmentEntity(
            id = "a1",
            taskId = "t1",
            userId = "u1",
            fileName = "photo.jpg",
            mimeType = "image/jpeg",
            localPath = "/tmp/photo.jpg",
            sizeBytes = 12_345L
        )
        val deleted = mutableListOf<String>()
        composeRule.setContent {
            TaskDetailSheet(
                detail = TaskDetailState(task = task),
                onUpdateTask = {},
                onDeleteTask = {},
                onAddSubtask = { _, _ -> },
                onToggleSubtask = {},
                onDeleteSubtask = {},
                onDismiss = {},
                attachments = listOf(attachment),
                onDeleteAttachment = { deleted += it }
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(4)
        // Trash tap opens the confirm; nothing is deleted yet.
        composeRule.onNodeWithContentDescription("Delete photo.jpg").performClick()
        composeRule.onNodeWithText("Delete this file?").assertIsDisplayed()
        assertTrue(deleted.isEmpty())
        // Cancel keeps the file and closes the dialog.
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Delete this file?").assertDoesNotExist()
        assertTrue(deleted.isEmpty())
        // Trash again, confirm: exactly this attachment is deleted.
        composeRule.onNodeWithContentDescription("Delete photo.jpg").performClick()
        composeRule.onNodeWithText("Delete").performClick()
        assertEquals(listOf("a1"), deleted)
    }
}
