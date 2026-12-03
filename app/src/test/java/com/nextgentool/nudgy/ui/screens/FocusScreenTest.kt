package com.nextgentool.nudgy.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.FocusSessionKind
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.ui.viewmodel.FocusUiState
import com.nextgentool.nudgy.ui.viewmodel.PomodoroPhase
import com.nextgentool.nudgy.ui.viewmodel.RecentFocusSession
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
import com.nextgentool.nudgy.R

/**
 * Sprint 4-1 — smoke tests for the Focus timer screen (spec §4).
 *
 * Renders the pure [FocusScreenContent] with hand-built states (no
 * Hilt, no ViewModel): every phase shows its countdown, its
 * controls, and its stats line, and the buttons call back. Compose
 * 1.7 member rules apply: assertExists is a member, never a
 * top-level import.
 *
 * Sprint 7 — the timer card (pill, 64sp timerface, "Focusing on:"
 * line, centered buttons) and the "Focus statistics" statbox are
 * asserted here.
 *
 * Sprint 7 (Focus data) — the week / % / streak statboxes and the
 * Recent sessions card are wired now (see FocusScreen.kt KDoc), so
 * they are asserted here too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FocusScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun setContent(
        state: FocusUiState,
        onStartFocus: () -> Unit = {},
        onStartBreak: () -> Unit = {},
        onPause: () -> Unit = {},
        onResume: () -> Unit = {},
        onCancel: () -> Unit = {},
        onSelectTask: (String?) -> Unit = {},
        onDismissFinished: () -> Unit = {}
    ) {
        composeRule.setContent {
            NudgyTheme {
                FocusScreenContent(
                    state = state,
                    onBackClick = {},
                    onStartFocus = onStartFocus,
                    onStartBreak = onStartBreak,
                    onPause = onPause,
                    onResume = onResume,
                    onCancel = onCancel,
                    onSelectTask = onSelectTask,
                    onDismissFinished = onDismissFinished
                )
            }
        }
    }

    private fun idleState(tasks: List<TaskEntity> = emptyList()) = FocusUiState(
        phase = PomodoroPhase.IDLE,
        kind = FocusSessionKind.FOCUS,
        remainingMillis = 25 * 60_000L,
        totalMillis = 25 * 60_000L,
        todaysFocusMinutes = 50,
        completedFocusToday = 2,
        nextBreakMinutes = 5,
        availableTasks = tasks
    )

    @Test
    fun `idle screen shows the countdown, start button, picker and today's minutes`() {
        val task = TaskEntity(
            id = "task-1", userId = "user-1", title = "Call mom",
            dueDateEpochMillis = 0L
        )
        setContent(idleState(listOf(task)))

        composeRule.onNodeWithText("25:00").assertIsDisplayed()
        composeRule.onNodeWithTag("focus_start").assertIsDisplayed()
        // Design fix 22 (F-1) — lock in the literal button label and
        // that no "Finish" button exists; (F-3) the progress bar stays.
        composeRule.onNodeWithText("Start focus (25 min)").assertIsDisplayed()
        composeRule.onNodeWithText("Finish").assertDoesNotExist()
        composeRule.onNodeWithTag("focus_progress").assertExists()
        composeRule.onNodeWithText("Focus statistics").assertExists()
        composeRule.onNodeWithTag("focus_today_minutes").assertExists()
        composeRule.onNodeWithText("50 min").assertExists()
        composeRule.onNodeWithText("Focused today · 2 sessions").assertExists()
        composeRule.onNodeWithText("Focus on").assertExists()
        composeRule.onNodeWithText("No task (standalone)").assertExists()
        composeRule.onNodeWithText("Call mom").assertExists()
    }

    @Test
    fun `timer card shows the pomodoro pill and the focusing line for the selected task`() {
        val task = TaskEntity(
            id = "task-1", userId = "user-1", title = "Call mom",
            dueDateEpochMillis = 0L
        )
        setContent(
            idleState(listOf(task)).copy(
                selectedTaskId = "task-1",
                selectedTaskTitle = "Call mom"
            )
        )

        composeRule.onNodeWithText("Pomodoro · 25 minutes").assertExists()
        composeRule.onNodeWithText("25:00").assertIsDisplayed()
        composeRule.onNodeWithText("Focusing on: Call mom").assertExists()
    }

    @Test
    fun `break state shows the break pill`() {
        setContent(
            idleState().copy(
                kind = FocusSessionKind.BREAK,
                remainingMillis = 5 * 60_000L,
                totalMillis = 5 * 60_000L
            )
        )

        composeRule.onNodeWithText("Break · 5 minutes").assertExists()
        composeRule.onNodeWithText("05:00").assertIsDisplayed()
    }

    @Test
    fun `start button calls back`() {
        var started = false
        setContent(idleState(), onStartFocus = { started = true })

        composeRule.onNodeWithTag("focus_start").performClick()
        assertTrue(started)
    }

    @Test
    fun `picking a task calls back with its id`() {
        val task = TaskEntity(
            id = "task-1", userId = "user-1", title = "Call mom",
            dueDateEpochMillis = 0L
        )
        var picked: String? = "unset"
        setContent(idleState(listOf(task)), onSelectTask = { picked = it })

        // Sprint 7 — the timer card pushes the picker below the fold
        // in the test viewport, so a coordinate click misses; the
        // semantics action clicks the row wherever it is.
        composeRule.onNodeWithTag("focus_task_task-1")
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals("task-1", picked)
    }

    @Test
    fun `running screen shows pause and cancel, not start`() {
        setContent(
            idleState().copy(
                phase = PomodoroPhase.RUNNING,
                kind = FocusSessionKind.FOCUS,
                remainingMillis = 24 * 60_000L + 30_000L,
                sessionId = "session-1",
                selectedTaskTitle = "Call mom"
            )
        )

        composeRule.onNodeWithText("24:30").assertIsDisplayed()
        composeRule.onNodeWithText("Focusing on: Call mom").assertExists()
        composeRule.onNodeWithTag("focus_pause").assertIsDisplayed()
        composeRule.onNodeWithTag("focus_cancel").assertIsDisplayed()
        // Design fix 22 (F-1) — lock in the literal labels and that no
        // "Finish" button exists while running.
        composeRule.onNodeWithText("Pause").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel session").assertIsDisplayed()
        composeRule.onNodeWithText("Finish").assertDoesNotExist()
        composeRule.onNodeWithTag("focus_start").assertDoesNotExist()
    }

    @Test
    fun `pause button calls back`() {
        var paused = false
        setContent(
            idleState().copy(
                phase = PomodoroPhase.RUNNING,
                sessionId = "session-1"
            ),
            onPause = { paused = true }
        )

        composeRule.onNodeWithTag("focus_pause").performClick()
        assertTrue(paused)
    }

    @Test
    fun `paused screen shows resume and cancel`() {
        setContent(
            idleState().copy(
                phase = PomodoroPhase.PAUSED,
                kind = FocusSessionKind.FOCUS,
                remainingMillis = 20 * 60_000L,
                sessionId = "session-1"
            )
        )

        composeRule.onNodeWithText("20:00").assertIsDisplayed()
        composeRule.onNodeWithTag("focus_resume").assertIsDisplayed()
        composeRule.onNodeWithTag("focus_cancel").assertIsDisplayed()
        composeRule.onNodeWithTag("focus_pause").assertDoesNotExist()
    }

    @Test
    fun `finished focus offers the break and start focus instead`() {
        var breakStarted = false
        setContent(
            idleState().copy(
                justFinishedKind = FocusSessionKind.FOCUS,
                nextBreakMinutes = 5
            ),
            onStartBreak = { breakStarted = true }
        )

        composeRule.onNodeWithText("Focus complete — nice work!").assertIsDisplayed()
        composeRule.onNodeWithTag("focus_start_break").assertIsDisplayed()
        composeRule.onNodeWithTag("focus_start_break").performClick()
        assertTrue(breakStarted)
    }

    @Test
    fun `fourth finished focus offers the long break`() {
        setContent(
            idleState().copy(
                justFinishedKind = FocusSessionKind.FOCUS,
                completedFocusToday = 4,
                nextBreakMinutes = 15
            )
        )

        composeRule.onNodeWithText("Start break (15 min)").assertIsDisplayed()
    }

    @Test
    fun `finished break offers focus again`() {
        setContent(
            idleState().copy(justFinishedKind = FocusSessionKind.BREAK)
        )

        composeRule.onNodeWithText("Break over — ready to focus?").assertIsDisplayed()
        composeRule.onNodeWithTag("focus_start").assertIsDisplayed()
        composeRule.onNodeWithTag("focus_start_break").assertDoesNotExist()
    }

    // ------------------------------------------------- Sprint 7 (Focus data)

    @Test
    fun `statistics grid shows the week, completion and streak statboxes`() {
        setContent(
            idleState().copy(
                weekFocusMinutes = 380,
                weekCompletionPercent = 92,
                focusStreakDays = 4
            )
        )

        composeRule.onNodeWithTag("focus_week_statbox").assertExists()
        composeRule.onNodeWithText("6h 20m").assertExists()
        composeRule.onNodeWithText("Focused this week").assertExists()
        composeRule.onNodeWithTag("focus_completion_statbox").assertExists()
        composeRule.onNodeWithText("92%").assertExists()
        composeRule.onNodeWithText("Sessions completed").assertExists()
        composeRule.onNodeWithTag("focus_streak_statbox").assertExists()
        composeRule.onNodeWithText("4 days").assertExists()
        composeRule.onNodeWithText("Focus streak").assertExists()
    }

    @Test
    fun `recent sessions card shows the newest rows`() {
        setContent(
            idleState().copy(
                recentSessions = listOf(
                    RecentFocusSession("Today", "Submit assignment", 25, true),
                    RecentFocusSession("Today", "Reply to client emails", 25, true),
                    RecentFocusSession("Yesterday", "Focus study session", 18, false)
                )
            )
        )

        composeRule.onNodeWithTag("focus_recent_sessions").assertExists()
        composeRule.onNodeWithText("Recent sessions").assertExists()
        composeRule.onNodeWithText("Today · Submit assignment").assertExists()
        composeRule.onNodeWithText("Today · Reply to client emails").assertExists()
        // "25 min · Done" appears on TWO rows, so pin the count.
        assertEquals(
            2,
            composeRule.onAllNodesWithText("25 min · Done").fetchSemanticsNodes().size
        )
        composeRule.onNodeWithText("Yesterday · Focus study session").assertExists()
        composeRule.onNodeWithText("18 min · Stopped early").assertExists()
    }

    @Test
    fun `empty week shows a dash for completion and no recent card`() {
        setContent(idleState())

        composeRule.onNodeWithText("–").assertExists()
        composeRule.onNodeWithTag("focus_recent_sessions").assertDoesNotExist()
    }

    @Test
    fun `Bengali locale renders the Focus title and start button in Bengali`() {
        // i18n PR-1 §6.2 test 1: the screen reads its labels from
        // string resources through the Bengali locale context.
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides bnContext) {
                NudgyTheme {
                    FocusScreenContent(
                        state = idleState(),
                        onBackClick = {},
                        onStartFocus = {},
                        onStartBreak = {},
                        onPause = {},
                        onResume = {},
                        onCancel = {},
                        onSelectTask = {},
                        onDismissFinished = {}
                    )
                }
            }
        }
        composeRule.onNodeWithText("ফোকাস").assertIsDisplayed()
        // Same formatter as the screen: never hardcode Bengali digits.
        val expectedStart = bnContext.getString(R.string.focus_start, 25)
        composeRule.onNodeWithText(expectedStart).assertExists()
    }
}
