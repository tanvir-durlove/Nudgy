package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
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
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences
import com.nextgentool.nudgy.ui.viewmodel.TasksViewModel
import com.nextgentool.nudgy.ui.viewmodel.TodayViewModel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * i18n follow-up PR-1 (Today) — the Today screen re-renders in
 * Bengali when the locale context is Bengali (the SettingsRowsTest
 * pattern: [AppLocale.wrap] + bnContext via LocalContext). The
 * setup mirrors [TodayScreenUiFixTest]: real in-memory Room
 * repository, manually-constructed ViewModels, no Hilt.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TodayScreenI18nTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: NudgyDatabase
    private lateinit var repository: TaskRepository
    private lateinit var tasksViewModel: TasksViewModel
    private lateinit var todayViewModel: TodayViewModel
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
        // Same order as TodayScreenUiFixTest: cancel the ViewModel
        // scopes first, drain in-flight Room IO, then close the DB.
        viewModelStore.clear()
        Thread.sleep(500)
        db.close()
    }

    @Test
    fun `today screen renders Bengali strings in the Bengali locale`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(
            context,
            SettingsPreferences.LANGUAGE_BENGALI
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides bnContext) {
                TodayScreen(
                    onPlanClick = {},
                    tasksViewModel = tasksViewModel,
                    todayViewModel = todayViewModel
                )
            }
        }
        // Wait for the first Flow emission (quick-add field appears,
        // Bengali placeholder in this locale).
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("আজকের জন্য একটি টাস্ক যোগ করো…")
                .fetchSemanticsNodes().isNotEmpty()
        }
        // Hero card (above the fold).
        composeRule.onNodeWithText("আজকের দিনটাকে কাজে লাগাও।").assertIsDisplayed()
        // D5: one screen name everywhere — matches plan_title bn.
        composeRule.onNodeWithText("আমার দিন সাজাও").assertIsDisplayed()
        composeRule.onNodeWithText("দ্রুত যোগ — আজকের জন্য").assertIsDisplayed()
        // Simplification S2: no Upcoming segment — its Bengali
        // label renders nowhere on Today.
        composeRule.onNodeWithText("আগামী ৭ দিন").assertDoesNotExist()
        // Ghost button under the quick-add (All tasks only, S3).
        composeRule.onNodeWithText("সব টাস্ক").performScrollTo().assertIsDisplayed()
    }
}
