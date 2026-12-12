package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.nextgentool.nudgy.data.local.entity.HabitEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.repository.HabitStreak
import com.nextgentool.nudgy.domain.model.TaskTemplate
import com.nextgentool.nudgy.domain.model.TemplateDraft
import com.nextgentool.nudgy.domain.usecase.WeeklyReview
import com.nextgentool.nudgy.domain.usecase.WeeklyReviewStats
import com.nextgentool.nudgy.ui.theme.NudgyBackground
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.ui.viewmodel.FocusUiState
import com.nextgentool.nudgy.ui.viewmodel.HabitUiState
import com.nextgentool.nudgy.ui.viewmodel.PlanRow
import com.nextgentool.nudgy.ui.viewmodel.RecentFocusSession
import org.junit.Rule
import org.junit.Test

/**
 * Design Batch 8b productivity specimens (brief §9): the real
 * Focus screen (timer face, statboxes with unit suffix, recent
 * kv rows), the real Stats screen (statboxes, bar chart,
 * streaks kv), the Habits section (rows + week dots with the
 * outside today ring), and a Plan picked row + Template card.
 * Fixed seeds only, no today-dependence.
 */
class DesignBatch8bSnapshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    @Test
    fun focusSpecimen_timerStatsRecent() {
        paparazzi.snapshot {
            NudgyTheme {
                FocusScreenContent(
                    state = FocusUiState(
                        selectedTaskTitle = "Submit assignment",
                        todaysFocusMinutes = 75,
                        completedFocusToday = 3,
                        weekFocusMinutes = 380,
                        weekCompletionPercent = 92,
                        focusStreakDays = 4,
                        recentSessions = listOf(
                            RecentFocusSession("Today", "Submit assignment", 25, true),
                            RecentFocusSession("Today", "Reply to client emails", 25, true),
                            RecentFocusSession("Yesterday", "Focus study session", 18, false)
                        )
                    ),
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

    @Test
    fun statsSpecimen_statboxesBarsStreaks() {
        // Monday 2024-01-01 00:00 UTC; counts Mon..Sun 4/3/5/2/4/0/0.
        val weekStart = 1_704_067_200_000L
        val counts = listOf(4, 3, 5, 2, 4, 0, 0)
        val finished = counts.flatMapIndexed { day, count ->
            (0 until count).map { i ->
                TaskEntity(
                    id = "t-$day-$i",
                    userId = "u1",
                    title = "Finished $day-$i",
                    isCompleted = true,
                    completedAtEpochMillis =
                        weekStart + day * 86_400_000L + 3_600_000L
                )
            }
        }
        paparazzi.snapshot {
            NudgyTheme {
                StatsScreenContent(
                    review = WeeklyReview(
                        finished = finished,
                        missed = listOf(
                            TaskEntity(id = "m1", userId = "u1", title = "Book train ticket"),
                            TaskEntity(id = "m2", userId = "u1", title = "Call bank"),
                            TaskEntity(id = "m3", userId = "u1", title = "Gym")
                        ),
                        slipped = emptyList(),
                        weekStartMillis = weekStart,
                        weekEndMillis = weekStart + 7 * 86_400_000L,
                        weekLabel = "Mon Jan 1 – Sun Jan 7"
                    ),
                    stats = WeeklyReviewStats(
                        focusMinutesThisWeek = 380,
                        bestCurrentStreak = 12,
                        bestLongestStreak = 12,
                        habits = listOf(
                            HabitStreak(
                                habit = HabitEntity(
                                    id = "h1", userId = "u1", title = "Read 20 minutes"
                                ),
                                currentStreak = 12,
                                longestStreak = 12,
                                checkedInToday = true
                            ),
                            HabitStreak(
                                habit = HabitEntity(
                                    id = "h2", userId = "u1", title = "Morning walk"
                                ),
                                currentStreak = 8,
                                longestStreak = 8,
                                checkedInToday = true
                            )
                        ),
                        planningStreak = 6
                    ),
                    onBackClick = {}
                )
            }
        }
    }

    @Test
    fun habitsSpecimen_rowsWeekDots() {
        val week = (16..22).map { "2026-11-$it" }
        paparazzi.snapshot {
            NudgyTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NudgyBackground)
                        .padding(18.dp)
                ) {
                    HabitsSectionContent(
                        state = HabitUiState(
                            habits = listOf(
                                HabitStreak(
                                    habit = HabitEntity(
                                        id = "h1", userId = "u1", title = "Read 20 minutes"
                                    ),
                                    currentStreak = 12,
                                    longestStreak = 12,
                                    checkedInToday = false,
                                    thisWeekCheckInDates = week.take(5).toSet()
                                ),
                                HabitStreak(
                                    habit = HabitEntity(
                                        id = "h2", userId = "u1", title = "Morning walk"
                                    ),
                                    currentStreak = 8,
                                    longestStreak = 8,
                                    checkedInToday = true,
                                    thisWeekCheckInDates = week.toSet()
                                )
                            ),
                            isLoading = false,
                            weekDates = week,
                            todayDate = "2026-11-22"
                        ),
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
    }

    @Test
    fun planTemplateSpecimen_rowAndCard() {
        paparazzi.snapshot {
            NudgyTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NudgyBackground)
                        .padding(18.dp)
                ) {
                    Column {
                        PlanPickedRow(
                            row = PlanRow(
                                task = TaskEntity(
                                    id = "p1",
                                    userId = "u1",
                                    title = "Submit assignment",
                                    priority = Priority.HIGH,
                                    estimatedMinutes = 90
                                ),
                                isCarryOver = true
                            ),
                            startMillis = 1_704_067_200_000L + 9 * 3_600_000L,
                            canMoveUp = true,
                            canMoveDown = true,
                            onMoveUp = {},
                            onMoveDown = {},
                            onUnpick = {}
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        TemplateCard(
                            template = TaskTemplate(
                                id = "builtin-daily-routine",
                                name = "দৈনিক রুটিন",
                                drafts = listOf(
                                    TemplateDraft(
                                        title = "Morning routine",
                                        estimatedMinutes = 30,
                                        priority = Priority.HIGH,
                                        subtaskTitles = listOf("Drink water", "Freshen up")
                                    ),
                                    TemplateDraft(
                                        title = "Plan the day",
                                        estimatedMinutes = 15,
                                        priority = Priority.MEDIUM
                                    ),
                                    TemplateDraft(
                                        title = "Evening review",
                                        estimatedMinutes = 20,
                                        priority = Priority.LOW
                                    )
                                ),
                                isBuiltIn = true
                            ),
                            onUse = {},
                            onEdit = {},
                            onDelete = {}
                        )
                    }
                }
            }
        }
    }
}
