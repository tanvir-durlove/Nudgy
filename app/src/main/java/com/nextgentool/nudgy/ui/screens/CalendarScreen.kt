package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ui.components.NudgyChip
import com.nextgentool.nudgy.ui.components.NudgyDialog
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.components.NudgyTimePickerDialog
import com.nextgentool.nudgy.ui.components.priorityDotColor
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.repository.FocusTimeSlot
import com.nextgentool.nudgy.domain.CalendarWeekItem
import com.nextgentool.nudgy.domain.DEFAULT_SLOT_MINUTES
import com.nextgentool.nudgy.domain.DayScheduleItem
import com.nextgentool.nudgy.domain.PendingDropConflict
import com.nextgentool.nudgy.domain.dayIndexInWeek
import com.nextgentool.nudgy.domain.dayScheduleItems
import com.nextgentool.nudgy.domain.formatTimeRange
import com.nextgentool.nudgy.domain.minutesOfTime
import com.nextgentool.nudgy.domain.parseStrictDate
import com.nextgentool.nudgy.domain.slotBlockMinutes
import com.nextgentool.nudgy.domain.slotStartForY
import com.nextgentool.nudgy.domain.startOfDayMillis
import com.nextgentool.nudgy.domain.weekOffsetForDay
import com.nextgentool.nudgy.intent.IncomingIntent
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyChipBackground
import com.nextgentool.nudgy.ui.theme.NudgyDashedBorder
import com.nextgentool.nudgy.ui.theme.NudgyFieldBorder
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.theme.NudgyDeleteBorder
import com.nextgentool.nudgy.ui.theme.NudgyErrorContainer
import com.nextgentool.nudgy.ui.theme.NudgyTealDark
import com.nextgentool.nudgy.ui.theme.NudgySlotBackground
import com.nextgentool.nudgy.ui.components.NudgyIcons
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DynamicDayItem(
    val dayOfWeek: String,
    val dayOfMonth: Int,
    val epochMillis: Long,
    val isToday: Boolean
)

/** Sprint 7 — the Month/Week view switch (prototype scr-calendar).
 *  Local UI state only; the default is Month (the prototype's). */
private enum class CalendarViewMode { MONTH, WEEK }

/** Sprint 7 — one cell of the month grid: the day's start millis,
 *  its day-of-month number, and whether it belongs to the grid's
 *  month (leading/trailing days are dimmed but tappable). */
internal data class MonthGridCell(
    val dayStartMillis: Long,
    val dayOfMonth: Int,
    val isInMonth: Boolean
)

/**
 * Design Batch 5 (C14/C17) — a dashed rounded border (prototype
 * .slot / .tl-block.evt): Compose BorderStroke has no dash, so the
 * border is drawn behind the content. Dash/gap are dp converted
 * through the draw scope's density (the TodayScreen precedent drew
 * raw px). Internal: CalendarDrag's meeting blocks share it.
 */
internal fun Modifier.dashedRoundedBorder(
    color: Color,
    cornerRadius: Dp,
    strokeWidth: Dp
): Modifier = drawBehind {
    val stroke = strokeWidth.toPx()
    val inset = stroke / 2f
    drawRoundRect(
        color = color,
        topLeft = Offset(inset, inset),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(cornerRadius.toPx()),
        style = Stroke(
            width = stroke,
            pathEffect = PathEffect.dashPathEffect(
                floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f
            )
        )
    )
}

/**
 * Sprint 7 — the month grid's cells for the selected day's month.
 * Weeks run Monday–Sunday, so the grid starts on the Monday of the
 * week holding the 1st (leading blanks = (firstWeekday − MONDAY + 7)
 * % 7) and pads to whole weeks. Pure function (no java.time — minSdk
 * 24, no desugaring); pinned by the month-grid math tests.
 */
