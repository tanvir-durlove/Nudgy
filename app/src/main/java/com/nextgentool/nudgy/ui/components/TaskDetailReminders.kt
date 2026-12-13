package com.nextgentool.nudgy.ui.components

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.usecase.Recurrence
import com.nextgentool.nudgy.reminders.ReminderManager
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private val MINUTE = 60_000L
private val HOUR = 60 * MINUTE
private val DAY = 24 * HOUR

/** One reminder-timing choice: its label and the trigger it computes from the due time. */
private enum class ReminderOption {
    OFF,
    TWO_HOURS,
    ONE_HOUR,
    THIRTY_MIN,
    TEN_MIN,
    FIVE_MIN,
    ONE_DAY,
    AT_DUE,
    CUSTOM;

    fun triggerMillis(dueMillis: Long): Long? = when (this) {
        OFF -> null
        TWO_HOURS -> dueMillis - 2 * HOUR
        ONE_HOUR -> dueMillis - HOUR
        THIRTY_MIN -> dueMillis - 30 * MINUTE
        TEN_MIN -> dueMillis - 10 * MINUTE
        FIVE_MIN -> dueMillis - 5 * MINUTE
        ONE_DAY -> dueMillis - DAY
        AT_DUE -> dueMillis
        CUSTOM -> null
    }
}

/**
 * Chip label for a reminder option (i18n PR-4): "2 hours before" /
 * "30 min before" compose the "%1$s before" format with the existing
 * duration plurals, so EN stays word-for-word.
 */
@Composable
private fun ReminderOption.label(): String = when (this) {
    ReminderOption.OFF -> stringResource(R.string.task_detail_reminder_off)
    ReminderOption.TWO_HOURS -> stringResource(
        R.string.task_detail_reminder_before,
        pluralStringResource(R.plurals.duration_hours_words, 2, 2)
    )
    ReminderOption.ONE_HOUR -> stringResource(
        R.string.task_detail_reminder_before,
        pluralStringResource(R.plurals.duration_hours_words, 1, 1)
    )
    ReminderOption.THIRTY_MIN -> stringResource(
        R.string.task_detail_reminder_before,
        pluralStringResource(R.plurals.duration_minutes, 30, 30)
    )
    ReminderOption.TEN_MIN -> stringResource(
        R.string.task_detail_reminder_before,
        pluralStringResource(R.plurals.duration_minutes, 10, 10)
    )
    ReminderOption.FIVE_MIN -> stringResource(
        R.string.task_detail_reminder_before,
        pluralStringResource(R.plurals.duration_minutes, 5, 5)
    )
    ReminderOption.ONE_DAY -> stringResource(
        R.string.task_detail_reminder_before,
        pluralStringResource(R.plurals.streak_days, 1, 1)
    )
    ReminderOption.AT_DUE -> stringResource(R.string.task_detail_reminder_at_due)
    ReminderOption.CUSTOM -> stringResource(R.string.task_detail_reminder_custom)
}

private fun selectedReminderOption(task: TaskEntity): ReminderOption {
    if (!task.reminderSet) return ReminderOption.OFF
    val due = task.dueDateEpochMillis
    val trigger = task.reminderEpochMillis ?: return ReminderOption.TWO_HOURS
    return ReminderOption.entries.firstOrNull { it != ReminderOption.OFF && it != ReminderOption.CUSTOM && it.triggerMillis(due) == trigger }
        ?: ReminderOption.CUSTOM
}

/**
 * Sprint 1-3a — Reminder section of the task detail sheet (Feature 6).
 *
 * Timing chips (Off / 2h default / 1h / 30m / 10m / 5m / 1 day / at due /
 * custom time), a "Repeat reminder" row (every 15 / 30 / 60 min until
 * completed), and the "missed" state: when exact alarms are off and the
 * reminder time has passed, the task shows "Reminder missed" with a button
 * to turn exact alarms on — the reminder is never silently lost.
 * Needs a due date; without one the section explains why it is disabled.
 *
 * Phase 3 (issue 2) — the section now lives inside [ReminderSheet]; the
 * detail sheet shows only a summary row. [showHeader] hides the section's
 * own "Reminder" label when the sheet already carries the title.
 */
