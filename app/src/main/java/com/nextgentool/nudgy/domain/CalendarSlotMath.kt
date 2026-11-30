package com.nextgentool.nudgy.domain

import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.repository.TaskRepository
import kotlin.math.roundToInt

/**
 * Sprint 2-2 — pure slot math for drag-to-slot (Feature 7 (ঘ), spec §6).
 *
 * Everything here is pure (no Compose, no Room) so the drop math is
 * pinned by unit tests, not by a gesture: the gesture only ever feeds
 * a Y position into [slotStartForY] and hands the resulting slot to
 * the ViewModel.
 *
 * The day grid is 24 hours starting at local midnight; a slot snaps to
 * the nearest 15 minutes. A task with an estimate blocks for that long;
 * without one it blocks for [DEFAULT_SLOT_MINUTES] — the estimate
 * itself is NEVER changed by a drop (spec §6 (ঘ)).
 */

/** Slots snap to this many minutes (15). */
const val SLOT_SNAP_MINUTES = 15

/** Block length (minutes) for a task with no estimate — display only. */
const val DEFAULT_SLOT_MINUTES = 30

/** The block length (minutes) a task occupies in the grid. */
fun slotBlockMinutes(task: TaskEntity): Int = task.estimatedMinutes ?: DEFAULT_SLOT_MINUTES

/**
 * The slot start for a pointer [yPx] inside the day grid, where the
 * grid starts at [dayStartMillis] and one hour is [hourHeightPx] tall.
 * Snaps to [SLOT_SNAP_MINUTES] and clamps into the day, so a release
 * above the grid lands at 00:00 and below it at 23:45 — the caller
 * (the drag) decides whether a release outside the grid drops at all;
 * this function never returns an out-of-day time.
 */
fun slotStartForY(yPx: Float, hourHeightPx: Float, dayStartMillis: Long): Long {
    if (hourHeightPx <= 0f) return dayStartMillis
    val minutesFromMidnight = (yPx / hourHeightPx) * 60f
    val snapped = (minutesFromMidnight / SLOT_SNAP_MINUTES).roundToInt() * SLOT_SNAP_MINUTES
    val clamped = snapped.coerceIn(0, 24 * 60 - SLOT_SNAP_MINUTES)
    return dayStartMillis + clamped * 60_000L
}

/**
 * The drag strip (spec Q4(b)): tasks due on the selected day that have
 * no slot yet, plus Anytime (no-date) tasks. Completed tasks and
 * subtasks never appear — a done task needs no slot, and subtasks have
 * no Board presence (S1-4g). Group tasks ARE included: the drop writes
 * plannedStart/plannedDate through TaskRepository.updateTask, which is
 * a defensive local-only update for group rows (it never dirty-marks
 * them — same local-only arrangement as the Board reorder, S1-4g f2).
 * Due-time order, no-date last.
 */
fun stripTasksForDay(
    tasks: List<TaskEntity>,
    dayStartMillis: Long,
    dayEndMillis: Long
): List<TaskEntity> =
    tasks.filter { task ->
        !task.isCompleted &&
            task.parentTaskId == null &&
            task.plannedStartEpochMillis == null &&
            (task.dueDateEpochMillis == TaskRepository.NO_DUE_DATE ||
                task.dueDateEpochMillis in dayStartMillis..dayEndMillis)
    }.sortedWith(
        compareBy<TaskEntity> { it.dueDateEpochMillis == TaskRepository.NO_DUE_DATE }
            .thenBy { it.dueDateEpochMillis }
            .thenBy { it.createdAtEpochMillis }
    )

/** Tasks already placed on the selected day (a plannedStart inside it). */
fun placedTasksForDay(
    tasks: List<TaskEntity>,
    dayStartMillis: Long,
    dayEndMillis: Long
): List<TaskEntity> =
    tasks.filter { task ->
        val start = task.plannedStartEpochMillis
        start != null && start in dayStartMillis..dayEndMillis
    }.sortedBy { it.plannedStartEpochMillis }

/**
 * The next free slot at or after [candidateStart] for a block of
 * [durationMinutes], given the day's [busy] intervals (events +
 * placed-task blocks, as start/end epoch pairs). Scans forward from
 * interval end to interval end — so a suggestion that itself collides
 * advances past the next busy item instead of landing on it. Returns
 * null when no free slot fits before [dayLimitMillis] (next midnight).
 *
 * In the event-only case this returns exactly checkConflict's
 * suggestedAlternativeSlot (the first conflicting event's end); the
 * scan exists so the suggestion is guaranteed free of placed tasks
 * too, and so an all-day event (00:00–24:00) does not poison it —
 * all-day events are excluded from [busy] by the caller, because one
 * would otherwise flag every slot on the day as busy.
 */
fun nextFreeSlot(
    candidateStart: Long,
    durationMinutes: Int,
    busy: List<Pair<Long, Long>>,
    dayLimitMillis: Long
): Long? {
    val durationMs = durationMinutes * 60_000L
    var start = candidateStart
    val sorted = busy.sortedBy { it.first }
    while (start + durationMs <= dayLimitMillis) {
        val end = start + durationMs
        val overlap = sorted.firstOrNull { it.first < end && it.second > start }
        if (overlap == null) return start
        start = overlap.second
    }
    return null
}

