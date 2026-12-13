package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.usecase.AddSubtaskUseCase
import com.nextgentool.nudgy.domain.usecase.CreateTaskUseCase
import com.nextgentool.nudgy.domain.usecase.DeleteTaskUseCase
import com.nextgentool.nudgy.domain.usecase.SaveViewUseCase
import com.nextgentool.nudgy.domain.usecase.ToggleTaskCompletionUseCase
import com.nextgentool.nudgy.domain.usecase.UpdateTaskUseCase
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences
import com.nextgentool.nudgy.ui.components.RecurrenceSection
import com.nextgentool.nudgy.ui.components.ReminderSection
import com.nextgentool.nudgy.ui.viewmodel.TasksViewModel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * i18n follow-up PR-4 (Tasks + task-detail components) — the Tasks
 * screen and the task detail sheet re-render in Bengali when the
 * locale context is Bengali (the CalendarScreenI18nTest pattern:
 * [AppLocale.wrap] + bnContext via LocalContext). Expected strings
 * come from bnContext.getString, never hardcoded. Dialog-free by
 * design: opening an AlertDialog under the Bengali wrapped context
 * never lets Compose go idle (PR-3 lesson), so the save-view
 * dialog's Bengali strings are covered by I18nCoverageTest instead.
 * The detail sheet itself is a ModalBottomSheet — its Dialog window
 * does not inherit the test's LocalContext override (production is
 * unaffected: AppLocale wraps the activity context), so the
 * task-detail area is rendered through its reminder/recurrence
 * sections directly and the sheet's own strings are covered by
 * I18nCoverageTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h1600dp")
class TasksI18nTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: NudgyDatabase
    private lateinit var repository: TaskRepository
    private lateinit var viewModel: TasksViewModel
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
        // Same order as TasksScreenSmokeTest: cancel the ViewModel
        // scopes and drain in-flight Room IO before closing the DB.
        viewModelStore.clear()
        Thread.sleep(500)
        db.close()
    }

    // TasksScreen registers an activity-result launcher (file pick);
    // overriding LocalContext breaks the implicit registry-owner
    // lookup, so supply a no-op owner (the ChatScreenI18nTest
    // pattern). The launcher is never launched in these tests.
    private val noOpRegistryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry =
            object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    // Never launched in these tests.
                }
            }
    }

    private fun bnContext(): Context {
        val context: Context = ApplicationProvider.getApplicationContext()
        return AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
    }

    @Test
    fun `tasks screen renders Bengali strings in the Bengali locale`() {
        val bn = bnContext()
        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides bn,
                LocalActivityResultRegistryOwner provides noOpRegistryOwner
            ) {
                TasksScreen(viewModel = viewModel)
            }
        }
        // The list has loaded once the search field is up.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(bn.getString(R.string.tasks_search_hint))
                .fetchSemanticsNodes().isNotEmpty()
        }
        // Backbar + Templates soft button.
        composeRule.onNodeWithText(bn.getString(R.string.today_all_tasks)).assertIsDisplayed()
        composeRule.onNodeWithText(bn.getString(R.string.templates_title)).assertExists()
        // Saved-views row + List | Board seg.
        composeRule.onNodeWithText(bn.getString(R.string.tasks_save_view)).assertExists()
        composeRule.onNodeWithText(bn.getString(R.string.today_view_list)).assertExists()
        composeRule.onNodeWithText(bn.getString(R.string.today_view_board)).assertExists()
        // Empty state (no tasks seeded, no filter).
        composeRule.onNodeWithText(bn.getString(R.string.tasks_no_tasks_yet)).assertExists()
    }

    @Test
    fun `task detail reminder and recurrence sections render Bengali strings`() {
        val bn = bnContext()
        val due = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 15)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        // Reminder set 2h before due, so the timing chips, the
        // repeat-reminder row and its chips all compose.
        val task = TaskEntity(
            userId = "test-user-1",
            title = "Submit report",
            dueDateEpochMillis = due,
            priority = Priority.MEDIUM,
            reminderSet = true,
            reminderEpochMillis = due - 2 * 60 * 60 * 1000L
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides bn) {
                androidx.compose.foundation.layout.Column {
                    ReminderSection(
                        task = task,
                        exactAlarmsAllowed = true,
                        enabled = true,
                        onUpdateTask = {}
                    )
                    RecurrenceSection(
                        task = task,
                        enabled = true,
                        onUpdateTask = {}
                    )
                }
            }
        }
        // Reminder header + the "%1$s before" chip composed from the
        // hour-words plural (expected text built from bn resources —
        // %d renders Bengali digits in the bn locale).
        composeRule.onNodeWithText(bn.getString(R.string.common_reminder)).assertExists()
        composeRule.onNodeWithText(
            bn.getString(
                R.string.task_detail_reminder_before,
                bn.resources.getQuantityString(R.plurals.duration_hours_words, 2, 2)
            )
        ).assertExists()
        // Repeat-reminder row + an "Every %1$s" chip.
        composeRule.onNodeWithText(bn.getString(R.string.task_detail_repeat_reminder)).assertExists()
        composeRule.onNodeWithText(
            bn.getString(
                R.string.task_detail_reminder_every,
                bn.resources.getQuantityString(R.plurals.duration_minutes, 15, 15)
            )
        ).assertExists()
        // Recurrence kv label + repeat-type chips.
        composeRule.onNodeWithText(bn.getString(R.string.task_detail_repeat)).assertExists()
        composeRule.onNodeWithText(bn.getString(R.string.task_detail_repeat_once)).assertExists()
        composeRule.onNodeWithText(bn.getString(R.string.task_detail_repeat_daily_chip)).assertExists()
    }
}