@Composable
fun ReminderSection(
    task: TaskEntity,
    exactAlarmsAllowed: Boolean,
    enabled: Boolean,
    onUpdateTask: (TaskEntity) -> Unit,
    showHeader: Boolean = true
) {
    val context = LocalContext.current
    var showTimePicker by remember { mutableStateOf(false) }
    var customTimeError by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showHeader) {
            Text(
                text = stringResource(R.string.common_reminder),
                style = MaterialTheme.typography.labelLarge,
                color = NudgyCharcoal
            )
        }
        if (task.dueDateEpochMillis == TaskRepository.NO_DUE_DATE) {
            Text(
                text = stringResource(R.string.task_detail_set_due_for_reminder),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                color = NudgyMuted
            )
            return@Column
        }
        val selected = selectedReminderOption(task)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ReminderOption.entries, key = { it.name }) { option ->
                val label = if (option == ReminderOption.CUSTOM && selected == ReminderOption.CUSTOM) {
                    task.reminderEpochMillis?.let {
                        SimpleDateFormat("h:mm a", Locale.getDefault()).format(it)
                    } ?: option.label()
                } else {
                    option.label()
                }
                // 9-option set + Feature-6 shape approved — geometry
                // only: shared chip, single-choice semantics.
                NudgyChip(
                    label = label,
                    selected = selected == option,
                    onClick = {
                        customTimeError = false
                        if (option == ReminderOption.OFF) {
                            onUpdateTask(task.copy(reminderSet = false, reminderEpochMillis = null))
                        } else if (option == ReminderOption.CUSTOM) {
                            showTimePicker = true
                        } else {
                            option.triggerMillis(task.dueDateEpochMillis)?.let { trigger ->
                                onUpdateTask(task.copy(reminderSet = true, reminderEpochMillis = trigger))
                            }
                        }
                    },
                    enabled = enabled
                )
            }
        }
        if (customTimeError) {
            Text(
                text = stringResource(R.string.task_detail_reminder_time_passed),
                style = MaterialTheme.typography.bodySmall,
                color = NudgyAccent
            )
        }

        // Repeat reminder: re-fire every N minutes until completed.
        if (task.reminderSet) {
            Text(
                text = stringResource(R.string.task_detail_repeat_reminder),
                style = MaterialTheme.typography.labelMedium,
                color = NudgyCharcoal
            )
            val repeatOptions = listOf(
                null to stringResource(R.string.task_detail_reminder_off),
                15 to stringResource(
                    R.string.task_detail_reminder_every,
                    pluralStringResource(R.plurals.duration_minutes, 15, 15)
                ),
                30 to stringResource(
                    R.string.task_detail_reminder_every,
                    pluralStringResource(R.plurals.duration_minutes, 30, 30)
                ),
                60 to stringResource(
                    R.string.task_detail_reminder_every,
                    pluralStringResource(R.plurals.duration_hours_words, 1, 1)
                )
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(repeatOptions, key = { it.first?.toString() ?: "off" }) { (minutes, label) ->
                    NudgyChip(
                        label = label,
                        selected = task.reminderRepeatMinutes == minutes,
                        onClick = {
                            onUpdateTask(task.copy(reminderRepeatMinutes = minutes))
                        },
                        enabled = enabled
                    )
                }
            }
        }

        // Missed state + exact-alarm hint (Feature 6: never silently lost).
        val effectiveTrigger = task.reminderEpochMillis
            ?: ReminderManager.dueReminderTriggerMillis(null, task.dueDateEpochMillis)
        val missed = ReminderManager.isReminderMissed(
            reminderSet = task.reminderSet,
            effectiveTriggerMillis = effectiveTrigger,
            isCompleted = task.isCompleted,
            exactAlarmsAllowed = exactAlarmsAllowed,
            nowMillis = System.currentTimeMillis()
        )
        if (missed) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(NudgyMuted)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.task_detail_reminder_missed),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                        color = NudgyCharcoal
                    )
                    Text(
                        text = stringResource(R.string.task_detail_exact_alarms_off_missed),
                        style = MaterialTheme.typography.bodySmall,
                        color = NudgyMuted
                    )
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    TextButton(onClick = { openExactAlarmSettings(context) }) {
                        Text(stringResource(R.string.task_detail_turn_on), color = NudgyAccent)
                    }
                }
            }
        } else if (!exactAlarmsAllowed && task.reminderSet) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.task_detail_exact_alarms_off_delayed),
                    style = MaterialTheme.typography.bodySmall,
                    color = NudgyMuted,
                    modifier = Modifier.weight(1f)
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    TextButton(onClick = { openExactAlarmSettings(context) }) {
                        Text(stringResource(R.string.task_detail_turn_on), color = NudgyAccent)
                    }
                }
            }
        }
    }

    if (showTimePicker) {
        val due = task.dueDateEpochMillis
        val base = task.reminderEpochMillis ?: due
        val cal = Calendar.getInstance().apply { timeInMillis = base }
        NudgyTimePickerDialog(
            initialHour = cal.get(Calendar.HOUR_OF_DAY),
            initialMinute = cal.get(Calendar.MINUTE),
            onTimeSelected = { hour, minute ->
                showTimePicker = false
                val (year, month, day) = localDateParts(due)
                val combined = Calendar.getInstance().apply {
                    set(Calendar.YEAR, year)
                    set(Calendar.MONTH, month)
                    set(Calendar.DAY_OF_MONTH, day)
                    set(Calendar.HOUR_OF_DAY, hour)
                    set(Calendar.MINUTE, minute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                if (combined <= System.currentTimeMillis()) {
                    customTimeError = true
                } else {
                    customTimeError = false
                    onUpdateTask(task.copy(reminderSet = true, reminderEpochMillis = combined))
                }
            },
            onDismiss = { showTimePicker = false }
        )
    }
}

/**
 * Phase 3 (issue 2, TD-10) — the detail sheet's Reminder summary text:
 * the selected timing option's label, or the custom time. Mirrors the
 * chip label the reminder sheet itself shows.
 */
@Composable
fun reminderSummaryLabel(task: TaskEntity): String {
    val selected = selectedReminderOption(task)
    return if (selected == ReminderOption.CUSTOM) {
        task.reminderEpochMillis?.let {
            SimpleDateFormat("h:mm a", Locale.getDefault()).format(it)
        } ?: selected.label()
    } else {
        selected.label()
    }
}

/**
 * Phase 3 (issue 2, TD-10) — the Reminder sheet (prototype #sheet-reminder).
 *
 * The detail sheet shows only a summary button-row; this sheet carries the
 * timing chips, the Feature 6 repeat-reminder row and the missed state.
 * Presentation only: the controls still apply immediately through
 * [onUpdateTask], exactly as they did inline — "Save reminder" just closes
 * the sheet. The prototype's Repeat-until-done / Exact-alarm / Snooze
 * toggles are NOT copied verbatim: the approved Feature 6 shape (repeat
 * every N minutes, exact alarms via system settings, snooze from the
 * notification) stays as it is.
 */
@Composable
fun ReminderSheet(
    task: TaskEntity,
    exactAlarmsAllowed: Boolean,
    enabled: Boolean,
    onUpdateTask: (TaskEntity) -> Unit,
    onDismiss: () -> Unit
) {
    // Batch 4 — shared sheet chrome + header (testTag preserved).
    NudgySheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            NudgySheetHeader(
                title = stringResource(R.string.common_reminder),
                onClose = onDismiss,
                closeContentDescription = stringResource(R.string.task_detail_close),
                closeTestTag = "reminder_sheet_close"
            )
            // Batch 9 R-1: .small 13, margin 0 0 12 (h3 mb4 above).
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.task_detail_reminder_intro),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(12.dp))
            ReminderSection(
                task = task,
                exactAlarmsAllowed = exactAlarmsAllowed,
                enabled = enabled,
                onUpdateTask = onUpdateTask,
                showHeader = false
            )
            Spacer(modifier = Modifier.height(20.dp))
            NudgyPillButton(
                text = stringResource(R.string.task_detail_save_reminder),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                testTag = "reminder_sheet_save"
            )
        }
    }
}

