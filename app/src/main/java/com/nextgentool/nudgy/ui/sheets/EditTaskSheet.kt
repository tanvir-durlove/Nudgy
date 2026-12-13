package com.nextgentool.nudgy.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskCategory
import com.nextgentool.nudgy.reminders.ReminderManager
import com.nextgentool.nudgy.ui.components.NudgyChip
import com.nextgentool.nudgy.ui.components.NudgyDatePickerDialog
import com.nextgentool.nudgy.ui.components.NudgyDialog
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.components.NudgySheet
import com.nextgentool.nudgy.ui.components.NudgySwitch
import com.nextgentool.nudgy.ui.components.NudgyTimePickerDialog
import com.nextgentool.nudgy.ui.components.categoryLabel
import com.nextgentool.nudgy.ui.components.PrioritySelector
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyBorder
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyFieldBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyPrimaryDark
import com.nextgentool.nudgy.ui.theme.NudgyBackground
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.components.NudgyIcons
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.TimeZone
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditTaskSheet(
    task: TaskEntity,
    onDismiss: () -> Unit,
    onUpdateTask: (TaskEntity) -> Unit,
    onDeleteTask: (taskId: String) -> Unit,
    onToggleComplete: (TaskEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var title by remember { mutableStateOf(task.title) }
    var description by remember { mutableStateOf(task.description ?: "") }
    var priority by remember { mutableStateOf(task.priority) }
    var category by remember { mutableStateOf(task.category) }
    var currentDueDateMillis by remember { mutableLongStateOf(task.dueDateEpochMillis) }
    var showM3DatePicker by remember { mutableStateOf(false) }
    var showM3TimePicker by remember { mutableStateOf(false) }
    var editPickedDateMillis by remember { mutableStateOf<Long?>(null) }
    var reminderSet by remember { mutableStateOf(task.reminderSet) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }

    val dateFormatter = remember { SimpleDateFormat("EEEE, MMM d · h:mm a", Locale.getDefault()) }

    // Batch 4: shared sheet chrome (top-28, handle, scrim, 88% cap,
    // 20h/22+nav padding). Header structure is established (D8:
    // geometry only, no title row added).
    NudgySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
        ) {
            // Header with status indicator and Close/Delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clickable {
                            onToggleComplete(task)
                            onDismiss()
                        }
                ) {
                    Icon(
                        imageVector = if (task.isCompleted) NudgyIcons.CheckCircle else NudgyIcons.Circle,
                        contentDescription = stringResource(R.string.edit_task_toggle_status_cd),
                        tint = if (task.isCompleted) NudgyPrimary else NudgyMuted,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = if (task.isCompleted) stringResource(R.string.edit_task_completed)
                        else stringResource(R.string.task_detail_status_in_progress),
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = if (task.isCompleted) NudgyPrimary else NudgyCharcoal
                        )
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showDeleteConfirmDialog = true },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            modifier = Modifier.size(22.dp),
                            imageVector = NudgyIcons.Trash,
                            contentDescription = stringResource(R.string.common_delete_task),
                            // Red lives in the confirm dialog only (D3).
                            tint = NudgyMuted
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                        Icon(
                            modifier = Modifier.size(22.dp),
                            imageVector = NudgyIcons.Close,
                            contentDescription = stringResource(R.string.common_close),
                            tint = NudgyCharcoal
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Title input
            val titleLabel = stringResource(R.string.edit_task_title_label)
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                placeholder = { Text(titleLabel, color = NudgyDim) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = titleLabel },
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NudgyPrimary,
                    unfocusedBorderColor = NudgyFieldBorder
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Description / notes
            val notesLabel = stringResource(R.string.edit_task_notes_label)
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                placeholder = { Text(stringResource(R.string.edit_task_notes_hint), color = NudgyDim) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = notesLabel },
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NudgyPrimary,
                    unfocusedBorderColor = NudgyFieldBorder
                ),
                maxLines = 2
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Due Date Display & Editor — Batch 9 E-3: flat kv
            // divider row (prototype .kv pad9, 14 sub / 14-500 value)
            // instead of the boxed row; the whole row stays the tap
            // target and Change stays as the affordance text.
            val editDueCd = stringResource(R.string.edit_task_edit_due_cd)
            HorizontalDivider(color = NudgyBorder, thickness = 1.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showM3DatePicker = true }
                    .semantics { contentDescription = editDueCd }
                    .padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.edit_task_due_date_time),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                    color = NudgyMuted
                )
                Text(
                    text = dateFormatter.format(currentDueDateMillis),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp, fontWeight = FontWeight.Medium
                    ),
                    color = NudgyCharcoal,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = stringResource(R.string.common_change),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = NudgyAccent
                )
            }
            HorizontalDivider(color = NudgyBorder, thickness = 1.dp)

            if (showM3DatePicker) {
                val currentCal = Calendar.getInstance().apply { timeInMillis = currentDueDateMillis }
                val initialUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                    set(Calendar.YEAR, currentCal.get(Calendar.YEAR))
                    set(Calendar.MONTH, currentCal.get(Calendar.MONTH))
                    set(Calendar.DAY_OF_MONTH, currentCal.get(Calendar.DAY_OF_MONTH))
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                // Batch 4 (D9): shared pickers; the date->time chain
                // is preserved via callbacks — picking a date opens
                // the time picker, dismissing either drops the pick.
                NudgyDatePickerDialog(
                    initialDateMillis = initialUtc.timeInMillis,
                    onDateSelected = { picked ->
                        editPickedDateMillis = picked
                        showM3DatePicker = false
                        showM3TimePicker = true
                    },
                    onDismiss = { showM3DatePicker = false }
                )
            }
            if (showM3TimePicker) {
                val timeCal = Calendar.getInstance().apply { timeInMillis = currentDueDateMillis }
                NudgyTimePickerDialog(
                    initialHour = timeCal.get(Calendar.HOUR_OF_DAY),
                    initialMinute = timeCal.get(Calendar.MINUTE),
                    onTimeSelected = { hour, minute ->
                        editPickedDateMillis?.let { picked ->
                            val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = picked }
                            currentDueDateMillis = Calendar.getInstance().apply {
                                set(Calendar.YEAR, utc.get(Calendar.YEAR))
                                set(Calendar.MONTH, utc.get(Calendar.MONTH))
                                set(Calendar.DAY_OF_MONTH, utc.get(Calendar.DAY_OF_MONTH))
                                set(Calendar.HOUR_OF_DAY, hour)
                                set(Calendar.MINUTE, minute)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }.timeInMillis
                        }
                        editPickedDateMillis = null
                        showM3TimePicker = false
                    },
                    onDismiss = { showM3TimePicker = false; editPickedDateMillis = null }
                )
            }

            // Past-due guard: a time picked for today that has already passed
            // rolls to tomorrow on save (same rule as the create sheet); an
            // older date stays overdue and gets no reminder — say so openly.
            val editNow = System.currentTimeMillis()
            val dueIsToday = run {
                val a = Calendar.getInstance()
                val b = Calendar.getInstance().apply { timeInMillis = currentDueDateMillis }
                a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
            }
            val dueInPast = currentDueDateMillis <= editNow
            if (dueInPast) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (dueIsToday) {
                        stringResource(R.string.edit_task_past_time_roll)
                    } else {
                        stringResource(R.string.edit_task_past_date)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = NudgyPrimaryDark
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Priority
            Text(
                text = stringResource(R.string.common_priority_label),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 13.sp, letterSpacing = 0.5.sp),
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            PrioritySelector(selected = priority, onSelect = { priority = it })

            Spacer(modifier = Modifier.height(18.dp))

            // Category
            Text(
                text = stringResource(R.string.common_category_label),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 13.sp, letterSpacing = 0.5.sp),
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TaskCategory.values().forEach { c ->
                    NudgyChip(
                        label = categoryLabel(c),
                        selected = c == category,
                        onClick = { category = c },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Reminder Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(NudgyCard)
                    .border(1.5.dp, NudgyCardBorder, RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (reminderSet) NudgyTealSoft else NudgyBackground),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = NudgyIcons.Bell,
                            contentDescription = null,
                            tint = if (reminderSet) NudgyPrimary else NudgyMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.edit_task_notification_reminder),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                            color = NudgyCharcoal
                        )
                        Text(
                            text = if (reminderSet) stringResource(R.string.edit_task_alarm_scheduled) else stringResource(R.string.edit_task_no_reminder),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                            color = NudgyMuted
                        )
                    }
                }

                NudgySwitch(
                    checked = reminderSet,
                    onCheckedChange = { reminderSet = it }
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Save Changes button (pill 44/500; disabled kept, D7)
            NudgyPillButton(
                text = stringResource(R.string.edit_task_save_changes),
                onClick = {
                    if (title.isNotBlank()) {
                        val finalDueMillis = if (dueInPast && dueIsToday) {
                            Calendar.getInstance().apply {
                                timeInMillis = currentDueDateMillis
                                add(Calendar.DAY_OF_YEAR, 1)
                            }.timeInMillis
                        } else {
                            currentDueDateMillis
                        }
                        // C9: never recompute the reminder when the due time
                        // is unchanged — pass the stored value through
                        // untouched, so an explicit "remind me at due" (or
                        // snoozed) reminder is not silently moved to due − 2h
                        // or cancelled. Only when the due time actually
                        // changed, recompute from the new due time, preserving
                        // the explicit-vs-lead distinction: explicit-at-due
                        // moves with due; a 2h lead recomputes from the new
                        // due (past-lead → due clamp lives inside
                        // dueReminderTriggerMillis, B2); any other stored
                        // time is an explicit custom time and is kept as-is.
                        // updateTask's explicitAtDue/custom branches then
                        // resolve the passed value (reminder-on with a null
                        // stored value recomputes the lead there).
                        val dueChanged = finalDueMillis != task.dueDateEpochMillis
                        val resolvedReminderMillis: Long? = when {
                            !reminderSet -> null
                            !dueChanged -> task.reminderEpochMillis
                            task.reminderEpochMillis != null &&
                                task.reminderEpochMillis == task.dueDateEpochMillis -> finalDueMillis
                            task.reminderEpochMillis != null &&
                                task.reminderEpochMillis != task.dueDateEpochMillis - ReminderManager.REMINDER_LEAD_MILLIS -> task.reminderEpochMillis
                            else -> ReminderManager.dueReminderTriggerMillis(null, finalDueMillis)
                        }
                        val updated = task.copy(
                            title = title.trim(),
                            description = if (description.isNotBlank()) description.trim() else null,
                            dueDateEpochMillis = finalDueMillis,
                            reminderEpochMillis = resolvedReminderMillis,
                            priority = priority,
                            category = category,
                            reminderSet = reminderSet
                        )
                        onUpdateTask(updated)
                        onDismiss()
                    }
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (showDeleteConfirmDialog) {
        // Batch 4 (D3): dialog shell, ghost-left / destructive-right.
        NudgyDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = stringResource(R.string.edit_task_delete_title),
            text = stringResource(R.string.edit_task_delete_body, task.title),
            dismissButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_cancel),
                    variant = NudgyPillButtonVariant.Ghost,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { showDeleteConfirmDialog = false }
                )
            },
            confirmButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_delete),
                    variant = NudgyPillButtonVariant.Destructive,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        showDeleteConfirmDialog = false
                        onDeleteTask(task.id)
                        onDismiss()
                    }
                )
            }
        )
    }
}
