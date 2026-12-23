package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.usecase.AddSubtaskUseCase
import com.nextgentool.nudgy.domain.usecase.CarryOverUseCase
import com.nextgentool.nudgy.domain.usecase.CreateTaskUseCase
import com.nextgentool.nudgy.domain.usecase.DeleteTaskUseCase
import com.nextgentool.nudgy.domain.usecase.GetTodayTimelineUseCase
import com.nextgentool.nudgy.domain.usecase.SaveViewUseCase
import com.nextgentool.nudgy.domain.usecase.ToggleTaskCompletionUseCase
import com.nextgentool.nudgy.domain.usecase.UpdateTaskUseCase
import com.nextgentool.nudgy.domain.usecase.WeeklyReviewUseCase
import com.nextgentool.nudgy.ui.components.TaskDetailSheet
import com.nextgentool.nudgy.ui.viewmodel.TaskDetailState
import com.nextgentool.nudgy.ui.viewmodel.TasksViewModel
import com.nextgentool.nudgy.ui.viewmodel.TodayViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Sprint 1-5 — smoke tests for the estimate / actual editor
 * (Features 17, 18), plus the simplification S2 absence pin.
 *
 * Manually-constructed ViewModels over real in-memory Room (no Hilt),
 * following the S1-2 / S1-4 patterns.
 *
 * Simplification PR-A (S2+S3) removed Today's This week strip: the
 * week's counts live in Calendar Week / Stats now, and the review
 * card's task lists live on the WeeklyReview screen
 * (WeeklyReviewScreenTest). These tests pin that the strip does
 * not render on Today — with week data and without — and that the
 * hero ring still opens Statistics (its only entry). The Feature
 * 18 actual-time display ("45 min" on a finished row) is pinned on
 * the WeeklyReview screen, where the card lives.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class S15SmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var repository: TaskRepository
    private lateinit var tasksViewModel: TasksViewModel
    private lateinit var todayViewModel: TodayViewModel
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
        todayViewModel = TodayViewModel(
            repository = repository,
            calendarRepository = CalendarRepository(context, db),
            toggleCompletion = ToggleTaskCompletionUseCase(repository),
            carryOverUseCase = CarryOverUseCase(),
            timelineUseCase = GetTodayTimelineUseCase(),
            weeklyReviewUseCase = WeeklyReviewUseCase()
        )
        viewModelStore.put("tasks", tasksViewModel)
        viewModelStore.put("today", todayViewModel)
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

    /** Monday 00:00 local of the current week. */
    private fun mondayOfThisWeek(): Long {
        val cal = Calendar.getInstance()
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val diff = if (dow == Calendar.SUNDAY) -6 else Calendar.MONDAY - dow
        cal.add(Calendar.DAY_OF_MONTH, diff)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    @Test
    fun `no This week strip on Today even with week data - ring opens Statistics`() {
        val mondayDate = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            .format(mondayOfThisWeek())
        runBlocking {
            val finished = repository.createTask(
                userId = userId,
                title = "Finished task",
                // No due date: it must not land in the Timeline —
                // under S2 its completion surfaces nowhere on Today.
                dueEpochMillis = TaskRepository.NO_DUE_DATE
            )
            repository.updateTask(
                finished.copy(
                    status = TaskStatus.DONE,
                    isCompleted = true,
                    completedAtEpochMillis = System.currentTimeMillis(),
                    actualMinutes = 45
                )
            )
            val slipped = repository.createTask(
                userId = userId,
                title = "Slipped task",
                dueEpochMillis = TaskRepository.NO_DUE_DATE
            )
            repository.updateTask(slipped.copy(carriedOverFromDate = mondayDate))
        }
        var statsClicked = false
        composeRule.setContent {
            TodayScreen(
                onPlanClick = {},
                onAllTasksClick = {},
                onStatisticsClick = { statsClicked = true },
                currentHourOfDay = 9,
                tasksViewModel = tasksViewModel,
                todayViewModel = todayViewModel
            )
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Nothing planned for today yet")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("this_week_section").assertDoesNotExist()
        composeRule.onNodeWithTag("see_full_statistics").assertDoesNotExist()
        composeRule.onNodeWithText("See full statistics").assertDoesNotExist()
        // Stats' only entry (S3): the hero ring.
        composeRule.onNodeWithTag("progress_ring")
            .performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(statsClicked)
    }

    @Test
    fun `no This week strip on an empty Today either`() {
        composeRule.setContent {
            TodayScreen(
                onPlanClick = {},
                onAllTasksClick = {},
                currentHourOfDay = 9,
                tasksViewModel = tasksViewModel,
                todayViewModel = todayViewModel
            )
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Nothing planned for today yet")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("this_week_section").assertDoesNotExist()
        composeRule.onNodeWithTag("see_full_statistics").assertDoesNotExist()
    }

    @Test
    fun `detail sheet estimate quick-pick and custom save call onUpdateTask`() {
        val task = TaskEntity(id = "t1", userId = "u1", title = "Timed task")
        val updates = mutableListOf<TaskEntity>()
        composeRule.setContent {
            TaskDetailSheet(
                detail = TaskDetailState(task = task),
                onUpdateTask = { updates.add(it) },
                onDeleteTask = {},
                onAddSubtask = { _, _ -> },
                onToggleSubtask = {},
                onDeleteSubtask = {},
                onDismiss = {}
            )
        }
        // Sheet items for a top-level personal task: 0 header, 1 kv
        // block, 2 Subtasks (Package A clean removed Priority /
        // Actual time). The Estimate
        // editor is collapsed until its kv
        // row is tapped (Phase 3, issue 2).
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("task_detail_sheet_list").performScrollToIndex(1)
        composeRule.onNodeWithText("Estimate").assertIsDisplayed()
        composeRule.onNodeWithTag("estimate_kv_row").performClick()
        composeRule.onNodeWithText("15 min").assertIsDisplayed()
        composeRule.onNodeWithText("30 min").assertIsDisplayed()
        composeRule.onNodeWithText("60 min").assertIsDisplayed()
        composeRule.onNodeWithTag("estimate_pick_30").performClick()
        composeRule.waitForIdle()
        assertEquals(30, updates.last().estimatedMinutes)
        // Custom: 45 minutes via the number field.
        composeRule.onNodeWithTag("estimate_pick_custom").performClick()
        composeRule.onNodeWithTag("estimate_custom_field").performTextInput("45")
        composeRule.onNodeWithTag("estimate_custom_save").performClick()
        composeRule.waitForIdle()
        assertEquals(45, updates.last().estimatedMinutes)
    }


}
