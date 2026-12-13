package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.domain.formatMinutes
import com.nextgentool.nudgy.domain.formatTimeRange
import com.nextgentool.nudgy.domain.startOfDayMillis
import com.nextgentool.nudgy.domain.timeLabel
import com.nextgentool.nudgy.ui.components.DeleteErrorToastEffect
import com.nextgentool.nudgy.ui.components.NudgyTaskRow
import com.nextgentool.nudgy.ui.components.QuickAddTask
import com.nextgentool.nudgy.ui.components.SampleDeleteButton
import com.nextgentool.nudgy.ui.components.TaskRowContainer
import com.nextgentool.nudgy.ui.components.TaskRowMetaMode
import com.nextgentool.nudgy.ui.components.streakDaysLabel
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyChipBackground
import com.nextgentool.nudgy.ui.theme.NudgyIsDarkTheme
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.theme.NudgyDashedBorder
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.viewmodel.HabitViewModel
import com.nextgentool.nudgy.ui.viewmodel.TaskListItem
import com.nextgentool.nudgy.ui.viewmodel.TasksViewModel
import com.nextgentool.nudgy.ui.viewmodel.TodayTab
import com.nextgentool.nudgy.ui.viewmodel.TodayTimelineEntry
import com.nextgentool.nudgy.ui.viewmodel.TodayViewModel
import com.nextgentool.nudgy.ui.viewmodel.startOfTodayMillis
import com.nextgentool.nudgy.ui.components.NudgyIcons
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Sprint 1-2 — Today + Upcoming (Features 4, 15, 16).
 *
 * Layout (Sprint 7-2a, prototype scr-today): hero card (title + date
 * + Plan / Focus stacked in the left column + 104px donut) →
 * quick-add card → All
 * tasks / Templates ghost buttons → carry-over banner → Today |
 * Upcoming segmented control → Today pane (My Day seccard, plan
 * nudge banner, Timeline seccard with the now-line rail, This week
 * seccard with four statboxes) / Upcoming pane.
 *
 * - My Day (Q3) is Plan-picked tasks ONLY, the top section of the Today
 *   tab. A task the user did not pick never lands here. Sprint 7
 *   Q3(a) removed the List / Board / Matrix switcher: Board lives on
 *   the Tasks screen, Matrix gets its own screen later in the sprint
 *   — so My Day is a plain list here, no view-mode state at all.
 * - Timeline is the day's full schedule: every today-due task (picked
 *   or not) + today's calendar events, time-ordered, with a teal
 *   now-line. A task created after Plan — or left out of it — stays
 *   visible here instead of vanishing (the S1-1 device-test lesson).
 *   Unpicked today-due tasks are ALSO listed in Upcoming under "Today".
 * - The screen SCROLLS (S1-1 UI-FIX). Pills are single-line and scroll
 *   horizontally, never wrapping.
 * - "More in Nudgy" (S7-2b, prototype scr-today): Focus / Habits /
 *   Priority matrix tiles below the This-week card. Focus + Matrix
 *   navigate to their screens (Matrix access RETURNS here — the
 *   screen existed since PR #140 with no button reaching it);
 *   Habits scrolls Today to the Habits section below. The Widget
 *   tile and the Share-preview button are NOT here (disclosed
 *   deviations, decided by Tanvir 2026-11-27 on the PM's
 *   recommendation): the widget has no in-app destination (no
 *   Settings row, no pin flow — a new feature) and the app has no
 *   outbound share (the prototype button is a demo).
 *   The weekly review's task lists live on the WeeklyReview screen
 *   only — Today shows the four This-week statboxes + a button there.
 */
@Composable
fun TodayScreen(
    onPlanClick: () -> Unit,
    // Sprint 1-1: entry point to the Tasks list. Defaults to no-op so
    // older call sites keep compiling.
    onAllTasksClick: () -> Unit = {},
    // Sprint 7-2a — entry point to the Templates screen (prototype
    // ghost button next to All tasks). Defaults to no-op so older
    // call sites keep compiling.
    onTemplatesClick: () -> Unit = {},
    // Sprint 4-1: entry point to the Focus timer (Q10=(a)). Defaults
    // to no-op so older call sites keep compiling.
    onFocusClick: () -> Unit = {},
    // Sprint 7-2b: entry point to the Priority matrix screen
    // (prototype "More in Nudgy" tile). Defaults to no-op so older
    // call sites keep compiling.
    onMatrixClick: () -> Unit = {},
    // Design fix 2 — entry point to the Statistics screen
    // (prototype: the progress ring opens Statistics, JS
    // index.html:1729; "See full statistics" data-goto="stats").
    // Sprint 4-4's Q9=(a) (ring opens the weekly review) is
    // superseded by the prototype. Defaults to no-op so older
    // call sites keep compiling.
    onStatisticsClick: () -> Unit = {},
    // Sprint 6-5 (step 3b) — the widget "+" quick-add: the NavHost
    // passes the one-shot focus signal here; the QuickAddTask field
    // focuses on entry and consumes it. Defaults to no-op so older
    // call sites keep compiling.
    focusQuickAdd: Boolean = false,
    onFocusQuickAddConsumed: () -> Unit = {},
    // Sprint 1-1 fix: the Today quick-add (Feature 1) shares TasksViewModel
    // with TasksScreen — a separate instance scoped to this destination,
    // same singleton repository, so the guards (empty title, double-tap)
    // are identical.
    tasksViewModel: TasksViewModel = hiltViewModel(),
    // Sprint 1-2: Today/Upcoming/My Day/Timeline/carry-over state.
    todayViewModel: TodayViewModel = hiltViewModel(),
    // Sprint 4-2: the Habits section (spec §5, Q10=(a)). Passed in
    // from the NavHost; null in older call sites and in tests that do
    // not wire habits — the section is simply skipped then. It is
    // nullable (not a hiltViewModel() default) on purpose: the
    // existing Today tests omit this parameter, and a default would
    // evaluate hiltViewModel() in a non-Hilt Robolectric test.
    habitViewModel: HabitViewModel? = null
) {
    val uiState by todayViewModel.uiState.collectAsState()
    val tasksUiState by tasksViewModel.uiState.collectAsState()
    DeleteErrorToastEffect(tasksViewModel.deleteError)
    val scrollState = rememberScrollState()
    // Sprint 7-2b — the Habits tile scrolls Today to the Habits
    // section (no Habits screen exists). The section's and the
    // Column's LayoutCoordinates, evaluated FRESH at tap time —
    // never a cached Offset: the S1-4c lesson (TaskBoard) is that a
    // cached root Offset goes stale/wrong once the page is scrolled.
    // localToRoot is the 1.0-era API — Compose 1.7 (BOM 2024.09.00)
    // has NEITHER positionInParent() NOR positionInRoot() NOR
    // positionInWindow() (runs 1034–1036 failed compile on each).
    // The Column composes every child, so the section's coordinates
    // are measurable even while it sits below the fold.
    val scope = rememberCoroutineScope()
    var habitsCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var columnCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // Design Batch 7 (D5): an empty quick-add Save tap swaps the
    // hint line to the type-first copy (existing string, reused);
    // a successful create restores the standing hint.
    var quickAddEmptyHint by remember { mutableStateOf(false) }
    LaunchedEffect(tasksUiState.lastCreatedTaskId) {
        if (tasksUiState.lastCreatedTaskId != null) quickAddEmptyHint = false
    }
    val percent = if (uiState.todayTotal == 0) 0
    else uiState.doneCount * 100 / uiState.todayTotal
    // Sprint 7-2a — the prototype's soft teal: light uses the brand
    // token, dark uses the M3 tertiary tint (same family, readable
    // on the dark card). Used by the timeline blocks.
    val softBackground = if (NudgyIsDarkTheme) {
        MaterialTheme.colorScheme.tertiary
    } else {
        colorResource(R.color.nudgy_teal_soft)
    }
    // Prototype hero date line: "Monday, Nov 16 · 2 of 5 done".
    val todayLabel = SimpleDateFormat("EEEE, MMM d", Locale.getDefault())
        .format(Date())
    val heroDateLine = if (uiState.todayTotal > 0) {
        stringResource(
            R.string.today_hero_date_line,
            todayLabel,
            uiState.doneCount,
            uiState.todayTotal
        )
    } else {
        todayLabel
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyCanvas)
            .verticalScroll(scrollState)
            // Design Batch 7 (D10): prototype screen padding is
            // 6/18/110; the 110 compensates the prototype's overlay
            // nav, which the app does not have (Scaffold chrome), so
            // top 6, sides 18, bottom 18 + the trailing Spacer 24.
            .padding(
                start = NudgyTokens.screenPadding,
                end = NudgyTokens.screenPadding,
                top = 6.dp,
                bottom = NudgyTokens.screenPadding
            )
            .onGloballyPositioned { columnCoords = it }
    ) {
        TodayHeroCard(
            dateLine = heroDateLine,
            percent = percent,
            onPlanClick = onPlanClick,
            onFocusClick = onFocusClick,
            onStatisticsClick = onStatisticsClick
        )
        // Plan nudge (Q7) — Sprint 7-2a: it lives inside the Today
        // tab, after My Day (prototype order), not above the
        // quick-add. See the Today pane below.
        // Quick-add card (prototype scr-today): label + field + Save.
        // The hint is reworded from the prototype's "land in My Day":
        // S1-2 — a quick-added task lands in the Timeline's Anytime
        // group, never in My Day (Plan-picked only).
        Spacer(modifier = Modifier.height(14.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = NudgyTokens.cardRadius,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = NudgyTokens.cardElevation,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = stringResource(R.string.today_quick_add_label),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = NudgyMuted,
                    letterSpacing = 0.52.sp
                )
                Spacer(modifier = Modifier.height(9.dp))
                val lastCreated = tasksUiState.items
                    .firstOrNull { it.task.id == tasksUiState.lastCreatedTaskId }
                QuickAddTask(
                    onCreate = { tasksViewModel.createTaskForToday(it) },
                    isCreating = tasksUiState.isCreating,
                    lastCreatedTask = lastCreated?.task,
                    onLastCreatedDue = { tasksViewModel.setLastCreatedDue(it) },
                    onLastCreatedPriority = { tasksViewModel.setLastCreatedPriority(it) },
                    onDismissLastCreated = { tasksViewModel.clearLastCreated() },
                    autofocus = focusQuickAdd,
                    onAutofocusConsumed = onFocusQuickAddConsumed,
                    showSaveButton = true,
                    // Design fix 12 (T-1) — the prototype's placeholder,
                    // Today only (the Tasks screen keeps "Add task").
                    placeholder = stringResource(R.string.today_quick_add_placeholder),
                    // D5: empty Save swaps the hint below (the
                    // field refocuses inside QuickAddTask).
                    onEmptySubmit = { quickAddEmptyHint = true }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        if (quickAddEmptyHint) {
                            R.string.group_quickadd_type_first
                        } else {
                            R.string.today_quick_add_hint
                        }
                    ),
                    fontSize = 12.5.sp,
                    color = NudgyMuted,
                    modifier = Modifier.padding(start = 2.dp)
                )
            }
        }
        // All tasks / Templates ghost buttons (prototype): equal
        // width, same navigation as before.
        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(
                icon = NudgyIcons.List,
                text = stringResource(R.string.today_all_tasks),
                onClick = onAllTasksClick,
                testTag = "all_tasks_button",
                modifier = Modifier.weight(1f)
            )
            GhostButton(
                icon = NudgyIcons.Grid,
                text = stringResource(R.string.templates_title),
                onClick = onTemplatesClick,
                testTag = "templates_button",
                modifier = Modifier.weight(1f)
            )
        }
        // Carry-over banner (Feature 16, Q2): yesterday's unfinished
        // tasks wait here — never moved automatically. Prototype
        // shape (white card, teal icon, subcopy) + the prototype's
        // title ("{N} unfinished from yesterday", the same string
        // resource Plan's banner uses) + its three buttons in order:
        // "Move to today" (teal), "Choose in Plan" (ghost → the Plan
        // screen, where the draft marks them "Carried over") and
        // "Dismiss" (ghost — hides the banner for today, the items
        // stay carried over). The per-item "Move" rows stay — the
        // established model, not flagged in the audit. The buttons
        // scroll horizontally like the prototype's .acts (flex
        // nowrap + overflow-x auto).
        if (uiState.carryOverItems.isNotEmpty() && !uiState.carryOverBannerDismissed) {
            Spacer(modifier = Modifier.height(16.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("carry_over_banner"),
                shape = NudgyTokens.cardRadius,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = NudgyTokens.cardElevation,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    Icon(
                        imageVector = NudgyIcons.Refresh,
                        contentDescription = null,
                        tint = colorResource(R.color.nudgy_teal),
                        modifier = Modifier
                            .size(22.dp)
                            .padding(top = 2.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                R.string.plan_carry_banner_title,
                                uiState.carryOverItems.size
                            ),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorResource(R.color.nudgy_ink)
                        )
                        Text(
                            text = stringResource(R.string.today_carry_over_hint),
                            fontSize = 13.5.sp,
                            // Prototype .small line-height 1.5.
                            lineHeight = 20.25.sp,
                            color = NudgyMuted,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                        Row(
                            modifier = Modifier
                                .padding(top = 10.dp)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { todayViewModel.moveCarryOverAll() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colorResource(R.color.nudgy_teal),
                                    contentColor = NudgyCard
                                ),
                                shape = CircleShape,
                                contentPadding = PaddingValues(
                                    horizontal = 14.dp,
                                    vertical = 7.dp
                                ),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 38.dp)
                                    .testTag("carry_over_move_all")
                            ) {
                                Text(
                                    text = stringResource(R.string.today_carry_over_move_all),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = NudgyCard
                                )
                            }
                            GhostSmallButton(
                                text = stringResource(R.string.today_carry_over_choose_in_plan),
                                onClick = onPlanClick,
                                testTag = "carry_over_choose_in_plan"
                            )
                            GhostSmallButton(
                                text = stringResource(R.string.focus_dismiss),
                                onClick = { todayViewModel.dismissCarryOverBanner() },
                                testTag = "carry_over_dismiss"
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            uiState.carryOverItems.forEach { item ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = item.task.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colorResource(R.color.nudgy_ink),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = stringResource(R.string.today_carry_over_move),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colorResource(R.color.nudgy_teal),
                                        modifier = Modifier
                                            .clickable { todayViewModel.moveCarryOverOne(item.task) }
                                            .padding(8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(18.dp))
        // Segmented control (prototype .seg): one pill container,
        // the selected tab a white pill with a shadow. Exactly two
        // tabs (Q3). Single-line pills.
        Surface(
            shape = CircleShape,
            color = if (NudgyIsDarkTheme) {
                NudgyChipBackground
            } else {
                colorResource(R.color.nudgy_track)
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(4.dp)
            ) {
                TodayTabButton(
                    label = stringResource(R.string.today_tab_today),
                    selected = uiState.tab == TodayTab.TODAY,
                    onClick = { todayViewModel.setTab(TodayTab.TODAY) },
                    modifier = Modifier.weight(1f).testTag("tab_today")
                )
                TodayTabButton(
                    label = stringResource(R.string.today_tab_upcoming_7days),
                    selected = uiState.tab == TodayTab.UPCOMING,
                    onClick = { todayViewModel.setTab(TodayTab.UPCOMING) },
                    modifier = Modifier.weight(1f).testTag("tab_upcoming")
                )
            }
        }
        Spacer(modifier = Modifier.height(22.dp))
        if (uiState.tab == TodayTab.TODAY) {
            // My Day — Plan-picked tasks only (Q3), top section, as a
            // prototype seccard. Sprint 7 Q3(a): no List / Board /
            // Matrix switcher — Board lives on the Tasks screen,
            // Matrix gets its own screen later in the sprint. The
            // rows are flat (dividers, no per-row card).
            SectionCard(modifier = Modifier.testTag("my_day_section")) {
                SectionHead(
                    title = stringResource(R.string.today_my_day),
                    meta = stringResource(R.string.today_my_day_meta)
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (uiState.isLoading) {
                    // Real loading only: one skeleton until the first emission.
                    NudgySkeletonRow()
                } else if (uiState.myDayItems.isEmpty()) {
                    // Prototype My Day empty: .small, margin 0 —
                    // no extra vertical padding inside the seccard.
                    Text(
                        text = stringResource(R.string.today_nothing_planned),
                        fontSize = 13.5.sp,
                        lineHeight = 20.25.sp,
                        color = NudgyMuted
                    )
                } else {
                    Column {
                        uiState.myDayItems.forEachIndexed { index, item ->
                            if (index > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outline,
                                    thickness = 1.dp
                                )
                            }
                            TodayTaskRow(
                                item = item,
                                timeLabel = myDayTimeLabel(item, stringResource(R.string.today_time_label)),
                                onToggle = { todayViewModel.toggleTask(item.task) },
                                onDeleteSample = { tasksViewModel.deleteTask(it) },
                                flat = true,
                                isFirst = index == 0,
                                isLast = index == uiState.myDayItems.lastIndex
                            )
                        }
                    }
                }
            }
            // Plan nudge (Q7): a light card, never auto-open. Shown
            // only while nothing is planned for today yet. Prototype
            // copy, English-first — including the draft clause:
            // the draft is auto-seeded from the repository
            // (PlanViewModel seeds it from carry-over + due-today),
            // so "Your draft is ready." is true before Plan is ever
            // opened. (Design fix 12, T-5 — the old comment claimed
            // a draft only exists once Plan has been opened; that was
            // the in-memory object, not the user's reality.)
            if (!uiState.isLoading && !uiState.hasPlannedToday) {
                Spacer(modifier = Modifier.height(20.dp))
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("plan_nudge_card"),
                    shape = NudgyTokens.cardRadius,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = NudgyTokens.cardElevation,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp)
                    ) {
                        Icon(
                            imageVector = NudgyIcons.Rocket,
                            contentDescription = null,
                            tint = colorResource(R.color.nudgy_teal),
                            modifier = Modifier
                                .size(22.dp)
                                .padding(top = 2.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.today_plan_nudge_title),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = NudgyCharcoal
                            )
                            Text(
                                text = stringResource(R.string.plan_nudge_body),
                                fontSize = 13.5.sp,
                                lineHeight = 20.25.sp,
                                color = NudgyMuted,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            Row(modifier = Modifier.padding(top = 10.dp)) {
                                SoftButton(
                                    text = stringResource(R.string.today_plan_nudge_open),
                                    onClick = onPlanClick
                                )
                            }
                        }
                    }
                }
            }
            // Timeline — the day's full schedule, as a prototype
            // seccard with the now-line rail. Hidden entirely when
            // there is nothing timed and nothing untimed (a blank box is
            // not a timeline — S1-1 UI-FIX rule, kept).
            if (uiState.timelineEntries.isNotEmpty() || uiState.untimedTodayItems.isNotEmpty()) {
                Spacer(modifier = Modifier.height(22.dp))
                SectionCard(modifier = Modifier.testTag("timeline_section")) {
                    SectionHead(
                        stringResource(R.string.today_timeline_title),
                        stringResource(R.string.today_timeline_meta)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    if (uiState.timelineEntries.isNotEmpty()) {
                        val railLineColor = MaterialTheme.colorScheme.outline
                        Box(
                            modifier = Modifier.drawBehind {
                                // The rail (prototype .tl::before): the
                                // vertical line runs behind the pips.
                                // drawBehind, not fillMaxHeight — the
                                // screen scrolls, so the height
                                // constraint here is unbounded.
                                val x = 67.dp.toPx()
                                drawLine(
                                    color = railLineColor,
                                    start = Offset(x, 6.dp.toPx()),
                                    end = Offset(x, size.height - 6.dp.toPx()),
                                    strokeWidth = 2.dp.toPx()
                                )
                            }
                        ) {
                            // Prototype rhythm is per-row, not
                            // uniform: .tl-row padding-bottom 14,
                            // .tl-now margin 2/0/14.
                            Column {
                                uiState.timelineEntries.forEach { entry ->
                                    when (entry) {
                                        is TodayTimelineEntry.TaskBlock -> {
                                            // D11: single-meridiem
                                            // range ("7:00 – 7:30 AM").
                                            val baseMeta = formatTimeRange(
                                                entry.startMillis,
                                                entry.startMillis +
                                                    entry.durationMinutes * 60 * 1000L
                                            ) + " · ${formatMinutes(entry.durationMinutes)}"
                                            TimelineTaskBlock(
                                                item = entry.item,
                                                startMillis = entry.startMillis,
                                                metaLabel = if (entry.item.task.isCompleted) {
                                                    stringResource(
                                                        R.string.today_timeline_done_format,
                                                        baseMeta
                                                    )
                                                } else {
                                                    baseMeta
                                                },
                                                onToggle = { todayViewModel.toggleTask(entry.item.task) },
                                                onDeleteSample = { tasksViewModel.deleteTask(it) },
                                                softBackground = softBackground
                                            )
                                        }
                                        is TodayTimelineEntry.TaskPoint -> TimelineTaskPoint(
                                            item = entry.item,
                                            startMillis = entry.startMillis,
                                            onToggle = { todayViewModel.toggleTask(entry.item.task) },
                                            onDeleteSample = { tasksViewModel.deleteTask(it) }
                                        )
                                        is TodayTimelineEntry.EventBlock ->
                                            TimelineEventRow(entry.event)
                                        is TodayTimelineEntry.NowLine ->
                                            NowLineRow(entry.atMillis)
                                    }
                                }
                            }
                        }
                    }
                    if (uiState.untimedTodayItems.isNotEmpty()) {
                        // Anytime subgroup (D8 keep-and-restyle):
                        // divider + small-caps-style label, the
                        // quick-add label spec. Timed rows already
                        // carry their 14dp bottom padding, so no
                        // extra spacer above the divider then.
                        if (uiState.timelineEntries.isNotEmpty()) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outline,
                                thickness = 1.dp
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                        Text(
                            text = stringResource(R.string.today_anytime),
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.65.sp,
                            color = NudgyMuted
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Column {
                            uiState.untimedTodayItems.forEachIndexed { index, item ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outline,
                                        thickness = 1.dp
                                    )
                                }
                                TodayTaskRow(
                                    item = item,
                                    // "Today", not "Anytime": the group header
                                    // already says Anytime (S1-1 showed
                                    // "Today" here; repeating the header text
                                    // on every row is redundant).
                                    timeLabel = stringResource(R.string.today_time_label),
                                    onToggle = { todayViewModel.toggleTask(item.task) },
                                    onDeleteSample = { tasksViewModel.deleteTask(it) },
                                    flat = true,
                                    isFirst = index == 0,
                                    isLast = index == uiState.untimedTodayItems.lastIndex
                                )
                            }
                        }
                    }
                }
            }
            // This week (prototype scr-today): four statboxes + a
            // button to the full review. The review's task lists live
            // on the WeeklyReview screen only — Today shows counts.
            // The rate matches the prototype's arithmetic (18 done /
            // 3 missed = 86%): finished over finished + missed.
            uiState.weeklyReview?.let { review ->
                Spacer(modifier = Modifier.height(22.dp))
                SectionCard(modifier = Modifier.testTag("this_week_section")) {
                    SectionHead(
                        stringResource(R.string.habit_this_week),
                        stringResource(R.string.settings_section_weekly_review) + " · ${review.weekLabel}"
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    val total = review.finished.size + review.missed.size
                    val rate = if (total == 0) 0 else review.finished.size * 100 / total
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatBox(
                                value = "${review.finished.size}",
                                label = stringResource(R.string.today_done_this_week),
                                testTag = "this_week_done",
                                modifier = Modifier.weight(1f)
                            )
                            StatBox(
                                value = "${review.missed.size}",
                                label = stringResource(R.string.today_missed),
                                testTag = "this_week_missed",
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatBox(
                                value = "${review.slipped.size}",
                                label = stringResource(R.string.plan_carried_over),
                                testTag = "this_week_carried",
                                modifier = Modifier.weight(1f)
                            )
                            StatBox(
                                value = "$rate%",
                                label = stringResource(R.string.stats_completion_rate),
                                testTag = "this_week_rate",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    SoftButton(
                        text = stringResource(R.string.today_see_full_statistics),
                        onClick = onStatisticsClick,
                        modifier = Modifier.testTag("see_full_statistics")
                    )
                }
            }
            // Sprint 7-2b — "More in Nudgy" (prototype scr-today):
            // three tiles in the prototype's 2-column statgrid below
            // the This-week card. Focus + Matrix navigate to their
            // screens; Habits scrolls this page to the Habits
            // section (its offset is measured at the section below).
            // The Widget tile and the Share-preview button are NOT
            // here — decided by Tanvir 2026-11-27 (no destination
            // exists for either; see the file KDoc).
            Spacer(modifier = Modifier.height(22.dp))
            SectionCard(modifier = Modifier.testTag("more_in_nudgy_section")) {
                Text(
                    text = stringResource(R.string.today_more_in_nudgy),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = NudgyCharcoal
                )
                Spacer(modifier = Modifier.height(12.dp))
                // Prototype .statgrid gap 12.
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MoreTile(
                            icon = NudgyIcons.Clock,
                            title = stringResource(R.string.today_more_focus_timer),
                            subtitle = stringResource(R.string.today_more_focus_subtitle),
                            testTag = "more_tile_focus",
                            onClick = onFocusClick,
                            modifier = Modifier.weight(1f)
                        )
                        MoreTile(
                            icon = NudgyIcons.Flame,
                            title = stringResource(R.string.habit_title),
                            subtitle = stringResource(R.string.today_more_habits_subtitle),
                            testTag = "more_tile_habits",
                            onClick = {
                                // Fresh evaluation at tap time (S1-4c
                                // lesson): the section's root Y minus
                                // the Column's root Y, plus the
                                // current scroll — the root position
                                // moves up as the page scrolls, so the
                                // raw difference alone would undershoot
                                // once the page is already scrolled.
                                val habits = habitsCoords
                                val column = columnCoords
                                if (habits != null && column != null) {
                                    val y = (habits.localToRoot(Offset.Zero).y -
                                        column.localToRoot(Offset.Zero).y +
                                        scrollState.value).roundToInt()
                                    scope.launch { scrollState.animateScrollTo(y) }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MoreTile(
                            icon = NudgyIcons.Grid,
                            title = stringResource(R.string.matrix_title),
                            subtitle = stringResource(R.string.today_more_matrix_subtitle),
                            testTag = "more_tile_matrix",
                            onClick = onMatrixClick,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        } else {
            // Upcoming — next 7 days (today first) + "No date".
            // Design fix 12 (T-6): offsets 1..6 always render, so a
            // fully empty week shows six empty-day cards — the old
            // "Nothing coming up" branch is unreachable now and is
            // removed (it was the only use of that line).
            if (uiState.isLoading) {
                NudgySkeletonRow()
            } else {
                // Design Batch 7: prototype Upcoming rhythm —
                // .sec-title 17/700 margin 22/2/10 (the first
                // title's top margin is the Spacer 22 after the
                // seg), task cards margin-bottom 10, empty-day
                // .card padding 18 with .small text and the
                // soft-sm button margin-top 10.
                Column {
                    uiState.upcomingDays.forEachIndexed { dayIndex, day ->
                        UpcomingDayTitle(
                            text = day.label,
                            first = dayIndex == 0
                        )
                        if (day.items.isEmpty()) {
                            // Empty day (offsets 1..6 only — the
                            // "Today" group renders only when it
                            // has items): the prototype's Thursday
                            // card + "Plan ahead" (opens Plan).
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("upcoming_empty_day"),
                                shape = NudgyTokens.cardRadius,
                                color = MaterialTheme.colorScheme.surface,
                                shadowElevation = NudgyTokens.cardElevation,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Column(modifier = Modifier.padding(18.dp)) {
                                    Text(
                                        text = stringResource(
                                            R.string.upcoming_empty_day
                                        ),
                                        fontSize = 13.5.sp,
                                        lineHeight = 20.25.sp,
                                        color = NudgyMuted
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    SoftButton(
                                        text = stringResource(
                                            R.string.upcoming_plan_ahead
                                        ),
                                        onClick = onPlanClick
                                    )
                                }
                            }
                        } else {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                day.items.forEach { item ->
                                    TodayTaskRow(
                                        item = item,
                                        timeLabel = upcomingTimeLabel(
                                            item,
                                            stringResource(R.string.today_anytime)
                                        ),
                                        onToggle = {
                                            todayViewModel.toggleTask(item.task)
                                        },
                                        onDeleteSample = {
                                            tasksViewModel.deleteTask(it)
                                        }
                                    )
                                }
                            }
                        }
                    }
                    if (uiState.noDateItems.isNotEmpty()) {
                        UpcomingDayTitle(
                            text = stringResource(R.string.today_no_date),
                            first = false
                        )
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            uiState.noDateItems.forEach { item ->
                                TodayTaskRow(
                                    item = item,
                                    // "No due date", not "No date": the
                                    // section header already says No date.
                                    timeLabel = stringResource(
                                        R.string.today_no_due_date
                                    ),
                                    onToggle = {
                                        todayViewModel.toggleTask(item.task)
                                    },
                                    onDeleteSample = {
                                        tasksViewModel.deleteTask(it)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
        // Sprint 4-2 — Habits (spec §5, Q10=(a)): a section inside
        // Today, below the tab content. Design Batch 7 (D8): the
        // Today tab only — the Upcoming pane ends at No-date like
        // the prototype. Sprint 7-2b — the Box hands its
        // LayoutCoordinates to the Habits tile (evaluated fresh at
        // tap time — see the state above; the tile lives in the
        // Today pane, so the target is always composed then).
        if (uiState.tab == TodayTab.TODAY) habitViewModel?.let { habitVm ->
            Spacer(modifier = Modifier.height(24.dp))
            Box(
                modifier = Modifier.onGloballyPositioned { habitsCoords = it }
            ) {
                HabitsSection(viewModel = habitVm)
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/**
 * Design Batch 7 part 3 — the hero card extracted verbatim from
 * [TodayScreen] as a declared specimen seam (brief §9: the
 * stateful screen is not statically renderable; the specimen
 * seeds a fixed percent/date line). Rendering and callbacks are
 * unchanged; [dateLine] is the caller's formatted
 * "Monday, Nov 16 · 2 of 5 done" line.
 */
@Composable
internal fun TodayHeroCard(
    dateLine: String,
    percent: Int,
    onPlanClick: () -> Unit,
    onFocusClick: () -> Unit,
    onStatisticsClick: () -> Unit
) {
    // Hero card (prototype scr-today): title + date + Plan in
    // the left column, the 104px donut on the right, flex gap
    // 16. Design Batch 7 (D4): Focus (approved T-8, no
    // prototype slot) stacks under Plan in the same column —
    // the old action row below the hero is gone. Both buttons
    // take the prototype .btn spec (min-height 44, padding
    // 10x20, 15/500, pill, icon 18 + gap 8); Focus is the
    // .btn-ghost (white, 1px line border, ink), not teal-edged.
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(18.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.today_hero_title),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black,
                    color = NudgyCharcoal
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = dateLine,
                    fontSize = 13.5.sp,
                    // Prototype .small line-height 1.5.
                    lineHeight = 20.25.sp,
                    color = NudgyMuted
                )
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onPlanClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorResource(R.color.nudgy_teal),
                        contentColor = NudgyCard
                    ),
                    shape = CircleShape,
                    contentPadding = PaddingValues(
                        horizontal = 20.dp,
                        vertical = 10.dp
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                ) {
                    Icon(
                        imageVector = NudgyIcons.Calendar,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.today_plan_my_day),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = NudgyCard
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                // Sprint 4-1 — Focus timer entry (Q10=(a)).
                // The testTag lives ON the Button itself — a
                // testTag inside a clickable is invisible in
                // the merged tree.
                Button(
                    onClick = onFocusClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = NudgyCharcoal
                    ),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant
                    ),
                    shape = CircleShape,
                    contentPadding = PaddingValues(
                        horizontal = 20.dp,
                        vertical = 10.dp
                    ),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .testTag("focus_button")
                ) {
                    Text(
                        text = stringResource(R.string.focus_title),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = NudgyCharcoal
                    )
                }
            }
            // Design fix 2 — the progress ring opens the
            // Statistics screen (prototype JS index.html:1729).
            DonutRing(percent = percent, onClick = onStatisticsClick)
        }
    }
}

/**
 * Sprint 7-2a — the prototype's donut (scr-today): a 104px ring, teal
 * arc over the #E7ECEA track, the percent + "of My Day" in the centre.
 * The whole ring is the button to the weekly review.
 */
@Composable
private fun DonutRing(percent: Int, onClick: () -> Unit) {
    val trackColor = if (NudgyIsDarkTheme) {
        MaterialTheme.colorScheme.surfaceVariant
    } else {
        colorResource(R.color.nudgy_track)
    }
    val arcColor = colorResource(R.color.nudgy_teal)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(104.dp)
            .clip(CircleShape)
            .clickable { onClick() }
            .testTag("progress_ring")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 11.dp.toPx()
            // Prototype geometry: r=44 in a 104 viewBox — the arc
            // sits 2dp inside the edge, stroke centred on the path.
            val inset = stroke / 2f + 2.dp.toPx()
            drawCircle(
                color = trackColor,
                radius = size.minDimension / 2f - inset,
                style = Stroke(width = stroke)
            )
            drawArc(
                color = arcColor,
                startAngle = -90f,
                sweepAngle = 360f * percent / 100f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2f, size.height - inset * 2f),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$percent%",
                fontSize = 22.sp,
                fontWeight = FontWeight.Black,
                color = NudgyCharcoal
            )
            Text(
                text = stringResource(R.string.today_donut_of_my_day),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = NudgyMuted
            )
        }
    }
}

/** A prototype .seccard: white card, 1px line border, radius 22, padding 16. */
@Composable
private fun SectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

/** A prototype .sec-head: 16px bold title + 12px muted meta. */
@Composable
private fun SectionHead(title: String, meta: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = NudgyCharcoal,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = meta,
            fontSize = 12.sp,
            color = NudgyMuted
        )
    }
}

/** One prototype .statbox inside a seccard: no shadow, 1px line border. */
@Composable
private fun StatBox(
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
            // The value carries its own tag: the Surface does not
            // merge its children's semantics, so the value text is
            // only readable on the Text node itself.
            Text(
                text = value,
                fontSize = 22.sp,
                fontWeight = FontWeight.Black,
                color = NudgyCharcoal,
                modifier = Modifier.testTag("${testTag}_value")
            )
            Text(
                text = label,
                fontSize = 13.5.sp,
                color = NudgyMuted
            )
        }
    }
}

/**
 * Sprint 7-2b — one prototype .statbox tile in the "More in Nudgy"
 * card: teal icon + title + muted subtitle. Design Batch 7:
 * prototype tile spec — padding 16, border 0 (inline override of
 * the seccard statbox border), title 17/900 with margin-top 6.
 * The testTag lives ON the clickable Surface — a tag inside a
 * clickable is invisible in the merged semantics tree.
 */
@Composable
private fun MoreTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clickable { onClick() }
            .testTag(testTag),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colorResource(R.color.nudgy_teal),
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight.Black,
                color = NudgyCharcoal
            )
            Text(
                text = subtitle,
                fontSize = 13.5.sp,
                color = NudgyMuted
            )
        }
    }
}

/** A prototype .btn-soft: teal-soft fill, teal-dark text (dark: M3 tertiary). */
@Composable
private fun SoftButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val background = if (NudgyIsDarkTheme) {
        MaterialTheme.colorScheme.tertiary
    } else {
        colorResource(R.color.nudgy_teal_soft)
    }
    val content = if (NudgyIsDarkTheme) {
        MaterialTheme.colorScheme.onTertiary
    } else {
        colorResource(R.color.nudgy_teal_dark)
    }
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = background,
            contentColor = content
        ),
        shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
        modifier = modifier.defaultMinSize(minHeight = 38.dp)
    ) {
        Text(text = text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** A prototype .btn-ghost: white pill, 1px line border, ink text + icon. */
@Composable
private fun GhostButton(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = NudgyCharcoal
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * Design fix 4 — the prototype's .btn-ghost at the carry-over
 * banner's small size: white pill, 1px line border, ink text, no
 * icon. Same metrics as the banner's teal "Move to today" button
 * (38dp min height, 14sp) so the three buttons sit level in the
 * prototype's .acts row. [GhostButton] above is the icon version
 * (44dp) used by "All tasks" / "Templates" — not reused here.
 */
@Composable
private fun GhostSmallButton(
    text: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = NudgyCharcoal
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
        modifier = modifier
            .defaultMinSize(minHeight = 38.dp)
            .testTag(testTag)
    ) {
        Text(text = text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * Sprint 7-2a — one timed row on the timeline rail (prototype .tl-row):
 * the start time right-aligned in a 44dp column, the pip on the rail,
 * then the content. The pip sits 5dp down for blocks, 7dp for points
 * (prototype .pip / .point .pip).
 */
@Composable
private fun TimelineRow(
    whenLabel: String,
    point: Boolean,
    content: @Composable () -> Unit
) {
    // Prototype .tl-row padding 0/0/14/34 (the 34 is the
    // when+pip columns below).
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.padding(bottom = 14.dp)
    ) {
        Text(
            text = whenLabel,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = NudgyMuted,
            textAlign = TextAlign.End,
            modifier = Modifier.width(44.dp)
        )
        Spacer(modifier = Modifier.width(17.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .width(14.dp)
                .padding(top = if (point) 7.dp else 5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(if (point) 10.dp else 14.dp)
                    .clip(CircleShape)
                    .background(NudgyCard)
                    .border(
                        BorderStroke(
                            3.dp,
                            // Prototype point pip border --muted
                            // #94A3B8 (NudgyDim), not sub #475569.
                            if (point) NudgyDim else colorResource(R.color.nudgy_teal)
                        ),
                        CircleShape
                    )
            )
        }
        Spacer(modifier = Modifier.width(11.dp))
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

/**
 * Design Batch 7 (D1) — timeline task content is prototype-exact:
 * title + meta only, no checkbox/dot/chips. The whole block (or
 * point row) is the toggle: tapping it routes through the same
 * onToggle -> ToggleTaskCompletionUseCase path the checkbox used,
 * so completion/ads counting is preserved; done shows strike +
 * muted title (plus the "· Done" meta on blocks). Semantics match
 * the checkbox system: toggleable Role.Checkbox with the shared
 * mark-done/not-done description. The one addition is the sample
 * delete (established one-tap function, guardrail-kept), rendered
 * at the end for sample tasks only; its own clickable wins the tap.
 */
@Composable
internal fun TimelineTaskContent(
    item: TaskListItem,
    metaLabel: String,
    onToggle: () -> Unit,
    onDeleteSample: ((TaskEntity) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val task = item.task
    val toggleDescription = stringResource(
        if (task.isCompleted) {
            R.string.common_mark_not_done
        } else {
            R.string.common_mark_as_done
        }
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = toggleDescription }
            .toggleable(
                value = task.isCompleted,
                role = Role.Checkbox
            ) { onToggle() }
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = task.title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = if (task.isCompleted) NudgyMuted else NudgyCharcoal,
                textDecoration = if (task.isCompleted) {
                    TextDecoration.LineThrough
                } else {
                    TextDecoration.None
                }
            )
            Text(
                text = metaLabel,
                fontSize = 12.5.sp,
                color = NudgyMuted
            )
        }
        if (task.isSample && onDeleteSample != null) {
            SampleDeleteButton(
                task = task,
                onDeleteSample = { onDeleteSample(task) }
            )
        }
    }
}

/** A timed task with an estimate: the teal-soft block (prototype .tl-block). */
@Composable
private fun TimelineTaskBlock(
    item: TaskListItem,
    startMillis: Long,
    metaLabel: String,
    onToggle: () -> Unit,
    onDeleteSample: ((TaskEntity) -> Unit)?,
    softBackground: Color
) {
    TimelineRow(whenLabel = timeLabel(startMillis), point = false) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = softBackground
        ) {
            TimelineTaskContent(
                item = item,
                metaLabel = metaLabel,
                onToggle = onToggle,
                onDeleteSample = onDeleteSample,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }
    }
}

/** A timed task with no estimate: a point, not a block (prototype .point). */
@Composable
private fun TimelineTaskPoint(
    item: TaskListItem,
    startMillis: Long,
    onToggle: () -> Unit,
    onDeleteSample: ((TaskEntity) -> Unit)?
) {
    TimelineRow(whenLabel = timeLabel(startMillis), point = true) {
        TimelineTaskContent(
            item = item,
            metaLabel = stringResource(R.string.today_timeline_no_estimate),
            onToggle = onToggle,
            onDeleteSample = onDeleteSample
        )
    }
}

/** A 1dp dashed rounded border (prototype .tl-block.evt). */
private fun Modifier.dashedBorder(color: Color, cornerRadius: Dp, strokeWidth: Dp = 1.dp): Modifier =
    drawBehind {
        val stroke = strokeWidth.toPx()
        val radius = CornerRadius(cornerRadius.toPx())
        val inset = stroke / 2f
        drawRoundRect(
            color = color,
            topLeft = Offset(inset, inset),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = radius,
            style = Stroke(
                width = stroke,
                pathEffect = PathEffect.dashPathEffect(
                    floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f
                )
            )
        )
    }

/**
 * Sprint 1-5 — Weekly review card (Feature 17, spec §6).
 *
 * Three plain lists for the current Mon–Sun week, computed from tasks
 * only (no new table). A finished row shows the hand-written actual
 * time when one was logged (Feature 18) — list content, not a report.
 * Group rows carry the same "Group" badge as everywhere else.
 *
 * Sprint 4-4 — the card also carries the review's numbers (Feature
 * 27): focus minutes this week + best streaks, from real session /
 * check-in data ([stats]). Null when the FocusHabitRepository is not
 * wired — the card then shows its lists only, exactly as before.
 * The weekly review screen reuses this card, so the inline card and
 * the screen can never disagree.
 */
@Composable
fun WeeklyReviewCard(
    review: com.nextgentool.nudgy.domain.usecase.WeeklyReview,
    stats: com.nextgentool.nudgy.domain.usecase.WeeklyReviewStats? = null,
    // Design fix 9 — the Stats screen has its own "Weekly review"
    // sec-title above this card, so it hides the card's header row
    // (showHeader = false) instead of showing the heading twice.
    // The Weekly Review screen keeps the default: its title lives
    // in this card.
    showHeader: Boolean = true
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("weekly_review_card"),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, NudgyCardBorder)
    ) {
        // Batch 8b (S3/W2): kv-like restyle only — card padding
        // 18; the finished/missed/slipped lists stay (approved
        // structure, no kv strip replacing them, D13).
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (showHeader) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.settings_section_weekly_review),
                        style = MaterialTheme.typography.titleMedium,
                        color = NudgyCharcoal,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = review.weekLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyMuted
                    )
                }
            }
            Text(
                text = stringResource(R.string.today_weekly_review_intro),
                style = MaterialTheme.typography.bodySmall,
                color = NudgyMuted
            )
            if (stats != null) {
                WeeklyReviewStatsBlock(stats = stats)
            }
            WeeklyReviewSection(
                title = stringResource(R.string.today_weekly_finished),
                tasks = review.finished,
                emptyText = stringResource(R.string.today_weekly_nothing_finished),
                showActual = true
            )
            WeeklyReviewSection(
                title = stringResource(R.string.today_missed),
                tasks = review.missed,
                emptyText = stringResource(R.string.today_weekly_nothing_missed),
                showActual = false
            )
            WeeklyReviewSection(
                title = stringResource(R.string.today_weekly_slipped),
                tasks = review.slipped,
                emptyText = stringResource(R.string.today_weekly_nothing_slipped),
                showActual = false
            )
        }
    }
}