private fun openExactAlarmSettings(context: android.content.Context) {
    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
        data = Uri.parse("package:${context.packageName}")
    }
    context.startActivity(intent)
}

private enum class RepeatType {
    NONE,
    DAILY,
    WEEKLY,
    MONTHLY,
    EVERY_N_DAYS
}

/** Chip label for a repeat type (i18n PR-4). */
@Composable
private fun RepeatType.label(): String = stringResource(
    when (this) {
        RepeatType.NONE -> R.string.task_detail_repeat_once
        RepeatType.DAILY -> R.string.task_detail_repeat_daily_chip
        RepeatType.WEEKLY -> R.string.task_detail_repeat_weekly_chip
        RepeatType.MONTHLY -> R.string.task_detail_repeat_monthly_chip
        RepeatType.EVERY_N_DAYS -> R.string.task_detail_repeat_every_n_days_chip
    }
)

private fun repeatTypeOf(rule: String?): RepeatType {
    return when (Recurrence.parse(rule)) {
        null -> RepeatType.NONE
        is Recurrence.Rule.Daily -> RepeatType.DAILY
        is Recurrence.Rule.Weekly -> RepeatType.WEEKLY
        is Recurrence.Rule.Monthly -> RepeatType.MONTHLY
        is Recurrence.Rule.EveryNDays -> RepeatType.EVERY_N_DAYS
    }
}

