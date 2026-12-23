package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Sprint 1-1 — quick task capture (Feature 1).
 *
 * A big "Add task" field: title + Enter/✓ creates AND SAVES the task
 * immediately — the confirmation card says "Saved:" and has a Done
 * button, so it never looks like an unsaved draft. An empty title
 * never saves (the UseCase rejects blanks as a backstop), but Save
 * is never greyed out (Design Batch 7, D5 — prototype .btn-teal is
 * always teal): tapping it empty fires [onEmptySubmit] so the caller
 * can swap its hint line, and refocuses the field. While a create
 * is in flight a tap no-ops (double-tap guard) — the button stays
 * visually teal either way.
 *
 * The due date is the caller's decision: the Tasks screen passes no due
 * date (→ "No date", lands in the list's No-date group, never in
 * Today); Today passes due-today (UI-FIX 2026-11-16). After creation,
 * the card under the field offers due date/time and priority for the
 * just-created task — inline, no sheet (Feature 1). Picking a date
 * defaults to 09:00 local; the time button refines it.
 *
 * Sprint 6-5 (step 3b) — the widget "+" quick-add: `autofocus` focuses
 * this field once on entry (keyboard up, ready to type) and consumes
 * the one-shot signal via [onAutofocusConsumed], the same state
 * pattern as the search deep-links (2e/2f). Defaults keep every
 * existing call site unchanged — only the Today destination passes it.
 *
 * Sprint 7-2a — the Today quick-add card pairs the field with a
 * teal Save button (prototype); `showSaveButton` turns that on and
 * hides the trailing "+" icon. Defaults keep every existing call
 * site unchanged — only Today passes it.
 *
 * Design fix 12 (T-1) — the placeholder is a parameter: Today shows
 * the prototype's "Add a task for today…" while the Tasks screen
 * keeps the default "Add task" (its own prototype placeholder,
 * "Task title…", is a separate item, K-4).
 *
 * Batch 4 PR-2 — the field, the Saved card and the refinement row
 * are extracted below ([QuickAddField], [QuickAddSavedCard],
 * [QuickAddRefinementRow]) so the engine-wired section
 * (QuickAddSection.kt) renders the identical field, and the
 * identical Saved card when the flag is off (spec §3 step 2:
 * rollback is a real rollback). This composable's own behaviour is
 * unchanged; it stays the fallback when no QuickAddViewModel is
 * wired (tests that render a screen without one).
 */
@Composable
fun QuickAddTask(
    onCreate: (String) -> Unit,
    isCreating: Boolean,
    lastCreatedTask: TaskEntity?,
    onLastCreatedDue: (Long) -> Unit,
    onLastCreatedPriority: (Priority) -> Unit,
    onDismissLastCreated: () -> Unit,
    autofocus: Boolean = false,
    onAutofocusConsumed: () -> Unit = {},
    showSaveButton: Boolean = false,
    placeholder: String? = null,
    // Design Batch 7 (D5) — empty-Save tap: the caller swaps its
    // hint/note line to the type-first copy. Null callers still get
    // the refocus; only the hint swap is theirs to wire.
    onEmptySubmit: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    // i18n PR-4 — the default placeholder is a resource, resolved
    // here (a parameter default cannot call stringResource).
    val placeholderText = placeholder ?: stringResource(R.string.quick_add_title)
    var text by remember { mutableStateOf("") }
    val canCreate = text.isNotBlank() && !isCreating
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    fun submit() {
        // Double-tap guard first: while creating, a tap no-ops even
        // though Save stays teal (D5).
        if (isCreating) return
        if (text.isBlank()) {
            onEmptySubmit?.invoke()
            focusRequester.requestFocus()
            keyboardController?.show()
            return
        }
        onCreate(text)
        text = ""
    }

    Column(modifier = modifier.fillMaxWidth()) {
        QuickAddField(
            text = text,
            onTextChange = { text = it },
            placeholderText = placeholderText,
            showSaveButton = showSaveButton,
            canCreate = canCreate,
            onSubmit = { submit() },
            autofocus = autofocus,
            onAutofocusConsumed = onAutofocusConsumed,
            focusRequester = focusRequester
        )

        if (lastCreatedTask != null) {
            Spacer(modifier = Modifier.height(8.dp))
            QuickAddSavedCard(
                task = lastCreatedTask,
                onDue = onLastCreatedDue,
                onPriority = onLastCreatedPriority,
                onDismiss = onDismissLastCreated
            )
        }
    }
}

/**
 * The one-line field + Save (or trailing "+"), prototype verbatim.
 * [onSubmit] owns every guard (empty hint, in-flight no-op, field
 * clearing) — the field itself only reports the tap/Enter.
 */