/**
 * Sprint 4-4 — the review's numbers inside the card (spec §7).
 *
 * Focus minutes this week (completed FOCUS sessions only, breaks and
 * cancelled sessions never count) + the best current streak and the
 * best longest streak across all habits. All text uses the theme
 * tokens (PR #86); the numbers are real data, never cached counters.
 */
@Composable
private fun WeeklyReviewStatsBlock(
    stats: com.nextgentool.nudgy.domain.usecase.WeeklyReviewStats
) {
    Column {
        Text(
            text = stringResource(R.string.habit_this_week),
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Bold,
            color = NudgyCharcoal
        )
        Spacer(modifier = Modifier.height(6.dp))
        // Batch 8b (S3): prototype .kv rows — padding 9/0,
        // divider between rows, name 14 sub / value 14/500 ink.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 9.dp)
                .testTag("weekly_review_focus_minutes")
        ) {
            Text(
                text = stringResource(R.string.focus_title),
                fontSize = 14.sp,
                color = NudgyMuted,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = formatMinutes(stats.focusMinutesThisWeek),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = NudgyCharcoal
            )
        }
        if (stats.habits.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(NudgyCardBorder)
            )
            Text(
                text = stringResource(R.string.stats_no_habits),
                fontSize = 14.sp,
                color = NudgyMuted,
                modifier = Modifier
                    .padding(vertical = 9.dp)
                    .testTag("weekly_review_no_habits")
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(NudgyCardBorder)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 9.dp)
                    .testTag("weekly_review_current_streak")
            ) {
                Text(
                    text = stringResource(R.string.today_weekly_current_streak),
                    fontSize = 14.sp,
                    color = NudgyMuted,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = streakDaysLabel(stats.bestCurrentStreak),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = NudgyCharcoal
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(NudgyCardBorder)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 9.dp)
                    .testTag("weekly_review_best_streak")
            ) {
                Text(
                    text = stringResource(R.string.stats_best_streak),
                    fontSize = 14.sp,
                    color = NudgyMuted,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = streakDaysLabel(stats.bestLongestStreak),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = NudgyCharcoal
                )
            }
        }
    }
}

