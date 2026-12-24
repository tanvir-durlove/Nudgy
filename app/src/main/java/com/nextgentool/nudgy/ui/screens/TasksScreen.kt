package com.nextgentool.nudgy.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.model.SavedViewFilter
import com.nextgentool.nudgy.ui.components.DeleteErrorToastEffect
import com.nextgentool.nudgy.ui.components.NudgyChip
import com.nextgentool.nudgy.ui.components.NudgyDialog
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonSize
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.components.NudgyTaskRow
import com.nextgentool.nudgy.ui.components.QuickAddSection
import com.nextgentool.nudgy.ui.components.QuickAddTask
import com.nextgentool.nudgy.ui.components.TaskRowContainer
import com.nextgentool.nudgy.ui.components.TaskRowMetaMode
import com.nextgentool.nudgy.ui.components.BOARD_PAGE_SCROLL_EDGE
import com.nextgentool.nudgy.ui.components.BOARD_PAGE_SCROLL_STEP
import com.nextgentool.nudgy.ui.components.TaskBoard
import com.nextgentool.nudgy.ui.components.boardDragAutoScrollHandler
import com.nextgentool.nudgy.ui.components.TaskDetailSheet
import com.nextgentool.nudgy.ui.components.TaskViewMode
import com.nextgentool.nudgy.ui.components.priorityLabel
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTrack
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.viewmodel.QuickAddEntry
import com.nextgentool.nudgy.ui.viewmodel.QuickAddViewModel
import com.nextgentool.nudgy.ui.viewmodel.TaskListItem
import com.nextgentool.nudgy.ui.viewmodel.TasksViewModel
import com.nextgentool.nudgy.ui.components.NudgyBackBar
import com.nextgentool.nudgy.ui.components.NudgyIcons
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Sprint 1-1 — Tasks screen (Features 1–2), rewritten for the rebuild.
 *
 * Top: QuickAddTask (title + Enter creates, no due → "No date") with the
 * inline due/priority row for the just-created task. Below: search
 * (title / description), saved views, filter chips
 * (all / priority / status / group), then the list — active
 * tasks by due date (no-date last), completed tasks under their own
 * heading. Group rows carry a badge and are read-only (no edit/delete
 * here — Sprint 5); their checkbox still toggles completion locally,
 * as in v1.
 *
 * Reached from Today ("All tasks") — it is a plain "tasks" route, NOT a
 * bottom-nav destination, so no tab is highlighted while it is open.
 * Content arrives behind skeleton rows while the first Flow emission
 * loads (no abrupt pop-in).
 *
 * Sprint 7 — rebuilt to the prototype (scr-tasks): backbar ("All
 * tasks" + total count + Templates soft button), search, "MY FILTERS"
 * label before the saved-view chips, filter chips labelled
 * "Status:" + the filters note, a two-pill List |
 * Board seg with a mode hint, and the NEW TASK card (label + field +
 * Save) as the LAST list item. Design-only: the ViewModel, search,
 * saved views, filter logic, List/Board state, TaskBoard drag, the
 * detail sheet and the search deep-link are untouched. Disclosed
 * deviations: the muted total count stays next to the title (the
 * prototype shows none — it is live information); the "Clear filter"
 * affordance stays in the empty state (the prototype has no such row).
 *
 * Design Batch 7 part 3 (brief §3, D5/D6/D8/D9/D10): backbar
 * geometry (40dp button at x10, gap 6, Templates .btn-soft.btn-sm
 * at the 18dp inset, 12dp bottom margin), search field spec
 * (placeholder --muted, text 15.5, line->teal border), saved/filter
 * chips on the shared NudgyChip (D6: RadioButton saved views,
 * Checkbox multi-toggle filters),
 * note/hint tiny12, seg shadow 4 -> 1, prototype vertical rhythm
 * (search ->12-> saved ->8-> filters ->8-> note ->16-> seg ->8->
 * hint ->14-> rows mb10 ->6-> NEW TASK), NEW TASK label 13/700
 * ls .04em + empty-Save note swap (D5) + no-date note copy (D9),
 * empty card kept-and-restyled (D8), hardcoded whites -> tokens.
 * The Board host seam (list state, bounds, userScrollEnabled,
 * auto-scroll) is untouched; rhythm is per-item top padding so
 * item indices and section bounds behave exactly as before.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(
    viewModel: TasksViewModel = hiltViewModel(),
    onBackClick: () -> Unit = {},
    onNavigateToTemplates: () -> Unit = {},
    // Sprint 3-5 — break the open task down (feature 20): the detail
    // sheet's button hands the task id to the chat's startSplit.
    onSplitTask: (String) -> Unit = {},
    // Sprint 6-4 (step 2e) — search deep-link: the id of the task a
    // search tap opened. Defaults to null so ordinary entries (Today,
    // bottom nav) keep the list with no sheet. Consumed once by the
    // LaunchedEffect below, same state pattern as GroupsScreen's
    // openGroupId (S5-3).
    openTaskId: String? = null,
    onOpenTaskIdConsumed: () -> Unit = {},
    // Batch 4 PR-2 — the shared Activity-scoped QuickAddViewModel
    // (owned by NudgyApp, passed through the NavHost; spec §7) —
    // the same instance Today renders, so a running turn/card
    // survives switching screens. Nullable: tests that render
    // Tasks without it keep today's QuickAddTask path untouched.
    quickAddViewModel: QuickAddViewModel? = null,
    // Batch 4 PR-2 — the non-create note's Open Chat pill.
    onOpenChatClick: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    // Batch 4 PR-2 — the note switch reads the flag snapshot
    // (Q4); the section itself collects the full state.
    var quickAddEngineV2 by remember(quickAddViewModel) {
        mutableStateOf(
            quickAddViewModel?.hintEngineV2?.value ?: false
        )
    }
    LaunchedEffect(quickAddViewModel) {
        quickAddViewModel?.hintEngineV2?.collect {
            quickAddEngineV2 = it
        }
    }
    DeleteErrorToastEffect(viewModel.deleteError)
    // Sprint 6-4 (step 2e) — open the deep-linked task's detail
    // sheet on entry. selectTask is a plain StateFlow set (no
    // viewModelScope launch), so calling it here is safe; the sheet
    // appears once the task list loads because selectedDetail
    // derives from allTasks (unfiltered), so a task hidden by the
    // current filter still opens. A stale id selects nothing.
    LaunchedEffect(openTaskId) {
        if (openTaskId != null) {
            viewModel.selectTask(openTaskId)
            onOpenTaskIdConsumed()
        }
    }
    // Design Batch 7 (D5): an empty NEW TASK Save tap swaps the
    // note line to the type-first copy (existing string, reused);
    // a successful create restores the standing note.
    var newTaskEmptyHint by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.lastCreatedTaskId) {
        if (uiState.lastCreatedTaskId != null) newTaskEmptyHint = false
    }
    var showSaveViewDialog by remember { mutableStateOf(false) }
    var saveViewName by remember { mutableStateOf("") }
    // Sprint 1-4 — List / Board toggle (Feature 5). Local UI state only.
    var viewMode by remember { mutableStateOf(TaskViewMode.LIST) }
    // Design Batch 5b — Board page auto-scroll seam: the stacked Board
    // lives in this LazyColumn, so dragging a card to a below-fold
    // section scrolls the page. The list state + its root bounds are
    // the host half; TaskBoard reports the pointer's root y and the
    // handler steps the list near the viewport edges.
    val tasksListState = rememberLazyListState()
    var tasksListBounds by remember { mutableStateOf<Rect?>(null) }
    // Design Batch 5b — while a Board card drag is in flight the page
    // must not scroll under the finger (the drag's own auto-scroll
    // seam moves it); the list scroll gesture would otherwise fight
    // an upward card drag from a scrolled page.
    var boardDragActive by remember { mutableStateOf(false) }
    val tasksDensity = LocalDensity.current
    val boardDragAutoScroll = remember(tasksListState, tasksDensity) {
        boardDragAutoScrollHandler(
            listState = tasksListState,
            viewportBounds = { tasksListBounds },
            edgePx = with(tasksDensity) { BOARD_PAGE_SCROLL_EDGE.toPx() },
            stepPx = with(tasksDensity) { BOARD_PAGE_SCROLL_STEP.toPx() }
        )
    }
    // Sprint 1-4 — file picker target: the task open in the detail sheet.
    var pendingAttachmentTaskId by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val attachmentError by viewModel.attachmentError.collectAsState()
    val pickFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val taskId = pendingAttachmentTaskId
        if (uri != null && taskId != null) viewModel.attachFile(taskId, uri)
        pendingAttachmentTaskId = null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyCanvas)
    ) {
        // Top bar (back — Tasks is not a bottom destination).
        TasksBackBar(
            totalCount = uiState.totalCount,
            onBackClick = onBackClick,
            onNavigateToTemplates = onNavigateToTemplates
        )

        if (uiState.isLoading) {
            Column(
                modifier = Modifier.padding(NudgyTokens.screenPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NudgySkeletonRow()
                NudgySkeletonRow()
                NudgySkeletonRow()
            }
            return@Column
        }

        LazyColumn(
            state = tasksListState,
            userScrollEnabled = !boardDragActive,
            modifier = Modifier
                .fillMaxSize()
                .testTag("tasks_list")
                .onGloballyPositioned { tasksListBounds = it.boundsInRoot() }
                .padding(horizontal = NudgyTokens.screenPadding)
            // Design Batch 7 (D10): no uniform arrangement — the
            // prototype rhythm is per-item top padding below
            // (search ->12-> saved ->8-> filters ->8-> note ->16->
            // seg ->8-> hint ->14-> rows mb10 ->6-> NEW TASK), so
            // item indices, the list state and the Board bounds
            // seam behave exactly as before.
        ) {
            // Sprint 7 — the quick-add moved to the BOTTOM of the list
            // (the NEW TASK card, last item): the prototype order is
            // search → filters → seg → list → new task.
            // Search (title / description — Tasks only, not global).
            item(key = "search") {
                TasksSearchField(
                    value = uiState.filter.text,
                    onValueChange = { viewModel.setSearchText(it) }
                )
            }

            // Saved views (prototype "MY FILTERS" row: the tiny bold
            // label sits before the user's actual saved-view chips —
            // the prototype's Everything/Work/High/Group are demo views).
            item(key = "saved_views") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        // Prototype: chiprow margin-top 12, padding
                        // 3x2 — the 12 is the rhythm gap, the 3 the
                        // chiprow's own vertical padding.
                        .padding(top = 12.dp)
                        .padding(vertical = 3.dp)
                ) {
                    Text(
                        text = stringResource(R.string.tasks_my_filters_label),
                        // Prototype .tiny 12/700 (MY FILTERS).
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = NudgyMuted,
                        modifier = Modifier.padding(start = 2.dp, end = 8.dp)
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 2.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(uiState.savedViews, key = { it.id }) { view ->
                            // Design Batch 7 (D6): shared NudgyChip;
                            // saved views are single-choice, so the
                            // selected announcement is RadioButton.
                            NudgyChip(
                                label = view.name,
                                selected = uiState.activeViewId == view.id,
                                onClick = { viewModel.applySavedView(view) },
                                role = Role.RadioButton
                            )
                        }
                    }
                    if (uiState.activeViewId != null) {
                        TextButton(onClick = {
                            uiState.activeViewId?.let { viewModel.deleteSavedView(it) }
                        }) {
                            Text(stringResource(R.string.common_delete), color = NudgyMuted)
                        }
                    }
                    TextButton(
                        onClick = { showSaveViewDialog = true },
                        enabled = !uiState.filter.isEmpty()
                    ) {
                        Text(stringResource(R.string.tasks_save_view), color = NudgyAccent)
                    }
                }
            }

            // Filter chips + the prototype's tiny note (the chips
            // toggle off on re-tap — that is what the note describes).
            item(key = "filters") {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    // Prototype: filter chiprow margin-top 8; the
                    // note below it is margin 8/2/0 (the Column's
                    // 8 + the note's 2dp start inset).
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    FilterChipRow(
                        filter = uiState.filter,
                        onFilterChange = { viewModel.setFilter(it) }
                    )
                    Text(
                        text = stringResource(R.string.tasks_filters_note),
                        // Prototype .tiny: 12, sub.
                        fontSize = 12.sp,
                        color = NudgyMuted,
                        modifier = Modifier.padding(start = 2.dp)
                    )
                }
            }

            // Sprint 1-4 — List / Board toggle (Feature 5): two modes.
            // Sprint 7: a two-pill segmented control (prototype .seg)
            // replaces the single FilterChip toggle; the testTags stay
            // so the S14 Board test keeps working. The hint below the
            // seg follows the mode.
            item(key = "view_mode") {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    // Prototype: seg margin-top 16, hint margin
                    // 8/2/0 below it.
                    modifier = Modifier.padding(top = 16.dp)
                ) {
                    ViewModeSeg(
                        viewMode = viewMode,
                        onModeChange = { viewMode = it }
                    )
                    Text(
                        text = stringResource(
                            if (viewMode == TaskViewMode.LIST) {
                                R.string.tasks_view_hint_list
                            } else {
                                R.string.tasks_board_seg_hint
                            }
                        ),
                        fontSize = 12.sp,
                        color = NudgyMuted,
                        modifier = Modifier.padding(start = 2.dp)
                    )
                }
            }

            // Task list.
            val activeItems = uiState.items.filter { !it.task.isCompleted }
            val doneItems = uiState.items.filter { it.task.isCompleted }
            if (uiState.items.isEmpty()) {
                item(key = "empty_state") {
                    // Design Batch 7 (D8): kept-and-restyled — the
                    // card + Clear filter stay (approved function;
                    // the prototype has centred text only), at row
                    // radius 18 with the prototype's 22x10 centred
                    // padding.
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp),
                        shape = NudgyTokens.rowRadius,
                        color = NudgyCard,
                        shadowElevation = NudgyTokens.cardElevation,
                        border = BorderStroke(1.dp, NudgyCardBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(
                                horizontal = 10.dp,
                                vertical = 22.dp
                            ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (uiState.filter.isEmpty()) {
                                    stringResource(R.string.tasks_no_tasks_yet)
                                } else {
                                    stringResource(R.string.tasks_empty_filtered_title)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = NudgyCharcoal,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = if (uiState.filter.isEmpty()) {
                                    // Sprint 7: the NEW TASK card is
                                    // BELOW the list now, not above.
                                    stringResource(R.string.tasks_empty_first_sub)
                                } else {
                                    stringResource(R.string.tasks_empty_filtered_sub)
                                },
                                // Prototype .small: 13, sub.
                                fontSize = 13.sp,
                                color = NudgyMuted,
                                textAlign = TextAlign.Center
                            )
                            if (!uiState.filter.isEmpty()) {
                                TextButton(onClick = { viewModel.clearFilter() }) {
                                    Text(stringResource(R.string.tasks_clear_filter), color = NudgyAccent)
                                }
                            }
                        }
                    }
                }
            } else if (viewMode == TaskViewMode.BOARD) {
                // Sprint 1-4 — Board view (Feature 5): the SAME filtered
                // items as the List, grouped by status. Dragging a card
                // moves it; ticking in the List moves it to Done here.
                item(key = "board") {
                    Column(
                        // Batch 10: no spacedBy here — each board
                        // section already carries margin-bottom 16,
                        // which IS the prototype note gap; the old
                        // spacedBy(12) + offset(-12) left 12dp of
                        // dead layout space below the note.
                        // Prototype: board wrap margin-top 14.
                        modifier = Modifier.padding(top = 14.dp)
                    ) {
                        TaskBoard(
                            items = uiState.items,
                            onMoveTask = { task, status, index, visibleItems ->
                                viewModel.moveTaskToPosition(task, status, index, visibleItems)
                            },
                            onTaskClick = { viewModel.selectTask(it.id) },
                            onDragAutoScroll = boardDragAutoScroll,
                            onDragActiveChanged = { boardDragActive = it },
                            // Sprint 6-3 — the board card carries the
                            // sample delete too (same deleteTask).
                            onDeleteSample = { viewModel.deleteTask(it) }
                        )
                        // Sprint 7: the prototype's tiny note below the
                        // columns (the drag behaviour itself is unchanged).
                        Text(
                            text = stringResource(R.string.tasks_board_note),
                            fontSize = 12.sp,
                            color = NudgyMuted,
                            // Sits 16 below the last section (its
                            // margin-bottom); NEW TASK card follows
                            // at its own margin-top 6 (prototype).
                            modifier = Modifier.padding(start = 2.dp)
                        )
                    }
                }
            } else {
                itemsIndexed(activeItems, key = { _, it -> it.task.id }) { index, item ->
                    // Prototype: list wrap margin-top 14, rows
                    // margin-bottom 10 (top padding here, so the
                    // item indices never move).
                    Box(
                        modifier = Modifier.padding(
                            top = if (index == 0) 14.dp else 10.dp
                        )
                    ) {
                        TaskRow(
                            item = item,
                            onToggle = { viewModel.toggleTask(item.task) },
                            onClick = { viewModel.selectTask(item.task.id) },
                            onDeleteSample = { viewModel.deleteTask(it) }
                        )
                    }
                }
                if (doneItems.isNotEmpty()) {
                    // Design fix 14 (K-5) — the prototype's task list is
                    // flat: no "Completed (N)" header. Done rows render
                    // right after the active ones, still recognisable
                    // by the checked checkbox + strikethrough title.
                    itemsIndexed(doneItems, key = { _, it -> it.task.id }) { index, item ->
                        Box(
                            modifier = Modifier.padding(
                                top = if (activeItems.isEmpty() && index == 0) {
                                    14.dp
                                } else {
                                    10.dp
                                }
                            )
                        ) {
                            TaskRow(
                                item = item,
                                onToggle = { viewModel.toggleTask(item.task) },
                                onClick = { viewModel.selectTask(item.task.id) },
                                onDeleteSample = { viewModel.deleteTask(it) }
                            )
                        }
                    }
                }
            }

            // Sprint 7 — NEW TASK card (prototype): the quick-add lives
            // HERE now, as the last item — label + field + teal Save
            // (the S7-2a showSaveButton variant) + the tiny note. The
            // create / lastCreated / due / priority behaviour is exactly
            // as it was at the top; only the position changed.
            item(key = "new_task") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        // Prototype: card margin-top 6 after the
                        // last row's margin-bottom 10 (16 total);
                        // after the empty state / Board (no row
                        // margin) the gap is the 6 alone.
                        .padding(
                            top = if (
                                viewMode == TaskViewMode.LIST &&
                                uiState.items.isNotEmpty()
                            ) {
                                16.dp
                            } else {
                                6.dp
                            }
                        ),
                    shape = NudgyTokens.cardRadius,
                    color = NudgyCard,
                    shadowElevation = NudgyTokens.cardElevation,
                    border = BorderStroke(1.dp, NudgyCardBorder)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = stringResource(R.string.tasks_new_task_label),
                            // Prototype label: 13/700, sub, ls .04em.
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = NudgyMuted,
                            letterSpacing = 0.52.sp
                        )
                        Spacer(modifier = Modifier.height(9.dp))
                        if (quickAddViewModel != null) {
                            // Batch 4 PR-2 — engine-wired Quick
                            // Add over the shared state (spec
                            // §6.2). Placeholder unchanged; the
                            // note below switches with the flag
                            // (Q4).
                            QuickAddSection(
                                viewModel = quickAddViewModel,
                                entry = QuickAddEntry.TASKS,
                                // Chat UX PR-2: result row tap opens
                                // the task's detail sheet right here.
                                onOpenTask = { viewModel.selectTask(it) },
                                placeholder = stringResource(
                                    R.string.tasks_new_task_placeholder
                                ),
                                onOpenChat = onOpenChatClick,
                                onEmptySubmit = {
                                    newTaskEmptyHint = true
                                },
                                onSubmitAccepted = {
                                    newTaskEmptyHint = false
                                }
                            )
                        } else {
                            val lastCreated = uiState.items
                                .firstOrNull {
                                    it.task.id == uiState.lastCreatedTaskId
                                }
                            QuickAddTask(
                                onCreate = { viewModel.createTask(it) },
                                isCreating = uiState.isCreating,
                                lastCreatedTask = lastCreated?.task,
                                onLastCreatedDue = { viewModel.setLastCreatedDue(it) },
                                onLastCreatedPriority = { viewModel.setLastCreatedPriority(it) },
                                onDismissLastCreated = { viewModel.clearLastCreated() },
                                // Design fix 14 (K-4) — the prototype's
                                // NEW TASK placeholder ("Task title…").
                                placeholder = stringResource(R.string.tasks_new_task_placeholder),
                                showSaveButton = true,
                                // Design Batch 7 (D5): empty Save swaps
                                // the note below (the field refocuses
                                // inside QuickAddTask) — the Tasks half
                                // of the shared always-teal Save.
                                onEmptySubmit = { newTaskEmptyHint = true }
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(
                                when {
                                    newTaskEmptyHint ->
                                        R.string.group_quickadd_type_first
                                    // Batch 4 PR-2 (Q4): flag on,
                                    // timed example + cap cost in
                                    // one line; flag off, today's
                                    // note verbatim.
                                    quickAddEngineV2 ->
                                        R.string.quick_add_engine_hint
                                    else ->
                                        R.string.tasks_new_task_note
                                }
                            ),
                            // Prototype .tiny: 12, sub, margin 8/2/0.
                            fontSize = 12.sp,
                            color = NudgyMuted,
                            modifier = Modifier.padding(start = 2.dp)
                        )
                    }
                }
            }

            // Design Batch 7 (D10): bottom spacer reviewed in code
            // — the shell Scaffold's innerPadding already insets
            // this list above the bottom nav (the centre button
            // sits inside the bar, no overlay), so the old 84dp
            // tail double-padded against the prototype's 110
            // (which includes its overlay nav). 42 = the D10
            // Today tail (18 screen padding + 24), so the NEW
            // TASK card clears the nav with the same breathing
            // room on both screens. Device check confirms.
            item(key = "bottom_spacer") { Spacer(modifier = Modifier.height(42.dp)) }
        }
    }

    // Detail sheet.
    val noAppOpenFileMessage = stringResource(R.string.tasks_no_app_open_file)
    val attachmentMissingMessage = stringResource(R.string.task_detail_attachment_missing)
    uiState.selectedDetail?.let { detail ->
        // Sprint 1-4 — attachments of the open task (Feature 10).
        val attachments by viewModel.observeAttachments(detail.task.id)
            .collectAsState(initial = emptyList())
        TaskDetailSheet(
            detail = detail,
            exactAlarmsAllowed = viewModel.exactAlarmsAllowed,
            onUpdateTask = { viewModel.updateSelectedTask(it) },
            onDeleteTask = { viewModel.deleteTask(it) },
            onAddSubtask = { parentId, title -> viewModel.addSubtask(parentId, title) },
            onToggleSubtask = { viewModel.toggleSubtask(it) },
            onDeleteSubtask = { viewModel.deleteSubtask(it) },
            onDismiss = { viewModel.dismissDetail() },
            // Sprint 3-5 — the detail sheet's "Break down" button.
            onSplitTask = onSplitTask,
            attachments = attachments,
            attachmentError = attachmentError,
            onAddAttachment = {
                pendingAttachmentTaskId = detail.task.id
                pickFileLauncher.launch("*/*")
            },
            onOpenAttachment = { attachment ->
                // FileProvider: the file lives in app-private storage, so
                // it can only be opened through a content Uri with a
                // one-shot read grant.
                val file = File(attachment.localPath)
                if (file.exists()) {
                    val uri = FileProvider.getUriForFile(
                        context,
                        "com.nextgentool.nudgy.fileprovider",
                        file
                    )
                    val intent = android.content.Intent(
                        android.content.Intent.ACTION_VIEW
                    ).apply {
                        setDataAndType(uri, attachment.mimeType)
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(intent) }.onFailure {
                        viewModel.setAttachmentError(noAppOpenFileMessage)
                    }
                } else {
                    // The row outlived its file (backup-restore to a
                    // new phone restores rows, not files — they are
                    // excluded from backup/transfer). Say so instead
                    // of silently doing nothing.
                    viewModel.setAttachmentError(attachmentMissingMessage)
                }
            },
            onDeleteAttachment = { viewModel.removeAttachment(it) },
            onClearAttachmentError = { viewModel.clearAttachmentError() }
        )
    }

    // Save-view dialog.
    if (showSaveViewDialog) {
        // Design Fix Batch 4: shared dialog shell. Design Batch 7:
        // the field takes the prototype .field spec (text 15.5,
        // placeholder --muted, line -> teal border), same as search.
        NudgyDialog(
            onDismissRequest = { showSaveViewDialog = false },
            title = stringResource(R.string.tasks_save_this_view),
            dismissButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { showSaveViewDialog = false },
                    modifier = Modifier.fillMaxWidth(),
                    variant = NudgyPillButtonVariant.Ghost
                )
            },
            confirmButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_save),
                    onClick = {
                        if (saveViewName.isNotBlank()) {
                            viewModel.saveCurrentView(saveViewName)
                            saveViewName = ""
                            showSaveViewDialog = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = saveViewName.isNotBlank()
                )
            }
        ) {
            OutlinedTextField(
                value = saveViewName,
                onValueChange = { saveViewName = it },
                textStyle = TextStyle(fontSize = 15.5.sp, color = NudgyCharcoal),
                placeholder = {
                    Text(
                        stringResource(R.string.tasks_view_name),
                        fontSize = 15.5.sp,
                        color = NudgyDim
                    )
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colorResource(R.color.nudgy_teal),
                    unfocusedBorderColor = NudgyCardBorder,
                    focusedContainerColor = NudgyCard,
                    unfocusedContainerColor = NudgyCard,
                    focusedTextColor = NudgyCharcoal,
                    unfocusedTextColor = NudgyCharcoal,
                    cursorColor = colorResource(R.color.nudgy_teal)
                ),
                singleLine = true,
                shape = NudgyTokens.fieldRadius,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Design Batch 7 — the Tasks backbar (prototype .backbar, P:618):
 * margin 2/0/12/-8 inside the 18dp screen padding, so the 40dp
 * back button sits at x10, gap 6 to the 21/800 title, Templates
 * (.btn-soft.btn-sm via NudgyPillButton Soft+Small) flush at the
 * 18dp right inset, 12dp bottom margin before the search field.
 * Screen top padding is the prototype 6 + backbar margin-top 2.
 * The muted total count stays (D8 keep-and-restyle — live
 * information the prototype does not show). Internal so the
 * Batch 7 specimen renders the real backbar.
 */
@Composable
internal fun TasksBackBar(
    totalCount: Int,
    onBackClick: () -> Unit,
    onNavigateToTemplates: () -> Unit
) {
    // Batch 8a: shared NudgyBackBar in wrapper-padding form — the
    // host is unpadded, so the wrapper supplies the 18dp inset +
    // 6dp top the padded screens get from screenPadding; button
    // x=10, trailing flush at 18, as before.
    Box(modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 6.dp)) {
        NudgyBackBar(
            title = stringResource(R.string.today_all_tasks),
            onBack = onBackClick
        ) {
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "$totalCount",
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted
            )
            // 10 + the bar's 6dp spacedBy = the old 16dp gap.
            Spacer(modifier = Modifier.width(10.dp))
            // Sprint 1-4 — templates (Feature 13). Design Batch 7:
            // prototype .btn-soft.btn-sm exactly (min-height 38,
            // padding 7x14, 14/500); the testTag stays.
            NudgyPillButton(
                text = stringResource(R.string.templates_title),
                onClick = onNavigateToTemplates,
                variant = NudgyPillButtonVariant.Soft,
                size = NudgyPillButtonSize.Small,
                testTag = "templates_button"
            )
        }
    }
}

