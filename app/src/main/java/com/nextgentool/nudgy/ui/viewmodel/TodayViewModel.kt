package com.nextgentool.nudgy.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextgentool.nudgy.auth.AuthManager
import com.nextgentool.nudgy.auth.GroupAuth
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.FocusHabitRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.todayDateString
import com.nextgentool.nudgy.domain.usecase.CarryOverUseCase
import com.nextgentool.nudgy.domain.usecase.GetTodayTimelineUseCase
import com.nextgentool.nudgy.domain.usecase.TimelineEntry
import com.nextgentool.nudgy.domain.usecase.ToggleTaskCompletionUseCase
import com.nextgentool.nudgy.domain.usecase.WeeklyReview
import com.nextgentool.nudgy.domain.usecase.WeeklyReviewStats
import com.nextgentool.nudgy.domain.usecase.WeeklyReviewUseCase
import com.nextgentool.nudgy.domain.usecase.summarizeWeeklyStats
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One row of the Today timeline, enriched for the UI. */
sealed interface TodayTimelineEntry {
    data class TaskBlock(val item: TaskListItem, val startMillis: Long, val durationMinutes: Int) :
        TodayTimelineEntry

    data class TaskPoint(val item: TaskListItem, val startMillis: Long) : TodayTimelineEntry
    data class EventBlock(val event: CalendarEventEntity) : TodayTimelineEntry
    data class NowLine(val atMillis: Long) : TodayTimelineEntry
}

/**
 * Simplification S1 — the Timeline rail earns its place only when it
 * says something My Day does not: at least two distinct start times,
 * a calendar event, or a timed task that is not in My Day at all
 * (an unpicked / post-Plan task must never vanish from Today — the
 * S1-1 lesson). When every timed task sits in My Day at one shared
 * time and no event exists, the rail is an exact duplicate of
 * My Day and hides.
 */
internal fun shouldShowTimelineRail(
    entries: List<TodayTimelineEntry>,
    myDayIds: Set<String>
): Boolean {
    val timed = entries.filterNot { it is TodayTimelineEntry.NowLine }
    if (timed.isEmpty()) return false
    if (timed.any { it is TodayTimelineEntry.EventBlock }) return true
    val starts = timed.map {
        when (it) {
            is TodayTimelineEntry.TaskBlock -> it.startMillis
            is TodayTimelineEntry.TaskPoint -> it.startMillis
            is TodayTimelineEntry.EventBlock -> it.event.startEpochMillis
            is TodayTimelineEntry.NowLine -> it.atMillis
        }
    }
    if (starts.distinct().size >= 2) return true
    return timed.any {
        when (it) {
            is TodayTimelineEntry.TaskBlock -> it.item.task.id !in myDayIds
            is TodayTimelineEntry.TaskPoint -> it.item.task.id !in myDayIds
            else -> false
        }
    }
}

/**
 * Simplification S3 — the plan nudge is a morning reminder only:
 * shown while nothing is planned for today and it is still morning
 * (before noon, local). The hero Plan button is the standing entry
 * for the rest of the day.
 */
internal fun shouldShowPlanNudge(hasPlannedToday: Boolean, hourOfDay: Int): Boolean =
    !hasPlannedToday && hourOfDay < 12