@Composable
private fun WeeklyReviewSection(
    title: String,
    tasks: List<com.nextgentool.nudgy.data.local.entity.TaskEntity>,
    emptyText: String,
    showActual: Boolean
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Bold,
            color = NudgyCharcoal
        )
        if (tasks.isEmpty()) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted
            )
        } else {
            tasks.forEach { task ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("weekly_review_row_${task.id}")
                ) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            textDecoration = if (task.isCompleted) {
                                TextDecoration.LineThrough
                            } else {
                                TextDecoration.None
                            }
                        ),
                        color = if (task.isCompleted) {
                            NudgyMuted
                        } else {
                            NudgyCharcoal
                        },
                        modifier = Modifier.weight(1f)
                    )
                    // Feature 18: the hand-written actual time surfaces
                    // here on finished rows, when one was logged.
                    if (showActual && task.actualMinutes != null) {
                        Text(
                            text = formatMinutes(task.actualMinutes),
                            style = MaterialTheme.typography.bodySmall,
                            color = NudgyMuted
                        )
                    }
                    if (task.groupId != null) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    NudgyTealSoft
                                )
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.group_name_fallback),
                                style = MaterialTheme.typography.bodySmall,
                                color = NudgyAccent
                            )
                        }
                        // Sprint 5-5 (feature 36): the assignee's name,
                        // denormalized on the row — blank reads "Member".
                        if (task.assigneeUid != null) {
                            Text(
                                text = "· ${task.assigneeName?.ifBlank { stringResource(R.string.group_member_fallback) } ?: stringResource(R.string.group_member_fallback)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = NudgyMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One half of the Today | Upcoming segmented control (prototype .seg):
 * the selected tab is a white pill with a shadow on the track. */
@Composable
private fun TodayTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clickable { onClick() },
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.surface
        } else {
            // Token-derived transparent: the track shows through.
            MaterialTheme.colorScheme.surface.copy(alpha = 0f)
        },
        // Prototype .seg button.on shadow 0 1px 4px
        // rgba(17,24,39,.12) — the 1dp elevation precedent
        // (Calendar/Groups/Templates segs). Was cardElevation 0.
        shadowElevation = if (selected) 1.dp else 0.dp
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                // Prototype .seg button min-height 38.
                .heightIn(min = 38.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Text(
                text = label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = if (selected) {
                    NudgyCharcoal
                } else {
                    NudgyMuted
                }
            )
        }
    }
}