/**
 * Design Batch 7 — the Tasks search field (prototype .field,
 * P:620-623): text 15.5, placeholder --muted (NudgyDim), 18dp
 * sub search icon, line border -> teal on focus, white container,
 * radius 16. Field height stays M3 56dp (D5 — the shared
 * BasicTextField height is a B8/global call). Internal so the
 * Batch 7 specimen renders the real field.
 */
@Composable
internal fun TasksSearchField(
    value: String,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = TextStyle(fontSize = 15.5.sp, color = NudgyCharcoal),
        placeholder = {
            Text(
                stringResource(R.string.tasks_search_hint),
                fontSize = 15.5.sp,
                color = NudgyDim
            )
        },
        leadingIcon = {
            Icon(
                modifier = Modifier.size(18.dp),
                imageVector = NudgyIcons.Search,
                contentDescription = null,
                tint = NudgyMuted
            )
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colorResource(R.color.nudgy_teal),
            unfocusedBorderColor = NudgyCardBorder,
            focusedContainerColor = NudgyCard,
            unfocusedContainerColor = NudgyCard,
            focusedTextColor = NudgyCharcoal,
            unfocusedTextColor = NudgyCharcoal,
            cursorColor = colorResource(R.color.nudgy_teal)
        ),
        singleLine = true,
        shape = NudgyTokens.fieldRadius,
        modifier = Modifier.fillMaxWidth()
    )
}

