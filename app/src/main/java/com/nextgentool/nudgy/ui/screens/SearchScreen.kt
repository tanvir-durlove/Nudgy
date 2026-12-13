package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ui.components.priorityDotColor
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.GroupEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyInk
import com.nextgentool.nudgy.ui.theme.NudgyTealDark
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.viewmodel.GroupSearchMeta
import com.nextgentool.nudgy.ui.viewmodel.SearchViewModel
import com.nextgentool.nudgy.ui.components.NudgyBackBar
import com.nextgentool.nudgy.ui.components.NudgyIcons
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Sprint 6-4, step 2a — global search screen: UI shell + navigation
 * only (approved Sprint 6 spec, Q5 + §7 — a separate search screen,
 * grouped results, tap navigates; a blank query shows the landing
 * samples, design fix 3).
 *
 * Step 2b — the Tasks section is wired to real data: the query lives
 * in the SearchViewModel and the Tasks group shows the Room LIKE
 * results (title / description / tag name). Tap on a task row calls
 * [onTaskClick] — the NavHost opens that task's detail sheet (step
 * 2e): the id is set on the NavHost's searchOpenTaskId state and the
 * Tasks destination selects it on entry (TasksViewModel.selectTask).
 * There is no task-detail route: the detail sheet lives in TasksScreen
 * behind TasksViewModel.selectTask, so the deep-link uses the same
 * state pattern as the group deep-link, not a route argument.
 *
 * Step 2c — the other three sections are wired too: Schedules shows
 * the calendar_events LIKE results (title / location), Notes shows
 * the description hits of the same task search as their own group,
 * and Groups shows the groups whose name matches. Tap on a schedule
 * row calls [onScheduleClick] — the NavHost opens that event's edit
 * dialog (step 2f): the id + the event's day are set on the NavHost's
 * searchOpenEventId / searchOpenEventDayMillis state and the Calendar
 * destination jumps to that day and selects the event once the day's
 * list emits (CalendarScreen's day-scoped list needs the day, not
 * just the id); tap on a note row calls [onTaskClick] (the note IS its
 * task, so it opens that task's sheet too); tap on a group row calls
 * [onGroupClick] (the NavHost opens that group's detail through the
 * S5-3 openGroupId mechanism).
 *
 * The four groups follow the prototype's Search screen (Tasks /
 * Schedules / Notes / Groups). Notes here means task notes and
 * descriptions (spec Q5: "নোট মানে টাস্কের নোট/বিবরণ" — NOT Memories
 * text), and schedules means calendar events.
 *
 * No fake results, no placeholder rows (the Q11 honest-empty-state
 * rule; the v1 hardcoded fake example must never come back).
 *
 * A plain Column with verticalScroll (not a LazyColumn): the screen
 * has only four short sections, so everything composes and the
 * section headers are assertable without scrolling (the S15SmokeTest
 * flake was a LazyColumn item that never composed below the fold).
 * Steps 2b/2c may switch the results area to a LazyColumn when real
 * result lists land — the section testTags stay.
 *
 * Sprint 7 — Search restyle (prototype scr-search): the TopAppBar is
 * gone, replaced by the sprint backbar (back + "Search" 21sp/800,
 * testTag search_backbar; back behavior unchanged); the field is the
 * prototype's .field (white, 16dp radius, same placeholder verbatim,
 * same debounce/clear/focus behavior); section headers are the
 * prototype's .searchgroup (13sp/700, uppercase, tracked, muted);
 * result rows are the prototype's .result-row (white card, 16dp
 * radius, 13/14dp padding, 8dp gaps) with a pdot + title + meta:
 * tasks get the priority pdot (HIGH coral / MEDIUM teal / LOW muted,
 * the Eisenhower/Board mapping) + a due meta, schedules get a
 * calendar icon + a day/time/source meta, notes get a note icon +
 * the description as the meta, groups get a 36dp first-letter avatar
 * (teal-soft, cream by name hash — the GroupsScreen pattern) + a
 * "Group" meta.
 *
 * Meta honesty (no invented data): the task meta is the due label
 * ("Today · 10:30 AM" shape) when the task has a due date, else the
 * description when there is one, else no meta line — plus the
 * prototype's "Project: Home" segment when the task belongs to a
 * known project (design fix 18: the name is resolved in the
 * ViewModel's [projectNames] from the projects table, TaskEntity
 * carries only projectId; an orphaned projectId shows no segment,
 * never an invented name). The schedule meta is day · time · location
 * (or "Google Calendar" when the event came from Google and has no
 * location); all-day events show "All day" instead of a time. The
 * group meta is "Group · N members · M open tasks" (design fix 3, the
 * prototype's format verbatim): the counts come from the ViewModel's
 * [GroupSearchMeta] — members from the Room member cache, open tasks
 * from the TaskEntity rows with this groupId that are not completed.
 * GroupEntity carries neither count, so the counts are resolved in
 * the ViewModel, never invented; a group with no meta yet falls back
 * to the bare "Group". Day words ("Today" / "Tomorrow" / "All day")
 * are English, following TasksScreen.formatDueLabel's established
 * precedent.
 *
 * Empty states: a blank query shows the first 2 real items per
 * section (design fix 3 — the prototype's landing samples, real data
 * only); a section with no data at all still shows its per-section
 * "Type to search". When a non-blank query matches
 * NOTHING anywhere, the four per-section "No results" are replaced
 * by the prototype's single centered sentence ("Nothing matches.
 * Search covers tasks, schedules, notes and groups — try a shorter
 * word.", testTag search_empty_all) and the sections hide — the
 * prototype's #searchEmpty. When only SOME groups match, the
 * non-matching groups still show their per-section "No results".
 */
@Composable
fun SearchScreen(
    viewModel: SearchViewModel = hiltViewModel(),
    onBackClick: () -> Unit,
    onTaskClick: (TaskEntity) -> Unit = {},
    onScheduleClick: (CalendarEventEntity) -> Unit = {},
    onGroupClick: (GroupEntity) -> Unit = {}
) {
    val query by viewModel.query.collectAsState()
    val taskResults by viewModel.taskResults.collectAsState()
    val scheduleResults by viewModel.scheduleResults.collectAsState()
    val noteResults by viewModel.noteResults.collectAsState()
    val groupResults by viewModel.groupResults.collectAsState()
    val groupMeta by viewModel.groupMeta.collectAsState()
    // Design fix 18 — project names for the task meta ("Project:
    // Home"); a task with no entry falls back to the bare meta.
    val projectNames by viewModel.projectNames.collectAsState()
    // Sprint 7 — the prototype's single empty sentence, shown only
    // when a non-blank query matches nothing anywhere.
    val nothingMatches = query.isNotBlank() &&
        taskResults.isEmpty() && scheduleResults.isEmpty() &&
        noteResults.isEmpty() && groupResults.isEmpty()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyCanvas)
            .verticalScroll(rememberScrollState())
            // Batch 8b (G2): prototype .screen padding 6/18.
            .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 18.dp)
            .testTag("search_screen")
    ) {
        // Backbar (prototype). Batch 8a: shared NudgyBackBar;
        // tag/callback unchanged. Screen geometry is 8b.
        NudgyBackBar(
            title = stringResource(R.string.search_title),
            onBack = onBackClick,
            testTag = "search_backbar"
        )
        // Batch 8b (SE1/G6/D11): field copy of the B7
        // TasksSearchField spec verbatim (text/placeholder
        // 15.5, dim placeholder, teal focus border, line
        // unfocused border, white container, muted icon);
        // M3 height ~56 vs proto ~47 stays residual.
        OutlinedTextField(
            value = query,
            onValueChange = { viewModel.setQuery(it) },
            textStyle = TextStyle(fontSize = 15.5.sp, color = NudgyCharcoal),
            placeholder = {
                Text(
                    stringResource(R.string.search_hint),
                    fontSize = 15.5.sp,
                    color = NudgyDim
                )
            },
            leadingIcon = {
                Icon(
                    NudgyIcons.Search,
                    contentDescription = null,
                    tint = NudgyMuted,
                    modifier = Modifier.size(18.dp)
                )
            },
            singleLine = true,
            shape = NudgyTokens.fieldRadius,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colorResource(R.color.nudgy_teal),
                unfocusedBorderColor = NudgyCardBorder,
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedTextColor = NudgyCharcoal,
                unfocusedTextColor = NudgyCharcoal,
                cursorColor = colorResource(R.color.nudgy_teal)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("search_field")
        )
        // Batch 8b (SE2): rhythm rule — field->first header 18
        // (searchgroup margin-top), inter-section 26 (header
        // margin-top 18 + previous section's last row
        // margin-bottom 8).
        Spacer(modifier = Modifier.height(18.dp))
        if (nothingMatches) {
            Text(
                text = stringResource(R.string.search_nothing_matches),
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 24.dp)
                    .testTag("search_empty_all")
            )
        } else {
            // Design fix 3 — a section shows rows whenever its list
            // is non-empty: a blank query now carries the landing
            // samples, so the empty text only shows when the section
            // truly has nothing (blank query: "Type to search";
            // non-blank with no matches: "No results").
            val emptyText = if (query.isBlank()) {
                stringResource(R.string.search_type_to_search)
            } else {
                stringResource(R.string.search_no_results)
            }
            // Step 2b — the Tasks section is live (Room LIKE results).
            SearchTaskSection(
                tasks = taskResults,
                emptyText = emptyText,
                projectNames = projectNames,
                onTaskClick = onTaskClick
            )
            Spacer(modifier = Modifier.height(26.dp))
            // Step 2c — the Schedules section is live (calendar_events
            // LIKE results).
            SearchScheduleSection(
                events = scheduleResults,
                emptyText = emptyText,
                onScheduleClick = onScheduleClick
            )
            Spacer(modifier = Modifier.height(26.dp))
            // Step 2c — the Notes section is live (description hits of
            // the task search, as their own group).
            SearchNoteSection(
                tasks = noteResults,
                emptyText = emptyText,
                onTaskClick = onTaskClick
            )
            Spacer(modifier = Modifier.height(26.dp))
            // Step 2c — the Groups section is live (name filter over
            // the observed groups).
            SearchGroupSection(
                groups = groupResults,
                emptyText = emptyText,
                groupMeta = groupMeta,
                onGroupClick = onGroupClick
            )
        }
    }
}