/**
 * Prototype .sec-title (Upcoming day headings): 17/700, margin
 * 22/2/10. The first heading's top margin is supplied by the
 * Spacer after the segmented control, so it takes none itself.
 */
@Composable
private fun UpcomingDayTitle(text: String, first: Boolean) {
    Text(
        text = text,
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
        color = NudgyCharcoal,
        modifier = Modifier.padding(
            start = 2.dp,
            end = 2.dp,
            top = if (first) 0.dp else 22.dp,
            bottom = 10.dp
        )
    )
}

/**
 * One row in My Day / Anytime / Upcoming — the shared
 * [NudgyTaskRow] (Design Batch 7): dot -> checkbox -> body, D7
 * rich meta (estimate + subtask bar + inline group chip;
 * project/tag chips wait on the Today VM populating that data —
 * named D7 follow-up). Flat rows (My Day / Anytime inside a
 * section card) take the prototype in-list padding: 12 vertical,
 * 2 horizontal, first/last 2. Card rows (Upcoming / No-date)
 * are radius 18, padding 14.
 */
@Composable
private fun TodayTaskRow(
    item: TaskListItem,
    timeLabel: String,
    onToggle: () -> Unit,
    // Sprint 6-3 — the sample row's one-tap delete (spec §6): null
    // in older call sites (no delete button renders).
    onDeleteSample: ((TaskEntity) -> Unit)? = null,
    flat: Boolean = false,
    isFirst: Boolean = false,
    isLast: Boolean = false
) {
    NudgyTaskRow(
        item = item,
        metaLabel = timeLabel,
        onToggle = onToggle,
        onDeleteSample = onDeleteSample,
        container = if (flat) TaskRowContainer.Flat else TaskRowContainer.Card,
        metaMode = TaskRowMetaMode.Rich,
        isFirst = isFirst,
        isLast = isLast
    )
}