/**
 * Sprint 7 — the List | Board segmented control (prototype .seg):
 * a nudgy_track pill track; the selected pill is a white card with
 * a soft shadow and an ink label, the unselected one is plain with
 * a muted label (mirrors the old TodayTabButton (removed in simplification S2)). 2026-11-28 theme teal fix:
 * the old teal fill + cream label was wrong — the prototype's .seg
 * .on is white, not teal. The testTags stay `view_mode_list` /
 * `view_mode_board` so the S14 Board test keeps working. Local UI
 * state only — the caller owns viewMode. Design Batch 7: selected
 * shadow 4dp -> 1dp (prototype 0 1px 4px alpha .12, the B3/B5
 * precedent), track/transparent hardcoded colours -> tokens.
 * Internal so the Batch 7 specimen renders the real seg.
 */
@Composable
internal fun ViewModeSeg(
    viewMode: TaskViewMode,
    onModeChange: (TaskViewMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = NudgyTrack,
                shape = CircleShape
            )
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(TaskViewMode.LIST, TaskViewMode.BOARD).forEach { mode ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 38.dp)
                    .then(
                        if (viewMode == mode) {
                            Modifier
                                .shadow(1.dp, CircleShape)
                                .background(NudgyCard, CircleShape)
                        } else {
                            Modifier
                        }
                    )
                    .clickable { onModeChange(mode) }
                    .testTag("view_mode_${mode.name.lowercase()}")
            ) {
                Text(
                    text = stringResource(
                        if (mode == TaskViewMode.LIST) R.string.today_view_list
                        else R.string.today_view_board
                    ),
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
 * Design Batch 7 (D6) — the filter chip row on the shared
 * [NudgyChip] spec (prototype .chip: min-height 36, padding 7x13,
 * 13.5/500, selected teal/white, no M3 checkmark). Filters are
 * multi-toggle, so the selected announcement is Role.Checkbox.
 * Chip order: All / Priority / Status / Group (the project/tag
 * chips went with that feature, 2026-12-13). Prototype .chiprow
 * padding 3x2.
 */
@Composable
private fun FilterChipRow(
    filter: SavedViewFilter,
    onFilterChange: (SavedViewFilter) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 3.dp)
    ) {
        item(key = "chip_all") {
            NudgyChip(
                label = stringResource(R.string.tasks_filter_all),
                selected = filter.isEmpty(),
                onClick = { onFilterChange(SavedViewFilter.empty()) },
                role = Role.Checkbox
            )
        }
        Priority.entries.forEach { priority ->
            item(key = "chip_priority_${priority.name}") {
                val selected = filter.priority == priority
                NudgyChip(
                    label = priorityLabel(priority),
                    selected = selected,
                    onClick = {
                        onFilterChange(
                            filter.copy(priority = if (selected) null else priority)
                        )
                    },
                    role = Role.Checkbox
                )
            }
        }
        TaskStatus.entries.forEach { status ->
            item(key = "chip_status_${status.name}") {
                val selected = filter.status == status
                NudgyChip(
                    label = stringResource(
                        R.string.tasks_filter_status,
                        stringResource(
                            when (status) {
                                TaskStatus.TODO -> R.string.task_detail_status_todo
                                TaskStatus.IN_PROGRESS -> R.string.task_detail_status_in_progress
                                TaskStatus.DONE -> R.string.task_detail_status_done
                            }
                        )
                    ),
                    selected = selected,
                    onClick = {
                        onFilterChange(
                            filter.copy(status = if (selected) null else status)
                        )
                    },
                    role = Role.Checkbox
                )
            }
        }
        item(key = "chip_group") {
            NudgyChip(
                label = stringResource(R.string.tasks_filter_group),
                selected = filter.groupOnly,
                onClick = { onFilterChange(filter.copy(groupOnly = !filter.groupOnly)) },
                role = Role.Checkbox
            )
        }
    }
}


