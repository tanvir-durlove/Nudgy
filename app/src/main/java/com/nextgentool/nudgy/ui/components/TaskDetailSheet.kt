package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.ProjectEntity
import com.nextgentool.nudgy.data.local.entity.TagEntity
import com.nextgentool.nudgy.data.local.entity.TaskAttachmentEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyBorder
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyBackground
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.theme.NudgyTealDark
import com.nextgentool.nudgy.ui.theme.NudgyTrack
import com.nextgentool.nudgy.ui.viewmodel.TaskDetailState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Tag / project colours — restricted to the prototype palette (D3):
 * teal, teal-dark, sub, muted. Legacy stored hexes render as teal;
 * user data is never rewritten.
 */
val TagColorPalette = listOf(
    "#0F766E", "#0B5E57", "#475569", "#94A3B8"
)

fun colorFromHex(hex: String): Color =
    if (hex.uppercase() in TagColorPalette) {
        try {
            Color(android.graphics.Color.parseColor(hex))
        } catch (e: Exception) {
            NudgyPrimary
        }
    } else {
        NudgyPrimary
    }

/** A tag or project, reduced to what the selector dialog needs. */
data class LabelItem(val id: String, val name: String, val colorHex: String)

/**
 * Sprint 1-1 — task detail sheet (Feature 2).
 *
 * Title (tap the header title to edit) / description edit here (saved
 * with Save changes); due date + time, priority, project, tags and
 * subtasks apply immediately. A subtask is one level only — the sheet
 * of a subtask shows no subtask section.
 *
 * Group tasks (groupId != null) are READ-ONLY here: everything is shown
 * as plain text, no editing, no delete — the admin-only rule (Sprint 5
 * Q3): only the creator can edit a group task.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailSheet(
    detail: TaskDetailState,
    allTags: List<TagEntity>,
    allProjects: List<ProjectEntity>,
    exactAlarmsAllowed: Boolean = true,
    onUpdateTask: (TaskEntity) -> Unit,
    onDeleteTask: (TaskEntity) -> Unit,
    onSetTags: (taskId: String, tagIds: List<String>) -> Unit,
    onCreateTag: (String, String) -> Unit,
    onDeleteTag: (String) -> Unit,
    onRenameTag: (TagEntity, String) -> Unit,
    onCreateProject: (String, String) -> Unit,
    onDeleteProject: (String) -> Unit,
    onRenameProject: (ProjectEntity, String) -> Unit,
    onAddSubtask: (String, String) -> Unit,
    onToggleSubtask: (TaskEntity) -> Unit,
    onDeleteSubtask: (String) -> Unit,
    onDismiss: () -> Unit,
    // Sprint 3-5 — break the open task into subtasks (feature 20).
    // Optional with a no-op default so existing callers keep
    // compiling; the Tasks screen passes the chat's startSplit.
    onSplitTask: (String) -> Unit = {},
    // Sprint 1-4 — attachments (Feature 10). Optional with no-op defaults
    // so existing callers keep compiling; the Tasks screen passes them.
    attachments: List<TaskAttachmentEntity> = emptyList(),
    attachmentError: String? = null,
    onAddAttachment: () -> Unit = {},
    onOpenAttachment: (TaskAttachmentEntity) -> Unit = {},
    onDeleteAttachment: (String) -> Unit = {},
    onClearAttachmentError: () -> Unit = {}
) {
    val task = detail.task
    val isGroup = task.groupId != null
    val isSubtask = task.parentTaskId != null
    var title by remember(task.id) { mutableStateOf(task.title) }
    var description by remember(task.id) { mutableStateOf(task.description ?: "") }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showTagDialog by remember { mutableStateOf(false) }
    var showProjectDialog by remember { mutableStateOf(false) }
    var newSubtaskTitle by remember { mutableStateOf("") }
    // Phase 3 (issue 2, TD-1) — the header title turns into the edit
    // field when tapped; (TD-10) the Reminder sheet's visibility.
    var editingTitle by remember(task.id) { mutableStateOf(false) }
    var showReminderSheet by remember { mutableStateOf(false) }

    ModalBottomSheet(
        tonalElevation = 0.dp,
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NudgyCard
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
                .testTag("task_detail_sheet_list"),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Phase 3 (issue 2, TD-1/2/3) — the header IS the task:
            // priority dot + title (19sp/700, tap to edit) + meta line
            // + X. The old "Task details" label and the separate Title
            // field are gone; title edits still save with Save changes.
            item {
                val projectName = allProjects.firstOrNull { it.id == task.projectId }?.name
                val metaText = stringResource(
                    R.string.task_detail_priority_meta, priorityLabel(task.priority)
                ) + (projectName?.let { " · $it" }
                    ?: if (isGroup) {
                        " " + stringResource(R.string.task_detail_group_task_suffix)
                    } else {
                        ""
                    })
                // Coral is a dot only, never text — the high-priority
                // dot is the one approved coral use in this sheet.
                val dotColor = priorityDotColor(task.priority)
                Row(verticalAlignment = Alignment.Top) {
                    Box(
                        modifier = Modifier
                            .padding(top = 9.dp)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .testTag("task_detail_priority_dot")
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        if (editingTitle) {
                            OutlinedTextField(
                                value = title,
                                onValueChange = { if (!isGroup) title = it },
                                singleLine = true,
                                readOnly = isGroup,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                trailingIcon = {
                                    IconButton(onClick = { editingTitle = false }) {
                                        Icon(
                                            modifier = Modifier.size(22.dp),
                                            imageVector = NudgyIcons.Check,
                                            contentDescription = null,
                                            tint = NudgyAccent
                                        )
                                    }
                                },
                                shape = NudgyTokens.fieldRadius,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("task_detail_title_field")
                            )
                        } else {
                            Text(
                                text = title.ifBlank { task.title },
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                color = NudgyCharcoal,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isGroup) { editingTitle = true }
                                    .testTag("task_detail_title")
                            )
                        }
                        Text(
                            text = metaText,
                            fontSize = 13.5.sp,
                            color = NudgyMuted
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("task_detail_close")
                    ) {
                        Icon(
                            modifier = Modifier.size(22.dp),
                            imageVector = NudgyIcons.Close,
                            contentDescription = stringResource(R.string.task_detail_close),
                            tint = NudgyCharcoal
                        )
                    }
                }
            }

            if (isGroup) {
                item {
                    Text(
                        text = stringResource(R.string.task_detail_group_readonly),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyMuted
                    )
                }
            }

            // Phase 3 (issue 2, TD-8) — the kv block first, prototype
            // order: Due / Estimate / Status / Repeat. The extra
            // sections (Priority / Project / Tags / Actual time) sit
            // below it, then Subtasks.
            item {
                Column {
                    // Due as a kv row (TD-9): tap opens the date picker;
                    // Change time / Clear sit inside the row, next to the
                    // value — no separate button row.
                    KvRow(
                        label = stringResource(R.string.task_detail_due),
                        value = if (task.dueDateEpochMillis == TaskRepository.NO_DUE_DATE) {
                            stringResource(R.string.task_detail_no_date)
                        } else {
                            SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault())
                                .format(task.dueDateEpochMillis)
                        },
                        onClick = if (!isGroup) ({ showDatePicker = true }) else null,
                        valueTestTag = "task_detail_due_value"
                    ) {
                        if (task.dueDateEpochMillis != TaskRepository.NO_DUE_DATE && !isGroup) {
                            TextButton(
                                onClick = { showTimePicker = true },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.task_detail_change_time),
                                    color = NudgyAccent,
                                    fontSize = 13.5.sp
                                )
                            }
                            TextButton(
                                onClick = {
                                    onUpdateTask(
                                        task.copy(dueDateEpochMillis = TaskRepository.NO_DUE_DATE)
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.common_clear),
                                    color = NudgyMuted,
                                    fontSize = 13.5.sp
                                )
                            }
                        }
                    }
                    // Estimate as a kv row (TD-12): tap expands the chip
                    // editor below it; the editor itself is unchanged.
                    EstimateSection(
                        task = task,
                        enabled = !isGroup,
                        onUpdateTask = onUpdateTask
                    )
                    // Status as a read-only kv row (TD-7): In progress
                    // changes on the Board, never here.
                    KvRow(
                        label = stringResource(R.string.task_detail_status),
                        value = when (task.status) {
                            TaskStatus.TODO -> stringResource(R.string.task_detail_status_todo)
                            TaskStatus.IN_PROGRESS -> stringResource(R.string.task_detail_status_in_progress)
                            TaskStatus.DONE -> stringResource(R.string.task_detail_status_done)
                        },
                        valueTestTag = "task_detail_status_value"
                    )
                    // Repeat as a kv row + chips (TD-11).
                    RecurrenceSection(
                        task = task,
                        enabled = !isGroup,
                        onUpdateTask = onUpdateTask
                    )
                }
            }

            // Estimate + actual time live below the kv block now
            // (TD-8): Estimate is a kv row in the block above, Actual
            // time follows Tags.

            // Priority.
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.task_detail_priority))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Priority.entries.forEach { priority ->
                            val selected = task.priority == priority
                            FilterChip(
                                shape = CircleShape,
                                selected = selected,
                                onClick = { if (!isGroup) onUpdateTask(task.copy(priority = priority)) },
                                label = {
                                    Text(priorityLabel(priority))
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colorResource(R.color.nudgy_teal),
selectedLabelColor = Color.White,
                                    // Unselected: explicit theme-aware colors (same
                                    // M3-defaults trap as the task-list chips).
                                    containerColor = NudgyCard,
                                    labelColor = NudgyCharcoal
                                )
                            )
                        }
                    }
                }
            }

            // Project.
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.task_detail_project))
                    val projectName = allProjects.firstOrNull { it.id == task.projectId }?.name
                        ?: stringResource(R.string.task_detail_no_project)
                    TextButton(
                        onClick = { showProjectDialog = true },
                        enabled = !isGroup
                    ) { Text(projectName, color = NudgyAccent) }
                }
            }

            // Tags.
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.task_detail_tags))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (detail.tags.isEmpty()) {
                            Text(
                                text = stringResource(R.string.task_detail_no_tags),
                                style = MaterialTheme.typography.bodyMedium,
                                color = NudgyMuted
                            )
                        } else {
                            detail.tags.forEach { tag ->
                                Box(
                                    modifier = Modifier
                                        .clip(NudgyTokens.cardRadius)
                                        .background(NudgyBackground)
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = tag.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NudgyCharcoal
                                    )
                                }
                            }
                        }
                        TextButton(
                            onClick = { showTagDialog = true },
                            enabled = !isGroup
                        ) { Text(stringResource(R.string.task_detail_edit_tags), color = NudgyAccent) }
                    }
                }
            }

            // Actual time (S1-5, Feature 18) — top-level personal tasks
            // only, after Tags (TD-8). A subtask's actual time means
            // nothing to the Weekly review, and group tasks are
            // read-only.
            if (!isGroup && !isSubtask) {
                item {
                    ActualTimeSection(
                        task = task,
                        onUpdateTask = onUpdateTask
                    )
                }
            }

            // Subtasks (one level only — a subtask has no subtask section).
            if (!isSubtask) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.task_detail_subtasks),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = NudgyCharcoal,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = stringResource(
                                    R.string.task_detail_subtasks_done,
                                    detail.subtasks.count { it.isCompleted },
                                    detail.subtasks.size
                                ),
                                fontSize = 12.5.sp,
                                color = NudgyMuted,
                                modifier = Modifier.testTag("subtask_progress_count")
                            )
                            // Sprint 3-5 — break this task down (feature
                            // 20): asks the chat to split it with the
                            // LLM. A group task is read-only and a
                            // subtask has no subtask section, so the
                            // button only ever shows on a personal
                            // top-level task.
                            if (!isGroup) {
                                TextButton(
                                    onClick = { onSplitTask(task.id) },
                                    modifier = Modifier.testTag("split_task_button")
                                ) { Text(stringResource(R.string.task_detail_break_down), color = NudgyAccent) }
                            }
                        }
                        // Phase 3 (issue 2, TD-13) — full-width progress
                        // bar, prototype 8px, #E7ECEA track, teal fill.
                        val subtaskTotal = detail.subtasks.size
                        val subtaskProgress = if (subtaskTotal == 0) 0f
                        else detail.subtasks.count { it.isCompleted } / subtaskTotal.toFloat()
                        LinearProgressIndicator(
                            progress = subtaskProgress,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .testTag("subtask_progress_bar"),
                            color = colorResource(R.color.nudgy_teal),
                            trackColor = NudgyTrack
                        )
                        detail.subtasks.forEach { subtask ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Checkbox(
                                    checked = subtask.isCompleted,
                                    onCheckedChange = { if (!isGroup) onToggleSubtask(subtask) },
                                    enabled = !isGroup,
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = colorResource(R.color.nudgy_teal)
                                    )
                                )
                                Text(
                                    text = subtask.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        textDecoration = if (subtask.isCompleted) {
                                            TextDecoration.LineThrough
                                        } else {
                                            TextDecoration.None
                                        }
                                    ),
                                    color = if (subtask.isCompleted) {
                                        NudgyMuted
                                    } else {
                                        NudgyCharcoal
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                if (!isGroup) {
                                    IconButton(onClick = { onDeleteSubtask(subtask.id) }) {
                                        Icon(
                                            modifier = Modifier.size(22.dp),
                                            imageVector = NudgyIcons.Trash,
                                            contentDescription = stringResource(R.string.task_detail_delete_subtask_cd),
                                            tint = NudgyMuted
                                        )
                                    }
                                }
                            }
                        }
                        // Phase 3 (issue 2, TD-14) — empty state + the
                        // no-auto-complete note, prototype copy.
                        if (detail.subtasks.isEmpty()) {
                            Text(
                                text = stringResource(R.string.task_detail_no_subtasks),
                                fontSize = 12.5.sp,
                                color = NudgyMuted
                            )
                        }
                        Text(
                            text = stringResource(R.string.task_detail_subtask_note),
                            fontSize = 12.5.sp,
                            color = NudgyMuted
                        )
                        if (!isGroup) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = newSubtaskTitle,
                                    onValueChange = { newSubtaskTitle = it },
                                    placeholder = { Text(stringResource(R.string.task_detail_add_subtask)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    shape = NudgyTokens.fieldRadius,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                // Phase 3 (issue 2, TD-15) — btn-soft
                                // "Add" (teal-soft bg, teal-dark text)
                                // instead of the "+" icon button.
                                Button(
                                    onClick = {
                                        if (newSubtaskTitle.isNotBlank()) {
                                            onAddSubtask(task.id, newSubtaskTitle)
                                            newSubtaskTitle = ""
                                        }
                                    },
                                    enabled = newSubtaskTitle.isNotBlank(),
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = NudgyTealSoft,
                                        contentColor = NudgyTealDark
                                    ),
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .testTag("subtask_add_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.task_detail_add),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Notes (TD-16) — after Subtasks, prototype order. The
            // description still saves with Save changes.
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.search_section_notes))
                    OutlinedTextField(
                        value = description,
                        onValueChange = { if (!isGroup) description = it },
                        placeholder = { Text(stringResource(R.string.task_detail_notes_hint)) },
                        readOnly = isGroup,
                        minLines = 2,
                        shape = NudgyTokens.fieldRadius,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Attachments (S1-4, Feature 10) — top-level personal tasks only.
            if (!isGroup && !isSubtask) {
                item {
                    AttachmentSection(
                        attachments = attachments,
                        error = attachmentError,
                        onAdd = onAddAttachment,
                        onOpen = onOpenAttachment,
                        onDelete = onDeleteAttachment,
                        onClearError = onClearAttachmentError
                    )
                }
            }

            // Reminder (TD-10) — a summary button-row that opens the
            // separate Reminder sheet; the inline chip block is gone.
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.common_reminder))
                    if (task.dueDateEpochMillis == TaskRepository.NO_DUE_DATE) {
                        Text(
                            text = stringResource(R.string.task_detail_set_due_for_reminder),
                            style = MaterialTheme.typography.bodyMedium,
                            color = NudgyMuted
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(NudgyTokens.cardRadius)
                                .background(NudgyCard)
                                .border(
                                    BorderStroke(1.5.dp, NudgyBorder),
                                    NudgyTokens.cardRadius
                                )
                                .clickable(enabled = !isGroup) { showReminderSheet = true }
                                .padding(12.dp)
                                .testTag("reminder_summary_button")
                        ) {
                            Icon(
                                modifier = Modifier.size(22.dp),
                                imageVector = NudgyIcons.Bell,
                                contentDescription = null,
                                tint = NudgyMuted
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = reminderSummaryLabel(task),
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = NudgyCharcoal
                                )
                                Text(
                                    text = if (isGroup) {
                                        stringResource(R.string.task_detail_time_based_only)
                                    } else {
                                        stringResource(R.string.task_detail_reminder_tap_to_change)
                                    },
                                    fontSize = 13.5.sp,
                                    color = NudgyMuted
                                )
                            }
                        }
                    }
                }
            }

            // Phase 3 (issue 2, TD-5/6) — pill buttons: "Mark done /
            // Mark not done" toggles completion (subtasks are NOT
            // auto-completed) and "Save changes" saves title/notes and
            // closes. A group sheet is read-only, so it shows only
            // "Done" (dismiss).
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (!isGroup) {
                        Button(
                            onClick = {
                                onUpdateTask(
                                    task.copy(
                                        status = if (task.status == TaskStatus.DONE) {
                                            TaskStatus.TODO
                                        } else {
                                            TaskStatus.DONE
                                        }
                                    )
                                )
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colorResource(R.color.nudgy_teal),
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .testTag("mark_done_button")
                        ) {
                            Text(
                                text = stringResource(
                                    if (task.status == TaskStatus.DONE) {
                                        R.string.task_detail_mark_not_done
                                    } else {
                                        R.string.task_detail_mark_done
                                    }
                                ),
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (!isGroup && title.isNotBlank()) {
                                onUpdateTask(
                                    task.copy(
                                        title = title.trim(),
                                        description = description.trim().ifBlank { null }
                                    )
                                )
                            }
                            onDismiss()
                        },
                        border = BorderStroke(1.dp, NudgyBorder),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NudgyCard,
                            contentColor = NudgyCharcoal
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .testTag("save_changes_button")
                    ) {
                        Text(
                            text = if (isGroup) {
                                stringResource(R.string.common_done)
                            } else {
                                stringResource(R.string.task_detail_save_changes)
                            },
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
            // Delete sits below Save changes as a small text button
            // (TD-4 decision): the sheet is the only delete path for a
            // normal task, so it stays — just separated from the
            // primary actions.
            if (!isGroup) {
                item {
                    TextButton(
                        onClick = {
                            onDeleteTask(task)
                            onDismiss()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("task_detail_delete")
                    ) {
                        Text(
                            text = stringResource(R.string.task_detail_delete_task),
                            color = NudgyCharcoal
                        )
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(8.dp)) }
        }
    }

    // Phase 3 (issue 2, TD-10) — the separate Reminder sheet.
    if (showReminderSheet) {
        ReminderSheet(
            task = task,
            exactAlarmsAllowed = exactAlarmsAllowed,
            enabled = !isGroup,
            onUpdateTask = onUpdateTask,
            onDismiss = { showReminderSheet = false }
        )
    }

    if (showDatePicker) {
        NudgyDatePickerDialog(
            initialDateMillis = task.dueDateEpochMillis
                .takeIf { it != TaskRepository.NO_DUE_DATE },
            onDateSelected = { dateMillis ->
                showDatePicker = false
                onUpdateTask(task.copy(dueDateEpochMillis = combineDateAndTime(dateMillis, 9, 0)))
            },
            onDismiss = { showDatePicker = false }
        )
    }
    if (showTimePicker) {
        val due = task.dueDateEpochMillis
        val cal = Calendar.getInstance().apply { timeInMillis = due }
        NudgyTimePickerDialog(
            initialHour = cal.get(Calendar.HOUR_OF_DAY),
            initialMinute = cal.get(Calendar.MINUTE),
            onTimeSelected = { hour, minute ->
                showTimePicker = false
                val (year, month, day) = localDateParts(due)
                onUpdateTask(
                    task.copy(
                        dueDateEpochMillis = Calendar.getInstance().apply {
                            set(Calendar.YEAR, year)
                            set(Calendar.MONTH, month)
                            set(Calendar.DAY_OF_MONTH, day)
                            set(Calendar.HOUR_OF_DAY, hour)
                            set(Calendar.MINUTE, minute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                    )
                )
            },
            onDismiss = { showTimePicker = false }
        )
    }
    if (showTagDialog) {
        LabelSelectorDialog(
            title = stringResource(R.string.task_detail_tags),
            labels = allTags.map { LabelItem(it.id, it.name, it.color) },
            selectedIds = detail.tags.map { it.id }.toSet(),
            multiSelect = true,
            onToggle = { tagId ->
                val current = detail.tags.map { it.id }.toSet()
                onSetTags(
                    task.id,
                    if (tagId in current) (current - tagId).toList() else (current + tagId).toList()
                )
            },
            onCreate = onCreateTag,
            onDelete = onDeleteTag,
            onRename = { id, name ->
                allTags.firstOrNull { it.id == id }?.let { onRenameTag(it, name) }
            },
            onDismiss = { showTagDialog = false }
        )
    }
    if (showProjectDialog) {
        LabelSelectorDialog(
            title = stringResource(R.string.task_detail_project),
            labels = allProjects.map { LabelItem(it.id, it.name, it.color) },
            selectedIds = task.projectId?.let { setOf(it) }.orEmpty(),
            multiSelect = false,
            onToggle = { projectId ->
                onUpdateTask(task.copy(projectId = if (task.projectId == projectId) null else projectId))
            },
            onCreate = onCreateProject,
            onDelete = onDeleteProject,
            onRename = { id, name ->
                allProjects.firstOrNull { it.id == id }?.let { onRenameProject(it, name) }
            },
            onDismiss = { showProjectDialog = false }
        )
    }
}

/**
 * Phase 3 (issue 2) — a prototype kv row: label in sub colour (14sp) on
 * the left, medium-weight value (14sp) on the right, 9px vertical padding,
 * a 1px line above. Used for Due / Estimate / Status / Repeat.
 */