/** A calendar event on the timeline: read-only, no checkbox. */
@Composable
private fun TimelineEventRow(event: CalendarEventEntity) {
    TimelineRow(whenLabel = timeLabel(event.startEpochMillis), point = false) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(NudgyCard, RoundedCornerShape(14.dp))
                .dashedBorder(
                    color = NudgyDashedBorder,
                    cornerRadius = 14.dp
                )
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = event.title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = NudgyCharcoal
            )
            // Prototype event meta order: "9:00 – 9:30 AM · Event,
            // read-only" (#27), single-meridiem range (D11); the
            // location line stays under it.
            Text(
                text = stringResource(
                    R.string.today_timeline_event_meta,
                    formatTimeRange(event.startEpochMillis, event.endEpochMillis)
                ),
                fontSize = 12.5.sp,
                color = NudgyMuted
            )
            if (!event.locationOrLink.isNullOrBlank()) {
                Text(
                    text = event.locationOrLink,
                    fontSize = 12.5.sp,
                    color = NudgyMuted
                )
            }
        }
    }
}

/** The now-line: teal, never coral. */
@Composable
private fun NowLineRow(atMillis: Long) {
    Box(
        contentAlignment = Alignment.CenterStart,
        // Prototype .tl-now margin 2/0/14.
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 14.dp)
    ) {
        // The teal line starts at the rail's left edge (prototype
        // .tl-now::before, left -37px from the row) and runs to the
        // right edge; the pill sits on it, over the vertical rail.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 15.dp)
                .height(2.dp)
                .background(
                    color = colorResource(R.color.nudgy_teal),
                    shape = CircleShape
                )
        )
        Row {
            Spacer(modifier = Modifier.width(52.dp))
            Surface(
                color = colorResource(R.color.nudgy_teal),
                shape = CircleShape
            ) {
                Text(
                    text = stringResource(R.string.today_now_line, timeLabel(atMillis)),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = NudgyCard,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}


/** My Day: the planned start time, else the due time, else the "Today" label. */
private fun myDayTimeLabel(item: TaskListItem, todayLabel: String): String {
    val task = item.task
    return when {
        task.plannedStartEpochMillis != null -> timeLabel(task.plannedStartEpochMillis)
        task.dueDateEpochMillis != startOfTodayMillis() -> timeLabel(task.dueDateEpochMillis)
        else -> todayLabel
    }
}

/** Upcoming: the due time, or the "Anytime" label for a date-only task. */
private fun upcomingTimeLabel(item: TaskListItem, anytimeLabel: String): String {
    val due = item.task.dueDateEpochMillis
    return if (due == startOfDayMillis(due)) anytimeLabel else timeLabel(due)
}
