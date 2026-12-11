package com.nextgentool.nudgy.ui.sheets

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.Notifications
import java.util.Locale
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskCategory
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.ui.components.categoryLabel
import com.nextgentool.nudgy.ui.components.priorityLabel
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyChipBackground
import com.nextgentool.nudgy.ui.theme.NudgyFieldBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyPrimaryDark
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateTaskSheet(
    onDismiss: () -> Unit,
    onSaveTask: (
        title: String,
        description: String?,
        dueEpochMillis: Long,
        priority: Priority,
        category: TaskCategory,
        reminderSet: Boolean
    ) -> Unit,
    // i18n PR-5: null resolves to the resourced default inside
    // the composable (callers may still pass their own title).
    headerTitle: String? = null,
    headerSubtitle: String? = null,
    saveButtonText: String? = null,
    // Sprint 2-3 — share-to-task prefill (Feature 12, Q5(a)): a share
    // opens this sheet with its title/description already filled.
    // initialHasNoDueDate = the share carries NO due date (Q5(a)) and
    // must not silently invent one — the sheet gains a "No date"
    // state for it instead of defaulting to today.
    initialTitle: String = "",
    initialDescription: String = "",
    initialHasNoDueDate: Boolean = false,
    initialReminderSet: Boolean = true,
    modifier: Modifier = Modifier
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember { mutableStateOf(initialTitle) }
    var description by remember { mutableStateOf(initialDescription) }
    var priority by remember { mutableStateOf(Priority.MEDIUM) }
    var category by remember { mutableStateOf(TaskCategory.WORK) }
    var selectedDayOption by remember { mutableIntStateOf(0) } // Shortcuts: 0: Today, 1: Tomorrow, 2: In 2 Days (a picked date overrides these)
    var selectedTimeOption by remember { mutableIntStateOf(1) } // 0: 9 AM, 1: 2 PM, 2: 7 PM
    var customHour by remember { mutableIntStateOf(14) }
    var customMinute by remember { mutableIntStateOf(0) }
    var hasCustomTime by remember { mutableStateOf(false) }
    // Sprint 2-3 — "No date" state (share flow): choosing any day
    // or a custom date clears it; picking it clears any custom date.
    var hasNoDueDate by remember { mutableStateOf(initialHasNoDueDate) }
    var reminderSet by remember { mutableStateOf(initialReminderSet) }
    var hasCustomDate by remember { mutableStateOf(false) }

    // C10: surface the notification-permission state in the reminder
    // toggle area — a denied permission must not masquerade as a working
    // reminder. Re-read on every composition of the sheet.
    val context = LocalContext.current
    val notificationsBlocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) != PackageManager.PERMISSION_GRANTED
    fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            // No settings activity — the warning text still stands.
        }
    }
    var customDueDateMillis by remember { mutableStateOf<Long?>(null) }
    var showMoreOptions by remember { mutableStateOf(false) }

    val dueDateFormatter = remember { SimpleDateFormat("EEEE, MMM d", Locale.getDefault()) }

    // Effective due day: a picked date overrides the day-chip shortcuts.
    // The returned calendar carries the picked/chip day; callers set the
    // time-of-day fields from the time selection afterwards.
    fun effectiveDueCalendar(): Calendar {
        val cal = Calendar.getInstance()
        if (hasCustomDate && customDueDateMillis != null) {
            cal.timeInMillis = customDueDateMillis!!
        } else {
            cal.add(Calendar.DAY_OF_YEAR, selectedDayOption)
        }
        return cal
    }

    // i18n PR-5 (§2.6.5) — the AM/PM marker comes from the
    // locale's DateFormatSymbols, never a hardcoded "AM"/"PM"
    // (the PR-3 CalendarScreen pattern). EN output is identical.
    fun formatCustomTime(h: Int, m: Int): String {
        val amPmStrings = DateFormatSymbols.getInstance(Locale.getDefault()).amPmStrings
        val amPm = if (h < 12) amPmStrings[0] else amPmStrings[1]
        val displayH = when {
            h == 0 -> 12
            h > 12 -> h - 12
            else -> h
        }
        return String.format(Locale.getDefault(), "%d:%02d %s", displayH, m, amPm)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NudgyCard,
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(24.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = headerTitle ?: stringResource(R.string.sheet_new_task),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = NudgyCharcoal
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = NudgyCharcoal
                    )
                }
            }

            headerSubtitle?.let { subtitle ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = NudgyMuted
                )
            }
            Spacer(modifier = Modifier.height(16.dp))

            // Title input
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                placeholder = { Text(stringResource(R.string.create_task_title_hint), color = NudgyMuted) },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NudgyPrimary,
                    unfocusedBorderColor = NudgyFieldBorder
                ),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(18.dp))

            var showM3DatePicker by remember { mutableStateOf(false) }
            // Custom-date picker (shared by the calendar button and the banner row).
            val showDatePicker = { showM3DatePicker = true }
            if (showM3DatePicker) {
                val baseLocal = if (hasCustomDate && customDueDateMillis != null) {
                    Calendar.getInstance().apply { timeInMillis = customDueDateMillis!! }
                } else {
                    Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, selectedDayOption) }
                }
                val baseUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                    set(Calendar.YEAR, baseLocal.get(Calendar.YEAR))
                    set(Calendar.MONTH, baseLocal.get(Calendar.MONTH))
                    set(Calendar.DAY_OF_MONTH, baseLocal.get(Calendar.DAY_OF_MONTH))
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val datePickerState = rememberDatePickerState(initialSelectedDateMillis = baseUtc.timeInMillis)
                DatePickerDialog(
                    onDismissRequest = { showM3DatePicker = false },
                    confirmButton = {
                        TextButton(onClick = {
                            datePickerState.selectedDateMillis?.let { picked ->
                                val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = picked }
                                customDueDateMillis = Calendar.getInstance().apply {
                                    set(Calendar.YEAR, utc.get(Calendar.YEAR))
                                    set(Calendar.MONTH, utc.get(Calendar.MONTH))
                                    set(Calendar.DAY_OF_MONTH, utc.get(Calendar.DAY_OF_MONTH))
                                    set(Calendar.HOUR_OF_DAY, 0)
                                    set(Calendar.MINUTE, 0)
                                    set(Calendar.SECOND, 0)
                                    set(Calendar.MILLISECOND, 0)
                                }.timeInMillis
                                hasCustomDate = true
                                // Sprint 2-3 — picking a date is a due
                                // date: it clears the "No date" state.
                                hasNoDueDate = false
                            }
                            showM3DatePicker = false
                        }) { Text(stringResource(R.string.common_ok)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showM3DatePicker = false }) { Text(stringResource(R.string.common_cancel)) }
                    }
                ) {
                    DatePicker(state = datePickerState)
                }
            }

            // DUE DATE SELECTOR
            Text(
                text = stringResource(R.string.create_task_when_due),
                style = MaterialTheme.typography.labelSmall,
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val dayOptions = listOf(
                    stringResource(R.string.today_tab_today),
                    stringResource(R.string.templates_use_tomorrow),
                    stringResource(R.string.common_in_2_days)
                )
                dayOptions.forEachIndexed { index, label ->
                    val isSelected = !hasNoDueDate && !hasCustomDate && selectedDayOption == index
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(if (isSelected) MaterialTheme.colorScheme.inverseSurface else NudgyChipBackground)
                            .clickable {
                                hasNoDueDate = false
                                hasCustomDate = false
                                selectedDayOption = index
                            }
                            .height(48.dp)
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) MaterialTheme.colorScheme.inverseOnSurface else NudgyCharcoal,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 13.sp
                        )
                    }
                }
                // Sprint 2-3 — "No date": a share carries no due date
                // (Q5(a)), and the user can always opt out of one.
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(if (hasNoDueDate) MaterialTheme.colorScheme.inverseSurface else NudgyChipBackground)
                        .clickable {
                            hasNoDueDate = true
                            hasCustomDate = false
                        }
                        .height(48.dp)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.today_no_date),
                        color = if (hasNoDueDate) MaterialTheme.colorScheme.inverseOnSurface else NudgyCharcoal,
                        fontWeight = if (hasNoDueDate) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 13.sp
                    )
                }
                // Custom-date picker entry (shown only when no custom date is picked;
                // once picked, the banner row below shows it with Change).
                if (!hasCustomDate) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .border(1.dp, NudgyFieldBorder, CircleShape)
                            .clickable { showDatePicker() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.DateRange,
                            contentDescription = stringResource(R.string.common_pick_a_specific_date),
                            tint = NudgyCharcoal,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Pick a specific date banner — only when the picked date is NOT a chip option.
            // Sprint 2-3 — never under "No date" (tapping it clears hasCustomDate).
            if (hasCustomDate && !hasNoDueDate) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(NudgyPrimary.copy(alpha = 0.12f))
                    .border(1.dp, NudgyPrimary, MaterialTheme.shapes.medium)
                    .clickable { showDatePicker() }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.DateRange,
                        contentDescription = stringResource(R.string.create_task_pick_due_date_cd),
                        tint = NudgyPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (customDueDateMillis != null) {
                            stringResource(
                                R.string.create_task_due_date_format,
                                dueDateFormatter.format(customDueDateMillis!!)
                            )
                        } else {
                            stringResource(R.string.common_pick_a_specific_date)
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = NudgyAccent
                        )
                    )
                }
                Text(
                    text = stringResource(R.string.common_change),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = NudgyAccent
                )
            }
            }

            Spacer(modifier = Modifier.height(12.dp))

            var showM3TimePicker by remember { mutableStateOf(false) }
            // Custom-time picker (shared by the clock button and the banner row).
            val showTimePicker = { showM3TimePicker = true }
            if (showM3TimePicker) {
                val timePickerState = rememberTimePickerState(
                    initialHour = if (hasCustomTime) customHour else 14,
                    initialMinute = if (hasCustomTime) customMinute else 0,
                    is24Hour = false
                )
                AlertDialog(
                    onDismissRequest = { showM3TimePicker = false },
                    title = { Text(stringResource(R.string.common_pick_time), fontWeight = FontWeight.Bold, color = NudgyCharcoal) },
                    text = { TimePicker(state = timePickerState) },
                    confirmButton = {
                        TextButton(onClick = {
                            customHour = timePickerState.hour
                            customMinute = timePickerState.minute
                            hasCustomTime = true
                            showM3TimePicker = false
                        }) { Text(stringResource(R.string.common_ok)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showM3TimePicker = false }) { Text(stringResource(R.string.common_cancel)) }
                    }
                )
            }

            // TIME OF DAY SELECTOR
            Text(
                text = stringResource(R.string.create_task_when_done),
                style = MaterialTheme.typography.labelSmall,
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val timeOptions = listOf(
                    stringResource(R.string.create_task_morning),
                    stringResource(R.string.create_task_afternoon),
                    stringResource(R.string.create_task_evening)
                )
                timeOptions.forEachIndexed { index, label ->
                    val isSelected = !hasCustomTime && selectedTimeOption == index
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(if (isSelected) NudgyPrimary else NudgyChipBackground)
                            .clickable {
                                hasCustomTime = false
                                selectedTimeOption = index
                            }
                            .height(48.dp)
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) Color.White else NudgyCharcoal,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 12.sp
                        )
                    }
                }
                // Custom-time picker entry (shown only when no custom time is picked).
                if (!hasCustomTime) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .border(1.dp, NudgyFieldBorder, CircleShape)
                            .clickable { showTimePicker() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = stringResource(R.string.common_pick_a_custom_time),
                            tint = NudgyCharcoal,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Custom Exact Time Picker Row — only when the picked time is NOT a chip time.
            if (hasCustomTime) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(NudgyPrimary.copy(alpha = 0.12f))
                    .border(1.dp, NudgyPrimary, MaterialTheme.shapes.medium)
                    .clickable { showTimePicker() }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = stringResource(R.string.create_task_pick_custom_time_cd),
                        tint = NudgyPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                        R.string.common_custom_time_format,
                        formatCustomTime(customHour, customMinute)
                    ),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = NudgyAccent
                        )
                    )
                }
                Text(
                    text = stringResource(R.string.common_change),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = NudgyAccent
                )
            }
            }

            // Past-time guard: "Today" + a time that has already passed would
            // silently kill the reminder, so warn here and roll to tomorrow.
            val previewCalendar = effectiveDueCalendar()
            val (previewHour, previewMinute) = if (hasCustomTime) {
                customHour to customMinute
            } else {
                when (selectedTimeOption) {
                    0 -> 9 to 0
                    1 -> 14 to 0
                    else -> 19 to 0
                }
            }
            previewCalendar.set(Calendar.HOUR_OF_DAY, previewHour)
            previewCalendar.set(Calendar.MINUTE, previewMinute)
            previewCalendar.set(Calendar.SECOND, 0)
            previewCalendar.set(Calendar.MILLISECOND, 0)
            val willRollToTomorrow = previewCalendar.timeInMillis <= System.currentTimeMillis()
            // Sprint 2-3 — no warning under "No date": there is no
            // time to roll, and the task saves with NO_DUE_DATE.
            if (!hasNoDueDate && willRollToTomorrow) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.common_past_time_roll_tomorrow),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = NudgyPrimaryDark
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // MORE OPTIONS TOGGLE (collapsed by default)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { showMoreOptions = !showMoreOptions }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.common_more_options),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = NudgyCharcoal
                )
                Icon(
                    imageVector = if (showMoreOptions) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (showMoreOptions) stringResource(R.string.common_hide_more_options) else stringResource(R.string.common_show_more_options),
                    tint = NudgyPrimary
                )
            }

            if (showMoreOptions) {
                Spacer(modifier = Modifier.height(12.dp))

                // Description / Notes input
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    placeholder = { Text(stringResource(R.string.create_task_notes_hint), color = NudgyMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NudgyPrimary,
                        unfocusedBorderColor = NudgyFieldBorder
                    ),
                    maxLines = 3
                )

                Spacer(modifier = Modifier.height(18.dp))

                // PRIORITY SELECTOR
            Text(
                text = stringResource(R.string.common_priority_label),
                style = MaterialTheme.typography.labelSmall,
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Priority.values().forEach { p ->
                    val isSelected = p == priority
                    val pColor = when (p) {
                        // Prototype .pdot: HIGH is coral #F97360 (the
                        // old #CC3F27 was the darkened theme coral).
                        Priority.HIGH -> Color(0xFFF97360)
                        Priority.MEDIUM -> Color(0xFFB45309)
                        Priority.LOW -> Color(0xFF2E7D32)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(if (isSelected) pColor else NudgyChipBackground)
                            .clickable { priority = p }
                            .height(48.dp)
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = priorityLabel(p),
                            color = if (isSelected) Color.White else NudgyCharcoal,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // CATEGORY SELECTOR
            Text(
                text = stringResource(R.string.common_category_label),
                style = MaterialTheme.typography.labelSmall,
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TaskCategory.values().forEach { c ->
                    val isSelected = c == category
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(if (isSelected) MaterialTheme.colorScheme.inverseSurface else NudgyChipBackground)
                            .clickable { category = c }
                            .height(48.dp)
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = categoryLabel(c),
                            color = if (isSelected) MaterialTheme.colorScheme.inverseOnSurface else NudgyCharcoal,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // REMINDER TOGGLE
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .background(NudgyCard)
                    .border(1.dp, NudgyCardBorder, MaterialTheme.shapes.large)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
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
                            .background(if (reminderSet) Color(0xFFFFECE8) else Color(0xFFF0EFEA)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Notifications,
                            contentDescription = null,
                            tint = if (reminderSet) NudgyPrimary else NudgyMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.create_task_notification_nudge),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
                            color = NudgyCharcoal
                        )
                        Text(
                            // C10: when notifications are denied, say so
                            // here instead of promising an alert.
                            text = if (!reminderSet) stringResource(R.string.create_task_no_notification)
                                else if (notificationsBlocked) stringResource(R.string.create_task_notifications_off)
                                else stringResource(
                                    R.string.create_task_alert_before_due,
                                    pluralStringResource(R.plurals.duration_hours_words, 2, 2)
                                ),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                            color = NudgyMuted
                        )
                    }
                }

                Switch(
                    checked = reminderSet,
                    onCheckedChange = { reminderSet = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = NudgyPrimary
                    )
                )
            }

            // C10: the toggle must not masquerade as a working reminder
            // when the OS will drop every notification — offer the fix
            // right under the toggle.
            if (reminderSet && notificationsBlocked) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.create_task_reminders_wont_appear),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                        color = NudgyPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { openNotificationSettings() }) {
                        Text(
                            text = stringResource(R.string.create_task_open_settings),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                            color = NudgyPrimary
                        )
                    }
                }
            }

            }

            Spacer(modifier = Modifier.height(24.dp))

            // Save Button
            Button(
                onClick = {
                    if (title.isNotBlank()) {
                        // Sprint 2-3 — a share carries no due date
                        // (Q5(a)): "No date" saves NO_DUE_DATE instead
                        // of inventing today 2 PM, and skips the
                        // past-time roll entirely.
                        val computedDueTime = if (hasNoDueDate) {
                            TaskRepository.NO_DUE_DATE
                        } else {
                            val calendar = effectiveDueCalendar()
                            val (finalHour, finalMinute) = if (hasCustomTime) {
                                customHour to customMinute
                            } else {
                                when (selectedTimeOption) {
                                    0 -> 9 to 0
                                    1 -> 14 to 0
                                    else -> 19 to 0
                                }
                            }
                            calendar.set(Calendar.HOUR_OF_DAY, finalHour)
                            calendar.set(Calendar.MINUTE, finalMinute)
                            calendar.set(Calendar.SECOND, 0)
                            calendar.set(Calendar.MILLISECOND, 0)

                            // Past time chosen for today -> roll to tomorrow so
                            // the reminder can actually fire (the sheet warns
                            // about this next to the time picker).
                            if (calendar.timeInMillis <= System.currentTimeMillis()) {
                                calendar.add(Calendar.DAY_OF_YEAR, 1)
                            }

                            calendar.timeInMillis
                        }
                        val desc = if (description.isNotBlank()) description.trim() else null

                        onSaveTask(
                            title.trim(),
                            desc,
                            computedDueTime,
                            priority,
                            category,
                            reminderSet
                        )
                        onDismiss()
                    }
                },
                enabled = title.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = NudgyPrimary)
            ) {
                Text(
                    text = saveButtonText ?: stringResource(R.string.sheet_add_task),
                    style = MaterialTheme.typography.titleMedium.copy(color = Color.White, fontWeight = FontWeight.Bold)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
