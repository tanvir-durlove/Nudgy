package com.nextgentool.nudgy.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ui.components.NudgyIcons
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyFieldBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPeach
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Create a schedule inside a group (creator only). Mirrors CreateTaskSheet's
 * day/time option model so group schedules behave like personal ones.
 *
 * Note: schedule EDIT is intentionally not in v1 — the creator deletes and
 * re-creates a schedule to change it (a date picker is needed for a correct
 * edit flow; that lands in Phase 3). Task edit is fully supported via
 * EditTaskSheet reuse in GroupsScreen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupScheduleSheet(
    onDismiss: () -> Unit,
    onSaveSchedule: (
        title: String,
        startEpochMillis: Long,
        endEpochMillis: Long,
        locationOrLink: String?,
        eventType: String
    ) -> Unit,
    // Design fix 6 — group quick-add prefill: the quick-add field's
    // typed title lands here, so schedule mode's Save opens this sheet
    // with the title already filled (a schedule needs a start/end, so
    // it cannot be created inline like a task).
    initialTitle: String = "",
    modifier: Modifier = Modifier
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    var location by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf("EVENT") }
    var selectedDayOption by remember { mutableIntStateOf(0) } // Shortcuts: 0: Today, 1: Tomorrow, 2: In 2 days (a picked date overrides these)
    var selectedTimeOption by remember { mutableIntStateOf(1) } // 0: 9 AM, 1: 2 PM, 2: 7 PM
    var hasCustomTime by remember { mutableStateOf(false) }
    var customHour by remember { mutableIntStateOf(14) }
    var customMinute by remember { mutableIntStateOf(0) }
    var selectedDurationOption by remember { mutableIntStateOf(1) } // 0: 30 min, 1: 1 hour, 2: 2 hours
    var hasCustomDate by remember { mutableStateOf(false) }
    var customDueDateMillis by remember { mutableStateOf<Long?>(null) }
    var showMoreOptions by remember { mutableStateOf(false) }

    val dueDateFormatter = remember { SimpleDateFormat("EEEE, MMM d", Locale.getDefault()) }

    // Effective day: a picked date overrides the day-chip shortcuts.
    fun effectiveDayCalendar(): Calendar {
        val cal = Calendar.getInstance()
        if (hasCustomDate && customDueDateMillis != null) {
            cal.timeInMillis = customDueDateMillis!!
        } else {
            cal.add(Calendar.DAY_OF_YEAR, selectedDayOption)
        }
        return cal
    }

    // i18n PR-5: labels resolve from resources / locale formatting;
    // selection state stays index-based (day/time/duration) and
    // type-key-based, so no behaviour changes.
    val dayOptions = listOf(
        stringResource(R.string.today_tab_today),
        stringResource(R.string.templates_use_tomorrow),
        stringResource(R.string.common_in_2_days)
    )
    val durationOptions = listOf(
        pluralStringResource(R.plurals.duration_minutes, 30, 30),
        pluralStringResource(R.plurals.duration_hours_words, 1, 1),
        pluralStringResource(R.plurals.duration_hours_words, 2, 2)
    )
    val typeOptions = listOf("EVENT", "MEETING", "FOCUS_TIME")

    // i18n PR-5 (§2.6.5) — AM/PM from DateFormatSymbols (PR-3
    // pattern); preset chips below format through this helper, so
    // no hardcoded "9:00 AM" remains. EN output is identical.
    fun formatCustomTime(hour: Int, minute: Int): String {
        val amPmStrings = DateFormatSymbols.getInstance(Locale.getDefault()).amPmStrings
        val amPm = if (hour < 12) amPmStrings[0] else amPmStrings[1]
        val displayHour = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        return String.format(Locale.getDefault(), "%d:%02d %s", displayHour, minute, amPm)
    }

    val timeOptions = listOf(
        formatCustomTime(9, 0),
        formatCustomTime(14, 0),
        formatCustomTime(19, 0)
    )

    ModalBottomSheet(
        tonalElevation = 0.dp,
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
                // Batch 3 (S19): local pad20; chrome system is Batch 4.
                .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 22.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(NudgyTealSoft)
            ) {
                Icon(
                    imageVector = NudgyIcons.Clock,
                    contentDescription = null,
                    tint = NudgyPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.group_schedule_title),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 19.sp, fontWeight = FontWeight.Bold
                ),
                color = NudgyCharcoal
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.group_schedule_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(20.dp))

            OutlinedTextField(
                shape = NudgyTokens.fieldRadius,
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.common_title)) },
                placeholder = {
                    Text(
                        stringResource(R.string.group_schedule_title_hint),
                        color = NudgyDim
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NudgyPrimary,
                    unfocusedBorderColor = NudgyFieldBorder
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))

            // MORE OPTIONS TOGGLE (collapsed by default)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { showMoreOptions = !showMoreOptions }
                    .heightIn(min = 40.dp)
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
                OutlinedTextField(
                    shape = NudgyTokens.fieldRadius,
                    value = location,
                    onValueChange = { location = it },
                    label = { Text(stringResource(R.string.group_schedule_location_label)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NudgyPrimary,
                        unfocusedBorderColor = NudgyFieldBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = stringResource(R.string.calendar_type),
                style = MaterialTheme.typography.labelMedium,
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                typeOptions.forEach { type ->
                    val isSelected = selectedType == type
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (isSelected) NudgyPrimary else Color.Transparent
                            )
                            .border(
                                1.dp,
                                if (isSelected) NudgyPrimary else NudgyCardBorder,
                                CircleShape
                            )
                            .clickable { selectedType = type }
                            .heightIn(min = 36.dp)
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            // i18n PR-5 (§2.6.4): type labels are
                            // resources, not derived from the key.
                            text = stringResource(
                                when (type) {
                                    "MEETING" -> R.string.calendar_type_meeting
                                    "FOCUS_TIME" -> R.string.group_schedule_type_focus_time
                                    else -> R.string.group_schedule_type_event
                                }
                            ),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Medium
                            ),
                            color = if (isSelected) Color.White else NudgyCharcoal
                        )
                    }
                }
            }

            }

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

            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.group_schedule_day),
                style = MaterialTheme.typography.labelMedium,
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dayOptions.forEachIndexed { index, label ->
                    val isSelected = !hasCustomDate && selectedDayOption == index
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (isSelected) NudgyPrimary else Color.Transparent)
                            .border(
                                1.dp,
                                if (isSelected) NudgyPrimary else NudgyCardBorder,
                                CircleShape
                            )
                            .clickable { hasCustomDate = false; selectedDayOption = index }
                            .heightIn(min = 36.dp)
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Medium
                            ),
                            color = if (isSelected) Color.White else NudgyCharcoal
                        )
                    }
                }
                // Custom-date picker entry (shown only when no custom date is picked).
                if (!hasCustomDate) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .border(1.dp, NudgyFieldBorder, CircleShape)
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
            if (hasCustomDate) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .border(1.dp, NudgyPrimary, MaterialTheme.shapes.medium)
                    .clickable { showDatePicker() }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Icon(
                    imageVector = NudgyIcons.Calendar,
                    contentDescription = stringResource(R.string.group_schedule_pick_a_date_cd),
                    tint = NudgyPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (customDueDateMillis != null) {
                        stringResource(
                            R.string.group_schedule_date_format,
                            dueDateFormatter.format(customDueDateMillis!!)
                        )
                    } else {
                        stringResource(R.string.common_pick_a_specific_date)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyCharcoal,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = stringResource(R.string.common_change),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = NudgyAccent
                )
            }
            }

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
                    tonalElevation = 0.dp,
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

            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.calendar_start_time),
                style = MaterialTheme.typography.labelMedium,
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                timeOptions.forEachIndexed { index, label ->
                    val isSelected = !hasCustomTime && selectedTimeOption == index
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (isSelected) NudgyPrimary else Color.Transparent)
                            .border(
                                1.dp,
                                if (isSelected) NudgyPrimary else NudgyCardBorder,
                                CircleShape
                            )
                            .clickable { hasCustomTime = false; selectedTimeOption = index }
                            .heightIn(min = 36.dp)
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Medium
                            ),
                            color = if (isSelected) Color.White else NudgyCharcoal
                        )
                    }
                }
                // Custom-time picker entry (shown only when no custom time is picked).
                if (!hasCustomTime) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .border(1.dp, NudgyFieldBorder, CircleShape)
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
            // Custom-time banner — only when the picked time is NOT a chip time.
            if (hasCustomTime) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .border(1.dp, NudgyPrimary, MaterialTheme.shapes.medium)
                    .clickable { showTimePicker() }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Icon(
                    imageVector = NudgyIcons.Clock,
                    contentDescription = null,
                    tint = NudgyPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        R.string.common_custom_time_format,
                        formatCustomTime(customHour, customMinute)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyCharcoal,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = stringResource(R.string.common_change),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = NudgyAccent
                )
            }
            }

            // Past-time guard: same rule as CreateTaskSheet — roll to tomorrow.
            val previewCalendar = effectiveDayCalendar()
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
            if (willRollToTomorrow) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.common_past_time_roll_tomorrow),
                    style = MaterialTheme.typography.bodySmall,
                    color = NudgyAccent
                )
            }

            if (showMoreOptions) {
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = stringResource(R.string.calendar_duration),
                style = MaterialTheme.typography.labelMedium,
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                durationOptions.forEachIndexed { index, label ->
                    val isSelected = selectedDurationOption == index
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (isSelected) NudgyPrimary else Color.Transparent)
                            .border(
                                1.dp,
                                if (isSelected) NudgyPrimary else NudgyCardBorder,
                                CircleShape
                            )
                            .clickable { selectedDurationOption = index }
                            .heightIn(min = 36.dp)
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Medium
                            ),
                            color = if (isSelected) Color.White else NudgyCharcoal
                        )
                    }
                }
            }

            }

            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = {
                    if (title.isBlank()) return@Button
                    val startCalendar = effectiveDayCalendar()
                    startCalendar.set(Calendar.HOUR_OF_DAY, previewHour)
                    startCalendar.set(Calendar.MINUTE, previewMinute)
                    startCalendar.set(Calendar.SECOND, 0)
                    startCalendar.set(Calendar.MILLISECOND, 0)
                    // Past time rolls to tomorrow (same rule as before).
                    if (startCalendar.timeInMillis <= System.currentTimeMillis()) {
                        startCalendar.add(Calendar.DAY_OF_YEAR, 1)
                    }
                    val durationMillis = when (selectedDurationOption) {
                        0 -> 30 * 60 * 1000L
                        2 -> 2 * 60 * 60 * 1000L
                        else -> 60 * 60 * 1000L
                    }
                    onSaveSchedule(
                        title.trim(),
                        startCalendar.timeInMillis,
                        startCalendar.timeInMillis + durationMillis,
                        location.trim().ifBlank { null },
                        selectedType
                    )
                },
                enabled = title.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = NudgyPrimary),
                shape = RoundedCornerShape(100.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
            ) {
                Text(
                    text = stringResource(R.string.group_schedule_post),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 15.sp, fontWeight = FontWeight.Medium
                    ),
                    color = Color.White
                )
            }
        }
    }
}