@Composable
internal fun QuickAddField(
    text: String,
    onTextChange: (String) -> Unit,
    placeholderText: String,
    showSaveButton: Boolean,
    canCreate: Boolean,
    onSubmit: () -> Unit,
    autofocus: Boolean,
    onAutofocusConsumed: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    // Sprint 6-5 (step 3b) — one-shot focus for the widget "+" entry:
    // the field is laid out by the time this effect runs, so the
    // request lands; the keyboard is shown explicitly (a programmatic
    // focus does not always raise it on its own) and the signal is
    // consumed at once so a later recomposition never re-focuses.
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(autofocus) {
        if (autofocus) {
            focusRequester.requestFocus()
            keyboardController?.show()
            onAutofocusConsumed()
        }
    }

    // Sprint 7-2a — one field definition, two layouts: the Save
    // variant (Today card) puts a teal Save button beside the
    // field and drops the trailing "+" icon; the default keeps
    // the "+" icon (Tasks screen). The write path, the guards
    // and the autofocus contract are identical in both.
    @Composable
    fun field(fieldModifier: Modifier) {
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            // Design Batch 7 (D5): prototype .field text 15.5,
            // placeholder --muted, 1.5px line border -> teal on
            // focus (M3 owns the 1/2dp border widths; the colours
            // are the spec). Field height stays M3 56dp (D5).
            textStyle = TextStyle(fontSize = 15.5.sp, color = NudgyCharcoal),
            placeholder = {
                Text(placeholderText, fontSize = 15.5.sp, color = NudgyDim)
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
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            trailingIcon = if (showSaveButton) {
                null
            } else {
                {
                    IconButton(onClick = onSubmit, enabled = canCreate) {
                        Icon(
                            modifier = Modifier.size(22.dp),
                            imageVector = NudgyIcons.Add,
                            contentDescription = stringResource(R.string.quick_add_title),
                            tint = if (canCreate) {
                                colorResource(R.color.nudgy_teal)
                            } else {
                                NudgyMuted
                            }
                        )
                    }
                }
            },
            shape = NudgyTokens.fieldRadius,
            modifier = fieldModifier
                .focusRequester(focusRequester)
                .testTag("quick_add_field")
        )
    }
    if (showSaveButton) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier.fillMaxWidth()
        ) {
            field(Modifier.weight(1f))
            // Design Batch 7 (D5): prototype .btn-teal — always
            // teal, min-height 44, padding 10x20, 15/500, pill.
            // Never disabled-grey; submit() owns the empty hint
            // and the isCreating no-op. Centred against the 56dp
            // field by the Row's CenterVertically.
            Button(
                onClick = onSubmit,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.nudgy_teal),
                    contentColor = NudgyCard
                ),
                shape = CircleShape,
                contentPadding = PaddingValues(
                    horizontal = 20.dp,
                    vertical = 10.dp
                ),
                modifier = Modifier
                    .defaultMinSize(minHeight = 44.dp)
                    .testTag("quick_add_save_button")
            ) {
                Text(
                    stringResource(R.string.common_save),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = NudgyCard
                )
            }
        }
    } else {
        field(modifier.fillMaxWidth())
    }
}

/**
 * Today's Saved card, verbatim: "Saved: <title>", the refinement
 * row, Done. Flag off renders exactly this (spec §3 step 2).
 */
@Composable
internal fun QuickAddSavedCard(
    task: TaskEntity,
    onDue: (Long) -> Unit,
    onPriority: (Priority) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Design Batch 7 (D8): kept-and-restyled — white card,
    // 1px line border, row radius 18 (was cream, radius 22).
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("quick_add_saved_card"),
        shape = NudgyTokens.rowRadius,
        color = NudgyCard,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, NudgyCardBorder)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.quick_add_saved, task.title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorResource(R.color.nudgy_ink),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = NudgyIcons.Close,
                        contentDescription = stringResource(R.string.focus_dismiss),
                        tint = colorResource(R.color.nudgy_muted),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            QuickAddRefinementRow(
                task = task,
                onDue = onDue,
                onPriority = onPriority
            )
            // Explicit Done: the card is a saved task, not a draft —
            // Done dismisses it (same as the X, but unmistakable).
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.common_done), color = colorResource(R.color.nudgy_teal))
                }
            }
        }
    }
}

/**
 * Due date/time + priority for the just-created task, inline
 * (Feature 1; Batch 4 Q6 keeps it on the simple result card —
 * engine results carry pills instead). Picking a date defaults
 * to 09:00 local; the time button refines it.
 */
@Composable
internal fun QuickAddRefinementRow(
    task: TaskEntity,
    onDue: (Long) -> Unit,
    onPriority: (Priority) -> Unit,
    modifier: Modifier = Modifier
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    Column(modifier = modifier) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val dueLabel = if (task.dueDateEpochMillis == TaskRepository.NO_DUE_DATE) {
                stringResource(R.string.quick_add_set_due)
            } else {
                SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault())
                    .format(task.dueDateEpochMillis)
            }
            TextButton(onClick = { showDatePicker = true }) {
                Text(dueLabel, color = colorResource(R.color.nudgy_teal))
            }
            if (task.dueDateEpochMillis != TaskRepository.NO_DUE_DATE) {
                TextButton(onClick = { showTimePicker = true }) {
                    Text(stringResource(R.string.quick_add_set_time), color = colorResource(R.color.nudgy_teal))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Priority.entries.forEach { priority ->
                val selected = task.priority == priority
                // Design Batch 4 (D4): shared chip spec.
                NudgyChip(
                    label = priorityLabel(priority),
                    selected = selected,
                    onClick = { onPriority(priority) }
                )
            }
        }
    }

    if (showDatePicker) {
        NudgyDatePickerDialog(
            initialDateMillis = task.dueDateEpochMillis
                .takeIf { it != TaskRepository.NO_DUE_DATE },
            onDateSelected = { dateMillis ->
                showDatePicker = false
                onDue(combineDateAndTime(dateMillis, 9, 0))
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
                onDue(
                    Calendar.getInstance().apply {
                        set(Calendar.YEAR, year)
                        set(Calendar.MONTH, month)
                        set(Calendar.DAY_OF_MONTH, day)
                        set(Calendar.HOUR_OF_DAY, hour)
                        set(Calendar.MINUTE, minute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                )
            },
            onDismiss = { showTimePicker = false }
        )
    }
}