internal fun monthGridCells(selectedDayMillis: Long): List<MonthGridCell> {
    val first = Calendar.getInstance().apply {
        timeInMillis = selectedDayMillis
        set(Calendar.DAY_OF_MONTH, 1)
    }
    val leading = (first.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7
    val daysInMonth = first.getActualMaximum(Calendar.DAY_OF_MONTH)
    val total = ((leading + daysInMonth + 6) / 7) * 7
    val start = Calendar.getInstance().apply {
        timeInMillis = startOfDayMillis(selectedDayMillis)
        set(Calendar.DAY_OF_MONTH, 1)
        add(Calendar.DAY_OF_MONTH, -leading)
    }
    return (0 until total).map { i ->
        val day = Calendar.getInstance().apply {
            timeInMillis = start.timeInMillis
            add(Calendar.DAY_OF_MONTH, i)
        }
        MonthGridCell(
            dayStartMillis = startOfDayMillis(day.timeInMillis),
            dayOfMonth = day.get(Calendar.DAY_OF_MONTH),
            isInMonth = i in leading until leading + daysInMonth
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun CalendarScreen(
    events: List<CalendarEventEntity>,
    // Sprint 2-1: the suggested slot comes from the ViewModel (repository
    // rule, 35-min gap) — the screen no longer computes it, and the
    // `tasks` parameter it was computed from is gone.
    suggestedSlot: FocusTimeSlot? = null,
    isCalendarConnected: Boolean = false,
    isSyncing: Boolean = false,
    errorMessage: String? = null,
    onDismissError: () -> Unit = {},
    onConnectGoogleCalendar: () -> Unit = {},
    onSyncNow: () -> Unit = {},
    onBlockFocusTime: (startTime: Long, endTime: Long, title: String) -> Unit = { _, _, _ -> },
    onAddEvent: (title: String, startTime: Long, endTime: Long, location: String?, type: String) -> Unit = { _, _, _, _, _ -> },
    // Sprint 2-1 (Q8(a)): edit an event — same dialog as add, prefilled.
    onUpdateEvent: (eventId: String, title: String, startTime: Long, endTime: Long, location: String?, type: String) -> Unit = { _, _, _, _, _, _ -> },
    onDeleteEvent: (eventId: String) -> Unit = {},
    onSelectDay: (Long) -> Unit = {},
    groupNames: Map<String, String> = emptyMap(),
    // Sprint 2-2 — drag-to-slot: the strip (Q4(b)) and the blocks already
    // on the selected day's grid come from the ViewModel; a drop hands
    // the task + slot start back (the ViewModel writes plannedStart /
    // plannedDate and owns the busy-slot warn, Q3(a)).
    stripTasks: List<TaskEntity> = emptyList(),
    placedTasks: List<TaskEntity> = emptyList(),
    pendingConflict: PendingDropConflict? = null,
    // Sprint 7 — month-grid dots: day-start millis with an event or a
    // placed task (from the ViewModel; the screen has no month data).
    daysWithItems: Set<Long> = emptySet(),
    // Design fix 5 — the "Week of …" card's rows (a ViewModel flow —
    // the screen has no week data), the Schedule card's free-slot
    // starts, and a day task row's tap (Search's open-task pattern:
    // the NavHost sets searchOpenTaskId and navigates to Tasks).
    weekItems: List<CalendarWeekItem> = emptyList(),
    freeSlotStarts: List<Long> = emptyList(),
    onTaskClick: (TaskEntity) -> Unit = {},
    onDropTask: (task: TaskEntity, slotStartMillis: Long) -> Unit = { _, _ -> },
    onAcceptSuggestedSlot: () -> Unit = {},
    onDismissConflict: () -> Unit = {},
    // Test observability (S2-2, the Board's S1-4c seams): the live drag
    // pointer (screen-viewport px) and the live slot under it, reported
    // synchronously from the gesture callbacks — asserting them asserts
    // the preview position and the highlight without reading semantics
    // mid-gesture (which hangs the test worker). Null in production.
    onDragPositionChanged: ((Offset) -> Unit)? = null,
    onDragSlotChanged: ((Long?) -> Unit)? = null,
    // Test seam (S2-2, like the Board's drag seams): an
    // externally owned screen scroll state, so a test can assert the
    // drag auto-scroll moved the screen. Null/default in production.
    screenScrollState: ScrollState? = null,
    // Sprint 2-4 — a pending date link / create-event intent (from
    // the Activity-scoped ShareIntentViewModel, via NudgyApp). The
    // screen jumps to the link's day (+ slot highlight) and opens the
    // add-event dialog prefilled, then consumes them. Null when none.
    pendingDateLink: IncomingIntent.DateLink? = null,
    onDateLinkConsumed: () -> Unit = {},
    pendingInsertEvent: IncomingIntent.InsertEvent? = null,
    onInsertEventConsumed: () -> Unit = {},
    // Sprint 6-4 (step 2f) — search deep-link: the id of the event a
    // search tap opened, and the start-of-day of that event's day.
    // The id alone is not enough — the `events` list is day-scoped
    // (the ViewModel's dayEvents flow), so the screen must jump the
    // strip to the event's day before the event can appear in the
    // list. Defaults to null so ordinary entries (bottom nav, date
    // link) behave exactly as before. Consumed once by the effects
    // below, same state pattern as GroupsScreen's openGroupId (S5-3)
    // and the task deep-link (2e).
    openEventId: String? = null,
    openEventDayMillis: Long? = null,
    onOpenEventIdConsumed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showAddEventDialog by remember { mutableStateOf(false) }
    var eventPendingDelete by remember { mutableStateOf<CalendarEventEntity?>(null) }
    var eventPendingEdit by remember { mutableStateOf<CalendarEventEntity?>(null) }
    // Sprint 2-4 — the create-event intent being prefilled into the
    // add-event dialog (set by the insert effect below, cleared on
    // dialog dismiss / save).
    var eventPendingInsert by remember { mutableStateOf<IncomingIntent.InsertEvent?>(null) }
    // Sprint 2-4 — the slot a date link highlighted (slot start +
    // display minutes), or null. Cleared on any manual day/week move
    // or drag start — it is a one-shot cue, not a booking.
    var linkHighlight by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    var isBlockingTime by remember { mutableStateOf(false) }

    LaunchedEffect(events) {
        isBlockingTime = false
    }

    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    val monthFormatter = remember { SimpleDateFormat("MMMM yyyy", Locale.getDefault()) }

    // Dynamically compute the 7 days of the shown week, keyed by day of
    // year so midnight updates cleanly; weekOffset shifts whole weeks so
    // events beyond the current week can be created (week nav buttons).
    val currentDayOfYear = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
    var weekOffset by remember { mutableIntStateOf(0) }
    val (_, daysList) = remember(currentDayOfYear, weekOffset) {
        val cal = Calendar.getInstance()
        val monthStr = monthFormatter.format(cal.time).uppercase()
        val dayOfWeekToday = cal.get(Calendar.DAY_OF_WEEK)
        val diffToMonday = if (dayOfWeekToday == Calendar.SUNDAY) -6 else Calendar.MONDAY - dayOfWeekToday
        cal.add(Calendar.DAY_OF_MONTH, diffToMonday)
        cal.add(Calendar.DAY_OF_MONTH, weekOffset * 7)

        val days = mutableListOf<DynamicDayItem>()
        val dayFormat = SimpleDateFormat("EEE", Locale.getDefault())
        val todayCal = Calendar.getInstance()

        for (i in 0 until 7) {
            val isToday = cal.get(Calendar.YEAR) == todayCal.get(Calendar.YEAR) &&
                    cal.get(Calendar.DAY_OF_YEAR) == todayCal.get(Calendar.DAY_OF_YEAR)
            days.add(
                DynamicDayItem(
                    dayOfWeek = dayFormat.format(cal.time),
                    dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
                    epochMillis = cal.timeInMillis,
                    isToday = isToday
                )
            )
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        Pair(monthStr, days)
    }

    val todayIndex = daysList.indexOfFirst { it.isToday }.coerceAtLeast(0)
    var selectedDayIndex by remember { mutableIntStateOf(todayIndex) }

    // Sprint 7 — Month/Week view switch (prototype scr-calendar).
    // Local UI state only; Month is the prototype's default.
    var viewMode by remember { mutableStateOf(CalendarViewMode.MONTH) }

    val selectedDayMillis = daysList.getOrNull(selectedDayIndex)?.epochMillis ?: System.currentTimeMillis()
    // Sprint 7 — the header month in title case ("November 2026",
    // prototype scr-calendar); the old .uppercase() form is gone
    // with the "'s schedule" line below.
    val headerMonth = remember(selectedDayMillis) {
        val cal = Calendar.getInstance().apply { timeInMillis = selectedDayMillis }
        monthFormatter.format(cal.time)
            .replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }

    // Sprint 2-2 — the selected day's midnight (the grid starts here).
    val dayStartMillis = remember(selectedDayMillis) { startOfDayMillis(selectedDayMillis) }

    // Sprint 2-2 — week-nav fix: tapping the prev/next-week chevron
    // changes the displayed day (daysList recomputes) but never called
    // onSelectDay, so the ViewModel kept the old day and the strip /
    // grid / events showed the wrong day. Sync it whenever the
    // displayed day changes; the tap path calls it too (harmless).
    LaunchedEffect(selectedDayMillis) { onSelectDay(selectedDayMillis) }

    // Sprint 2-4 — jump the week strip to a day (a date link's day,
    // or a create-event intent's begin day). The strip owns the week
    // state — the ViewModel's selectDay alone cannot move it, and the
    // screen's own LaunchedEffect(selectedDayMillis) above then syncs
    // the ViewModel (strip / grid / events all follow).
    fun jumpToDay(dayStartMillis: Long, highlightSlotMillis: Long?) {
        weekOffset = weekOffsetForDay(dayStartMillis)
        selectedDayIndex = dayIndexInWeek(dayStartMillis)
        linkHighlight = highlightSlotMillis?.let { it to DEFAULT_SLOT_MINUTES }
    }

    // Sprint 2-4 — a date link opens the Calendar on its day (and
    // highlights the slot when `t` is present). Consumed right after
    // acting, so a rotation never re-jumps. The parser already
    // validated d/t — the null branches are defense-in-depth only.
    LaunchedEffect(pendingDateLink) {
        val link = pendingDateLink ?: return@LaunchedEffect
        val dayStart = parseStrictDate(link.date)
        if (dayStart == null) {
            onDateLinkConsumed()
            return@LaunchedEffect
        }
        val slot = link.time?.let { minutesOfTime(it) }?.let { dayStart + it * 60_000L }
        jumpToDay(dayStart, slot)
        onDateLinkConsumed()
    }

    // Sprint 2-4 — a create-event intent jumps to the event's day and
    // opens the add-event dialog prefilled (the dialog reads
    // eventPendingInsert below). No begin time → the dialog opens on
    // the currently selected day instead.
    LaunchedEffect(pendingInsertEvent) {
        val insert = pendingInsertEvent ?: return@LaunchedEffect
        insert.beginMillis?.let { begin ->
            jumpToDay(startOfDayMillis(begin), null)
        }
        eventPendingInsert = insert
        onInsertEventConsumed()
    }

    // Sprint 6-4 (step 2f) — search deep-link: jump to the event's
    // day, once, the moment the id arrives (the S2-4 insert-effect
    // pattern above). This effect never consumes — the select effect
    // below consumes once the event appears (or proves stale) — so a
    // re-entry with the same id cannot re-jump after consumption.
    // A null day means the event is on the current day already.
    LaunchedEffect(openEventId) {
        if (openEventId == null) return@LaunchedEffect
        openEventDayMillis?.let { jumpToDay(it, null) }
    }

    // Sprint 6-4 (step 2f) — open the deep-linked event's edit
    // dialog once the day's events contain it. The list is
    // day-scoped (the ViewModel's dayEvents flow), so the event
    // only appears after the jump above moves the strip and the
    // ViewModel re-emits — this effect re-runs on every events
    // change until then. The edit dialog is the tap target: the
    // row tap opens it for personal events only (Sprint 2-1), so
    // a group event (groupId != null) jumps to its day but opens
    // no dialog — same rule as the row tap and the delete rule.
    // A stale id is consumed once the current day IS the event's
    // day and the list still lacks it (the list is authoritative
    // for that day); without a day, it is consumed at once —
    // otherwise a later day change would re-run this effect and
    // the jump effect above would yank the user back.
    LaunchedEffect(openEventId, events) {
        val id = openEventId ?: return@LaunchedEffect
        val event = events.firstOrNull { it.id == id }
        if (event != null) {
            if (event.groupId == null) {
                eventPendingEdit = event
            }
            onOpenEventIdConsumed()
            return@LaunchedEffect
        }
        val day = openEventDayMillis
        if (day == null || dayStartMillis == day) {
            onOpenEventIdConsumed()
        }
    }

    // Sprint 2-2 — drag-to-slot state machine (the Board's S1-4b
    // pattern: manual long-press drag + floating preview + live slot
    // highlight + auto-scroll, never platform DnD). The screen owns
    // the drag; the strip cards only report gesture events.
    val density = LocalDensity.current
    val hourHeightPx = with(density) { CALENDAR_HOUR_HEIGHT.toPx() }
    val edgePx = with(density) { 56.dp.toPx() }
    val scrollStepPx = with(density) { 24.dp.toPx() }
    val previewHalfWidthPx = with(density) { 100.dp.toPx() }
    val previewWidthPx = with(density) { 200.dp.toPx() }
    val previewYOffsetPx = with(density) { 28.dp.toPx() }

    val screenScroll = screenScrollState ?: rememberScrollState()
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var boxCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var gridCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val dragState = remember { mutableStateOf<CalendarDrag?>(null) }
    val drag = dragState.value
    val boxCoordsState = rememberUpdatedState(boxCoords)
    val gridCoordsState = rememberUpdatedState(gridCoords)

    // The slot under a pointer in screen-viewport coordinates, from
    // the grid's LIVE coordinates (evaluated fresh — the grid moves
    // under a dwelling pointer while the screen auto-scrolls). Null
    // when the pointer is outside the grid (above it, in the strip, or
    // below it) — no highlight, and a release there drops nothing.
    // The strip card and the grid both sit inside the screen's
    // vertical scroll, so the scroll offset cancels in the
    // localToRoot subtraction (the Board's X case, S1-4c): the
    // difference IS the pointer's position in grid coordinates, and
    // no further scroll correction is needed — the grid does not
    // scroll internally.
    val computeSlot: (Offset) -> Long? = { pointer ->
        val grid = gridCoordsState.value
        val box = boxCoordsState.value
        if (grid == null || box == null) {
            null
        } else {
            val gridViewportTop =
                grid.localToRoot(Offset.Zero).y - box.localToRoot(Offset.Zero).y
            val gridHeightPx = 24f * hourHeightPx
            val gridLocalY = pointer.y - gridViewportTop
            if (gridLocalY < 0f || gridLocalY > gridHeightPx) null
            else slotStartForY(gridLocalY, hourHeightPx, dayStartMillis)
        }
    }
    val computeSlotState = rememberUpdatedState(computeSlot)

    // Scroll-on-move (S1-4d pattern): the delay loop is the only scroll
    // mechanism that fires while the pointer dwells, but it cannot be
    // driven in a test — so the drag also scrolls synchronously on
    // movement, throttled to the loop's 32ms cadence by event time.
    // Throttle state is a nullable Long, NOT Long.MIN_VALUE (the first
    // subtraction overflows negative and would never fire — S1-4d).
    val lastMoveScrollUptime = remember { mutableStateOf<Long?>(null) }
    val requestMoveScroll: (Offset, Long) -> Unit = { pointer, eventTimeMillis ->
        val last = lastMoveScrollUptime.value
        if (last == null || eventTimeMillis - last >= 32) {
            lastMoveScrollUptime.value = eventTimeMillis
            calendarAutoScrollTick(pointer, viewportSize, screenScroll, edgePx, scrollStepPx)
        }
    }
    val requestMoveScrollState = rememberUpdatedState(requestMoveScroll)

    // Auto-scroll while dragging (S1-4c/d pattern): the pointer can sit
    // still at an edge waiting for the screen to come to it, so this is
    // a loop, not only a per-move scroll. The slot is recomputed on
    // every tick from the live grid coordinates, so the highlight (and
    // the eventual drop) stays live even when the finger does not move.
    // Robolectric cannot tick this loop's delay during a held gesture
    // (proven by three harness approaches for the Board) — the loop is
    // verified end-to-end on device; the tick itself is pure-tested.
    LaunchedEffect(drag?.taskId) {
        if (drag == null) return@LaunchedEffect
        while (true) {
            val current = dragState.value ?: break
            calendarAutoScrollTick(
                current.pointerViewport, viewportSize, screenScroll, edgePx, scrollStepPx
            )
            val slot = computeSlotState.value(current.pointerViewport)
            if (slot != current.slotStartMillis) {
                dragState.value = current.copy(slotStartMillis = slot)
                onDragSlotChanged?.invoke(slot)
            }
            delay(32)
        }
    }

    // Sprint 2-1b — the day's events split in two: all-day events are
    // labels (a chip row under the Connect & Sync card, never in the
    // schedule), timed events are the schedule (the day list and the
    // hour grid). Both lists share the same day filter.
    val (allDayEvents, displayEvents) = remember(events, selectedDayMillis) {
        val (startOfDay, endOfDay) = run {
            val cal = Calendar.getInstance().apply { timeInMillis = selectedDayMillis }
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val start = cal.timeInMillis
            cal.set(Calendar.HOUR_OF_DAY, 23)
            cal.set(Calendar.MINUTE, 59)
            cal.set(Calendar.SECOND, 59)
            cal.set(Calendar.MILLISECOND, 999)
            val end = cal.timeInMillis
            start to end
        }

        // Calendar events only — tasks are never projected into the
        // schedule; they live in the Tasks tab.
        val list = events.filter {
            (it.startEpochMillis in startOfDay..endOfDay) ||
            (it.startEpochMillis <= endOfDay && it.endEpochMillis >= startOfDay)
        }.sortedBy { it.startEpochMillis }
        list.partition { it.isAllDay }
    }

    // Sprint 2-1: the suggested slot arrives from the ViewModel, which
    // uses the repository rule (35-min minimum gap). The screen's old
    // inline calculation (30-min gap) disagreed with it and is deleted.
    // A null slot means the selected day has no free slot — the
    // Schedule card still renders (Batch 5 D5), without the
    // suggested-focus row.
    val suggestedStart = suggestedSlot?.startEpochMillis ?: 0L
    val suggestedEnd = suggestedSlot?.endEpochMillis ?: 0L
    val suggestedDuration = suggestedSlot?.durationMinutes ?: 0

    // Sprint 2-1b — timed events only: an all-day label must never
    // mark the suggested slot "Blocked" or disable the Block time button.
    val hasBlockedSuggestedTime = remember(displayEvents, suggestedStart, suggestedEnd) {
        displayEvents.any { event ->
            event.startEpochMillis < suggestedEnd && event.endEpochMillis > suggestedStart
        }
    }

    // Design fix 5 — the drag callbacks are shared by the S2-2 strip
    // cards and the Schedule card's dragchips: one state machine, one
    // drop path (the ViewModel owns the busy-slot warn, Q3(a)).
    // Verbatim the strip's handlers below, hoisted so both call sites
    // stay identical.
    val onCalendarDragStart: (TaskEntity, Offset, LayoutCoordinates?) -> Unit = { task, offsetInCard, cardCoords ->
        // Sprint 2-4 — a drag drops the date-link highlight
        // (the drag's own live highlight takes over).
        linkHighlight = null
        // Pointer in screen-viewport coordinates, evaluated
        // fresh from the live coordinates (the Board's S1-4c
        // fix: never a cached Offset).
        val card = cardCoords
        val box = boxCoordsState.value
        val startViewport = if (card != null && box != null) {
            card.localToRoot(offsetInCard) - box.localToRoot(Offset.Zero)
        } else {
            offsetInCard
        }
        val slot = computeSlotState.value(startViewport)
        dragState.value = CalendarDrag(
            task.id, startViewport, slot, slotBlockMinutes(task)
        )
        onDragPositionChanged?.invoke(startViewport)
        onDragSlotChanged?.invoke(slot)
    }
    val onCalendarDragMove: (Offset, Long) -> Unit = { dragAmount, uptimeMillis ->
        val current = dragState.value
        if (current != null) {
            val pointer = current.pointerViewport + dragAmount
            val slot = computeSlotState.value(pointer)
            dragState.value = current.copy(pointerViewport = pointer, slotStartMillis = slot)
            onDragPositionChanged?.invoke(pointer)
            onDragSlotChanged?.invoke(slot)
            requestMoveScrollState.value(pointer, uptimeMillis)
        }
    }
    val onCalendarDragEnd: (TaskEntity) -> Unit = { task ->
        val info = dragState.value
        dragState.value = null
        if (info != null && info.taskId == task.id) {
            // Recompute the slot from the FINAL pointer and the
            // LIVE grid coordinates — the screen may have
            // auto-scrolled under a dwelling pointer since the
            // last move (the Board's S1-4g onDragEnd rule).
            val slot = computeSlotState.value(info.pointerViewport)
            if (slot != null) onDropTask(task, slot)
        }
    }
    val onCalendarDragCancel: (TaskEntity) -> Unit = { task ->
        if (dragState.value?.taskId == task.id) dragState.value = null
    }

    // Design fix 5 — the selected day's schedule (prototype
    // scr-calendar #dayEvents): timed events + tasks in time order.
    // A task's start is its planned start when placed, else its due
    // time; Anytime tasks have no time and stay in the strip / chips.
    val dayRows = remember(displayEvents, stripTasks, placedTasks, dayStartMillis) {
        dayScheduleItems(
            events = displayEvents,
            stripTasks = stripTasks,
            placedTasks = placedTasks,
            dayStartMillis = dayStartMillis,
            dayEndMillis = dayStartMillis + 24 * 60 * 60 * 1000L - 1
        )
    }
    // Design fix 5 — the day title (prototype sec-title "Monday,
    // Nov 16"), from the selected day.
    val dayTitle = remember(selectedDayMillis) {
        SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(selectedDayMillis)
    }
    // Design fix 5 — the Schedule card's tap-tap selection: the chip
    // a tap picked, or null. Cleared when its slot is tapped (the
    // drop either lands or warns via the conflict dialog).
    var selectedScheduleTask by remember { mutableStateOf<TaskEntity?>(null) }

    // Sprint 2-2 — the outer Box is the viewport: its size (measured
    // here, outside the scroll) is what the auto-scroll edge zones
    // compare against, and its coordinates anchor the drag pointer.
    // Measuring the scrolling Column instead would report the CONTENT
    // height and put the bottom edge zone out of reach (the Board's
    // S1-4d boardSize lesson).
    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewportSize = it }
            .onGloballyPositioned { boxCoords = it }
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(screenScroll)
            // Design Batch 5 (G2/C3) — prototype .screen padding
            // 6/18 (bottom stays the Scaffold inset's job) and
            // per-section prototype margins (seg/card 14, sec-title
            // 22/10) as explicit spacers, not a uniform spacedBy.
            .padding(
                start = NudgyTokens.screenPadding,
                end = NudgyTokens.screenPadding,
                top = 6.dp,
                bottom = 8.dp
            )
    ) {
        // Sprint 2-1: sync / edit failures are shown, not swallowed.
        if (errorMessage != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = NudgyErrorContainer,
                border = androidx.compose.foundation.BorderStroke(1.dp, NudgyDeleteBorder)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyCharcoal,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismissError) {
                        Text(stringResource(R.string.focus_dismiss), color = NudgyAccent, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        // Sprint 7 — header (prototype scr-calendar): the month title
        // at 21sp / ExtraBold with the live sync pill beneath it.
        // The 360 dp phone cannot fit title + pill side by side
        // (measured: 378 dp vs 328 dp content), so the pill sits on
        // its own row, left-aligned. The old "'s schedule" line is
        // gone: it duplicated the day-events section title below.
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = headerMonth,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = NudgyCharcoal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                // Design Batch 5 (C1, D7) — the "+" entry kept at
                // its established geometry: 48dp teal box, radius
                // 14, line Add 22 white.
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(NudgyTokens.smallRadius)
                        .background(NudgyPrimary)
                        .clickable { showAddEventDialog = true }
                        .testTag("calendar_add_event_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = NudgyIcons.Add,
                        contentDescription = stringResource(R.string.calendar_add_event),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            // The sync pill is a status display that surfaces the
            // EXISTING sync action (the same onSyncNow / connect the
            // sync card's button calls) — no new sync behaviour.
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    // Design Batch 5 (C2) — prototype .syncpill:
                    // white bg + 1px line border in both states
                    // (the dot carries connected/offline).
                    .background(NudgyCard)
                    .border(1.dp, NudgyCardBorder, CircleShape)
                    // Design fix 16 (C9-1) — the sync card is gone, so the
                    // pill is the only sync entry point; it keeps the
                    // card button's !isSyncing guard (syncNow() itself
                    // is also double-sync safe at the ViewModel level).
                    .clickable {
                        if (isCalendarConnected) {
                            if (!isSyncing) onSyncNow()
                        } else onConnectGoogleCalendar()
                    }
                    .heightIn(min = 28.dp)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .testTag("calendar_sync_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            color = if (isCalendarConnected) {
                                colorResource(R.color.nudgy_teal)
                            } else {
                                // Offline: the prototype's .syncpill.off
                                // dot is coral, not muted.
                                colorResource(R.color.nudgy_coral)
                            }
                        )
                )
                Text(
                    text = stringResource(
                        if (isCalendarConnected) {
                            R.string.calendar_sync_connected
                        } else {
                            R.string.calendar_sync_not_connected
                        }
                    ),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = NudgyMuted
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Sprint 7 — Month/Week seg (prototype scr-calendar): the
        // Tasks two-pill shape (PR #132). Local state only.
        CalendarViewModeSeg(
            viewMode = viewMode,
            onModeChange = { viewMode = it }
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Sprint 7 — month grid card (prototype scr-calendar):
        // Mon–Sun, dots for days with tasks or events. Tapping a
        // day reuses jumpToDay — the day events and the hour grid
        // follow exactly as from the strip. Month mode only: the
        // PO overrode the prototype (which kept the grid visible
        // in Week mode, Design Batch 5 D4a) on 2026-12-13 —
        // Week shows the strip + week card without the grid.
        if (viewMode == CalendarViewMode.MONTH) {
            MonthGridCard(
                selectedDayMillis = dayStartMillis,
                daysWithItems = daysWithItems,
                onDayClick = { dayStart -> jumpToDay(dayStart, null) }
            )
        }

        // Horizontal Weekly Date Selector (with prev/next week
        // controls). Week mode only, directly under the seg (the
        // 14dp spacer above the grid slot is the gap).
        if (viewMode == CalendarViewMode.WEEK) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("calendar_week_strip"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { weekOffset--; linkHighlight = null },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = NudgyIcons.ChevronLeft,
                        contentDescription = stringResource(R.string.calendar_prev_week),
                        tint = NudgyCharcoal,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    daysList.forEachIndexed { index, day ->
                        val isSelected = index == selectedDayIndex

                        // Design Batch 5 (C4/C6) — radius 12 to
                        // match the month cells; today = teal fill,
                        // selected = 2dp inset outline (border
                        // inside the cell, no layout shift). The
                        // PR #222 geometry is untouched: weight(1f)
                        // columns, 4dp h-padding, 48dp chevrons,
                        // 11.5/18 single-line texts.
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(NudgyTokens.calendarDayRadius)
                                .background(if (day.isToday) NudgyPrimary else Color.Transparent)
                                .then(
                                    if (isSelected) {
                                        Modifier.border(
                                            width = 2.dp,
                                            color = NudgyPrimary,
                                            shape = NudgyTokens.calendarDayRadius
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable {
                                    selectedDayIndex = index
                                    // Sprint 2-4 — a manual day move drops
                                    // the date-link highlight (one-shot cue).
                                    linkHighlight = null
                                    onSelectDay(day.epochMillis)
                                }
                                .padding(horizontal = 4.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = day.dayOfWeek,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 11.5.sp,
                                    color = if (day.isToday) Color.White else NudgyMuted
                                )
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "${day.dayOfMonth}",
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    // C6: today 700, selected normal
                                    // weight unless today.
                                    fontWeight = if (day.isToday) FontWeight.Bold else FontWeight.Normal,
                                    color = if (day.isToday) Color.White else NudgyCharcoal
                                )
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { weekOffset++; linkHighlight = null },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = NudgyIcons.ChevronRight,
                        contentDescription = stringResource(R.string.calendar_next_week),
                        tint = NudgyCharcoal,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // Design fix 5 — the "Week of …" card (prototype scr-calendar
        // #weekView): Week mode only, right after the week strip — the
        // prototype's place (the grid's place in Month mode). The
        // week's items in time order; an event's title carries
        // " (event)", a task's does not.
        if (viewMode == CalendarViewMode.WEEK) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("calendar_week_card")
            ) {
                Text(
                    text = weekTitle(daysList.firstOrNull()?.epochMillis ?: selectedDayMillis),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = NudgyCharcoal,
                    // Prototype .sec-title margin: 22 top, 2 sides, 10 bottom.
                    modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 22.dp, bottom = 10.dp)
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = NudgyTokens.cardRadius,
                    color = NudgyCard,
                    border = androidx.compose.foundation.BorderStroke(1.dp, NudgyCardBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        // Design fix 16 (C8) — the prototype's Week view
                        // defines no empty-state text, so an empty week
                        // shows no line at all (same rule as the day).
                        if (weekItems.isNotEmpty()) {
                            weekItems.forEachIndexed { index, item ->
                                // Design Batch 5 (C8) — prototype
                                // .kv: padding 9/0, 1px line
                                // divider-top except the first row,
                                // 14px, span sub left, value 500
                                // right-aligned, gap 12.
                                if (index > 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(NudgyCardBorder)
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 9.dp)
                                        .testTag("calendar_week_row_$index"),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = weekRowTime(item.startEpochMillis),
                                        fontSize = 14.sp,
                                        color = NudgyMuted
                                    )
                                    Text(
                                        // i18n follow-up PR-3 — the " (event)"
                                        // suffix is a format key, never a
                                        // quoted leading-space string.
                                        text = if (item.isEvent) stringResource(R.string.calendar_event_suffix, item.title) else item.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = NudgyCharcoal,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sprint 2-1b — all-day events are labels: one read-only chip
        // per event, directly under the week card (the Connect & Sync
        // card was removed by design fix 16, C9-1). Only shown
        // when the day has all-day events; tapping a chip does nothing
        // in v1 (the label is information, not a schedule item).
        if (allDayEvents.isNotEmpty()) {
            Spacer(modifier = Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("all_day_row"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                allDayEvents.forEach { event ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("all_day_label_${event.id}"),
                        shape = MaterialTheme.shapes.medium,
                        color = NudgyChipBackground,
                        border = androidx.compose.foundation.BorderStroke(1.dp, NudgyCardBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(NudgyPrimary)
                            )
                            Text(
                                text = event.title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = NudgyCharcoal
                            )
                        }
                    }
                }
            }
        }

        // Design fix 5 — the day-event list (prototype scr-calendar
        // #dayEvents): the sec-title is the selected day ("Monday,
        // Nov 16") and the rows are prototype .task cards — pdot +
        // title + meta (time + tagchip) — events AND tasks in time
        // order, directly on the canvas (the prototype has no card
        // around #dayEvents). The old "UP NEXT" + "Schedule · N
        // items" header is gone: it is not in the prototype.
        Spacer(modifier = Modifier.height(22.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
                Text(
                    text = dayTitle,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = NudgyCharcoal,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp)
                )

                // Design fix 16 (C8) — the prototype defines no
                // empty-state text for a day, so an empty day shows
                // only its title, nothing below it.
                if (dayRows.isNotEmpty()) {
                    // Prototype .task rows (Sprint 7-2b + design fix 5):
                    // pdot + title + meta (time + tagchip), 10dp apart.
                    dayRows.forEach { row ->
                        when (row) {
                            is DayScheduleItem.EventItem -> CalendarDayEventRow(
                                event = row.event,
                                groupName = row.event.groupId?.let { groupNames[it] },
                                onEditClick = { eventPendingEdit = row.event },
                                onDeleteClick = { eventPendingDelete = row.event }
                            )
                            is DayScheduleItem.TaskItem -> CalendarDayTaskRow(
                                task = row.task,
                                startMillis = row.startMillis,
                                onTaskClick = { onTaskClick(row.task) }
                            )
                        }
                    }
                }
            }

        // Design fix 5 — "Schedule a task" (prototype scr-calendar):
        // the drag intro, the dragchips (the S2-2 strip's tasks),
        // the free slots (the first is the suggested slot) and the
        // note, above the established suggested-focus row + Block
        // time button. Design Batch 5 (C12, D5): the card ALWAYS
        // renders — a full day no longer makes the section vanish.
        // The empty state reuses the existing intro + note strings
        // (no new copy); chips still show when tasks are plannable
        // (drag-to-grid keeps working), slots and the suggested
        // row only when a slot exists.
        Spacer(modifier = Modifier.height(22.dp))
        Text(
            text = stringResource(R.string.calendar_schedule_task),
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = NudgyCharcoal,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 2.dp, end = 2.dp, bottom = 10.dp)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = NudgyTokens.cardRadius,
            color = NudgyCard,
            border = androidx.compose.foundation.BorderStroke(1.dp, NudgyCardBorder)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                // The prototype's intro (.small 13/1.5 sub), verbatim:
                // tap a task, then tap a slot — or drag the chip
                // into the grid below.
                Text(
                    text = stringResource(R.string.calendar_schedule_hint),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        lineHeight = 19.5.sp
                    ),
                    color = NudgyMuted
                )
                // The dragchips: the S2-2 strip's tasks (due today
                // with no slot yet, plus Anytime). A tap selects the
                // chip for tap-tap scheduling; a long-press drags it
                // into the grid through the shared drag callbacks.
                if (stripTasks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            // C13: prototype .chiprow padding 3/2,
                            // inside the scroll content.
                            .padding(horizontal = 2.dp, vertical = 3.dp)
                            .testTag("schedule_chips"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        stripTasks.forEach { task ->
                            ScheduleDragChip(
                                task = task,
                                isSelected = selectedScheduleTask?.id == task.id,
                                isDragging = drag?.taskId == task.id,
                                onSelect = {
                                    selectedScheduleTask =
                                        if (selectedScheduleTask?.id == task.id) null else task
                                },
                                onDragStart = onCalendarDragStart,
                                onDragMove = onCalendarDragMove,
                                onDragEnd = onCalendarDragEnd,
                                onDragCancel = onCalendarDragCancel
                            )
                        }
                    }
                }
                // The free slots: the first is the suggested slot.
                // A tap with a chip selected schedules that task
                // there through the drop path (the ViewModel owns
                // the busy-slot warn); with no chip selected the
                // tap does nothing — the intro says how it works.
                if (freeSlotStarts.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(if (stripTasks.isNotEmpty()) 12.dp else 10.dp))
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("schedule_slots")
                    ) {
                        // C14: a picked chip arms every slot
                        // (prototype .slot.filled).
                        val slotsArmed = selectedScheduleTask != null
                        freeSlotStarts.forEachIndexed { index, slotStart ->
                            Surface(
                                onClick = {
                                    val selected = selectedScheduleTask
                                    if (selected != null) {
                                        selectedScheduleTask = null
                                        onDropTask(selected, slotStart)
                                    }
                                },
                                shape = NudgyTokens.smallRadius,
                                color = if (slotsArmed) NudgyTealSoft else NudgySlotBackground,
                                border = if (slotsArmed) {
                                    androidx.compose.foundation.BorderStroke(1.5.dp, NudgyPrimary)
                                } else {
                                    null
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (slotsArmed) {
                                            Modifier
                                        } else {
                                            Modifier.dashedRoundedBorder(
                                                color = NudgyDashedBorder,
                                                cornerRadius = 14.dp,
                                                strokeWidth = 1.5.dp
                                            )
                                        }
                                    )
                                    .testTag("schedule_slot_$index")
                            ) {
                                Text(
                                    text = stringResource(R.string.calendar_free_slot, timeFormatter.format(slotStart)),
                                    fontSize = 13.5.sp,
                                    fontWeight = if (slotsArmed) FontWeight.Medium else FontWeight.Normal,
                                    color = if (slotsArmed) NudgyCharcoal else NudgyMuted,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.calendar_free_slots_note),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = NudgyMuted
                )
                // The established suggested-focus row + Block time
                // button (C15, kept restyled: a divider sets the
                // extra row into the card rhythm; the suggested
                // slot is the first free slot above).
                if (suggestedSlot != null) {
                    // Design fix 16 (C7) — one shared range format:
                    // meridiem once, on the end ("2:00 – 2:45 PM").
                    val suggestedRange = formatTimeRange(suggestedStart, suggestedEnd)
                    Spacer(modifier = Modifier.height(14.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(NudgyCardBorder)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.calendar_suggested_focus),
                                style = MaterialTheme.typography.labelSmall,
                                color = NudgyPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (hasBlockedSuggestedTime) stringResource(R.string.calendar_blocked_range, suggestedRange) else suggestedRange,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = NudgyCharcoal
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (hasBlockedSuggestedTime) stringResource(R.string.calendar_focus_added) else pluralStringResource(R.plurals.calendar_minutes_free, suggestedDuration, suggestedDuration),
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                                color = NudgyMuted
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        // i18n follow-up PR-3 (D-10) — the created
                        // event's title is a resource, not a literal:
                        // stringResource cannot run inside onClick,
                        // so it is hoisted here.
                        val deepFocusSessionTitle = stringResource(R.string.calendar_deep_focus_session)
                        Button(
                            onClick = {
                                if (!isBlockingTime && !hasBlockedSuggestedTime) {
                                    isBlockingTime = true
                                    onBlockFocusTime(suggestedStart, suggestedEnd, deepFocusSessionTitle)
                                }
                            },
                            enabled = !hasBlockedSuggestedTime && !isBlockingTime,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NudgyPrimary,
                                disabledContainerColor = NudgyTealSoft,
                                disabledContentColor = NudgyTealDark
                            ),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text(
                                text = if (hasBlockedSuggestedTime) stringResource(R.string.calendar_blocked) else stringResource(R.string.calendar_block_time),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = if (hasBlockedSuggestedTime) NudgyTealDark else Color.White
                                )
                            )
                        }
                    }
                }
            }
        }

        // (No bottom clearance spacer: the floating mascot button is gone;
        // Scaffold innerPadding + navigationBarsPadding handle the nav bar.)

        Spacer(modifier = Modifier.height(22.dp))

        // Sprint 2-2 — drag-to-slot: the strip above the day grid.
        // The drag callbacks are the shared hoisted ones (design
        // fix 5) — the Schedule card's chips use the same four.
        CalendarTaskStrip(
            tasks = stripTasks,
            draggingTaskId = drag?.taskId,
            onDragStart = onCalendarDragStart,
            onDragMove = onCalendarDragMove,
            onDragEnd = onCalendarDragEnd,
            onDragCancel = onCalendarDragCancel
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Sprint 2-2 — the day time-grid.
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = NudgyCard,
            border = androidx.compose.foundation.BorderStroke(1.dp, NudgyCardBorder)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Design fix 16 (C9-2) — the "TIME GRID" / "Your day,
                // hour by hour" headings are not in the prototype; the
                // grid itself stays (drag-to-slot target, Sprint 2-2).
                CalendarHourGrid(
                    dayStartMillis = dayStartMillis,
                    events = displayEvents,
                    placedTasks = placedTasks,
                    highlight = if (drag?.slotStartMillis != null) {
                        drag.slotStartMillis to drag.durationMinutes
                    } else {
                        // Sprint 2-4 — the date link's slot (null when
                        // the link had no `t`, or after any manual move).
                        linkHighlight
                    },
                    modifier = Modifier.onGloballyPositioned { gridCoords = it }
                )
            }
        }
    }
    // Floating preview under the finger while dragging (the Board's
    // pattern): centred on the pointer, clamped inside the viewport.
    val draggedTask = drag?.let { d -> stripTasks.firstOrNull { it.id == d.taskId } }
    if (drag != null && draggedTask != null) {
        Surface(
            modifier = Modifier
                .offset {
                    val x = (drag.pointerViewport.x - previewHalfWidthPx).roundToInt()
                        .coerceIn(0, (viewportSize.width - previewWidthPx).roundToInt().coerceAtLeast(0))
                    val y = (drag.pointerViewport.y - previewYOffsetPx).roundToInt().coerceAtLeast(0)
                    IntOffset(x, y)
                }
                .width(200.dp)
                .testTag("calendar_drag_preview"),
            // Design Batch 5 (C21) — bcard radius 16.
            shape = NudgyTokens.boardRadius,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 6.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, NudgyCardBorder)
        ) {
            Text(
                text = draggedTask.title,
                style = MaterialTheme.typography.titleMedium,
                color = NudgyCharcoal,
                maxLines = 2,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
            )
        }
    }
    }

    // Sprint 2-2 — the busy-slot dialog (Q3(a)).
    if (pendingConflict != null) {
        CalendarBusySlotDialog(
            pending = pendingConflict,
            onAccept = onAcceptSuggestedSlot,
            onDismiss = onDismissConflict
        )
    }

        // Delete confirmation: one tap used to delete instantly — and for a
        // repeating event the repository deletes by the series-level Google
        // id, so a single occurrence tap wiped the whole series from Google
        // Calendar. Always confirm, and say plainly when a series is involved.
        eventPendingDelete?.let { pending ->
            val isSeries = pending.googleCalendarEventId != null &&
                events.count { it.googleCalendarEventId == pending.googleCalendarEventId } > 1
            // Design Fix Batch 4: shared dialog shell; destructive
            // confirm keeps the approved red (D3).
            NudgyDialog(
                onDismissRequest = { eventPendingDelete = null },
                title = stringResource(R.string.calendar_delete_event_title),
                text = when {
                    isSeries -> stringResource(R.string.calendar_delete_series_body, pending.title)
                    pending.googleCalendarEventId != null -> stringResource(R.string.calendar_delete_google_body, pending.title)
                    else -> stringResource(R.string.calendar_delete_body, pending.title)
                },
                dismissButton = {
                    NudgyPillButton(
                        text = stringResource(R.string.common_cancel),
                        onClick = { eventPendingDelete = null },
                        modifier = Modifier.fillMaxWidth(),
                        variant = NudgyPillButtonVariant.Ghost
                    )
                },
                confirmButton = {
                    NudgyPillButton(
                        text = stringResource(R.string.common_delete),
                        onClick = {
                            onDeleteEvent(pending.id)
                            eventPendingDelete = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        variant = NudgyPillButtonVariant.Destructive
                    )
                }
            )
        }


    if (showAddEventDialog || eventPendingEdit != null || eventPendingInsert != null) {
        // Sprint 2-1 (Q8(a)): when opened from an event card, the dialog
        // is an EDIT — prefilled from the event (title / location /
        // duration / type / start time on the event's own day; the date
        // itself is not editable). Otherwise it is a CREATE.
        // Sprint 2-4: a create-event intent opens the same dialog as a
        // CREATE prefilled from the intent (title / location / begin /
        // end) — same fields, same save path.
        val editingEvent = eventPendingEdit
        val insert = eventPendingInsert
        var eventTitle by remember(editingEvent, insert) {
            mutableStateOf(insert?.title ?: editingEvent?.title ?: "")
        }
        var eventLocation by remember(editingEvent, insert) {
            mutableStateOf(insert?.location ?: editingEvent?.locationOrLink ?: "")
        }
        var selectedDurationMinutes by remember(editingEvent, insert) {
            mutableIntStateOf(
                insert?.let { ins ->
                    if (ins.beginMillis != null && ins.endMillis != null) {
                        ((ins.endMillis - ins.beginMillis) / 60_000L).toInt().coerceAtLeast(5)
                    } else {
                        null
                    }
                }
                    ?: editingEvent?.let { ((it.endEpochMillis - it.startEpochMillis) / 60_000L).toInt().coerceAtLeast(5) }
                    ?: 30
            )
        }
        var eventType by remember(editingEvent) { mutableStateOf(editingEvent?.eventType ?: "MEETING") }

        // Start time defaults: Current hour + 1 rounded to :00, or 10:00 AM
        val now = Calendar.getInstance()
        val defaultHour = now.get(Calendar.HOUR_OF_DAY).let { if (it in 7..21) (it + 1) % 24 else 10 }
        val editingCal = editingEvent?.let { Calendar.getInstance().apply { timeInMillis = it.startEpochMillis } }
        val insertCal = insert?.beginMillis?.let { Calendar.getInstance().apply { timeInMillis = it } }
        var selectedHour by remember(editingEvent, insert) {
            mutableIntStateOf(editingCal?.get(Calendar.HOUR_OF_DAY) ?: insertCal?.get(Calendar.HOUR_OF_DAY) ?: defaultHour)
        }
        var selectedMinute by remember(editingEvent, insert) {
            mutableIntStateOf(editingCal?.get(Calendar.MINUTE) ?: insertCal?.get(Calendar.MINUTE) ?: 0)
        }
        var showTimePicker by remember { mutableStateOf(false) }

        // i18n follow-up PR-3 (§2.6.5) — the AM/PM marker comes from
        // the locale's DateFormatSymbols, never a hardcoded "AM"/"PM".
        // EN output is identical ("9:00 AM"); %d renders locale
        // digits in bn. The range helper (formatTimeRange, domain)
        // already formats through SimpleDateFormat with the default
        // locale, so only this local helper needed the fix.
        fun formatTimeStr(h: Int, m: Int): String {
            val amPm = DateFormatSymbols.getInstance(Locale.getDefault()).amPmStrings
            val marker = if (h < 12) amPm[0] else amPm[1]
            val displayH = when {
                h == 0 -> 12
                h > 12 -> h - 12
                else -> h
            }
            return String.format(Locale.getDefault(), "%d:%02d %s", displayH, m, marker)
        }

        val totalEndMins = selectedHour * 60 + selectedMinute + selectedDurationMinutes
        val endHour = (totalEndMins / 60) % 24
        val endMinute = totalEndMins % 60
        val scheduleSummary = "${formatTimeRange(selectedHour, selectedMinute, endHour, endMinute)} (${pluralStringResource(R.plurals.duration_minutes, selectedDurationMinutes, selectedDurationMinutes)})"

        // Design Fix Batch 4: shared dialog shell only — the form
        // content below is unchanged (Calendar content = Batch 5).
        // The shell caps at 88% without scrolling, so the form
        // column takes the leftover height and scrolls itself.
        NudgyDialog(
            onDismissRequest = { showAddEventDialog = false; eventPendingEdit = null; eventPendingInsert = null },
            title = stringResource(if (editingEvent != null) R.string.calendar_edit_event else R.string.calendar_schedule_event),
            dismissButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { showAddEventDialog = false; eventPendingEdit = null; eventPendingInsert = null },
                    modifier = Modifier.fillMaxWidth(),
                    variant = NudgyPillButtonVariant.Ghost
                )
            },
            confirmButton = {
                NudgyPillButton(
                    text = stringResource(if (editingEvent != null) R.string.common_save else R.string.common_add),
                    onClick = {
                        if (eventTitle.isNotBlank()) {
                            // Edit keeps the event's own day; a
                            // create-event intent keeps its begin day;
                            // a plain create uses the selected day. The
                            // date is not editable.
                            val baseEpoch = editingEvent?.startEpochMillis
                                ?: insert?.beginMillis
                                ?: daysList.getOrNull(selectedDayIndex)?.epochMillis
                                ?: System.currentTimeMillis()
                            val eventStartCal = Calendar.getInstance().apply {
                                timeInMillis = baseEpoch
                                set(Calendar.HOUR_OF_DAY, selectedHour)
                                set(Calendar.MINUTE, selectedMinute)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }
                            val startMillis = eventStartCal.timeInMillis
                            val endMillis = startMillis + (selectedDurationMinutes * 60 * 1000L)

                            if (editingEvent != null) {
                                onUpdateEvent(
                                    editingEvent.id,
                                    eventTitle.trim(),
                                    startMillis,
                                    endMillis,
                                    eventLocation.trim().ifEmpty { null },
                                    eventType
                                )
                                eventPendingEdit = null
                            } else {
                                onAddEvent(
                                    eventTitle.trim(),
                                    startMillis,
                                    endMillis,
                                    eventLocation.trim().ifEmpty { null },
                                    eventType
                                )
                                showAddEventDialog = false
                                eventPendingInsert = null
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = eventTitle.isNotBlank()
                )
            }
        ) {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .imePadding(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Design Batch 5 (C19, D9a) — placeholder-only
                    // fields (B4 D5): no floating label; the hint
                    // is the field's visible name until filled.
                    OutlinedTextField(
                        value = eventTitle,
                        onValueChange = { eventTitle = it },
                        placeholder = { Text(stringResource(R.string.calendar_event_name_hint), color = NudgyDim) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                        // Sprint 6-4 (step 2f) — test seam: the deep-link
                        // test asserts the dialog opened for THIS event
                        // by reading the prefilled title field (the
                        // title text also sits on the event row behind
                        // the dialog, so text alone is ambiguous).
                        modifier = Modifier.fillMaxWidth().testTag("edit_event_title_field"),
                        shape = NudgyTokens.fieldRadius,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NudgyPrimary,
                            unfocusedBorderColor = NudgyFieldBorder
                        ),
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = eventLocation,
                        onValueChange = { eventLocation = it },
                        placeholder = { Text(stringResource(R.string.calendar_location_hint), color = NudgyDim) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                        modifier = Modifier.fillMaxWidth(),
                        shape = NudgyTokens.fieldRadius,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NudgyPrimary,
                            unfocusedBorderColor = NudgyFieldBorder
                        ),
                        singleLine = true
                    )

                    // START TIME SELECTOR
                    Text(stringResource(R.string.calendar_start_time), style = MaterialTheme.typography.labelSmall, color = NudgyMuted)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .background(NudgyChipBackground)
                            .border(1.dp, NudgyCardBorder, MaterialTheme.shapes.medium)
                            .clickable { showTimePicker = true }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = NudgyIcons.Clock,
                                contentDescription = stringResource(R.string.calendar_pick_time_cd),
                                tint = NudgyPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = formatTimeStr(selectedHour, selectedMinute),
                                style = MaterialTheme.typography.titleMedium,
                                color = NudgyCharcoal
                            )
                        }
                        Text(
                            text = stringResource(R.string.calendar_tap_to_pick),
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = NudgyAccent
                        )
                    }

                    // Quick Time Preset Chips — labels come from
                    // formatTimeStr (§2.6.5), never hardcoded "9:00 AM".
                    // Design Batch 5 (C19): shared NudgyChip 36dp
                    // in a prototype .chiprow (intrinsic width,
                    // horizontal scroll) — equal-weight quarters
                    // cannot fit the chip padding + a time label
                    // inside the dialog at 360dp.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 2.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(9 to 0, 11 to 0, 14 to 0, 16 to 0).forEach { pair ->
                            NudgyChip(
                                label = formatTimeStr(pair.first, pair.second),
                                selected = selectedHour == pair.first && selectedMinute == pair.second,
                                onClick = {
                                    selectedHour = pair.first
                                    selectedMinute = pair.second
                                }
                            )
                        }
                    }

                    Text(stringResource(R.string.calendar_duration), style = MaterialTheme.typography.labelSmall, color = NudgyMuted)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 2.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(15, 30, 45, 60).forEach { mins ->
                            NudgyChip(
                                label = pluralStringResource(R.plurals.duration_minutes, mins, mins),
                                selected = selectedDurationMinutes == mins,
                                onClick = { selectedDurationMinutes = mins }
                            )
                        }
                    }

                    // Schedule Time Slot Summary
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = NudgyTealSoft
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.calendar_slot_summary, scheduleSummary),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = NudgyCharcoal
                            )
                        }
                    }

                    Text(stringResource(R.string.calendar_type), style = MaterialTheme.typography.labelSmall, color = NudgyMuted)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "MEETING" to stringResource(R.string.calendar_type_meeting),
                            "FOCUS_TIME" to stringResource(R.string.calendar_type_focus_time)
                        ).forEach { (typeKey, typeLabel) ->
                            NudgyChip(
                                label = typeLabel,
                                selected = eventType == typeKey,
                                onClick = { eventType = typeKey },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
        }

        if (showTimePicker) {
            // Design Fix Batch 4 (D9): shared picker — title and
            // 12/24h now follow the shared dialog (locale), not
            // this site's old forced-12h inline copy.
            NudgyTimePickerDialog(
                initialHour = selectedHour,
                initialMinute = selectedMinute,
                onTimeSelected = { hour, minute ->
                    selectedHour = hour
                    selectedMinute = minute
                    showTimePicker = false
                },
                onDismiss = { showTimePicker = false }
            )
        }
    }
}

