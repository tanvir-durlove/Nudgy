package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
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
import com.nextgentool.nudgy.ui.viewmodel.TasksViewModel
import com.nextgentool.nudgy.ui.viewmodel.TodayViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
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
 * Sprint 7-2a — the Today rebuild (spec §4, prototype scr-today).
 *
 * Renders Today with MANUALLY-constructed ViewModels (real in-memory
 * Room repository, no Hilt), copying the MatrixInTodayTest setup, and
 * pins the prototype shape as simplified by PR-A (S1+S2+S3): hero
 * (title + date line + 104px donut + Plan only — no hero Focus),
 * quick-add card (label + field + Save, no "+" icon), the All
 * tasks ghost button (no Templates ghost — Templates keeps its
 * Tasks-screen entry), My Day as a plain list (no List / Board /
 * Matrix switcher), the Timeline rail (time + pip + block, NOW
 * pill, Anytime group), no This week strip, and Stats reached by
 * the hero ring only.
 *
 * Navigation wiring (tile / ring callbacks → routes) is verified
 * by reading + CI compile, not by rendering the real NavHost — there
 * is no Hilt test infra and the NavHost calls hiltViewModel().
 * Below-fold nodes use assertExists (never assertIsDisplayed), and
 * the below-fold button is clicked via its semantics action (a
 * coordinate click cannot reach it on Robolectric's short viewport).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TodayScreenS7Test {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: NudgyDatabase
    private lateinit var repository: TaskRepository
    private lateinit var tasksViewModel: TasksViewModel
    private lateinit var todayViewModel: TodayViewModel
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
        Thread.sleep(500)
        db.close()
    }

    private fun setTodayContent(
        onStatisticsClick: () -> Unit = {},
        onFocusClick: () -> Unit = {},
        onMatrixClick: () -> Unit = {}
    ) {
        composeRule.setContent {
            TodayScreen(
                onPlanClick = {},
                onAllTasksClick = {},
                onFocusClick = onFocusClick,
                // S3: pin the nudge's morning gate so the hero test
                // never depends on CI's wall clock.
                currentHourOfDay = 9,
                onMatrixClick = onMatrixClick,
                onStatisticsClick = onStatisticsClick,
                tasksViewModel = tasksViewModel,
                todayViewModel = todayViewModel
            )
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Add a task for today…")
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** The text of the node with this testTag, as "[text]". */
    private fun nodeText(tag: String): String {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        return node.config[SemanticsProperties.Text].toString()
    }

    /**
     * The resolved text colour of the node with this text, read
     * through its GetTextLayoutResult semantics action (the
     * strikethrough check's pattern in TasksScreenSmokeTest). The
     * colour lives on the Text itself: Type.kt bakes a dark colour
     * into labelLarge, so a Button's contentColor alone never
     * reaches it — this is the only way to assert the pill's text
     * colour in a unit test.
     */
    private fun textColor(text: String): Color {
        val results = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(results)
            }
        return results.first().layoutInput.style.color
    }

    /** Monday 00:00 local of the current week (S15 smoke test). */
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

    // Taller viewport: Batch 2 type scale (+0.5sp lines) pushed the
    // plan-nudge card out of the LazyColumn composition window on the
    // default short Robolectric viewport.
    @Config(qualifiers = "w412dp-h1600dp")
    @Test
    fun `hero matches the prototype — title, date, donut, Plan my day, quick-add card, ghost buttons`() {
        setTodayContent()

        // Hero: title + date line + donut + actions.
        composeRule.onNodeWithText("Make today count.").assertExists()
        val todayLabel = SimpleDateFormat("EEEE, MMM d", Locale.getDefault())
            .format(Date())
        composeRule.onNodeWithText(todayLabel, substring = true).assertExists()
        composeRule.onNodeWithTag("progress_ring").assertExists()
        composeRule.onNodeWithText("Plan my day").assertExists()
        // Simplification S3: no hero Focus button — Focus keeps its
        // one entry, the "More in Nudgy" tile ("Focus timer").
        composeRule.onNodeWithTag("focus_button").assertDoesNotExist()
        composeRule.onNodeWithText("Focus").assertDoesNotExist()
        // Design fix 1 (spec §4): the hero magnifier moved to the
        // top bar — the prototype hero has no magnifier.
        composeRule.onNodeWithTag("search_button").assertDoesNotExist()
        // The ring shows 0% on an empty day, with the "of My Day" line.
        // Scoped to the donut, so the assertion reads the ring's
        // own text.
        assertTrue(nodeText("progress_ring").contains("0%"))
        composeRule.onNodeWithText("of My Day").assertExists()
        // Quick-add card: label + field + Save (no "+" icon here —
        // the icon belongs to the Tasks screen's variant).
        composeRule.onNodeWithText("QUICK ADD — DUE TODAY").assertExists()
        composeRule.onNodeWithTag("quick_add_field").assertExists()
        composeRule.onNodeWithTag("quick_add_save_button").assertExists()
        composeRule.onNodeWithContentDescription("Add task").assertDoesNotExist()
        // Ghost button: All tasks only. Simplification S3 removed
        // the Templates ghost — Templates keeps its one entry on
        // the Tasks screen.
        composeRule.onNodeWithTag("all_tasks_button").assertExists()
        composeRule.onNodeWithText("All tasks").assertExists()
        composeRule.onNodeWithTag("templates_button").assertDoesNotExist()
        composeRule.onNodeWithText("Templates").assertDoesNotExist()
        // My Day has no switcher: the section renders as a plain list.
        composeRule.onNodeWithTag("my_day_section").assertExists()
        composeRule.onNodeWithText("My Day").assertExists()
        composeRule.onNodeWithTag("my_day_view_mode_list").assertDoesNotExist()
        composeRule.onNodeWithTag("my_day_view_mode_board").assertDoesNotExist()
        composeRule.onNodeWithTag("my_day_view_mode_matrix").assertDoesNotExist()
        composeRule.onNodeWithTag("eisenhower_matrix").assertDoesNotExist()
        // Nudge shows while nothing is planned.
        // Below the fold on Robolectric's short viewport, the card's
        // tag drops out of the merged tree (ci-1158: the node is in
        // the unmerged tree only) — read it from the unmerged tree,
        // same as the calendar dots (CalendarScreenTest, S6-3 lesson).
        composeRule.onNodeWithTag("plan_nudge_card", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Plan your day?", useUnmergedTree = true).assertExists()
        // Design fix 12 (T-5): the nudge body is the full prototype
        // copy, draft clause included.
        composeRule.onNodeWithText(
            "Two minutes now saves the evening scramble. Your draft is ready.",
            useUnmergedTree = true
        ).assertExists()
    }

    /**
     * Phase 3 (issue 3) — the hero pill's text colour. The teal
     * "Plan my day" pill reads white. (The outline "Focus" pill
     * this used to also pin is gone — simplification S3.)
     */
    @Test
    fun `hero pill — Plan my day text is white`() {
        setTodayContent()

        assertEquals(Color.White, textColor("Plan my day"))
    }

    @Test
    fun `no This week strip - Stats is reached by the hero ring only`() {
        // Simplification S2+S3: the This week strip (four statboxes
        // + "See full statistics") is gone even when the week has
        // finished / slipped data; the ring is Stats' only entry.
        val mondayDate = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            .format(mondayOfThisWeek())
        runBlocking {
            val finished = repository.createTask(
                userId = repository.currentUserId(),
                title = "Finished task",
                dueEpochMillis = TaskRepository.NO_DUE_DATE
            )
            repository.updateTask(
                finished.copy(
                    status = TaskStatus.DONE,
                    isCompleted = true,
                    completedAtEpochMillis = System.currentTimeMillis()
                )
            )
            val slipped = repository.createTask(
                userId = repository.currentUserId(),
                title = "Slipped task",
                dueEpochMillis = TaskRepository.NO_DUE_DATE
            )
            repository.updateTask(slipped.copy(carriedOverFromDate = mondayDate))
        }
        var statsClicked = false
        setTodayContent(onStatisticsClick = { statsClicked = true })
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Nothing planned for today yet")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("this_week_section").assertDoesNotExist()
        composeRule.onNodeWithTag("see_full_statistics").assertDoesNotExist()
        composeRule.onNodeWithText("See full statistics").assertDoesNotExist()
        // The ring still opens Statistics.
        composeRule.onNodeWithTag("progress_ring")
            .performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(statsClicked)
    }

    @Test
    fun `Timeline renders the prototype rail — time, block, NOW line, Anytime`() {
        // A timed task with an estimate (15:00, 45 min → block) + an
        // untimed task (Anytime group).
        val due = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 15)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val startOfToday = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        runBlocking {
            val timed = repository.createTask(
                userId = repository.currentUserId(),
                title = "Dentist",
                dueEpochMillis = due
            )
            repository.updateTask(
                timed.copy(
                    plannedStartEpochMillis = due,
                    estimatedMinutes = 45
                )
            )
            repository.createTask(
                userId = repository.currentUserId(),
                title = "Buy milk",
                dueEpochMillis = startOfToday
            )
        }
        setTodayContent()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Timeline")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("timeline_section").assertExists()
        composeRule.onNodeWithText("Timeline").assertExists()
        composeRule.onNodeWithText("Dentist").assertExists()
        // The block's meta line: range + duration. Design Batch 7
        // (D11): single-meridiem range via formatTimeRange.
        composeRule.onNodeWithText("3:00 – 3:45 PM · 45 min", substring = true)
            .assertExists()
        // The NOW line pill (uppercase, prototype .tl-now).
        composeRule.onNodeWithText("NOW ·", substring = true).assertExists()
        // Anytime group for the untimed task.
        composeRule.onNodeWithText("Anytime").assertExists()
        composeRule.onNodeWithText("Buy milk").assertExists()
    }

    /**
     * Sprint 7-2b — "More in Nudgy" (prototype scr-today): the three
     * tiles, with the prototype's icon +
     * title + subtitle on each. The tiles sit below the fold, so
     * assertExists (never assertIsDisplayed) pins them.
     */
    @Test
    fun `More in Nudgy shows the three prototype tiles`() {
        setTodayContent()

        composeRule.onNodeWithTag("more_in_nudgy_section").assertExists()
        composeRule.onNodeWithText("More in Nudgy").assertExists()
        composeRule.onNodeWithTag("more_tile_focus").assertExists()
        composeRule.onNodeWithText("Focus timer").assertExists()
        composeRule.onNodeWithText("25-minute Pomodoro").assertExists()
        composeRule.onNodeWithTag("more_tile_habits").assertExists()
        composeRule.onNodeWithText("Habits").assertExists()
        composeRule.onNodeWithText("Streaks that stick").assertExists()
        composeRule.onNodeWithTag("more_tile_matrix").assertExists()
        composeRule.onNodeWithText("Priority matrix").assertExists()
        composeRule.onNodeWithText("Urgent vs important").assertExists()
        // Disclosed deviations (decided by Tanvir 2026-11-27): the
        // Widget tile and the Share-preview button are NOT built —
        // neither has an honest destination.
        composeRule.onNodeWithTag("more_tile_widget").assertDoesNotExist()
        composeRule.onNodeWithText("Share to Nudgy", substring = true)
            .assertDoesNotExist()
    }

    /**
     * Sprint 7-2b — the Focus tile calls onFocusClick; since
     * simplification S3 it is Focus' only entry. The NavHost
     * wiring itself (callback
     * → Focus route) is verified by reading + CI compile, not by
     * rendering the real NavHost — same rule as the Templates button
     * (class KDoc).
     */
    @Test
    fun `Focus tile calls onFocusClick`() {
        var focused = false
        setTodayContent(onFocusClick = { focused = true })

        // Below the fold: a coordinate click cannot reach the tile
        // on Robolectric's short viewport — click via its semantics
        // action instead (Matrix lesson, PR #140).
        composeRule.onNodeWithTag("more_tile_focus")
            .performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(focused)
    }

    /**
     * Sprint 7-2b — the Matrix tile calls onMatrixClick, which the
     * NavHost wires to the Matrix route (PR #140). This is the first
     * button that reaches the Matrix screen at all.
     */
    @Test
    fun `Matrix tile calls onMatrixClick`() {
        var matrixOpened = false
        setTodayContent(onMatrixClick = { matrixOpened = true })

        // Below the fold: semantics action, not a coordinate click
        // (Matrix lesson, PR #140).
        composeRule.onNodeWithTag("more_tile_matrix")
            .performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(matrixOpened)
    }
}
