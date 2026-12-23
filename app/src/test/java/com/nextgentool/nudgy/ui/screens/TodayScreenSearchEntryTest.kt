package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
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
import com.nextgentool.nudgy.ui.components.NudgyTopBar
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.ui.viewmodel.TasksViewModel
import com.nextgentool.nudgy.ui.viewmodel.TodayViewModel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Step 2d — the global search entry point (S6-4, Q5), moved in
 * design fix 1 (spec §4) from the Today hero card's action row to the
 * prototype's persistent top bar (index.html:371-378). The entry
 * point is the top bar's search icon now; the hero has no magnifier.
 *
 * Renders the top bar directly for the entry-point tests, and Today
 * with MANUALLY-constructed ViewModels (real in-memory Room
 * repository, no Hilt — the TodayScreenS12Test pattern) for the hero
 * regression test.
 *
 * What this test proves, and what it does NOT: tapping the top bar's
 * search icon fires the onSearchClick callback the NavHost wires to
 * NudgyRoute.Search, and the hero card's existing actions ("Plan my
 * day", "Focus") still render with no magnifier left in the hero. It
 * does NOT render the real NudgyNavHost — the NavHost calls
 * hiltViewModel() and there is no Hilt test infra in this repo — so
 * the one-line NavHost wiring (plain navigate, same as the sibling
 * Plan/Focus/WeeklyReview entries in the same destination) is
 * verified by reading + CI compile, not by this test.
 *
 * Harness rules, all proven in this repo — do NOT "fix" them:
 * - NO performScrollTo(): it hangs the test worker on this harness
 *   (OnboardingScreenTest KDoc, runs 851/852). The search icon sits
 *   in the top bar, so no scrolling is needed.
 * - assertExists (not assertIsDisplayed): the safe choice on this
 *   harness for anything that can sit below the fold.
 * - The search icon's testTag lives ON the IconButton itself — a
 *   testTag inside a clickable is invisible in the merged tree.
 * - Text is read the PlanScreenTest way: fetchSemanticsNode() is a
 *   rule MEMBER (not a top-level import) and the text is matched by
 *   containment on SemanticsProperties.Text.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TodayScreenSearchEntryTest {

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

    private fun setTopBarContent(onSearchClick: () -> Unit) {
        composeRule.setContent {
            NudgyTheme {
                NudgyTopBar(isOnline = true, onSearchClick = onSearchClick)
            }
        }
        composeRule.waitForIdle()
    }

    private fun setTodayContent() {
        composeRule.setContent {
            TodayScreen(
                onPlanClick = {},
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

    @Test
    fun `tapping the top bar search icon fires onSearchClick`() {
        var searchClicked = false
        setTopBarContent(onSearchClick = { searchClicked = true })

        // The entry point itself (testTag ON the IconButton).
        composeRule.onNodeWithTag("search_button").assertExists()

        composeRule.onNodeWithTag("search_button").performClick()
        assertTrue("tapping the search icon should fire onSearchClick", searchClicked)
    }

    @Test
    fun `top bar search icon carries the Search content description`() {
        setTopBarContent(onSearchClick = {})

        val node = composeRule.onNodeWithTag("search_button").fetchSemanticsNode()
        val descriptions = node.config[SemanticsProperties.ContentDescription].toString()
        assertTrue(
            "search icon should describe itself as Search, was: $descriptions",
            descriptions.contains("Search")
        )
    }

    @Test
    fun `hero keeps Plan my day with no Focus button and no magnifier left`() {
        setTodayContent()

        // The hero's Plan action stays; the Focus button is gone
        // (simplification S3 — the More tile is Focus' only entry)…
        composeRule.onNodeWithText("Plan my day").assertExists()
        composeRule.onNodeWithText("Focus").assertDoesNotExist()
        composeRule.onNodeWithTag("focus_button").assertDoesNotExist()
        // …and the magnifier is gone from the hero (design fix 1,
        // spec §4 — it lives in the top bar now).
        composeRule.onNodeWithTag("search_button").assertDoesNotExist()
    }
}