/**
 * Sprint 7 — Month/Week seg (prototype scr-calendar): the Tasks
 * two-pill shape (PR #132) — a nudgy_track pill track, the selected
 * pill a white card with a soft shadow and an ink label, the other
 * muted (mirrors the old TodayTabButton (removed in simplification S2)). 2026-11-28 theme teal fix: the old
 * teal fill + cream label was wrong — the prototype's .seg .on is
 * white, not teal. Local state only.
 */
@Composable
private fun CalendarViewModeSeg(
    viewMode: CalendarViewMode,
    onModeChange: (CalendarViewMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = colorResource(R.color.nudgy_track),
                shape = CircleShape
            )
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        CalendarViewMode.entries.forEach { mode ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 38.dp)
                    .then(
                        if (viewMode == mode) {
                            // G10: prototype 0 1px 4px soft shadow ≈ 1dp.
                            Modifier.shadow(1.dp, CircleShape)
                        } else {
                            Modifier
                        }
                    )
                    .background(
                        color = if (viewMode == mode) {
                            NudgyCard
                        } else {
                            Color.Transparent
                        },
                        shape = CircleShape
                    )
                    .clickable { onModeChange(mode) }
                    .testTag("calendar_view_${mode.name.lowercase()}")
            ) {
                Text(
                    text = stringResource(if (mode == CalendarViewMode.MONTH) R.string.calendar_view_month else R.string.calendar_view_week),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (viewMode == mode) {
                        NudgyCharcoal
                    } else {
                        NudgyMuted
                    }
                )
            }
        }
    }
}