@Composable
internal fun KvRow(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
    valueTestTag: String? = null,
    rowTestTag: String? = null,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Column {
        HorizontalDivider(color = NudgyBorder, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 9.dp)
                .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
                .then(if (rowTestTag != null) Modifier.testTag(rowTestTag) else Modifier),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 14.sp,
                color = NudgyMuted,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = value,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = NudgyCharcoal,
                modifier = if (valueTestTag != null) Modifier.testTag(valueTestTag) else Modifier
            )
            trailing()
        }
    }
}

/** Phase 3 (issue 2) — a prototype section title: 17sp, bold. */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
        color = NudgyCharcoal
    )
}

/**
 * Sprint 1-5 — estimate editor (Feature 18, spec §6).
 *
 * Quick-pick 15 / 30 / 60 minutes + a custom number of minutes, or
 * clear the estimate (Q8 — never mandatory). Applies immediately, the
 * same as Priority in this sheet. Plan's 8h budget and the Timeline's
 * blocks already read estimatedMinutes (S1-2); setting one here makes
 * the block longer there. A task with no estimate stays a point on
 * the timeline, never a block.
 */
@Composable
private fun EstimateSection(
    task: TaskEntity,
    enabled: Boolean,
    onUpdateTask: (TaskEntity) -> Unit
) {
    var showEditor by remember(task.id) { mutableStateOf(false) }
    var showCustom by remember { mutableStateOf(false) }
    var customText by remember { mutableStateOf("") }
    val customMinutes = customText.toIntOrNull()
    val customValid = customMinutes != null && customMinutes in 1..MAX_MINUTES_PER_TASK
    val estimate = task.estimatedMinutes
    Column {
        KvRow(
            label = stringResource(R.string.task_detail_estimate),
            value = estimate?.let { formatMinutesLocalized(it) } ?: "—",
            onClick = if (enabled) ({ showEditor = !showEditor }) else null,
            valueTestTag = "task_detail_estimate_value",
            rowTestTag = "estimate_kv_row"
        )
        if (showEditor) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EstimateQuickPick.entries.forEach { pick ->
                val selected = estimate == pick.minutes
                FilterChip(
                    shape = CircleShape,
                    selected = selected,
                    onClick = {
                        showCustom = false
                        onUpdateTask(task.copy(estimatedMinutes = pick.minutes))
                    },
                    label = { Text(pluralStringResource(R.plurals.duration_minutes, pick.minutes, pick.minutes)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colorResource(R.color.nudgy_teal),
selectedLabelColor = Color.White,
                        // Unselected: explicit theme-aware colors (same
                        // M3-defaults trap as the task-list chips).
                        containerColor = NudgyCard,
                        labelColor = NudgyCharcoal
                    ),
                    modifier = Modifier.testTag("estimate_pick_${pick.minutes}")
                )
            }
            FilterChip(
                shape = CircleShape,
                selected = estimate != null && estimate !in EstimateQuickPick.entries.map { it.minutes },
                onClick = { showCustom = true },
                label = { Text(stringResource(R.string.task_detail_custom)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colorResource(R.color.nudgy_teal),
selectedLabelColor = Color.White,
                    // Unselected: explicit theme-aware colors (same
                    // M3-defaults trap as the task-list chips).
                    containerColor = NudgyCard,
                    labelColor = NudgyCharcoal
                ),
                modifier = Modifier.testTag("estimate_pick_custom")
            )
            if (estimate != null) {
                TextButton(
                    onClick = {
                        showCustom = false
                        onUpdateTask(task.copy(estimatedMinutes = null))
                    },
                    modifier = Modifier.testTag("estimate_clear")
                ) { Text(stringResource(R.string.common_clear), color = NudgyMuted) }
            }
        }
        if (showCustom) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = customText,
                    onValueChange = { customText = it.filter { c -> c.isDigit() } },
                    placeholder = { Text(stringResource(R.string.templates_minutes)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    shape = NudgyTokens.fieldRadius,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("estimate_custom_field")
                )
                Button(
                    onClick = {
                        if (customValid) {
                            onUpdateTask(task.copy(estimatedMinutes = customMinutes))
                            showCustom = false
                            customText = ""
                        }
                    },
                    enabled = customValid,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorResource(R.color.nudgy_teal),
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag("estimate_custom_save")
                ) { Text(stringResource(R.string.common_save), color = Color.White) }
            }
        }
            }
        }
    }
}

