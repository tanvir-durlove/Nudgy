package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.ui.components.formatMinutesLocalized
import com.nextgentool.nudgy.ui.components.localizedShortDayLabels
import com.nextgentool.nudgy.ui.components.streakDaysLabel
import com.nextgentool.nudgy.domain.usecase.WeeklyReview
import com.nextgentool.nudgy.domain.usecase.WeeklyReviewStats
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.viewmodel.TodayViewModel
import com.nextgentool.nudgy.ui.components.NudgyIcons
import androidx.compose.foundation.layout.size

/**
 * Sprint 7 — Statistics screen (spec §4, prototype scr-stats).
 *
 * The data already existed (WeeklyReview + WeeklyReviewStats, the same
 * flows Today and the Weekly Review screen read); only this screen
 * wrapper + the nav route are new. The component data is untouched
 * (design-only apart from the wrapper + route).
 *
 * Sections, top to bottom (prototype scr-stats): backbar "Statistics";
 * 4 statboxes; "Completed per day" bar-chart card; "Weekly review"
 * card; "Streaks" card.
 *
 * Entry point — Today's progress ring and "See full statistics"
 * button (design fix 2, prototype JS index.html:1729 and
 * data-goto="stats"), plus the Settings "Statistics" row. Sprint 7
 * spec §7 Q9=(a) (ring opens the weekly review) is superseded by
 * the prototype; the Weekly Review screen itself is still reachable
 * from the Settings "Weekly review" row.
 *
 * Statboxes — the prototype's statgrid (design fix 9): completed
 * this week, the best streak (with its habit's name), focus
 * minutes this week, and the completion rate. The Sprint 7 KDoc
 * used to keep Today's This-week numbers here (done / missed /
 * carried over) and argued the streak/focus values "live in the
 * Weekly review card and the Streaks card" — fix 9 supersedes
 * that: the statgrid shows the prototype's four. The values are
 * all real data: the best-streak habit is the maxBy currentStreak
 * of `stats.habits` (a pure derivation, no new data source).
 *
 * Bar chart — built from existing data only: [completedPerDay] groups
 * the review's finished tasks by weekday from completedAtEpochMillis
 * (a derived view, no new data source). Bar heights follow the
 * prototype's proportions: count / max × 78% of the chart, a
 * zero-count day renders as an 8% dim bar labelled "–".
 *
 * Weekly review card — [WeeklyReviewCard] reused as-is (the same card
 * the Weekly Review screen shows), so the two screens can never
 * disagree. Design fix 9 passes showHeader = false: the screen's
 * own sec-title above is the one "Weekly review" heading — the
 * card's header row would double it.
 *
 * The wrapper owns the ViewModel; [StatsScreenContent] is pure state
 * so the screen test renders it without Hilt or Room (Focus pattern).
 */
@Composable
fun StatsScreen(
    onBackClick: () -> Unit = {},
    todayViewModel: TodayViewModel = hiltViewModel()
) {
    val uiState by todayViewModel.uiState.collectAsState()
    LaunchedEffect(Unit) {
        todayViewModel.refreshWeeklyStats()
    }
    StatsScreenContent(
        review = uiState.weeklyReview,
        stats = uiState.weeklyReviewStats,
        onBackClick = onBackClick
    )
}