data class TodayUiState(
    val isLoading: Boolean = true,
    /** Plan-picked tasks (plannedDate = today), Q3 — top section of Today. */
    val myDayItems: List<TaskListItem> = emptyList(),
    /** The day's timed schedule (blocks / points / events + now-line). */
    val timelineEntries: List<TodayTimelineEntry> = emptyList(),
    /**
     * Simplification S1 — whether the Timeline rail renders at all
     * (see [shouldShowTimelineRail]). The Anytime group below can
     * still render on its own when it holds tasks My Day does not.
     */
    val showTimeline: Boolean = false,
    /**
     * Today-due tasks with no time set (due 00:00) that are NOT in
     * My Day: the "Anytime" group. A planned untimed task already
     * sits in My Day, so repeating it here would be the duplication
     * S1 removes.
     */
    val untimedTodayItems: List<TaskListItem> = emptyList(),
    /** Yesterday's (and older) unfinished tasks — the banner. */
    val carryOverItems: List<TaskListItem> = emptyList(),
    /**
     * Design fix 4 — the carry-over banner was dismissed for today
     * (the "Dismiss" button). The items stay carried over; only the
     * banner hides, until the next day.
     */
    val carryOverBannerDismissed: Boolean = false,
    /** True once any task has plannedDate = today — hides the nudge card. */
    val hasPlannedToday: Boolean = false,
    /** Hero ring: completed / total over today's due tasks. */
    val doneCount: Int = 0,
    val todayTotal: Int = 0,
    /** Sprint 1-5 — this week's review (Feature 17): three plain lists. */
    val weeklyReview: WeeklyReview? = null,
    /** Sprint 4-4 — the review's numbers (Feature 27): focus minutes
     * this week + best streaks, from real session/check-in data.
     * Null when the FocusHabitRepository is not wired (older call
     * sites and tests that construct this ViewModel without it) — the
     * review then shows its lists only, exactly as before. */
    val weeklyReviewStats: WeeklyReviewStats? = null
)

/**
 * Sprint 1-2 — Today (Features 4, 15, 16); simplification PR-A
 * removed the Upcoming segment (S2) — the next days live in
 * Calendar / Tasks now.
 *
 * One combined flow turns the repository's two streams (all tasks +
 * today's calendar events) into the whole Today state. Filtering and
 * grouping run in memory over the loaded list — the list is small and
 * it keeps every Today rule in exactly one place.
 *
 * The day is captured at construction (local midnight boundaries): if
 * the app stays open past midnight, the next open rebuilds the
 * ViewModel and the list changes then (spec device-test).
 *
 * Interpretation note (Feature 14 acceptance): "unpicked tasks don't
 * stay in Today" is read as My Day membership — My Day is Plan-picked
 * only (Q3). The Timeline is the day's full schedule: every today-due
 * task stays on it, picked or not, so a task created after Plan (or
 * one the user left out of the plan) never vanishes from Today — the
 * S1-1 device-test lesson. Simplification S1 hides the rail only
 * when it would exactly duplicate My Day (one shared time, no
 * event, every timed task already picked); an unpicked task always
 * keeps the rail (or the Anytime group) visible.
 */
