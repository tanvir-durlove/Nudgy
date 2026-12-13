package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.dayLabel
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
import com.nextgentool.nudgy.ui.viewmodel.startOfTodayMillis
import java.util.Calendar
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
import org.robolectric.annotation.Config

/**
 * Sprint 1-2 — Today + Upcoming + My Day + Timeline + Carry-over
 * (Features 4, 15, 16). Renders Today with MANUALLY-constructed
 * ViewModels (real in-memory Room repository, no Hilt) and pins the
 * acceptance criteria: My Day is Plan-picked only, the Timeline is
 * the day's full schedule (blocks / points / events + teal now-line),
 * Upcoming groups the next 7 days plus "No date", the carry-over
 * banner moves tasks to today, and the ring matches real completion.
 *
 * The viewport is 1000 dp tall on purpose: the carry-over banner
 * sits below the fold, and its three buttons live inside a
 * horizontally scrolling row — and in Robolectric performScrollTo
 * leaves the bounds of such a nested-scroll node stale (the node is
 * still reported below the fold, so a real click lands outside the
 * window and does nothing; CalendarDragTest rounds 9–15 proved the
 * same for its strip card). With h1000dp the banner is in view from
 * the first layout, so no scrolling is needed; the buttons are
 * clicked with performSemanticsAction (the OnboardingScreenTest
 * precedent for below-fold buttons), which fires the onClick wiring
 * directly. "Dismiss" is only assertExists, not assertIsDisplayed:
 * on a 360 dp screen the three buttons are wider than the card, so
 * Dismiss sits partly past the row's right edge — the prototype's
 * .acts hides it the same way (overflow-x: auto), and the click
 * below proves the button itself works.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h1000dp")
class TodayScreenS12Test {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: NudgyDatabase
    private lateinit var repository: TaskRepository
    private lateinit var tasksViewModel: TasksViewModel
    private lateinit var todayViewModel: TodayViewModel
    // Owns the ViewModels so tearDown can cancel their scopes before
    // the DB closes (same leak as DarkThemeTest, 2026-11-21).
    private val viewModelStore = ViewModelStore()

    private fun at(dayOffset: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            add(Calendar.DAY_OF_MONTH, dayOffset)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    // Design fix 12 (T-6) — the Upcoming day header, built the way
    // production does (dayLabel + offset, never a hardcoded date).
    private fun upcomingLabel(dayOffset: Int): String {
        val label = dayLabel(at(dayOffset, 0))
        return when (dayOffset) {
            0 -> "Today · $label"
            1 -> "Tomorrow · $label"
            else -> label
        }
    }

    // Design fix 12 (T-6) — the prototype's empty-day card text.
    private val emptyDayText =
        "Nothing scheduled yet. A clear day — or a good day to plan ahead."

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

    private fun setTodayContent(onPlanClick: () -> Unit = {}) {
        composeRule.setContent {
            TodayScreen(
                onPlanClick = onPlanClick,
                onAllTasksClick = {},
                tasksViewModel = tasksViewModel,
                todayViewModel = todayViewModel
            )
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Add a task for today…")
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** The text of the node with this testTag, as "[text]" (S15 pattern). */
    private fun nodeText(tag: String): String {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        return node.config[SemanticsProperties.Text].toString()
    }

    private fun createTask(title: String, due: Long) = runBlocking {
        repository.createTask(
            userId = repository.currentUserId(),
            title = title,
            dueEpochMillis = due
        )
    }

    private fun planTask(title: String, plannedStart: Long, estimatedMinutes: Int) =
        runBlocking {
            val created = repository.createTask(
                userId = repository.currentUserId(),
                title = title,
                // Date-only due (local midnight): the slot comes from
                // plannedStart, and a date-only today task is never
                // missed (S1-5b) — so its title stays exactly two
                // renderings (My Day + Timeline), whatever time the
                // test runs at.
                dueEpochMillis = startOfTodayMillis()
            )
            val today = java.text.SimpleDateFormat(
                "yyyy-MM-dd", java.util.Locale.getDefault()
            ).format(System.currentTimeMillis())
            repository.updateTask(
                created.copy(
                    plannedDate = today,
                    plannedStartEpochMillis = plannedStart,
                    estimatedMinutes = estimatedMinutes
                )
            )
        }

    @Test
    fun `My Day shows planned tasks, Timeline shows timed tasks and events`() {
        planTask("Planned task", at(0, 9), 60)
        createTask("Timed task", at(0, 15))
        createTask("Untimed task", startOfTodayMillis())
        runBlocking {
            db.calendarDao().insertEvent(
                CalendarEventEntity(
                    userId = repository.currentUserId(),
                    title = "Team meeting",
                    startEpochMillis = at(0, 12),
                    endEpochMillis = at(0, 13)
                )
            )
        }
        setTodayContent()
        // The planned task is in My Day AND in the Timeline (as a block).
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Planned task")
                .fetchSemanticsNodes().size == 2
        }
        composeRule.onAllNodesWithText("Planned task").assertCountEquals(2)
        // The timed task is in the Timeline only (My Day is picked-only).
        // S7-2a: the weekly review card no longer renders on Today, so
        // even once its due time passes the title cannot repeat here —
        // a bare count is exact.
        assertEquals(
            1,
            composeRule.onAllNodesWithText("Timed task").fetchSemanticsNodes().size
        )
        // The untimed task is in the Timeline's Anytime group.
        composeRule.onNodeWithText("Anytime").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("Untimed task").assertCountEquals(1)
        // The event and the now-line are on the Timeline.
        composeRule.onNodeWithText("Team meeting").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("NOW", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Timeline").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `carry-over banner shows the prototype title and Move to today moves tasks to today`() {
        val overdue = createTask("Overdue task", at(-1, 14))
        setTodayContent()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("1 unfinished from yesterday")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("1 unfinished from yesterday").assertIsDisplayed()
        composeRule.onNodeWithTag("carry_over_move_all")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("1 unfinished from yesterday")
                .fetchSemanticsNodes().isEmpty()
        }
        val moved = runBlocking {
            repository.getAllTasksOnce(repository.currentUserId())
                .first { it.id == overdue.id }
        }
        assertTrue(moved.dueDateEpochMillis in startOfTodayMillis() until startOfTodayMillis() + 24 * 60 * 60 * 1000L)
        assertEquals(
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                .format(at(-1, 14)),
            moved.carriedOverFromDate
        )
    }

    @Test
    fun `carry-over banner shows the plural title and all three prototype buttons`() {
        createTask("Overdue one", at(-1, 14))
        createTask("Overdue two", at(-1, 16))
        setTodayContent()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("2 unfinished from yesterday")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("2 unfinished from yesterday").assertIsDisplayed()
        // The subtitle is verbatim from the prototype, and the three
        // buttons are in the prototype's order.
        composeRule.onNodeWithText("Carry-over is never automatic — you choose.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Move to today").assertIsDisplayed()
        composeRule.onNodeWithText("Choose in Plan").assertIsDisplayed()
        // Phase 3 (issue 3) — the teal "Move to today" pill's text
        // is white (same labelLarge trap as the hero pills).
        val moveColors = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("Move to today", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(moveColors)
            }
        assertEquals(Color.White, moveColors.first().layoutInput.style.color)
        // "Dismiss" is only assertExists: on a 360 dp screen it sits
        // partly past the buttons row's right edge (see the class KDoc).
        composeRule.onNodeWithText("Dismiss").assertExists()
        // The per-item "Move" rows stay (established model).
        composeRule.onAllNodesWithText("Overdue one").assertCountEquals(1)
        composeRule.onAllNodesWithText("Overdue two").assertCountEquals(1)
    }

    @Test
    fun `carry-over banner Choose in Plan fires onPlanClick`() {
        createTask("Overdue task", at(-1, 14))
        var planClicked = false
        setTodayContent(onPlanClick = { planClicked = true })
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("1 unfinished from yesterday")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("carry_over_choose_in_plan")
            .performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(planClicked)
    }

    @Test
    fun `carry-over banner Dismiss hides it for the day without moving anything`() {
        val overdue = createTask("Overdue task", at(-1, 14))
        setTodayContent()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("1 unfinished from yesterday")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("carry_over_dismiss")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("carry_over_banner")
                .fetchSemanticsNodes().isEmpty()
        }
        // The task was NOT moved — Dismiss only hides the banner.
        val untouched = runBlocking {
            repository.getAllTasksOnce(repository.currentUserId())
                .first { it.id == overdue.id }
        }
        assertEquals(at(-1, 14), untouched.dueDateEpochMillis)
        // The flag lives in the ViewModel, not in composition state:
        // wait for the ViewModel's dismissed flag directly instead of
        // re-setting the content (setContent twice per test is illegal).
        runBlocking { todayViewModel.uiState.first { it.carryOverBannerDismissed } }
        composeRule.onAllNodesWithTag("carry_over_banner").assertCountEquals(0)
    }

    @Test
    fun `Upcoming tab groups by day and lists no-date tasks`() {
        createTask("Today task", at(0, 11))
        createTask("Tomorrow task", at(1, 11))
        createTask("No-date task", TaskRepository.NO_DUE_DATE)
        setTodayContent()
        composeRule.onNodeWithTag("tab_upcoming").performScrollTo().performClick()
        // Design fix 12 (T-6): day headers carry the date.
        val tomorrowLabel = upcomingLabel(1)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(tomorrowLabel)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(tomorrowLabel).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Tomorrow task").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("No date").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("No-date task").performScrollTo().assertIsDisplayed()
        // Rule B: unpicked today-due tasks are ALSO listed in Upcoming
        // under "Today · <date>" — they never vanish from the app.
        // The bare word "Today" now matches only the tab (the group
        // header carries the date), so the count is 1, and the dated
        // header itself must exist.
        composeRule.onAllNodesWithText("Today").assertCountEquals(1)
        composeRule.onNodeWithText(upcomingLabel(0)).performScrollTo().assertIsDisplayed()
        // S7-2a: the weekly review card no longer renders on Today, so
        // even once its due time (11:00) passes, "Today task" cannot
        // repeat here — a bare count is exact. (No scroll-to-row check:
        // Compose 1.7 has no onFirst(), and onNodeWithText throws on
        // two matches.)
        assertEquals(
            1,
            composeRule.onAllNodesWithText("Today task").fetchSemanticsNodes().size
        )
    }

    @Test
    fun `empty days in Upcoming show the empty-day card and Plan ahead opens Plan`() {
        // Tasks on offsets 1..5 only — offset 6 is the single empty day.
        (1..5).forEach { offset ->
            createTask("Day $offset task", at(offset, 11))
        }
        var planClicked = false
        setTodayContent(onPlanClick = { planClicked = true })
        composeRule.onNodeWithTag("tab_upcoming").performScrollTo().performClick()
        // Design fix 12 (T-6): exactly one empty-day card, and the
        // old "Nothing coming up" line is gone. The card sits below
        // the fold — read it from the unmerged tree (S7 nudge lesson).
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(emptyDayText, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText(emptyDayText, useUnmergedTree = true)
            .assertCountEquals(1)
        composeRule.onNodeWithText("Nothing coming up").assertDoesNotExist()
        composeRule.onNodeWithText("Plan ahead").performScrollTo().performClick()
        assertTrue(planClicked)
    }

    @Test
    fun `fully empty week shows an empty-day card for each of the next six days`() {
        setTodayContent()
        composeRule.onNodeWithTag("tab_upcoming").performScrollTo().performClick()
        // Design fix 12 (T-6): offsets 1..6 each render the
        // prototype's empty-day card; "Today" has no group (its work
        // lives on the Today tab) and the old line is gone.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(emptyDayText, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText(emptyDayText, useUnmergedTree = true)
            .assertCountEquals(6)
        composeRule.onAllNodesWithTag("upcoming_empty_day", useUnmergedTree = true)
            .assertCountEquals(6)
        composeRule.onNodeWithText("Nothing coming up").assertDoesNotExist()
    }

    @Test
    fun `nudge card shows when nothing is planned and hides after planning`() {
        setTodayContent()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Plan your day?")
                .fetchSemanticsNodes().isNotEmpty()
        }
        // assertExists, not assertIsDisplayed: S7-2a moved the nudge
        // inside the Today tab after My Day (prototype order), so on
        // Robolectric's short viewport it sits below the fold — it
        // exists, but is not displayed until scrolled to.
        composeRule.onNodeWithText("Plan your day?").assertExists()
        planTask("Planned task", at(0, 9), 60)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Plan your day?")
                .fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun `ring shows 0 percent on an empty day without crashing`() {
        setTodayContent()
        // "0%" is in the hero from the first composition (loading shows
        // 0% too), so it cannot prove the load finished — wait for the
        // empty-day text itself before asserting it is displayed.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Nothing planned for today yet")
                .fetchSemanticsNodes().isNotEmpty()
        }
        // Scoped to the donut itself: the This-week rate statbox also
        // shows "0%" on an empty day, so a bare global "0%" matches
        // two nodes.
        composeRule.onNodeWithTag("progress_ring").assertIsDisplayed()
        assertTrue(nodeText("progress_ring").contains("0%"))
        // Below the fold on Robolectric's short viewport (hero +
        // quick-add + ghost buttons + tabs sit above it) — scroll first;
        // on a real phone it is on first paint.
        composeRule.onNodeWithText("Nothing planned for today yet").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `toggling a task updates the ring`() {
        val first = createTask("First", at(0, 9))
        createTask("Second", at(0, 10))
        setTodayContent()
        // S7-2a — the count lives inside the hero date line now
        // ("Monday, Nov 16 · 0 of 2 done"), so match it as a substring.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("0 of 2 done", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        todayViewModel.toggleTask(first)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("1 of 2 done", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("1 of 2 done", substring = true).performScrollTo().assertIsDisplayed()
    }
}