/**
 * Phase 3 (issue 2, TD-11) — the Repeat kv value: what the kv row shows
 * for the stored recurrence rule.
 */
@Composable
private fun repeatValueText(rule: String?): String = when (val parsed = Recurrence.parse(rule)) {
    null -> stringResource(R.string.task_detail_repeat_none)
    is Recurrence.Rule.Daily -> stringResource(R.string.task_detail_repeat_daily)
    is Recurrence.Rule.Weekly -> stringResource(R.string.task_detail_repeat_weekly)
    is Recurrence.Rule.Monthly -> stringResource(R.string.task_detail_repeat_monthly)
    is Recurrence.Rule.EveryNDays -> stringResource(R.string.task_detail_repeat_every_n_days, parsed.n)
}

/**
 * Sprint 1-3a — "Repeat task" section of the task detail sheet (Feature 3).
 *
 * None / Daily / Weekly (day picker) / Monthly (day-of-month) / Every N
 * days. Completing the task creates the next occurrence (same title, new
 * due); the hint shows when that is. Needs a due date — the recurrence is
 * anchored at it.
 *
 * Phase 3 (issue 2, TD-11) — the section is now a kv row ("Repeat" +
 * current value) with the chips underneath (prototype shape). The pickers
 * still appear below the selected chip, and the Every N days option stays
 * reachable — the prototype's four chips have no Every-N because the
 * prototype has no such feature, but it is an approved Feature 3 behaviour
 * and must not be stranded.
 */