/** The prototype's .searchgroup header: 13sp/700, uppercase, tracked, muted. */
@Composable
private fun SearchSectionHeader(text: String) {
    Text(
        text = text.uppercase(),
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.65.sp,
        color = NudgyMuted,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp)
    )
}

/**
 * The prototype's .result-row card (white, 16dp radius, 13/14dp
 * padding, 8dp gaps). The testTag stays ON the clickable Row inside
 * — a testTag inside a clickable is invisible in the merged
 * semantics tree, so it must live on the clickable itself, never on
 * a child (the S6-4 rule this file already records).
 */
@Composable
private fun SearchResultCard(
    testTag: String,
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit
) {
    // Batch 8b (SE3/G9): prototype .result-row has no border
    // (white on canvas, shadow only).
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onClick() }
                .testTag(testTag)
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            content()
        }
    }
}

/** Title + optional meta for a result row (prototype: 500 title, 12sp tiny meta). */
@Composable
private fun RowScope.SearchRowTexts(title: String, meta: String?) {
    Column(modifier = Modifier.weight(1f)) {
        Text(
            text = title,
            // Batch 8b (SE3): result title 16/500.
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = NudgyCharcoal
        )
        meta?.let {
            // Batch 8b (SE3): meta wraps (prototype block tiny),
            // no single-line ellipsis truncation.
            Text(
                text = it,
                fontSize = 12.sp,
                color = NudgyMuted
            )
        }
    }
}