/**
 * Design Batch 7 — the Tasks list row is the shared
 * [NudgyTaskRow] card (dot -> checkbox -> body, radius 18,
 * padding 14, D7 rich meta). Row tap opens the detail sheet; the
 * checkbox toggle and the sample delete stay outside/above that
 * clickable exactly as before. Internal so the Batch 7 specimen
 * renders the real row.
 */
@Composable
internal fun TaskRow(
    item: TaskListItem,
    onToggle: () -> Unit,
    onClick: () -> Unit,
    // Sprint 6-3 — the sample row's one-tap delete (spec §6): null
    // in older call sites (no delete button renders).
    onDeleteSample: ((TaskEntity) -> Unit)? = null
) {
    NudgyTaskRow(
        item = item,
        metaLabel = formatDueLabel(item.task.dueDateEpochMillis, item.task.isCompleted),
        onToggle = onToggle,
        onClick = onClick,
        onDeleteSample = onDeleteSample,
        container = TaskRowContainer.Card,
        metaMode = TaskRowMetaMode.Rich
    )
}

@Composable
private fun formatDueLabel(dueMillis: Long, isCompleted: Boolean): String {
    if (dueMillis == TaskRepository.NO_DUE_DATE) {
        return stringResource(R.string.today_no_date)
    }
    val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
    val dateFmt = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
    val now = Calendar.getInstance()
    val due = Calendar.getInstance().apply { timeInMillis = dueMillis }
    val sameDay = now.get(Calendar.YEAR) == due.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == due.get(Calendar.DAY_OF_YEAR)
    val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
    val isTomorrow = tomorrow.get(Calendar.YEAR) == due.get(Calendar.YEAR) &&
        tomorrow.get(Calendar.DAY_OF_YEAR) == due.get(Calendar.DAY_OF_YEAR)
    val overdue = !isCompleted && dueMillis < startOfTodayMillis()
    val label = when {
        sameDay -> stringResource(R.string.nav_today) + ", " + timeFmt.format(dueMillis)
        isTomorrow -> stringResource(R.string.templates_use_tomorrow) + ", " +
            timeFmt.format(dueMillis)
        else -> dateFmt.format(dueMillis) + ", " + timeFmt.format(dueMillis)
    }
    return if (overdue) stringResource(R.string.tasks_due_overdue, label) else label
}

private fun startOfTodayMillis(): Long =
    Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
