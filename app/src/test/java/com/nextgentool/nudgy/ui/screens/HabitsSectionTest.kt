package com.nextgentool.nudgy.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.semantics.SemanticsProperties
import com.nextgentool.nudgy.data.local.entity.HabitEntity
import com.nextgentool.nudgy.data.repository.HabitStreak
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.ui.viewmodel.HabitUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences
import androidx.compose.ui.test.onAllNodesWithText

/**
 * Sprint 4-2 — smoke tests for the Habits section (spec §5).
 *
 * Renders the pure [HabitsSectionContent] with hand-built states (no
 * Hilt, no ViewModel): the empty state, the three streak display
 * states (done today / at risk / broken), and the add / rename /
 * delete callbacks. Compose 1.7 member rules apply: assertExists is
 * a member, never a top-level import.
 *
 * Sprint 7 — the streak is split across two nodes (a chip with the
 * short count + a status line under the name), the intro is the
 * prototype-verbatim line, and the create action is the soft
 * "+ New habit" block button (same habit_add callback).
 *
 * Sprint 7 (Habits data) — the "This week" dots card is wired
 * (HabitStreak.thisWeekCheckInDates + HabitUiState.weekDates /
 * todayDate): dots assert their day state by contentDescription
 * ("Monday, done" / "Wednesday, today" / "Thursday, not done"),
 * and one test pins that the dots follow the real dates, never the
 * streak count.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HabitsSectionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun habit(
        id: String = "habit-1",
        title: String = "Drink water",
        currentStreak: Int = 3,
        longestStreak: Int = 5,
        checkedInToday: Boolean = true,
        thisWeekCheckInDates: Set<String> = emptySet()
    ) = HabitStreak(
        habit = HabitEntity(id = id, userId = "user-1", title = title),
        currentStreak = currentStreak,
        longestStreak = longestStreak,
        checkedInToday = checkedInToday,
        thisWeekCheckInDates = thisWeekCheckInDates
    )

    // Pinned week: Mon 2026-11-16 .. Sun 2026-11-22, today Wed
    // 2026-11-18 (2026-11-16 is a Monday — DayDatesTest).
    private fun pinnedWeek(): List<String> = listOf(
        "2026-11-16", "2026-11-17", "2026-11-18", "2026-11-19",
        "2026-11-20", "2026-11-21", "2026-11-22"
    )
    private val pinnedToday = "2026-11-18"

    private fun setContent(
        state: HabitUiState,
        onNewTitleChange: (String) -> Unit = {},
        onCreateHabit: () -> Unit = {},
        onToggleCheckIn: (HabitStreak) -> Unit = {},
        onStartRename: (HabitStreak) -> Unit = {},
        onEditTitleChange: (String) -> Unit = {},
        onConfirmRename: () -> Unit = {},
        onCancelRename: () -> Unit = {},
        onRequestDelete: (HabitStreak) -> Unit = {},
        onConfirmDelete: () -> Unit = {},
        onCancelDelete: () -> Unit = {}
    ) {
        composeRule.setContent {
            NudgyTheme {
                HabitsSectionContent(
                    state = state,
                    onNewTitleChange = onNewTitleChange,
                    onCreateHabit = onCreateHabit,
                    onToggleCheckIn = onToggleCheckIn,
                    onStartRename = onStartRename,
                    onEditTitleChange = onEditTitleChange,
                    onConfirmRename = onConfirmRename,
                    onCancelRename = onCancelRename,
                    onRequestDelete = onRequestDelete,
                    onConfirmDelete = onConfirmDelete,
                    onCancelDelete = onCancelDelete
                )
            }
        }
    }

    private fun loadedState(
        habits: List<HabitStreak> = emptyList(),
        weekDates: List<String> = emptyList(),
        todayDate: String = ""
    ) = HabitUiState(
        habits = habits,
        isLoading = false,
        weekDates = weekDates,
        todayDate = todayDate
    )

    @Test
    fun `empty state shows the add field and the no-habits text`() {
        setContent(loadedState())

        composeRule.onNodeWithText("Habits").assertIsDisplayed()
        composeRule.onNodeWithText("No habits yet — add your first one above").assertIsDisplayed()
        composeRule.onNodeWithTag("habit_new_title").assertIsDisplayed()
    }

    @Test
    fun `typing a title and tapping add calls back`() {
        // Stateful: the add button is only enabled once the title is
        // non-blank, so the typed text must flow back into the state
        // (a static state would leave the button disabled forever).
        var created = false
        var title by mutableStateOf("")
        composeRule.setContent {
            NudgyTheme {
                HabitsSectionContent(
                    state = loadedState().copy(newTitle = title),
                    onNewTitleChange = { title = it },
                    onCreateHabit = { created = true },
                    onToggleCheckIn = {},
                    onStartRename = {},
                    onEditTitleChange = {},
                    onConfirmRename = {},
                    onCancelRename = {},
                    onRequestDelete = {},
                    onConfirmDelete = {},
                    onCancelDelete = {}
                )
            }
        }

        composeRule.onNodeWithTag("habit_new_title").performTextInput("Read")
        assertEquals("Read", title)
        composeRule.onNodeWithTag("habit_add").performClick()
        assertTrue(created)
    }

    @Test
    fun `section shows the prototype intro and the New habit block button`() {
        setContent(loadedState())

        composeRule.onNodeWithText(
            "Small things, daily. Tick today off — streaks update right away."
        ).assertExists()
        // The button merges its label ("New habit") into one node
        // with its tag; the field placeholder is the same string, so
        // assert the label on the tagged node instead of by text.
        val buttonNode = composeRule.onNodeWithTag("habit_add").fetchSemanticsNode()
        val labels = buttonNode.config[SemanticsProperties.Text]
        assertTrue(labels.any { it.text == "New habit" })
    }

    @Test
    fun `a habit checked in today shows its streak chip and done today`() {
        setContent(loadedState(listOf(habit())))

        composeRule.onNodeWithText("Drink water").assertIsDisplayed()
        composeRule.onNodeWithTag("habit_streak_habit-1").assertIsDisplayed()
        composeRule.onNodeWithText("3 day streak").assertExists()
        composeRule.onNodeWithText("done today · Best 5").assertExists()
    }

    @Test
    fun `a habit not checked in yet shows at risk, never zero`() {
        setContent(
            loadedState(
                listOf(habit(currentStreak = 2, longestStreak = 5, checkedInToday = false))
            )
        )

        composeRule.onNodeWithText("2 day streak").assertExists()
        composeRule.onNodeWithText("not done today yet · Best 5").assertExists()
        composeRule.onNodeWithText("No current streak").assertDoesNotExist()
    }

    @Test
    fun `a broken streak shows no current streak but keeps the best`() {
        setContent(
            loadedState(
                listOf(habit(currentStreak = 0, longestStreak = 4, checkedInToday = false))
            )
        )

        composeRule.onNodeWithText("No streak").assertExists()
        composeRule.onNodeWithText("No current streak · Best 4").assertExists()
    }

    @Test
    fun `a fresh habit shows the No streak chip and no current streak`() {
        setContent(
            loadedState(
                listOf(habit(currentStreak = 0, longestStreak = 0, checkedInToday = false))
            )
        )

        composeRule.onNodeWithTag("habit_streak_habit-1").assertExists()
        composeRule.onNodeWithText("No streak").assertExists()
        composeRule.onNodeWithText("No current streak").assertExists()
    }

    @Test
    fun `tapping the checkbox calls back with the habit`() {
        var toggled: HabitStreak? = null
        setContent(loadedState(listOf(habit())), onToggleCheckIn = { toggled = it })

        composeRule.onNodeWithTag("habit_checkin_habit-1").performClick()
        assertEquals("habit-1", toggled?.habit?.id)
    }

    @Test
    fun `rename opens the edit field and saving calls back`() {
        // Stateful edit title, and the field is cleared before typing:
        // performTextInput inserts at the cursor (start of the field
        // after focus), so appending to the existing title would
        // produce " moreDrink water" instead of the new title.
        var saved = false
        var editTitle by mutableStateOf("Drink water")
        composeRule.setContent {
            NudgyTheme {
                HabitsSectionContent(
                    state = loadedState(listOf(habit())).copy(
                        editingHabitId = "habit-1",
                        editTitle = editTitle
                    ),
                    onNewTitleChange = {},
                    onCreateHabit = {},
                    onToggleCheckIn = {},
                    onStartRename = {},
                    onEditTitleChange = { editTitle = it },
                    onConfirmRename = { saved = true },
                    onCancelRename = {},
                    onRequestDelete = {},
                    onConfirmDelete = {},
                    onCancelDelete = {}
                )
            }
        }

        composeRule.onNodeWithTag("habit_edit_field_habit-1").assertIsDisplayed()
        composeRule.onNodeWithTag("habit_edit_field_habit-1").performTextClearance()
        composeRule.onNodeWithTag("habit_edit_field_habit-1").performTextInput("Read daily")
        assertEquals("Read daily", editTitle)
        composeRule.onNodeWithTag("habit_edit_save_habit-1").performClick()
        assertTrue(saved)
    }

    @Test
    fun `tapping rename calls back with the habit`() {
        var renamed: HabitStreak? = null
        setContent(loadedState(listOf(habit())), onStartRename = { renamed = it })

        composeRule.onNodeWithTag("habit_rename_habit-1").performClick()
        assertEquals("habit-1", renamed?.habit?.id)
    }

    @Test
    fun `delete asks for confirmation before calling back`() {
        var requested: HabitStreak? = null
        var confirmed = false
        val state = loadedState(listOf(habit())).copy(confirmingDeleteHabitId = "habit-1")
        setContent(
            state,
            onRequestDelete = { requested = it },
            onConfirmDelete = { confirmed = true }
        )

        composeRule.onNodeWithText("Delete this habit? Its check-ins go too.").assertIsDisplayed()
        composeRule.onNodeWithTag("habit_delete_confirm_habit-1").performClick()
        assertTrue(confirmed)
        assertEquals(null, requested)
    }

    @Test
    fun `tapping delete calls back with the habit`() {
        var requested: HabitStreak? = null
        setContent(loadedState(listOf(habit())), onRequestDelete = { requested = it })

        composeRule.onNodeWithTag("habit_delete_habit-1").performClick()
        assertEquals("habit-1", requested?.habit?.id)
    }

    // ------------------------------------------------- Sprint 7 (Habits data)

    @Test
    fun `week card shows done, today and future dots`() {
        // Mon + Tue checked in, today is Wed (not done yet), Thu–Sun
        // are future days. Note: the habit name appears twice now
        // (habit row + week row), so pin nodes by tag, never by text.
        setContent(
            loadedState(
                habits = listOf(
                    habit(
                        checkedInToday = false,
                        thisWeekCheckInDates = setOf("2026-11-16", "2026-11-17")
                    )
                ),
                weekDates = pinnedWeek(),
                todayDate = pinnedToday
            )
        )

        composeRule.onNodeWithTag("habit_week_card").assertExists()
        composeRule.onNodeWithTag("habit_week_row_habit-1").assertExists()
        composeRule.onNodeWithText("This week").assertExists()
        composeRule.onNodeWithContentDescription("Monday, done").assertExists()
        composeRule.onNodeWithContentDescription("Tuesday, done").assertExists()
        composeRule.onNodeWithContentDescription("Wednesday, today").assertExists()
        composeRule.onNodeWithContentDescription("Thursday, not done").assertExists()
        composeRule.onNodeWithContentDescription("Friday, not done").assertExists()
        composeRule.onNodeWithContentDescription("Saturday, not done").assertExists()
        composeRule.onNodeWithContentDescription("Sunday, not done").assertExists()
        composeRule.onNodeWithContentDescription("Monday, done, today").assertDoesNotExist()
    }

    @Test
    fun `week card is hidden when there are no habits`() {
        setContent(loadedState(weekDates = pinnedWeek(), todayDate = pinnedToday))

        composeRule.onNodeWithTag("habit_week_card").assertDoesNotExist()
    }

    @Test
    fun `dots follow the real dates, never the streak count`() {
        // Deliberately inconsistent on purpose: the streak count is
        // 3 but only Monday is checked in this week — if the dots
        // were derived from the count, three dots would light up.
        setContent(
            loadedState(
                habits = listOf(
                    habit(
                        currentStreak = 3,
                        longestStreak = 5,
                        checkedInToday = false,
                        thisWeekCheckInDates = setOf("2026-11-16")
                    )
                ),
                weekDates = pinnedWeek(),
                todayDate = pinnedToday
            )
        )

        // The chip still shows the count (3 day streak) — only the
        // dots must follow the dates.
        composeRule.onNodeWithText("3 day streak").assertExists()
        composeRule.onNodeWithContentDescription("Monday, done").assertExists()
        composeRule.onNodeWithContentDescription("Tuesday, done").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Wednesday, done").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Wednesday, today").assertExists()
    }

    @Test
    fun `each habit row is wrapped in its own card`() {
        // Design fix 23 (HB-5) — lock in the per-row card wrapper:
        // every rendered row has its own habit_row_card_* surface.
        // assertExists (never assertIsDisplayed): rows can sit
        // below the fold of the section's scroll.
        setContent(
            loadedState(
                habits = listOf(
                    habit(id = "habit-1", title = "Drink water"),
                    habit(id = "habit-2", title = "Read", currentStreak = 2)
                )
            )
        )

        composeRule.onNodeWithTag("habit_row_card_habit-1").assertExists()
        composeRule.onNodeWithTag("habit_row_card_habit-2").assertExists()
    }

    @Test
    fun `Bengali locale renders the Habits title and new-habit action in Bengali`() {
        // i18n PR-1 §6.2 test 2.
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides bnContext) {
                NudgyTheme {
                    HabitsSectionContent(
                        state = loadedState(),
                        onNewTitleChange = {},
                        onCreateHabit = {},
                        onToggleCheckIn = {},
                        onStartRename = {},
                        onEditTitleChange = {},
                        onConfirmRename = {},
                        onCancelRename = {},
                        onRequestDelete = {},
                        onConfirmDelete = {},
                        onCancelDelete = {}
                    )
                }
            }
        }
        composeRule.onNodeWithText("অভ্যাস").assertIsDisplayed()
        // "নতুন অভ্যাস" is both the field placeholder and the button.
        assertTrue(
            composeRule.onAllNodesWithText("নতুন অভ্যাস")
                .fetchSemanticsNodes().isNotEmpty()
        )
    }
}
