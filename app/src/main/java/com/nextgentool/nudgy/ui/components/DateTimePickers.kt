package com.nextgentool.nudgy.ui.components

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ui.theme.NudgyCard
import java.util.Calendar

/**
 * Sprint 1-1 — date / time pickers shared by QuickAddTask and the task
 * detail sheet. Calendar-based on purpose: java.time needs library
 * desugaring below API 26, and this build does not enable it.
 *
 * A picked date defaults to 09:00 local unless a time is picked too.
 * [combineDateAndTime] merges a DatePicker millis value (UTC midnight)
 * with an hour/minute into device-local epoch millis.
 *
 * Design Fix Batch 4 (D9): every entry point routes through this pair
 * (the Create/Edit/GroupSchedule inline copies are deleted). Chrome is
 * harmonised as far as M3 allows — the date picker keeps the M3
 * [DatePickerDialog] with the dialog-shell radius/container and the
 * ghost/teal pill pair (its separate confirm/dismiss slots cannot
 * flex equally like [NudgyDialog]; that is an M3 limit), the time
 * picker sits inside [NudgyDialog] with the pick-time title. The
 * 12/24-hour format follows the locale everywhere. Picker internals
 * (day cells, dial) are M3-library geometry, coloured via scheme.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NudgyDatePickerDialog(
    initialDateMillis: Long?,
    onDateSelected: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initialDateMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(NudgyDialogRadius),
        tonalElevation = 0.dp,
        colors = DatePickerDefaults.colors(containerColor = NudgyCard),
        confirmButton = {
            NudgyPillButton(
                text = stringResource(R.string.common_ok),
                enabled = state.selectedDateMillis != null,
                onClick = {
                    state.selectedDateMillis?.let { onDateSelected(it) }
                }
            )
        },
        dismissButton = {
            NudgyPillButton(
                text = stringResource(R.string.common_cancel),
                variant = NudgyPillButtonVariant.Ghost,
                onClick = onDismiss
            )
        }
    ) {
        DatePicker(state = state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NudgyTimePickerDialog(
    initialHour: Int,
    initialMinute: Int,
    onTimeSelected: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val state = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    )
    NudgyDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.common_pick_time),
        dismissButton = {
            NudgyPillButton(
                text = stringResource(R.string.common_cancel),
                variant = NudgyPillButtonVariant.Ghost,
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss
            )
        },
        confirmButton = {
            NudgyPillButton(
                text = stringResource(R.string.common_ok),
                modifier = Modifier.fillMaxWidth(),
                onClick = { onTimeSelected(state.hour, state.minute) }
            )
        }
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            TimePicker(state = state)
        }
    }
}

/** DatePicker millis (UTC midnight) + a local hour/minute → epoch millis. */
fun combineDateAndTime(dateMillisUtcMidnight: Long, hour: Int, minute: Int): Long {
    val dateCal = Calendar.getInstance().apply { timeInMillis = dateMillisUtcMidnight }
    return Calendar.getInstance().apply {
        set(Calendar.YEAR, dateCal.get(Calendar.YEAR))
        set(Calendar.MONTH, dateCal.get(Calendar.MONTH))
        set(Calendar.DAY_OF_MONTH, dateCal.get(Calendar.DAY_OF_MONTH))
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

/** The local date parts of epoch millis, for pre-filling the pickers. */
fun localDateParts(epochMillis: Long): Triple<Int, Int, Int> {
    val cal = Calendar.getInstance().apply { timeInMillis = epochMillis }
    return Triple(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))
}