/** The priority pdot (prototype .pdot): 9dp, HIGH coral / MEDIUM teal / LOW muted. */

/** "Today" / "Tomorrow" / "EEE, MMM d" for a timestamp (TasksScreen.formatDueLabel shape). */
private fun searchDayLabel(millis: Long): String {
    val now = Calendar.getInstance()
    val day = Calendar.getInstance().apply { timeInMillis = millis }
    val sameDay = now.get(Calendar.YEAR) == day.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == day.get(Calendar.DAY_OF_YEAR)
    val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
    val isTomorrow = tomorrow.get(Calendar.YEAR) == day.get(Calendar.YEAR) &&
        tomorrow.get(Calendar.DAY_OF_YEAR) == day.get(Calendar.DAY_OF_YEAR)
    return when {
        sameDay -> "Today"
        isTomorrow -> "Tomorrow"
        else -> SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(millis)
    }
}

/**
 * Task meta (prototype: "Today · 10:30 AM · Project: Home"): the
 * due label + the "Project: <name>" segment when the task belongs
 * to a known project (design fix 18); a task with no due date shows
 * just the "Project: <name>" segment; with neither due nor project,
 * the description when there is one, else no meta line. An orphaned
 * projectId (no entry in projectNames) shows no segment — never an
 * invented name.
 */