/**
 * A drop that landed on a busy slot (spec Q3(a)): the task, the slot
 * the user aimed at, the suggested free slot (null = none left today),
 * and the title of what is already there (event or placed task).
 */
data class PendingDropConflict(
    val task: TaskEntity,
    val requestedStartMillis: Long,
    val suggestedStartMillis: Long?,
    val conflictingTitle: String?
)

/**
 * Design fix 5 — one row of the selected day's schedule (prototype
 * scr-calendar #dayEvents): a timed event, or a task. A task's start
 * is its planned start when placed, else its due time — a placed task
 * never also shows at its due time, and a task due today but placed
 * another day belongs to that day's schedule, not today's.
 */
sealed interface DayScheduleItem {
    data class EventItem(val event: CalendarEventEntity) : DayScheduleItem
    data class TaskItem(val task: TaskEntity, val startMillis: Long) : DayScheduleItem
}

/**
 * Design fix 5 — the selected day's schedule, timed events + tasks
 * merged in time order. [events] is the day's timed list
 * (displayEvents); [stripTasks] the day's strip (due today, no slot
 * yet, plus Anytime) and [placedTasks] the day's placed tasks
 * (plannedStart today). Anytime tasks have no time to show and are
 * left out — they live in the drag strip / Schedule card chips.
 * A task in both lists (defensive only — the two sources are
 * disjoint by construction) shows once, at its planned start.
 */
fun dayScheduleItems(
    events: List<CalendarEventEntity>,
    stripTasks: List<TaskEntity>,
    placedTasks: List<TaskEntity>,
    dayStartMillis: Long,
    dayEndMillis: Long
): List<DayScheduleItem> {
    val eventItems = events
        .filter { !it.isAllDay }
        .map { DayScheduleItem.EventItem(it) }
    val taskItems = (placedTasks + stripTasks)
        .filter { !it.isCompleted && it.parentTaskId == null }
        .mapNotNull { task ->
            val start = task.plannedStartEpochMillis?.takeIf { it in dayStartMillis..dayEndMillis }
                ?: task.dueDateEpochMillis.takeIf {
                    task.plannedStartEpochMillis == null &&
                        it != TaskRepository.NO_DUE_DATE &&
                        it in dayStartMillis..dayEndMillis
                }
            start?.let { task to it }
        }
        .distinctBy { (task, _) -> task.id }
        .map { (task, start) -> DayScheduleItem.TaskItem(task, start) }
    return (eventItems + taskItems).sortedBy {
        when (it) {
            is DayScheduleItem.EventItem -> it.event.startEpochMillis
            is DayScheduleItem.TaskItem -> it.startMillis
        }
    }
}

/**
 * Design fix 5 — one row of the week card (prototype scr-calendar
 * #weekView kv rows): a timed event or a task, with its start time.
 */
data class CalendarWeekItem(
    val startEpochMillis: Long,
    val title: String,
    val isEvent: Boolean
)

/**
 * Design fix 5 — the Mon–Sun week's items (events + tasks) in time
 * order, for the "Week of …" card. Same task rule as
 * [dayScheduleItems]: a placed task shows at its planned start, an
 * unplaced one at its due time; completed tasks, subtasks and no-date
 * tasks are left out.
 */
fun weekItemsForWeek(
    events: List<CalendarEventEntity>,
    tasks: List<TaskEntity>,
    weekStartMillis: Long
): List<CalendarWeekItem> {
    val weekEndMillis = weekStartMillis + 7 * 24 * 60 * 60 * 1000L - 1
    val eventItems = events
        .filter { !it.isAllDay && it.startEpochMillis in weekStartMillis..weekEndMillis }
        .map { CalendarWeekItem(it.startEpochMillis, it.title, isEvent = true) }
    val taskItems = tasks
        .filter { !it.isCompleted && it.parentTaskId == null }
        .mapNotNull { task ->
            val start = task.plannedStartEpochMillis?.takeIf { it in weekStartMillis..weekEndMillis }
                ?: task.dueDateEpochMillis.takeIf {
                    task.plannedStartEpochMillis == null &&
                        it != TaskRepository.NO_DUE_DATE &&
                        it in weekStartMillis..weekEndMillis
                }
            start?.let { CalendarWeekItem(it, task.title, isEvent = false) }
        }
    return (eventItems + taskItems).sortedBy { it.startEpochMillis }
}

/**
 * Design fix 5 — the first [count] free slots at or after
 * [candidateStart] for a block of [durationMinutes], stepping
 * [nextFreeSlot] forward past each found slot. The first entry is
 * the suggested slot itself when the candidate is its start.
 */
fun firstFreeSlots(
    candidateStart: Long,
    durationMinutes: Int,
    busy: List<Pair<Long, Long>>,
    dayLimitMillis: Long,
    count: Int
): List<Long> {
    val starts = mutableListOf<Long>()
    var candidate = candidateStart
    while (starts.size < count) {
        val start = nextFreeSlot(candidate, durationMinutes, busy, dayLimitMillis) ?: break
        starts.add(start)
        candidate = start + durationMinutes * 60_000L
    }
    return starts
}