@Composable
fun RecurrenceSection(
    task: TaskEntity,
    enabled: Boolean,
    onUpdateTask: (TaskEntity) -> Unit
) {
    val due = task.dueDateEpochMillis
    var type by remember(task.id) { mutableStateOf(repeatTypeOf(task.recurrenceRule)) }
    var weeklyDays by remember(task.id) {
        mutableStateOf(
            (Recurrence.parse(task.recurrenceRule) as? Recurrence.Rule.Weekly)?.days
                ?: setOf(Calendar.getInstance().apply { timeInMillis = due }.get(Calendar.DAY_OF_WEEK))
        )
    }
    var monthlyDay by remember(task.id) {
        mutableStateOf(
            ((Recurrence.parse(task.recurrenceRule) as? Recurrence.Rule.Monthly)?.dayOfMonth
                ?: Calendar.getInstance().apply { timeInMillis = due }.get(Calendar.DAY_OF_MONTH)).toString()
        )
    }
    var everyN by remember(task.id) {
        mutableStateOf(
            ((Recurrence.parse(task.recurrenceRule) as? Recurrence.Rule.EveryNDays)?.n ?: 3).toString()
        )
    }

    fun applyRule(rule: String?) {
        onUpdateTask(task.copy(recurrenceRule = rule))
    }

    fun ruleForCurrentPicker(): String? = when (type) {
        RepeatType.NONE -> null
        RepeatType.DAILY -> "DAILY"
        RepeatType.WEEKLY -> if (weeklyDays.isEmpty()) null
        else Recurrence.format(Recurrence.Rule.Weekly(weeklyDays))
        RepeatType.MONTHLY -> monthlyDay.toIntOrNull()
            ?.takeIf { it in 1..31 }?.let { "MONTHLY:$it" }
        RepeatType.EVERY_N_DAYS -> everyN.toIntOrNull()
            ?.takeIf { it in 1..365 }?.let { "EVERY_N_DAYS:$it" }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KvRow(
            label = stringResource(R.string.task_detail_repeat),
            value = repeatValueText(task.recurrenceRule)
        )
        if (due == TaskRepository.NO_DUE_DATE) {
            Text(
                text = stringResource(R.string.task_detail_set_due_to_repeat),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                color = NudgyMuted
            )
            return@Column
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(RepeatType.entries, key = { it.name }) { repeatType ->
                NudgyChip(
                    label = repeatType.label(),
                    selected = type == repeatType,
                    onClick = {
                        type = repeatType
                        applyRule(
                            when (repeatType) {
                                RepeatType.NONE -> null
                                RepeatType.DAILY -> "DAILY"
                                RepeatType.WEEKLY -> Recurrence.format(Recurrence.Rule.Weekly(weeklyDays))
                                RepeatType.MONTHLY -> monthlyDay.toIntOrNull()
                                    ?.takeIf { it in 1..31 }?.let { "MONTHLY:$it" }
                                RepeatType.EVERY_N_DAYS -> everyN.toIntOrNull()
                                    ?.takeIf { it in 1..365 }?.let { "EVERY_N_DAYS:$it" }
                            }
                        )
                    },
                    enabled = enabled
                )
            }
        }
        if (type == RepeatType.WEEKLY) {
            // i18n PR-4 — weekday names from the app language
            // (configuration locale), not hardcoded English.
            val shortWeekdays = DateFormatSymbols(
                LocalConfiguration.current.locales[0]
            ).shortWeekdays
            val days = listOf(
                Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY,
                Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY,
                Calendar.SUNDAY
            ).map { it to shortWeekdays[it] }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(days, key = { it.first }) { (day, label) ->
                    NudgyChip(
                        label = label,
                        selected = day in weeklyDays,
                        onClick = {
                            weeklyDays = if (day in weeklyDays) weeklyDays - day else weeklyDays + day
                            applyRule(ruleForCurrentPicker())
                        },
                        enabled = enabled,
                        role = Role.Checkbox
                    )
                }
            }
        }
        if (type == RepeatType.MONTHLY) {
            // Batch 9 X-9: placeholder-only field (B4 D5
            // precedent); the old floating label survives as
            // the semantics label.
            val dayOfMonthLabel = stringResource(R.string.task_detail_day_of_month)
            OutlinedTextField(
                value = monthlyDay,
                onValueChange = { text ->
                    if (!enabled) return@OutlinedTextField
                    monthlyDay = text.filter { it.isDigit() }.take(2)
                    monthlyDay.toIntOrNull()?.takeIf { it in 1..31 }?.let {
                        applyRule("MONTHLY:$it")
                    }
                },
                placeholder = { Text(dayOfMonthLabel, color = NudgyDim) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = NudgyTokens.fieldRadius,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = dayOfMonthLabel }
            )
        }
        if (type == RepeatType.EVERY_N_DAYS) {
            val everyNLabel = stringResource(
                R.string.task_detail_repeat_every_n_days_chip
            )
            OutlinedTextField(
                value = everyN,
                onValueChange = { text ->
                    if (!enabled) return@OutlinedTextField
                    everyN = text.filter { it.isDigit() }.take(3)
                    everyN.toIntOrNull()?.takeIf { it in 1..365 }?.let {
                        applyRule("EVERY_N_DAYS:$it")
                    }
                },
                placeholder = { Text(everyNLabel, color = NudgyDim) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = NudgyTokens.fieldRadius,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = everyNLabel }
            )
        }
        task.recurrenceRule?.let { rule ->
            Recurrence.nextOccurrence(rule, due)?.let { next ->
                Text(
                    text = stringResource(
                        R.string.task_detail_next_occurrence,
                        SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault()).format(next)
                    ),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = NudgyMuted
                )
            }
        }
    }
}