private fun searchTaskMeta(task: TaskEntity, projectName: String?): String? {
    val projectSegment = projectName?.let { "Project: $it" }
    if (task.dueDateEpochMillis != TaskRepository.NO_DUE_DATE) {
        val time = SimpleDateFormat("h:mm a", Locale.getDefault())
            .format(task.dueDateEpochMillis)
        return listOfNotNull(
            "${searchDayLabel(task.dueDateEpochMillis)} · $time",
            projectSegment
        ).joinToString(" · ")
    }
    if (projectSegment != null) return projectSegment
    return task.description?.takeIf { it.isNotBlank() }
}

/**
 * Schedule meta (prototype: "Today · 9:00 AM · Google Calendar"):
 * day · time · location (or "Google Calendar" when the event came
 * from Google and has no location). All-day events show "All day"
 * instead of a time.
 */
private fun searchScheduleMeta(event: CalendarEventEntity): String {
    val day = searchDayLabel(event.startEpochMillis)
    val time = if (event.isAllDay) {
        "All day"
    } else {
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(event.startEpochMillis)
    }
    val source = event.locationOrLink?.takeIf { it.isNotBlank() }
        ?: if (event.isFromGoogleCalendar) "Google Calendar" else null
    return listOfNotNull("$day · $time", source).joinToString(" · ")
}

/**
 * Sprint 6-4, step 2b — the Tasks group, wired to real data: the
 * Room LIKE results (title / description / tag name). No rows show
 * the honest empty state ("Type to search" for a blank query, "No
 * results" otherwise — design fix 3 shows the landing samples when
 * the query is blank), with the same testTags the shell used
 * (search_section_tasks, search_empty_tasks). A result row
 * is one clickable Row carrying its own testTag
 * (search_result_task_<id>) ON the clickable — a testTag inside a
 * clickable row is invisible in the merged semantics tree, so the tag
 * must live on the clickable itself, never on a child.
 */
@Composable
private fun SearchTaskSection(
    tasks: List<TaskEntity>,
    emptyText: String,
    projectNames: Map<String, String> = emptyMap(),
    onTaskClick: (TaskEntity) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("search_section_tasks")
    ) {
        SearchSectionHeader(text = stringResource(R.string.search_section_tasks))
        if (tasks.isEmpty()) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted,
                modifier = Modifier.testTag("search_empty_tasks")
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tasks.forEach { task ->
                    SearchResultCard(
                        testTag = "search_result_task_${task.id}",
                        onClick = { onTaskClick(task) }
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .background(
                                    color = priorityDotColor(task.priority),
                                    shape = CircleShape
                                )
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        SearchRowTexts(
                            title = task.title,
                            // Design fix 18 — the "Project: <name>"
                            // segment: projectNames[task.projectId] is
                            // null for no project / an orphaned id.
                            meta = searchTaskMeta(task, projectNames[task.projectId])
                        )
                    }
                }
            }
        }
    }
}

/**
 * Sprint 6-4, step 2c — the Schedules group, wired to real data: the
 * calendar_events LIKE results (title / location). Same shape as the
 * Tasks group: no rows show the honest empty state, with the same
 * testTags the shell used (search_section_schedules,
 * search_empty_schedules). A result row
 * is one clickable Row carrying its own testTag
 * (search_result_schedule_<id>) ON the clickable — a testTag inside
 * a clickable row is invisible in the merged semantics tree, so the
 * tag must live on the clickable itself, never on a child.
 */