@HiltViewModel
class TodayViewModel @Inject constructor(
    private val repository: TaskRepository,
    private val calendarRepository: CalendarRepository,
    private val toggleCompletion: ToggleTaskCompletionUseCase,
    private val carryOverUseCase: CarryOverUseCase,
    private val timelineUseCase: GetTodayTimelineUseCase,
    // Sprint 1-5 — Weekly review (Feature 17), computed from tasks only.
    private val weeklyReviewUseCase: WeeklyReviewUseCase,
    // Sprint 4-4 — the review's numbers (Feature 27): focus minutes +
    // streaks, read from the FocusHabitRepository (S4-0). Nullable with
    // a default on purpose, like TodayScreen's habitViewModel (S4-2):
    // the existing tests construct this ViewModel without it and keep
    // working — the stats are simply absent then. Hilt injects the
    // real repository in production (TaskModule provides it).
    private val focusHabitRepository: FocusHabitRepository? = null,
    // Sprint 5 fix round 4 — the live-user seam (device test on
    // ci-803: after reinstall + sign-in, Today stayed on the guest uid
    // captured at construction while Plan, built later, had the real
    // uid — so "Start my day" never showed on Today). Nullable with a
    // default on purpose, like focusHabitRepository above: Hilt always
    // injects the real seam in production (AuthModule provides it);
    // call sites that don't pass one keep the previous frozen-uid
    // behaviour. The GroupAuth seam itself is untouched (PR #98).
    private val groupAuth: GroupAuth? = null
) : ViewModel() {

    /**
     * Sprint 5 fix round 4 — the LIVE user (GroupsViewModel pattern,
     * PR #98). The fallback is the TaskRepository-derived user (blank
     * display name); the auth flow overrides it the moment it emits a
     * signed-in user, so a sign-in flips the tab with no restart. A
     * guest auth emission keeps the fallback. The equality guard
     * cannot skip a real Google sign-in: the fallback has a blank
     * email while a real sign-in always carries a non-blank one.
     */
    private val fallbackUser: NudgyUser = run {
        val uid = repository.currentUserId()
        NudgyUser(
            uid = uid,
            displayName = "",
            email = "",
            isGuest = uid == AuthManager.GUEST_USER_ID
        )
    }
    private val userFlow = MutableStateFlow(fallbackUser)

    init {
        groupAuth?.let { auth ->
            viewModelScope.launch {
                auth.userState.collect { authUser ->
                    val newUser =
                        if (authUser == null || authUser.isGuest) fallbackUser else authUser
                    if (newUser == userFlow.value) return@collect
                    userFlow.value = newUser
                }
            }
        }
    }

    /** Local midnight boundaries for "today", captured at construction. */
    private val todayStart: Long = startOfTodayMillis()
    private val todayEnd: Long = startOfTomorrowMillis()
    private val todayString: String = todayDateString()

    /**
     * Sprint 4-4 — the stats refresh trigger. The combine below reads
     * focus sessions + check-ins (suspending repository calls, IO
     * inside), so a plain re-subscription is not enough when the user
     * comes back from a focus session: [refreshWeeklyStats] bumps this
     * flow and the combine re-runs with fresh numbers. The weekly
     * review screen calls it on entry.
     */
    private val statsRefreshFlow = MutableStateFlow(0)

    /** Re-reads the review's numbers (focus minutes + streaks) now. */
    fun refreshWeeklyStats() {
        statsRefreshFlow.value += 1
    }

    /**
     * Design fix 4 — the day (local-midnight millis) the carry-over
     * banner was dismissed for, null when it was not dismissed. The
     * [statsRefreshFlow] pattern: a trigger flow combined into
     * [uiState], so the flag survives every state rebuild. Day-keyed,
     * so a dismissal can never leak into the next day even if this
     * ViewModel outlives midnight. Session-scoped: a cold restart
     * shows the banner again — the prototype's reload behaviour
     * (its Dismiss hides until reload).
     */
    private val carryBannerDismissedDayFlow = MutableStateFlow<Long?>(null)

    /** Hides the carry-over banner for today (the items stay carried over). */
    fun dismissCarryOverBanner() {
        carryBannerDismissedDayFlow.value = todayStart
    }

    val uiState: StateFlow<TodayUiState> = userFlow.flatMapLatest { user ->
        // Tasks + attachment counts arrive as one combined flow so
        // the outer combine stays at five typed flows (the
        // TasksViewModel two-combine pattern).
        combine(
            combine(
                repository.observeAllTasks(user.uid),
                repository.observeAttachmentCounts(user.uid)
            ) { allTasks, attachmentCounts -> allTasks to attachmentCounts },
            calendarRepository.observeEventsForDay(user.uid, System.currentTimeMillis()),
            statsRefreshFlow,
            carryBannerDismissedDayFlow
        ) { (allTasks, attachmentCounts), events, _, dismissedDay ->
        val now = System.currentTimeMillis()
        val topLevel = allTasks.filter { it.parentTaskId == null }
        val subtasksByParent = allTasks.filter { it.parentTaskId != null }
            .groupBy { it.parentTaskId!! }
        fun toItem(task: TaskEntity): TaskListItem {
            val subs = subtasksByParent[task.id].orEmpty()
            return TaskListItem(
                task = task,
                subtaskDone = subs.count { it.isCompleted },
                subtaskTotal = subs.size,
                attachmentCount = attachmentCounts[task.id] ?: 0
            )
        }
        val itemsById = topLevel.associate { it.id to toItem(it) }

        // Today-due (for the hero ring): everything due today, done or not.
        val todayDue = topLevel.filter { it.dueDateEpochMillis in todayStart until todayEnd }
        val doneCount = todayDue.count { it.isCompleted }

        // My Day (Q3): Plan-picked only, planned-start order, then due.
        val myDayItems = topLevel
            .filter { it.plannedDate == todayString }
            .map(::toItem)
            .sortedWith(
                compareBy<TaskListItem> { it.task.plannedStartEpochMillis ?: Long.MAX_VALUE }
                    .thenBy { it.task.dueDateEpochMillis }
                    .thenBy { it.task.createdAtEpochMillis }
            )

        // Timeline: today's tasks (not completed only? No — done tasks stay
        // visible, struck through, so the ring and the list agree) + events.
        val timeline = timelineUseCase.buildTimeline(
            todayTasks = todayDue,
            todayEvents = events,
            startOfToday = todayStart,
            now = now
        )
        val timelineEntries = timeline.entries.mapNotNull { entry ->
            when (entry) {
                is TimelineEntry.TaskBlock ->
                    itemsById[entry.task.id]?.let {
                        TodayTimelineEntry.TaskBlock(it, entry.startMillis, entry.durationMinutes)
                    }
                is TimelineEntry.TaskPoint ->
                    itemsById[entry.task.id]?.let {
                        TodayTimelineEntry.TaskPoint(it, entry.startMillis)
                    }
                is TimelineEntry.EventBlock ->
                    TodayTimelineEntry.EventBlock(entry.event)
                is TimelineEntry.NowLine -> TodayTimelineEntry.NowLine(entry.startMillis)
            }
        }
        val myDayIds = myDayItems.map { it.task.id }.toSet()
        val showTimeline = shouldShowTimelineRail(timelineEntries, myDayIds)
        val untimedTodayItems = timeline.untimedTasks
            .filter { it.id !in myDayIds }
            .mapNotNull { itemsById[it.id] }

        // Carry-over: overdue and unfinished (Q2 — banner, never auto).
        val carryOverItems = carryOverUseCase
            .findCarryOver(allTasks, todayStart)
            .map(::toItem)

        // Weekly review (Feature 17): this week's finished / missed /
        // slipped, from the same task list — no new table.
        val weeklyReview = weeklyReviewUseCase.buildReview(
            tasks = allTasks,
            now = now
        )

        // Sprint 4-4 — the review's numbers (Feature 27): focus minutes
        // for the SAME week as the review above (one `now` for both,
        // so the numbers can never disagree about which week it is)
        // + the habits' streaks. All from real data — completed FOCUS
        // sessions and HabitCheckIn rows — never cached counters.
        // Skipped when the repository is not wired (older call sites).
        val weeklyReviewStats = focusHabitRepository?.let { repo ->
            summarizeWeeklyStats(
                focusMinutesThisWeek = repo.getFocusMinutesForWeek(user.uid, now),
                habits = repo.getHabitsWithStreaks(user.uid, now),
                planningStreak = repo.getPlanningStreak(user.uid, now)
            )
        }

        TodayUiState(
            isLoading = false,
            myDayItems = myDayItems,
            timelineEntries = timelineEntries,
            showTimeline = showTimeline,
            untimedTodayItems = untimedTodayItems,
            carryOverItems = carryOverItems,
            carryOverBannerDismissed = dismissedDay == todayStart,
            hasPlannedToday = myDayItems.isNotEmpty(),
            doneCount = doneCount,
            todayTotal = todayDue.size,
            weeklyReview = weeklyReview,
            weeklyReviewStats = weeklyReviewStats
        )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TodayUiState()
    )

    fun toggleTask(task: TaskEntity) {
        viewModelScope.launch { toggleCompletion(task) }
    }

    /** Move one carried-over task to today (same time-of-day). */
    fun moveCarryOverOne(task: TaskEntity) {
        viewModelScope.launch {
            repository.updateTask(
                task.copy(
                    dueDateEpochMillis = carryOverUseCase.moveDueToToday(
                        task.dueDateEpochMillis, todayStart
                    ),
                    carriedOverFromDate = carryOverUseCase.carriedOverFromDate(
                        task.dueDateEpochMillis
                    )
                )
            )
        }
    }

    /** Move every carried-over task to today (same time-of-day each). */
    fun moveCarryOverAll() {
        val items = uiState.value.carryOverItems
        if (items.isEmpty()) return
        viewModelScope.launch {
            for (item in items) {
                val task = item.task
                repository.updateTask(
                    task.copy(
                        dueDateEpochMillis = carryOverUseCase.moveDueToToday(
                            task.dueDateEpochMillis, todayStart
                        ),
                        carriedOverFromDate = carryOverUseCase.carriedOverFromDate(
                            task.dueDateEpochMillis
                        )
                    )
                )
            }
        }
    }
}
