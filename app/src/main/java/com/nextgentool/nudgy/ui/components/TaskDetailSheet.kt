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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.Role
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
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyError
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyBackground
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

    // Batch 4 — shared sheet chrome; the LazyColumn manages its own
    // insets (Batch 9 X-1: top 10 like the shared content padding,
    // 20 horizontal, 22 + nav-bar bottom) and the section
    // rhythm (header->kv 10, sections 18 top / 10 title->content,
    // actions margin-top 20) via per-item top padding below.
    NudgySheet(
        onDismissRequest = onDismiss,
        applyContentPadding = false
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                // Batch 9 X-14: keyboard inset, matching Create's
                // scroll-column placement.
                .imePadding()
                .testTag("task_detail_sheet_list"),
            contentPadding = PaddingValues(
                start = 20.dp, end = 20.dp, top = 10.dp, bottom = 22.dp
            )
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
                                // Batch 10 T-2: prototype .field 15.5
                                // (bare field fell back to bodyLarge 14.5).
                                textStyle = MaterialTheme.typography.bodyLarge
                                    .copy(fontSize = 15.5.sp),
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
                        // Batch 9 T-2: h3 mb4 + .small 13 meta.
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = metaText,
                            fontSize = 13.sp,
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
                        modifier = Modifier.padding(top = 10.dp),
                        text = stringResource(R.string.task_detail_group_readonly),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                        color = NudgyMuted
                    )
                }
            }

            // Phase 3 (issue 2, TD-8) — the kv block first, prototype
            // order: Due / Estimate / Status / Repeat. The extra
            // sections (Priority / Project / Tags / Actual time) sit
            // below it, then Subtasks.
            item {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    // Due as a kv row (TD-9): tap opens the date picker;
                    // Change time / Clear sit inside the row, next to the
                    // value — no separate button row.
                    // Batch 9 T-3: relative-day Due value
                    // (prototype "Today · 10:30 AM"); other days
                    // keep the date form. Today/Tomorrow words
                    // reuse existing bare strings (no new pair);
                    // locale source unchanged (Locale.getDefault).
                    val dueValue = if (task.dueDateEpochMillis == TaskRepository.NO_DUE_DATE) {
                        stringResource(R.string.task_detail_no_date)
                    } else {
                        val dueDay = Calendar.getInstance()
                            .apply { timeInMillis = task.dueDateEpochMillis }
                        fun sameDayAs(offsetDays: Int): Boolean {
                            val other = Calendar.getInstance()
                                .apply { add(Calendar.DAY_OF_YEAR, offsetDays) }
                            return other.get(Calendar.YEAR) == dueDay.get(Calendar.YEAR) &&
                                other.get(Calendar.DAY_OF_YEAR) ==
                                dueDay.get(Calendar.DAY_OF_YEAR)
                        }
                        val dueTime = SimpleDateFormat("h:mm a", Locale.getDefault())
                            .format(task.dueDateEpochMillis)
                        when {
                            sameDayAs(0) ->
                                "${stringResource(R.string.today_time_label)} · $dueTime"
                            sameDayAs(1) ->
                                "${stringResource(R.string.templates_use_tomorrow)} · $dueTime"
                            else -> SimpleDateFormat(
                                "EEE, MMM d · h:mm a", Locale.getDefault()
                            ).format(task.dueDateEpochMillis)
                        }
                    }
                    KvRow(
                        label = stringResource(R.string.task_detail_due),
                        value = dueValue,
                        onClick = if (!isGroup) ({ showDatePicker = true }) else null,
                        valueTestTag = "task_detail_due_value"
                    ) {
                        if (task.dueDateEpochMillis != TaskRepository.NO_DUE_DATE && !isGroup) {
                            // Batch 10 T-3: plain-text affordances
                            // (Edit Due kv precedent) — Small pills
                            // inflated the kv row to ~56dp vs the
                            // prototype plain kv ~38. Clear keeps
                            // its muted distinction.
                            Text(
                                text = stringResource(R.string.task_detail_change_time),
                                style = MaterialTheme.typography.bodySmall
                                    .copy(fontWeight = FontWeight.Medium),
                                color = NudgyAccent,
                                modifier = Modifier
                                    .clickable(role = Role.Button) {
                                        showTimePicker = true
                                    }
                                    .padding(start = 12.dp)
                            )
                            Text(
                                text = stringResource(R.string.common_clear),
                                style = MaterialTheme.typography.bodySmall
                                    .copy(fontWeight = FontWeight.Medium),
                                color = NudgyMuted,
                                modifier = Modifier
                                    .clickable(role = Role.Button) {
                                        onUpdateTask(
                                            task.copy(
                                                dueDateEpochMillis =
                                                    TaskRepository.NO_DUE_DATE
                                            )
                                        )
                                    }
                                    .padding(start = 12.dp)
                            )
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
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 18.dp)
                ) {
                    SectionTitle(stringResource(R.string.task_detail_priority))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Priority.entries.forEach { priority ->
                            NudgyChip(
                                label = priorityLabel(priority),
                                selected = task.priority == priority,
                                onClick = { onUpdateTask(task.copy(priority = priority)) },
                                enabled = !isGroup
                            )
                        }
                    }
                }
            }

            // Project.
            item {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 18.dp)
                ) {
                    SectionTitle(stringResource(R.string.task_detail_project))
                    val projectName = allProjects.firstOrNull { it.id == task.projectId }?.name
                        ?: stringResource(R.string.task_detail_no_project)
                    NudgyPillButton(
                        text = projectName,
                        onClick = { showProjectDialog = true },
                        enabled = !isGroup,
                        variant = NudgyPillButtonVariant.Soft,
                        size = NudgyPillButtonSize.Small
                    )
                }
            }

            // Tags.
            item {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 18.dp)
                ) {
                    SectionTitle(stringResource(R.string.task_detail_tags))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (detail.tags.isEmpty()) {
                            Text(
                                text = stringResource(R.string.task_detail_no_tags),
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                color = NudgyMuted
                            )
                        } else {
                            detail.tags.forEach { tag ->
                                // Tag chip: pill, padding 2x8, 11.5sp.
                                // Palette stays restricted (Batch 1 D3);
                                // legacy stored colours still render via
                                // colorFromHex in the selector, untouched.
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(NudgyBackground)
                                        // Batch 9 T-6: 1dp line border.
                                        .border(1.dp, NudgyCardBorder, CircleShape)
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = tag.name,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = NudgyMuted
                                    )
                                }
                            }
                        }
                        NudgyPillButton(
                            text = stringResource(R.string.task_detail_edit_tags),
                            onClick = { showTagDialog = true },
                            enabled = !isGroup,
                            variant = NudgyPillButtonVariant.Soft,
                            size = NudgyPillButtonSize.Small
                        )
                    }
                }
            }

            // Actual time (S1-5, Feature 18) — top-level personal tasks
            // only, after Tags (TD-8). A subtask's actual time means
            // nothing to the Weekly review, and group tasks are
            // read-only.
            if (!isGroup && !isSubtask) {
                item {
                    Box(modifier = Modifier.padding(top = 18.dp)) {
                        ActualTimeSection(
                            task = task,
                            onUpdateTask = onUpdateTask
                        )
                    }
                }
            }

            // Subtasks (one level only — a subtask has no subtask section).
            if (!isSubtask) {
                item {
                    Column(modifier = Modifier.padding(top = 18.dp)) {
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
                                    modifier = Modifier
                                        .height(36.dp)
                                        .testTag("split_task_button")
                                ) { Text(stringResource(R.string.task_detail_break_down), color = NudgyAccent) }
                            }
                        }
                        // Phase 3 (issue 2, TD-13) — full-width progress
                        // bar, prototype 8px, #E7ECEA track, teal fill.
                        val subtaskTotal = detail.subtasks.size
                        val subtaskProgress = if (subtaskTotal == 0) 0f
                        else detail.subtasks.count { it.isCompleted } / subtaskTotal.toFloat()
                        Spacer(modifier = Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = subtaskProgress,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .testTag("subtask_progress_bar"),
                            color = colorResource(R.color.nudgy_teal),
                            trackColor = NudgyTrack
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        detail.subtasks.forEach { subtask ->
                            // Subtask row: top divider, padding 9x0,
                            // 14.5sp text, shared 22dp checkbox; the
                            // delete affordance stays a 40dp target.
                            // Group (read-only) rows disable the
                            // checkbox (Batch 4 enabled param).
                            Column {
                                HorizontalDivider(color = NudgyBorder, thickness = 1.dp)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 9.dp)
                                ) {
                                    // Batch 7: 34dp hit box offset -6
                                    // so the visual box keeps its
                                    // position; reported height stays
                                    // 22, so the row does not grow.
                                    // The old 10dp gap is absorbed by
                                    // the wider footprint (title x
                                    // moves 32 -> 34).
                                    NudgyCheckbox(
                                        checked = subtask.isCompleted,
                                        onCheckedChange = { onToggleSubtask(subtask) },
                                        enabled = !isGroup,
                                        contentDescription = subtask.title,
                                        modifier = Modifier.offset(x = (-6).dp)
                                    )
                                    Text(
                                        text = subtask.title,
                                        fontSize = 14.5.sp,
                                        textDecoration = if (subtask.isCompleted) {
                                            TextDecoration.LineThrough
                                        } else {
                                            TextDecoration.None
                                        },
                                        color = if (subtask.isCompleted) {
                                            NudgyMuted
                                        } else {
                                            NudgyCharcoal
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (!isGroup) {
                                        IconButton(
                                            onClick = { onDeleteSubtask(subtask.id) },
                                            modifier = Modifier.size(40.dp)
                                        ) {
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
                        }
                        // Phase 3 (issue 2, TD-14) — empty state + the
                        // no-auto-complete note, prototype copy.
                        if (detail.subtasks.isEmpty()) {
                            Text(
                                text = stringResource(R.string.task_detail_no_subtasks),
                                fontSize = 12.5.sp,
                                color = NudgyMuted
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                        Text(
                            text = stringResource(R.string.task_detail_subtask_note),
                            fontSize = 12.5.sp,
                            color = NudgyMuted,
                            modifier = Modifier.padding(
                                top = if (detail.subtasks.isEmpty()) 0.dp else 10.dp
                            )
                        )
                        if (!isGroup) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = newSubtaskTitle,
                                    onValueChange = { newSubtaskTitle = it },
                                    placeholder = { Text(stringResource(R.string.task_detail_add_subtask), color = NudgyDim) },
                                    textStyle = MaterialTheme.typography.bodyLarge
                                        .copy(fontSize = 15.5.sp),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    shape = NudgyTokens.fieldRadius,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                // Phase 3 (issue 2, TD-15) — btn-soft
                                // "Add" (teal-soft bg, teal-dark text)
                                // instead of the "+" icon button.
                                // Batch 9 X-11: shared pill, same
                                // soft/44/15-500 form + testTag.
                                // Batch 9 T-7: prototype .btn-soft is
                                // never disabled-grey; empty tap is a
                                // guarded no-op, colours stay soft.
                                NudgyPillButton(
                                    text = stringResource(R.string.task_detail_add),
                                    onClick = {
                                        if (newSubtaskTitle.isNotBlank()) {
                                            onAddSubtask(task.id, newSubtaskTitle)
                                            newSubtaskTitle = ""
                                        }
                                    },
                                    variant = NudgyPillButtonVariant.Soft,
                                    testTag = "subtask_add_button"
                                )
                            }
                        }
                    }
                }
            }

            // Notes (TD-16) — after Subtasks, prototype order. The
            // description still saves with Save changes.
            item {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 18.dp)
                ) {
                    SectionTitle(stringResource(R.string.search_section_notes))
                    OutlinedTextField(
                        value = description,
                        onValueChange = { if (!isGroup) description = it },
                        placeholder = {
                            Text(
                                stringResource(R.string.task_detail_notes_hint),
                                color = NudgyDim
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyLarge
                            .copy(fontSize = 15.5.sp),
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
                  Box(modifier = Modifier.padding(top = 18.dp)) {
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
            }

            // Reminder (TD-10) — a summary button-row that opens the
            // separate Reminder sheet; the inline chip block is gone.
            item {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 18.dp)
                ) {
                    SectionTitle(stringResource(R.string.common_reminder))
                    if (task.dueDateEpochMillis == TaskRepository.NO_DUE_DATE) {
                        Text(
                            text = stringResource(R.string.task_detail_set_due_for_reminder),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                            color = NudgyMuted
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(NudgyCard)
                                .border(
                                    BorderStroke(1.5.dp, NudgyBorder),
                                    RoundedCornerShape(18.dp)
                                )
                                .clickable(enabled = !isGroup) { showReminderSheet = true }
                                .padding(14.dp)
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
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = NudgyCharcoal
                                )
                                Text(
                                    text = if (isGroup) {
                                        stringResource(R.string.task_detail_time_based_only)
                                    } else {
                                        stringResource(R.string.task_detail_reminder_tap_to_change)
                                    },
                                    fontSize = 12.5.sp,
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 20.dp)
                ) {
                    if (!isGroup) {
                        // Completion path unchanged (ads detail-sheet
                        // defer rule): same onUpdateTask toggle.
                        NudgyPillButton(
                            text = stringResource(
                                if (task.status == TaskStatus.DONE) {
                                    R.string.task_detail_mark_not_done
                                } else {
                                    R.string.task_detail_mark_done
                                }
                            ),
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
                            modifier = Modifier.weight(1f),
                            variant = NudgyPillButtonVariant.Teal,
                            testTag = "mark_done_button"
                        )
                    }
                    // Pair: Save ghost right of Mark done (teal).
                    // Group read-only: single Done, full-width teal (D3).
                    NudgyPillButton(
                        text = if (isGroup) {
                            stringResource(R.string.common_done)
                        } else {
                            stringResource(R.string.task_detail_save_changes)
                        },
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
                        modifier = Modifier.weight(1f),
                        variant = if (isGroup) {
                            NudgyPillButtonVariant.Teal
                        } else {
                            NudgyPillButtonVariant.Ghost
                        },
                        testTag = "save_changes_button"
                    )
                }
            }
            // Delete sits below Save changes as a small text button
            // (TD-4 decision): the sheet is the only delete path for a
            // normal task, so it stays — just separated from the
            // primary actions.
            if (!isGroup) {
                item {
                    // Established form kept: Delete is an immediate
                    // action here, not a confirm, so it stays a
                    // separated text button (TD-4) — now red text
                    // (approved destructive token) instead of ink.
                    TextButton(
                        onClick = {
                            onDeleteTask(task)
                            onDismiss()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .heightIn(min = 40.dp)
                            .testTag("task_detail_delete")
                    ) {
                        Text(
                            text = stringResource(R.string.task_detail_delete_task),
                            color = NudgyError
                        )
                    }
                }
            }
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
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EstimateQuickPick.entries.forEach { pick ->
                NudgyChip(
                    label = pluralStringResource(R.plurals.duration_minutes, pick.minutes, pick.minutes),
                    selected = estimate == pick.minutes,
                    onClick = {
                        showCustom = false
                        onUpdateTask(task.copy(estimatedMinutes = pick.minutes))
                    },
                    enabled = enabled,
                    testTag = "estimate_pick_${pick.minutes}"
                )
            }
            NudgyChip(
                label = stringResource(R.string.task_detail_custom),
                selected = estimate != null && estimate !in EstimateQuickPick.entries.map { it.minutes },
                onClick = { showCustom = true },
                enabled = enabled,
                testTag = "estimate_pick_custom"
            )
            if (estimate != null) {
                TextButton(
                    onClick = {
                        showCustom = false
                        onUpdateTask(task.copy(estimatedMinutes = null))
                    },
                    modifier = Modifier
                        .height(36.dp)
                        .testTag("estimate_clear")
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
                NudgyPillButton(
                    text = stringResource(R.string.common_save),
                    onClick = {
                        if (customValid) {
                            onUpdateTask(task.copy(estimatedMinutes = customMinutes))
                            showCustom = false
                            customText = ""
                        }
                    },
                    enabled = customValid,
                    testTag = "estimate_custom_save"
                )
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
            NudgyPillButton(
                text = stringResource(R.string.common_save),
                onClick = {
                    if (actualValid) {
                        onUpdateTask(task.copy(actualMinutes = actualMinutes))
                    }
                },
                enabled = actualValid && actualMinutes != task.actualMinutes,
                testTag = "actual_minutes_save"
            )
            if (task.actualMinutes != null) {
                TextButton(
                    onClick = { onUpdateTask(task.copy(actualMinutes = null)) },
                    modifier = Modifier
                        .height(36.dp)
                        .testTag("actual_minutes_clear")
                ) { Text(stringResource(R.string.common_clear), color = NudgyMuted) }
            }
        }
        if (task.actualMinutes != null) {
            Text(
                text = stringResource(
                        R.string.task_detail_actually_took,
                        formatMinutesLocalized(task.actualMinutes)
                    ),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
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
    Column {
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
        Spacer(modifier = Modifier.height(10.dp))
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                color = NudgyError,
                modifier = Modifier.clickable { onClearError() }
            )
            Spacer(modifier = Modifier.height(10.dp))
        }
        if (attachments.isEmpty()) {
            Text(
                text = stringResource(R.string.task_detail_no_files),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                color = NudgyMuted
            )
        }
        attachments.forEach { attachment ->
            // Attachment row: top divider, 38x38 tile (radius 11,
            // bg + border), name 14.5/500, 40dp actions.
            Column {
                HorizontalDivider(color = NudgyBorder, thickness = 1.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(NudgyBackground)
                            .border(1.dp, NudgyBorder, RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            modifier = Modifier.size(18.dp),
                            imageVector = NudgyIcons.Paperclip,
                            contentDescription = null,
                            tint = NudgyMuted
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = attachment.fileName,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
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
                    IconButton(
                        onClick = { onOpen(attachment) },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            modifier = Modifier.size(22.dp),
                            imageVector = NudgyIcons.OpenInNew,
                            contentDescription = stringResource(R.string.task_detail_open_file_cd, attachment.fileName),
                            tint = colorResource(R.color.nudgy_teal)
                        )
                    }
                    IconButton(
                        onClick = { onDelete(attachment.id) },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            modifier = Modifier.size(22.dp),
                            imageVector = NudgyIcons.Trash,
                            contentDescription = stringResource(R.string.task_detail_delete_item_cd, attachment.fileName),
                            tint = NudgyMuted
                        )
                    }
                }
            }
        }
        // Phase 3 (issue 2, TD-17) — "Attach a file" is a ghost button
        // below the list now, not a small text button in the header.
        Spacer(modifier = Modifier.height(10.dp))
        // Ghost btn-sm (38/14) with its paperclip icon — NudgyPillButton
        // has no icon slot, so this stays an M3 Button at btn-sm size.
        Button(
            onClick = onAdd,
            border = BorderStroke(1.dp, NudgyBorder),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = NudgyCard,
                contentColor = NudgyCharcoal
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
            modifier = Modifier
                .heightIn(min = 38.dp)
                .testTag("attach_file_button")
        ) {
            Icon(
                imageVector = NudgyIcons.Paperclip,
                contentDescription = null,
                tint = NudgyCharcoal,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.task_detail_attach_file),
                fontSize = 14.sp,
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

    // Batch 4 — shared dialog shell; single Done = full-width teal (D3).
    NudgyDialog(
        onDismissRequest = onDismiss,
        title = title,
        confirmButton = {
            NudgyPillButton(
                text = stringResource(R.string.common_done),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    ) {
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
                                .heightIn(min = 40.dp)
                                .clickable { onToggle(label.id) }
                                .padding(vertical = 4.dp)
                        ) {
                            // Batch 7: same compensation as the
                            // subtask row — offset -6, gap absorbed
                            // by the 34dp footprint, height stays
                            // 22 reported (row min-height 40).
                            NudgyCheckbox(
                                checked = label.id in selectedIds,
                                onCheckedChange = { onToggle(label.id) },
                                contentDescription = label.name,
                                modifier = Modifier.offset(x = (-6).dp)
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
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                    color = NudgyCharcoal,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            editingId = label.id
                                            editingName = label.name
                                        }
                                )
                            }
                            IconButton(
                                onClick = { onDelete(label.id) },
                                modifier = Modifier.size(40.dp)
                            ) {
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
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TagColorPalette.forEach { hex ->
                        // 36dp touch target around the 24dp swatch.
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable { newColor = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(colorFromHex(hex)),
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
                }
                TextButton(
                    onClick = {
                        if (newName.isNotBlank()) {
                            onCreate(newName.trim(), newColor)
                            newName = ""
                        }
                    },
                    enabled = newName.isNotBlank(),
                    modifier = Modifier.height(36.dp)
                ) { Text(stringResource(R.string.common_add), color = NudgyAccent) }
            }
    }
}
