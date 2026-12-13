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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import java.util.Locale
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.nextgentool.nudgy.ui.components.NudgyChip
import com.nextgentool.nudgy.ui.components.NudgyDatePickerDialog
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgySheet
import com.nextgentool.nudgy.ui.components.NudgySheetHeader
import com.nextgentool.nudgy.ui.components.NudgySwitch
import com.nextgentool.nudgy.ui.components.NudgyTimePickerDialog
import com.nextgentool.nudgy.ui.components.categoryLabel
import com.nextgentool.nudgy.ui.components.PrioritySelector
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyFieldBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyPrimaryDark
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyBackground
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.components.NudgyIcons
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

    // Batch 4: shared sheet chrome (top-28, handle, scrim, 88% cap,
    // 20h/22+nav padding) — no local shape/padding assumptions.
    NudgySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
        ) {
            // Header: 19/700 + 40dp close (shared).
            NudgySheetHeader(
                title = headerTitle ?: stringResource(R.string.sheet_new_task),
                onClose = onDismiss,
                closeContentDescription = stringResource(R.string.common_close)
            )

            headerSubtitle?.let { subtitle ->
                // Batch 9 C-1: h3 mb4 + .small 13.
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = NudgyMuted
                )
            }
            Spacer(modifier = Modifier.height(18.dp))

            // Title input
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                placeholder = { Text(stringResource(R.string.create_task_title_hint), color = NudgyDim) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                modifier = Modifier.fillMaxWidth(),
                shape = NudgyTokens.fieldRadius,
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
                // Batch 4 (D9): shared picker chrome; the picked UTC
                // date still lands as local midnight, as before.
                NudgyDatePickerDialog(
                    initialDateMillis = baseUtc.timeInMillis,
                    onDateSelected = { picked ->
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
                        showM3DatePicker = false
                    },
                    onDismiss = { showM3DatePicker = false }
                )
            }

            // DUE DATE SELECTOR
            Text(
                text = stringResource(R.string.create_task_when_due),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 13.sp, letterSpacing = 0.5.sp),
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            // Batch 9 C-3 (D6): natural-width chiprow scrolls
            // (prototype .chiprow pad 3x2), chips no longer squeezed
            // into equal weights.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 2.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val dayOptions = listOf(
                    stringResource(R.string.today_tab_today),
                    stringResource(R.string.templates_use_tomorrow),
                    stringResource(R.string.common_in_2_days)
                )
                dayOptions.forEachIndexed { index, label ->
                    val isSelected = !hasNoDueDate && !hasCustomDate && selectedDayOption == index
                    NudgyChip(
                        label = label,
                        selected = isSelected,
                        onClick = {
                            hasNoDueDate = false
                            hasCustomDate = false
                            selectedDayOption = index
                        }
                    )
                }
                // Sprint 2-3 — "No date": a share carries no due date
                // (Q5(a)), and the user can always opt out of one.
                NudgyChip(
                    label = stringResource(R.string.today_no_date),
                    selected = hasNoDueDate,
                    onClick = {
                        hasNoDueDate = true
                        hasCustomDate = false
                    }
                )
                // Custom-date picker entry (shown only when no custom date is picked;
                // once picked, the banner row below shows it with Change).
                if (!hasCustomDate) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .border(1.dp, NudgyCardBorder, CircleShape)
                            .clickable { showDatePicker() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = NudgyIcons.Calendar,
                            contentDescription = stringResource(R.string.common_pick_a_specific_date),
                            tint = NudgyCharcoal,
                            modifier = Modifier.size(22.dp)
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
                    .background(NudgyTealSoft)
                    .clickable { showDatePicker() }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = NudgyIcons.Calendar,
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
                            fontWeight = FontWeight.Medium,
                            color = NudgyAccent
                        )
                    )
                }
                Text(
                    text = stringResource(R.string.common_change),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = NudgyAccent
                )
            }
            }

            Spacer(modifier = Modifier.height(18.dp))

            var showM3TimePicker by remember { mutableStateOf(false) }
            // Custom-time picker (shared by the clock button and the banner row).
            val showTimePicker = { showM3TimePicker = true }
            if (showM3TimePicker) {
                // Batch 4 (D9): shared picker — pick-time title,
                // locale 12/24h, dialog-shell chrome.
                NudgyTimePickerDialog(
                    initialHour = if (hasCustomTime) customHour else 14,
                    initialMinute = if (hasCustomTime) customMinute else 0,
                    onTimeSelected = { hour, minute ->
                        customHour = hour
                        customMinute = minute
                        hasCustomTime = true
                        showM3TimePicker = false
                    },
                    onDismiss = { showM3TimePicker = false }
                )
            }

            // TIME OF DAY SELECTOR
            Text(
                text = stringResource(R.string.create_task_when_done),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 13.sp, letterSpacing = 0.5.sp),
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
                    NudgyChip(
                        label = label,
                        selected = isSelected,
                        onClick = {
                            hasCustomTime = false
                            selectedTimeOption = index
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                // Custom-time picker entry (shown only when no custom time is picked).
                if (!hasCustomTime) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .border(1.dp, NudgyCardBorder, CircleShape)
                            .clickable { showTimePicker() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = NudgyIcons.Clock,
                            contentDescription = stringResource(R.string.common_pick_a_custom_time),
                            tint = NudgyCharcoal,
                            modifier = Modifier.size(22.dp)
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
                    .background(NudgyTealSoft)
                    .clickable { showTimePicker() }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = NudgyIcons.Clock,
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
                            fontWeight = FontWeight.Medium,
                            color = NudgyAccent
                        )
                    )
                }
                Text(
                    text = stringResource(R.string.common_change),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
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
                    style = MaterialTheme.typography.bodySmall,
                    color = NudgyPrimaryDark
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // MORE OPTIONS TOGGLE (collapsed by default)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { showMoreOptions = !showMoreOptions }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.common_more_options),
                    style = MaterialTheme.typography.titleMedium,
                    color = NudgyCharcoal
                )
                Icon(
                    modifier = Modifier.size(22.dp),
                    imageVector = if (showMoreOptions) NudgyIcons.ChevronUp else NudgyIcons.ChevronDown,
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
                    placeholder = { Text(stringResource(R.string.create_task_notes_hint), color = NudgyDim) },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                    modifier = Modifier.fillMaxWidth(),
                    shape = NudgyTokens.fieldRadius,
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
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 13.sp, letterSpacing = 0.5.sp),
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            PrioritySelector(selected = priority, onSelect = { priority = it })

            Spacer(modifier = Modifier.height(18.dp))

            // CATEGORY SELECTOR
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

            // REMINDER TOGGLE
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
                            text = stringResource(R.string.create_task_notification_nudge),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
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
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                        color = NudgyPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { openNotificationSettings() }) {
                        Text(
                            text = stringResource(R.string.create_task_open_settings),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                            color = NudgyPrimary
                        )
                    }
                }
            }

            }

            Spacer(modifier = Modifier.height(20.dp))

            // Save Button (pill 44/500; disabled state kept, D7)
            NudgyPillButton(
                text = saveButtonText ?: stringResource(R.string.sheet_add_task),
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
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