/** Quick-pick estimates (Feature 18, spec §6): 15 / 30 / 60 minutes. */
private enum class EstimateQuickPick(val minutes: Int) {
    MIN_15(15),
    MIN_30(30),
    MIN_60(60)
}

/** A single task never takes more than a day of minutes (sanity cap). */
private const val MAX_MINUTES_PER_TASK = 1440

/**
 * Sprint 1-5 — actual-time editor (Feature 18, spec §6).
 *
 * Hand-written only — there is no timer in Sprint 1 (auto-tracking
 * comes with Sprint 4's Pomodoro, feature 24). The logged actual
 * surfaces on the finished task in the Weekly review. Applies
 * immediately, the same as the estimate above.
 */
@Composable
private fun ActualTimeSection(
    task: TaskEntity,
    onUpdateTask: (TaskEntity) -> Unit
) {
    var actualText by remember(task.id, task.actualMinutes) {
        mutableStateOf(task.actualMinutes?.toString() ?: "")
    }
    val actualMinutes = actualText.toIntOrNull()
    val actualValid = actualMinutes != null && actualMinutes in 1..MAX_MINUTES_PER_TASK
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.task_detail_actual_time))
        Text(
            text = stringResource(R.string.task_detail_actual_time_hint),
            style = MaterialTheme.typography.bodySmall,
            color = NudgyMuted
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = actualText,
                onValueChange = { actualText = it.filter { c -> c.isDigit() } },
                placeholder = { Text(stringResource(R.string.templates_minutes)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                shape = NudgyTokens.fieldRadius,
                modifier = Modifier
                    .weight(1f)
                    .testTag("actual_minutes_field")
            )
            Button(
                onClick = {
                    if (actualValid) {
                        onUpdateTask(task.copy(actualMinutes = actualMinutes))
                    }
                },
                enabled = actualValid && actualMinutes != task.actualMinutes,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.nudgy_teal),
                    contentColor = Color.White
                ),
                modifier = Modifier.testTag("actual_minutes_save")
            ) { Text(stringResource(R.string.common_save), color = Color.White) }
            if (task.actualMinutes != null) {
                TextButton(
                    onClick = { onUpdateTask(task.copy(actualMinutes = null)) },
                    modifier = Modifier.testTag("actual_minutes_clear")
                ) { Text(stringResource(R.string.common_clear), color = NudgyMuted) }
            }
        }
        if (task.actualMinutes != null) {
            Text(
                text = stringResource(
                        R.string.task_detail_actually_took,
                        formatMinutesLocalized(task.actualMinutes)
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted
            )
        }
    }
}