/**
 * Sprint 7 — month grid card (prototype scr-calendar): a white card
 * with the Mon–Sun header, a 7-column grid of the selected day's
 * month (Monday-start, from monthGridCells), a dot under days that
 * have tasks or events, and the prototype's note under the grid.
 * Dim days (the next/previous month's) stay tappable: tapping any
 * day reuses jumpToDay, so the grid's month follows the selection.
 *
 * Design Batch 5 (C6): today = teal fill / white / 700, selected =
 * 2dp inset outline at normal weight (both when today is selected).
 * Internal + [todayMillis] seam so the Batch 5 Paparazzi specimen
 * can render a fixed day deterministically; null in production.
 */
@Composable
internal fun MonthGridCard(
    selectedDayMillis: Long,
    daysWithItems: Set<Long>,
    onDayClick: (Long) -> Unit,
    todayMillis: Long? = null
) {
    val cells = remember(selectedDayMillis) { monthGridCells(selectedDayMillis) }
    val selectedStart = startOfDayMillis(selectedDayMillis)
    val todayStart = startOfDayMillis(todayMillis ?: System.currentTimeMillis())
    // Weekday labels, Monday first, in the device locale.
    val weekdayLabels = remember {
        val monday = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        }
        val fmt = SimpleDateFormat("EEE", Locale.getDefault())
        (0 until 7).map { i ->
            val day = Calendar.getInstance().apply {
                timeInMillis = monday.timeInMillis
                add(Calendar.DAY_OF_MONTH, i)
            }
            fmt.format(day.time)
        }
    }
    val dateTagFormat = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("calendar_month_grid"),
        shape = NudgyTokens.cardRadius,
        color = NudgyCard,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, NudgyCardBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // C7: prototype .calgrid gap 4 (rows + columns) and
            // .dow padding 6/0.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                weekdayLabels.forEach { label ->
                    Text(
                        text = label,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = NudgyMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 6.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            cells.chunked(7).forEachIndexed { weekIndex, week ->
                if (weekIndex > 0) {
                    Spacer(modifier = Modifier.height(4.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    week.forEach { cell ->
                        val isSelected = cell.dayStartMillis == selectedStart
                        val isToday = cell.dayStartMillis == todayStart
                        val dayTag = dateTagFormat.format(Date(cell.dayStartMillis))
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(NudgyTokens.calendarDayRadius)
                                .background(
                                    color = if (isToday) {
                                        NudgyPrimary
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .then(
                                    // Selected: 2dp outline drawn
                                    // inside the cell (no layout
                                    // shift), also over today's fill.
                                    if (isSelected) {
                                        Modifier.border(
                                            width = 2.dp,
                                            color = NudgyPrimary,
                                            shape = NudgyTokens.calendarDayRadius
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable { onDayClick(cell.dayStartMillis) }
                                .testTag("calendar_month_day_$dayTag")
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "${cell.dayOfMonth}",
                                    fontSize = 14.sp,
                                    fontWeight = if (isToday) {
                                        FontWeight.Bold
                                    } else {
                                        FontWeight.Normal
                                    },
                                    color = when {
                                        isToday -> Color.White
                                        !cell.isInMonth -> NudgyDim
                                        else -> NudgyCharcoal
                                    }
                                )
                                // The 6 dp slot is always reserved so
                                // the numbers stay aligned; days without
                                // items get a transparent spacer.
                                if (cell.dayStartMillis in daysWithItems) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(
                                                // D8 partial: daysWithItems
                                                // merges events + tasks in
                                                // the ViewModel, so the
                                                // cell cannot tell an
                                                // event-only day — the dot
                                                // stays teal (white on
                                                // today's fill).
                                                color = if (isToday) {
                                                    Color.White
                                                } else {
                                                    NudgyPrimary
                                                }
                                            )
                                            .testTag("calendar_month_dot_$dayTag")
                                    )
                                } else {
                                    Spacer(modifier = Modifier.size(6.dp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.calendar_grid_note),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = NudgyMuted,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
        }
    }
}

/**
 * Design fix 5 — the priority dot color, byte-identical to
 * TasksScreen's private priorityDotColor (HIGH coral, MEDIUM teal,
 * LOW muted). A private copy here: the mapping is a @Composable
 * (colorResource), and TasksScreen's copy is private to that file.
 */

/**
 * Design fix 5 — one day-task row in the prototype's .task shape
 * (scr-calendar #dayEvents): a 9dp pdot in the task's priority color
 * (the established priorityDotColor mapping — HIGH coral, MEDIUM
 * teal, LOW muted), a 15.5sp/500 title, and a meta FlowRow (time
 * range + "Task · N min" chip). The time range is the task's start
 * to start + estimate; a task with NO estimate shows only its start
 * time and the chip reads "Task" — no minutes are invented. The
 * testTag lives ON the clickable Surface (a tag inside a clickable
 * is invisible in the merged semantics tree); a tap opens the task
 * detail through the Search open-task pattern (NavHost sets
 * searchOpenTaskId and navigates to Tasks).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalendarDayTaskRow(
    task: TaskEntity,
    startMillis: Long,
    onTaskClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val endMillis = task.estimatedMinutes?.let { startMillis + it * 60_000L }
    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    Surface(
        onClick = onTaskClick,
        modifier = modifier
            .fillMaxWidth()
            .testTag("calendar_task_row_${task.id}"),
        // Design Batch 5 (C10) — prototype .task: radius 18,
        // padding 14, gap 12, flex-start, pdot mt 6, title wraps,
        // meta mt 5 gap 6/10. The 1dp border stays (TH-4 flat
        // substitute for the prototype shadow).
        shape = NudgyTokens.rowRadius,
        color = NudgyCard,
        border = androidx.compose.foundation.BorderStroke(1.dp, NudgyCardBorder)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // pdot: priority color (TasksScreen's established mapping).
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(priorityDotColor(task.priority))
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = NudgyCharcoal
                )
                FlowRow(
                    modifier = Modifier.padding(top = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (endMillis != null) {
                            formatTimeRange(startMillis, endMillis)
                        } else {
                            timeFormatter.format(startMillis)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = NudgyMuted
                    )
                    CalendarTagChip(
                        text = task.estimatedMinutes?.let {
                            stringResource(
                                R.string.calendar_task_minutes,
                                pluralStringResource(R.plurals.duration_minutes, it, it)
                            )
                        } ?: stringResource(R.string.calendar_task_label)
                    )
                }
            }
        }
    }
}

/**
 * Design fix 5 — the prototype's .dragchip (scr-calendar): a white
 * 999dp pill with a line border, the task title at 13.5sp/500.
 * A tap selects it for tap-tap scheduling (selected = teal-soft
 * fill + teal border); a long-press drags it into the grid through
 * the shared S2-2 callbacks. Tap and drag coexist in separate
 * pointerInput blocks: the tap detector fires on a quick tap-up,
 * the drag detector claims the stream after a long-press. While
 * dragging the chip dims to 0.35 alpha, like the strip cards.
 */
@Composable
private fun ScheduleDragChip(
    task: TaskEntity,
    isSelected: Boolean,
    isDragging: Boolean,
    onSelect: () -> Unit,
    onDragStart: (task: TaskEntity, offsetInCard: Offset, cardCoords: LayoutCoordinates?) -> Unit,
    onDragMove: (dragAmount: Offset, uptimeMillis: Long) -> Unit,
    onDragEnd: (task: TaskEntity) -> Unit,
    onDragCancel: (task: TaskEntity) -> Unit
) {
    var chipCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // i18n follow-up PR-3 — stringResource cannot run inside the
    // semantics block below, so the TalkBack action label is hoisted.
    val selectLabel = stringResource(R.string.calendar_select_task, task.title)
    Surface(
        modifier = Modifier
            .graphicsLayer { alpha = if (isDragging) 0.35f else 1f }
            .onGloballyPositioned { chipCoords = it }
            .pointerInput(task.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { offsetInCard ->
                        onDragStart(task, offsetInCard, chipCoords)
                    },
                    onDrag = { change, dragAmount ->
                        onDragMove(dragAmount, change.uptimeMillis)
                    },
                    onDragEnd = { onDragEnd(task) },
                    onDragCancel = { onDragCancel(task) }
                )
            }
            .pointerInput(task.id) {
                detectTapGestures(onTap = { onSelect() })
            }
            .semantics {
                // The tap's accessibility action: a real finger tap
                // goes through detectTapGestures above; this action is
                // the TalkBack / test path (performClick) for the same
                // selection. The two paths never fire together — a
                // touch tap never invokes a semantics action.
                onClick(label = selectLabel) {
                    onSelect()
                    true
                }
            }
            .testTag("schedule_chip_${task.id}"),
        shape = RoundedCornerShape(999.dp),
        color = if (isSelected) colorResource(R.color.nudgy_teal_soft) else NudgyCard,
        border = androidx.compose.foundation.BorderStroke(
            1.5.dp,
            if (isSelected) colorResource(R.color.nudgy_teal) else NudgyCardBorder
        )
    ) {
        // C13: prototype .dragchip min-height 38, padding 8/13.
        Box(
            modifier = Modifier
                .heightIn(min = 38.dp)
                .padding(horizontal = 13.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = task.title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = NudgyCharcoal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Design fix 5 — the "Week of …" title (prototype scr-calendar
 * #weekView): same month → "Week of Nov 16 – 22"; cross-month →
 * "Week of Nov 30 – Dec 6". The Monday is the strip week's first day.
 *
 * i18n follow-up PR-3 — one format key for both variants: the end is
 * a locale-formatted string (bare day number in the same month,
 * "MMM d" across months), so the year/month question in the brief
 * §2.3 needs no second key. @Composable so stringResource can
 * resolve the locale; the call site is already composable.
 */
@Composable
private fun weekTitle(weekMondayMillis: Long): String {
    val startCal = Calendar.getInstance().apply { timeInMillis = weekMondayMillis }
    val endCal = Calendar.getInstance().apply {
        timeInMillis = weekMondayMillis
        add(Calendar.DAY_OF_MONTH, 6)
    }
    val monthDay = SimpleDateFormat("MMM d", Locale.getDefault())
    val dayOnly = SimpleDateFormat("d", Locale.getDefault())
    return if (startCal.get(Calendar.MONTH) == endCal.get(Calendar.MONTH)) {
        stringResource(
            R.string.calendar_week_of,
            monthDay.format(startCal.time),
            dayOnly.format(endCal.time)
        )
    } else {
        stringResource(
            R.string.calendar_week_of,
            monthDay.format(startCal.time),
            monthDay.format(endCal.time)
        )
    }
}

/**
 * Design fix 5 — one week-card row's time (prototype scr-calendar
 * #weekView kv rows): "Mon 16 · 9:00 AM".
 */
private fun weekRowTime(startMillis: Long): String {
    val day = SimpleDateFormat("EEE d", Locale.getDefault()).format(startMillis)
    val time = SimpleDateFormat("h:mm a", Locale.getDefault()).format(startMillis)
    return "$day · $time"
}

/**
 * Sprint 7-2b (Calendar-2) — one day-event row in the prototype's
 * .task shape (scr-calendar #dayEvents): a 9dp pdot, a 15.5sp/500
 * title, and a meta FlowRow (time range + tagchip + location when
 * present) on a white 18dp card. The testTag lives ON the clickable
 * Surface (a tag inside a clickable is invisible in the merged
 * semantics tree), and the tap target is the same as before: a tap
 * opens the edit dialog for personal events only (Sprint 2-1 Q8(a));
 * group rows are never edited from here.
 *
 * Disclosed deviations (design-only, no behavior change):
 * - The pdot follows the established event-type distinction
 *   (MEETING vs FOCUS_TIME) mapped onto the prototype's pdot
 *   palette — coral (NudgyPrimary) for meetings, muted for focus
 *   time. The entity carries NO priority, so no priority is
 *   invented; the old purple "other" dot had no prototype
 *   equivalent and is gone with the peach/lavender card colors.
 * - The tagchip is "Google Calendar event" for Google events; a
 *   "Task · N min" chip lives on the day-task rows (design fix 5,
 *   CalendarDayTaskRow) — tasks ARE projected into the day list
 *   now, a deliberate change to the S2 model approved with the
 *   fix-5 spec. Placed tasks still appear as blocks in the hour
 *   grid, which this task does not touch.
 * - The group name is a cream grp tagchip in the meta row
 *   (prototype .tagchip.grp), not the separate badge below the
 *   meta it used to be.
 * - The delete IconButton stays at the row end (personal events
 *   only): the prototype has no delete affordance, but this button
 *   is the screen's only delete entry point — removing it would
 *   be a behavior change, not a restyle.
 * - The prototype's shadow is the app's established 1px
 *   NudgyCardBorder line (same as the Search/Groups rows).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalendarDayEventRow(
    event: CalendarEventEntity,
    groupName: String?,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Design fix 16 (C7) — the range is formatted by the shared helper
    // (meridiem once, on the end); no separate start/end strings.
    Surface(
        modifier = modifier
            .fillMaxWidth()
            // Sprint 2-2: the grid renders the same event title as a
            // block, so the schedule row needs its own tag for tests.
            .testTag("schedule_event_${event.id}")
            .then(
                // Sprint 2-1 (Q8(a)): tap a personal event to edit
                // it. Group rows are never edited from here (same
                // rule as delete).
                if (event.groupId == null) Modifier.clickable { onEditClick() }
                else Modifier
            ),
        shape = RoundedCornerShape(18.dp),
        color = NudgyCard,
        border = androidx.compose.foundation.BorderStroke(1.dp, NudgyCardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            // Prototype .pdot: 9dp, 6dp below the row top so it
            // aligns with the title's first line.
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(
                        if (event.eventType == "MEETING") NudgyPrimary else NudgyMuted
                    )
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = event.title,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = NudgyCharcoal
                )
                // Prototype .meta: time + tagchip(s), wrapping to a
                // second line on narrow screens instead of clipping
                // (the old row put location + marker on one fixed
                // line). Location is kept — dropping it would lose
                // content the old row showed.
                FlowRow(
                    modifier = Modifier.padding(top = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = formatTimeRange(event.startEpochMillis, event.endEpochMillis),
                        fontSize = 12.5.sp,
                        color = NudgyMuted
                    )
                    if (event.isFromGoogleCalendar) {
                        CalendarTagChip(text = stringResource(R.string.calendar_google_event))
                    }
                    if (event.groupId != null) {
                        CalendarTagChip(
                            text = groupName ?: stringResource(R.string.group_name_fallback),
                            isGroup = true
                        )
                    }
                    val locationText = event.locationOrLink?.takeIf { it.isNotBlank() }
                    if (locationText != null) {
                        Text(
                            text = locationText,
                            fontSize = 12.5.sp,
                            color = NudgyMuted
                        )
                    }
                }
            }
            // Group v1: members never delete a group schedule from
            // here — only the creator, from the Groups tab, can
            // delete the shared item.
            if (event.groupId == null) {
                IconButton(
                    onClick = { onDeleteClick() },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = NudgyIcons.Trash,
                        contentDescription = stringResource(R.string.calendar_delete_event_cd),
                        tint = NudgyMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * Sprint 7-2b (Calendar-2) — the prototype's .tagchip: canvas
 * background, 1px line border, 999dp pill, 2/8dp padding, 11.5sp/500
 * muted text. The group variant (.tagchip.grp) is cream with a
 * #FBE3D3 border and ink text.
 */
@Composable
private fun CalendarTagChip(
    text: String,
    isGroup: Boolean = false,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (isGroup) colorResource(R.color.nudgy_cream) else NudgyCanvas
            )
            .border(
                1.dp,
                if (isGroup) colorResource(R.color.nudgy_cream_dark) else NudgyCardBorder,
                RoundedCornerShape(999.dp)
            )
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = if (isGroup) NudgyCharcoal else NudgyMuted
        )
    }
}