@Composable
fun StatsScreenContent(
    review: WeeklyReview?,
    stats: WeeklyReviewStats?,
    onBackClick: () -> Unit
) {
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyCanvas)
            .verticalScroll(scrollState)
            .padding(NudgyTokens.screenPadding)
    ) {
        // Backbar (prototype): the same back Row MatrixScreen uses
        // (back + titleLarge, no TopAppBar).
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .testTag("stats_backbar")
        ) {
            IconButton(onClick = onBackClick) {
                Icon(
                    modifier = Modifier.size(22.dp),
                    imageVector = NudgyIcons.ChevronLeft,
                    contentDescription = stringResource(R.string.common_back),
                    tint = NudgyCharcoal
                )
            }
            Text(
                text = stringResource(R.string.settings_section_statistics),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 21.sp, fontWeight = FontWeight.ExtraBold
                ),
                color = NudgyCharcoal
            )
        }
        if (review == null) {
            Text(
                text = stringResource(R.string.stats_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp)
            )
        } else {
            Spacer(modifier = Modifier.height(8.dp))
            // 4 statboxes — the prototype's statgrid (design fix 9):
            // completed this week, best streak (with its habit),
            // focus minutes this week, completion rate.
            val total = review.finished.size + review.missed.size
            val rate = if (total == 0) 0 else review.finished.size * 100 / total
            val bestStreakHabit = stats?.habits?.maxByOrNull { it.currentStreak }
            val bestStreakLabel = if (bestStreakHabit == null) {
                stringResource(R.string.stats_best_streak)
            } else {
                stringResource(
                    R.string.stats_best_streak_habit,
                    bestStreakHabit.habit.title
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatsBox(
                        value = "${review.finished.size}",
                        label = stringResource(R.string.stats_completed_this_week),
                        testTag = "stats_completed",
                        modifier = Modifier.weight(1f)
                    )
                    StatsBox(
                        value = streakDaysLabel(bestStreakHabit?.currentStreak ?: 0),
                        label = bestStreakLabel,
                        testTag = "stats_streak",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatsBox(
                        value = formatMinutesLocalized(stats?.focusMinutesThisWeek ?: 0),
                        label = stringResource(R.string.stats_focus_minutes_this_week),
                        testTag = "stats_focus",
                        modifier = Modifier.weight(1f)
                    )
                    StatsBox(
                        value = "$rate%",
                        label = stringResource(R.string.stats_completion_rate),
                        testTag = "stats_rate",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            CompletedPerDayCard(review = review)
            Spacer(modifier = Modifier.height(16.dp))
            Column(modifier = Modifier.testTag("stats_weekly_review")) {
                Text(
                    text = stringResource(R.string.settings_section_weekly_review),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = NudgyCharcoal
                )
                Spacer(modifier = Modifier.height(8.dp))
                WeeklyReviewCard(review = review, stats = stats, showHeader = false)
            }
            Spacer(modifier = Modifier.height(16.dp))
            StreaksCard(stats = stats)
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/** One prototype .statbox: mirrors TodayScreen's private StatBox. */
@Composable
private fun StatsBox(
    value: String,
    label: String,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.testTag(testTag),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(13.dp)) {
            Text(
                text = value,
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
                color = NudgyCharcoal,
                modifier = Modifier.testTag("${testTag}_value")
            )
            Text(
                text = label,
                fontSize = 13.sp,
                color = NudgyMuted
            )
        }
    }
}

private const val DAY_MILLIS = 24 * 60 * 60 * 1000L

/**
 * Pure: completed-per-day counts (Mon = 0 .. Sun = 6) from the week's
 * finished tasks, grouped by completedAtEpochMillis against
 * [weekStartMillis] (Monday 00:00 local). Tasks with no completion
 * time, or completed outside this week, are ignored — the finished
 * list should already be this week's, so this is a guard, not a
 * filter the UI depends on.
 */
internal fun completedPerDay(finished: List<TaskEntity>, weekStartMillis: Long): List<Int> {
    val counts = MutableList(7) { 0 }
    for (task in finished) {
        val at = task.completedAtEpochMillis ?: continue
        val day = ((at - weekStartMillis) / DAY_MILLIS).toInt()
        if (day in 0..6) counts[day]++
    }
    return counts
}

/** "Completed per day" bar-chart card (prototype scr-stats). */
@Composable
private fun CompletedPerDayCard(review: WeeklyReview) {
    val counts = completedPerDay(review.finished, review.weekStartMillis)
    // i18n PR-1 — short day labels from the Compose locale
    // (Mon..Sun in EN, so tags "stats_bar_Mon" and labels hold).
    val dayLabels = localizedShortDayLabels(review.weekStartMillis)
    val max = counts.maxOrNull() ?: 0
    val chartHeight = 120.dp
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stats_bar_chart"),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.stats_completed_per_day),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = NudgyCharcoal,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = review.weekLabel,
                    fontSize = 12.5.sp,
                    color = NudgyMuted
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chartHeight + 24.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                counts.forEachIndexed { index, count ->
                    // Prototype proportions: count / max × 78% of the
                    // chart; a zero day is an 8% dim bar labelled "–".
                    val barHeight = if (max == 0 || count == 0) {
                        chartHeight * 0.08f
                    } else {
                        chartHeight * 0.78f * count / max
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("stats_bar_${dayLabels[index]}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(barHeight)
                                .background(
                                    color = if (count == 0) {
                                        colorResource(R.color.nudgy_track)
                                    } else {
                                        colorResource(R.color.nudgy_teal)
                                    },
                                    shape = RoundedCornerShape(
                                        topStart = 4.dp,
                                        topEnd = 4.dp
                                    )
                                )
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (count == 0) {
                                "${dayLabels[index]} · –"
                            } else {
                                "${dayLabels[index]} · $count"
                            },
                            fontSize = 11.5.sp,
                            color = NudgyMuted
                        )
                    }
                }
            }
        }
    }
}

/** "Streaks" card (prototype scr-stats): one kv row per habit. */
@Composable
private fun StreaksCard(stats: WeeklyReviewStats?) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stats_streaks"),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(R.string.stats_streaks),
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                color = NudgyCharcoal
            )
            if (stats == null || (stats.habits.isEmpty() && stats.planningStreak == 0)) {
                Text(
                    text = stringResource(R.string.stats_no_habits),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyMuted,
                    modifier = Modifier.testTag("stats_no_habits")
                )
            } else {
                stats.habits.forEach { habitStreak ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("stats_streak_${habitStreak.habit.id}")
                    ) {
                        Text(
                            text = habitStreak.habit.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = NudgyCharcoal,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = streakDaysLabel(habitStreak.currentStreak),
                            style = MaterialTheme.typography.bodyMedium,
                            color = NudgyMuted
                        )
                    }
                }
                // ST-3 — the planning streak is its own row, after the
                // habits, in the same shape. It always renders when the
                // card has any streak content (0 included — real data,
                // like a habit's 0-day row); it never feeds the
                // best-streak statbox (that label names a habit).
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stats_streak_planning")
                ) {
                    Text(
                        text = stringResource(R.string.stats_planning_the_day),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyCharcoal,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = streakDaysLabel(stats.planningStreak),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyMuted
                    )
                }
            }
        }
    }
}