@Composable
private fun SearchScheduleSection(
    events: List<CalendarEventEntity>,
    emptyText: String,
    onScheduleClick: (CalendarEventEntity) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("search_section_schedules")
    ) {
        SearchSectionHeader(text = stringResource(R.string.search_section_schedules))
        if (events.isEmpty()) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted,
                modifier = Modifier.testTag("search_empty_schedules")
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                events.forEach { event ->
                    SearchResultCard(
                        testTag = "search_result_schedule_${event.id}",
                        onClick = { onScheduleClick(event) }
                    ) {
                        Icon(
                            imageVector = NudgyIcons.Calendar,
                            contentDescription = null,
                            tint = NudgyMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        SearchRowTexts(
                            title = event.title,
                            meta = searchScheduleMeta(event)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Sprint 6-4, step 2c — the Notes group: tasks whose DESCRIPTION
 * matches the query, as their own group (spec Q5: notes = task notes
 * / descriptions, NOT Memories text). Same shape as the Tasks group,
 * with its own testTags (search_section_notes, search_empty_notes,
 * search_result_note_<id> on the clickable Row). Tap goes to the
 * task itself — the note IS its task.
 *
 * Design fix 18 — the prototype's note row: the title is
 * `Note on “<task title>”` and the meta is the description in
 * curly quotes; the format string carries the quotes, so the call
 * site passes the bare title (passing a quoted title would double
 * them). No literal "…" — truncation is Ellipsis' job.
 */
@Composable
private fun SearchNoteSection(
    tasks: List<TaskEntity>,
    emptyText: String,
    onTaskClick: (TaskEntity) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("search_section_notes")
    ) {
        SearchSectionHeader(text = stringResource(R.string.search_section_notes))
        if (tasks.isEmpty()) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted,
                modifier = Modifier.testTag("search_empty_notes")
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tasks.forEach { task ->
                    SearchResultCard(
                        testTag = "search_result_note_${task.id}",
                        onClick = { onTaskClick(task) }
                    ) {
                        Icon(
                            imageVector = NudgyIcons.File,
                            contentDescription = null,
                            tint = NudgyMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        SearchRowTexts(
                            title = stringResource(
                                R.string.search_note_title,
                                task.title
                            ),
                            meta = task.description?.takeIf { it.isNotBlank() }
                                ?.let { "“$it”" }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Sprint 6-4, step 2c — the Groups group: groups whose name matches
 * the query (name filter over the observed groups). Same shape as
 * the Tasks group, with its own testTags (search_section_groups,
 * search_empty_groups, search_result_group_<groupId> on the
 * clickable Row). Tap opens that group's detail (the NavHost sets
 * the S5-3 openGroupId from the search tap).
 */
@Composable
private fun SearchGroupSection(
    groups: List<GroupEntity>,
    emptyText: String,
    groupMeta: Map<String, GroupSearchMeta> = emptyMap(),
    onGroupClick: (GroupEntity) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("search_section_groups")
    ) {
        SearchSectionHeader(text = stringResource(R.string.search_section_groups))
        if (groups.isEmpty()) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted,
                modifier = Modifier.testTag("search_empty_groups")
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                groups.forEach { group ->
                    SearchResultCard(
                        testTag = "search_result_group_${group.groupId}",
                        onClick = { onGroupClick(group) }
                    ) {
                        // Sprint 7 — prototype avatar: a 36dp circle
                        // with the group's first letter; teal-soft by
                        // default, cream for the hashed variant (the
                        // GroupsScreen pattern).
                        val isCreamAvatar =
                            (group.name.hashCode() and Int.MAX_VALUE) % 2 == 1
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .background(
                                    color = colorResource(
                                        if (isCreamAvatar) R.color.nudgy_cream
                                        else R.color.nudgy_teal_soft
                                    ),
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = group.name.firstOrNull()
                                    ?.uppercase() ?: "G",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                // Batch 8b (SE5): cream avatar
                                // letter ink, teal-soft letter
                                // teal-dark (prototype .avatar /
                                // .coralbg).
                                color = if (isCreamAvatar) NudgyInk else NudgyTealDark
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        // Design fix 3 — the prototype's group meta:
                        // "Group · N members · M open tasks" from the
                        // ViewModel; bare "Group" while no meta yet.
                        val meta = groupMeta[group.groupId]?.let { counts ->
                            stringResource(
                                R.string.search_group_meta_counts,
                                counts.memberCount,
                                counts.openTaskCount
                            )
                        } ?: stringResource(R.string.search_group_meta)
                        SearchRowTexts(
                            title = group.name,
                            meta = meta
                        )
                    }
                }
            }
        }
    }
}