/**
 * Sprint 1-4 — file attachments (Feature 10, spec §6).
 *
 * Files are LOCAL-ONLY (locked decision 6): copied into app-private
 * storage, Room holds only the path. Limits (spec-fixed): 25 MB per
 * file, 10 files per task — a rejected add shows the reason here,
 * never a silent drop. Tapping a row opens the file in another app
 * (via FileProvider); deleting removes the row AND the file.
 */
@Composable
private fun AttachmentSection(
    attachments: List<TaskAttachmentEntity>,
    error: String?,
    onAdd: () -> Unit,
    onOpen: (TaskAttachmentEntity) -> Unit,
    onDelete: (String) -> Unit,
    onClearError: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.task_detail_attachments),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = NudgyCharcoal,
                modifier = Modifier.weight(1f)
            )
            // Phase 3 (issue 2, TD-17) — the limits, prototype copy.
            Text(
                text = stringResource(R.string.task_detail_attachment_limits),
                fontSize = 12.5.sp,
                color = NudgyMuted
            )
        }
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyAccent,
                modifier = Modifier.clickable { onClearError() }
            )
        }
        if (attachments.isEmpty()) {
            Text(
                text = stringResource(R.string.task_detail_no_files),
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted
            )
        }
        attachments.forEach { attachment ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    modifier = Modifier.size(22.dp),
                    imageVector = NudgyIcons.Paperclip,
                    contentDescription = null,
                    tint = NudgyMuted
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = attachment.fileName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyCharcoal,
                        maxLines = 1
                    )
                    Text(
                        text = stringResource(
                            R.string.task_detail_stored_on_device,
                            formatFileSize(attachment.sizeBytes)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = NudgyMuted
                    )
                }
                IconButton(onClick = { onOpen(attachment) }) {
                    Icon(
                        modifier = Modifier.size(22.dp),
                        imageVector = NudgyIcons.OpenInNew,
                        contentDescription = stringResource(R.string.task_detail_open_file_cd, attachment.fileName),
                        tint = colorResource(R.color.nudgy_teal)
                    )
                }
                IconButton(onClick = { onDelete(attachment.id) }) {
                    Icon(
                        modifier = Modifier.size(22.dp),
                        imageVector = NudgyIcons.Trash,
                        contentDescription = stringResource(R.string.task_detail_delete_item_cd, attachment.fileName),
                        tint = NudgyMuted
                    )
                }
            }
        }
        // Phase 3 (issue 2, TD-17) — "Attach a file" is a ghost button
        // below the list now, not a small text button in the header.
        Button(
            onClick = onAdd,
            border = BorderStroke(1.dp, NudgyBorder),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = NudgyCard,
                contentColor = NudgyCharcoal
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier
                .heightIn(min = 36.dp)
                .testTag("attach_file_button")
        ) {
            Icon(
                imageVector = NudgyIcons.Paperclip,
                contentDescription = null,
                tint = colorResource(R.color.nudgy_teal),
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.task_detail_attach_file),
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

private fun formatFileSize(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    else -> String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
}

/**
 * One dialog for tags (multi-select) and projects (single-select): pick,
 * create (name + colour), rename (tap the name) and delete. The same
 * dialog is the management UI — there is no separate Tags screen.
 */
@Composable
fun LabelSelectorDialog(
    title: String,
    labels: List<LabelItem>,
    selectedIds: Set<String>,
    multiSelect: Boolean,
    onToggle: (String) -> Unit,
    onCreate: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    var newColor by remember { mutableStateOf(TagColorPalette.first()) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var editingName by remember { mutableStateOf("") }

    AlertDialog(
        tonalElevation = 0.dp,
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                ) {
                    items(labels, key = { it.id }) { label ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggle(label.id) }
                                .padding(vertical = 4.dp)
                        ) {
                            Checkbox(
                                checked = label.id in selectedIds,
                                onCheckedChange = { onToggle(label.id) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = colorResource(R.color.nudgy_teal)
                                )
                            )
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(colorFromHex(label.colorHex))
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            if (editingId == label.id) {
                                OutlinedTextField(
                                    shape = NudgyTokens.fieldRadius,
                                    value = editingName,
                                    onValueChange = { editingName = it },
                                    singleLine = true,
                                    trailingIcon = {
                                        IconButton(onClick = {
                                            if (editingName.isNotBlank()) {
                                                onRename(label.id, editingName.trim())
                                            }
                                            editingId = null
                                        }) {
                                            Icon(
                                                modifier = Modifier.size(22.dp),
                                                imageVector = NudgyIcons.Check,
                                                contentDescription = stringResource(R.string.task_detail_save_name_cd)
                                            )
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                Text(
                                    text = label.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = NudgyCharcoal,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            editingId = label.id
                                            editingName = label.name
                                        }
                                )
                            }
                            IconButton(onClick = { onDelete(label.id) }) {
                                Icon(
                                    modifier = Modifier.size(22.dp),
                                    imageVector = NudgyIcons.Trash,
                                    contentDescription = stringResource(R.string.task_detail_delete_item_cd, label.name),
                                    tint = NudgyMuted
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text(stringResource(R.string.task_detail_new_name)) },
                    singleLine = true,
                    shape = NudgyTokens.fieldRadius,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TagColorPalette.forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(colorFromHex(hex))
                                .clickable { newColor = hex }
                                .padding(2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (newColor == hex) {
                                Icon(
                                    imageVector = NudgyIcons.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
                TextButton(
                    onClick = {
                        if (newName.isNotBlank()) {
                            onCreate(newName.trim(), newColor)
                            newName = ""
                        }
                    },
                    enabled = newName.isNotBlank()
                ) { Text(stringResource(R.string.common_add), color = NudgyAccent) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_done)) }
        }
    )
}
