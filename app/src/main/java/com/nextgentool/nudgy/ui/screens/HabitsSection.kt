package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import com.nextgentool.nudgy.ui.components.localizedWeekdayLetters
import com.nextgentool.nudgy.ui.components.localizedWeekdayNames
import java.time.LocalDate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.repository.HabitStreak
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyError
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.viewmodel.HabitUiState
import com.nextgentool.nudgy.ui.viewmodel.HabitViewModel
import com.nextgentool.nudgy.ui.components.DeleteErrorToastEffect
import com.nextgentool.nudgy.ui.components.NudgyCheckbox
import com.nextgentool.nudgy.ui.components.NudgyIcons

/**
 * Sprint 4-2 — the Habits section inside Today (spec §5, Q10=(a)).
 *
 * A separate list from tasks (Q5=(a)): title-only habits, one
 * check-in per local day, streaks counted on consecutive device-local
 * days. The wrapper owns the ViewModel; [HabitsSectionContent] is
 * pure state + callbacks so the smoke test renders it without Hilt
 * (the FocusScreen pattern).
 *
 * Streak display: the count stays as computed — when today is not
 * checked in yet the streak is "at risk", NOT broken, so the row
 * says "not done today yet" next to the live count; it never shows
 * 0 while the day is still open (HabitStreakUseCase).
 *
 * All text uses the theme tokens (PR #86: never static nudgy_ink /
 * muted on theme surfaces); teal is only the checkbox / add icon,
 * never small text.
 *
 * Sprint 7 — design-only restyle to the prototype (scr-habits):
 * sec-title + prototype-verbatim intro, habit rows (checkbox + name
 * 15.5sp/500 + streak chip + status line), "+ New habit" soft block
 * button. The section stays where it lives, inside Today — there is
 * no standalone Habits screen and no backbar is added.
 *
 * Sprint 7 (Habits data) — the "This week" dots card is wired now:
 * one row per habit (same order as the habit rows) with 7 dots
 * Mon..Sun — done = that local date is in the habit's real
 * check-in dates (carried by HabitStreak.thisWeekCheckInDates from
 * getHabitsWithStreaks, the same read that computes the streaks),
 * today marked with a teal ring, future days plain. Dots are never
 * derived from a streak count: a 3 day streak lights exactly the 3
 * days checked in, no more.
 *
 * DISCLOSED DEVIATIONS (data, not design):
 * - FOOTNOTE DROPPED: the prototype's "One missed day does not
 *   break a streak if you are back the next day" contradicts the
 *   established model — spec §5 Q6=(a), HabitStreakUseCase KDoc: NO
 *   grace day, a miss yesterday means the streak is 0. Showing the
 *   footnote would promise behaviour the app does not have, so it
 *   is left out entirely (not reworded into a softer promise).
 * - PLACEMENT: the card sits below the habit rows, at the bottom
 *   of the section. The brief's "above the create field" clause
 *   assumed the create field sits below the rows (prototype order:
 *   list → card → button), but in the app the create field +
 *   button are at the TOP (PR #139 deviation) — there is nothing
 *   between the rows and the create field, so below the rows is
 *   the only place the card can go.
 * - No schedule line under the habit name: habits are title-only
 *   (HabitEntity has no schedule), so the prototype's "Every day ·
 *   Evening" / "Weekdays" lines have no data. The tiny line under
 *   the name is the streak status instead ("done today" /
 *   "not done today yet" / "No current streak" + best).
 * - The create UI keeps the always-visible field (the prototype's
 *   button only reveals one); the soft "+ New habit" button sits
 *   directly under its field instead of at the bottom.
 */
@Composable
fun HabitsSection(
    viewModel: HabitViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    DeleteErrorToastEffect(viewModel.deleteError)
    HabitsSectionContent(
        state = uiState,
        onNewTitleChange = { viewModel.setNewTitle(it) },
        onCreateHabit = { viewModel.createHabit() },
        onToggleCheckIn = { habit ->
            if (habit.checkedInToday) {
                viewModel.undoCheckIn(habit.habit.id)
            } else {
                viewModel.checkIn(habit.habit.id)
            }
        },
        onStartRename = { viewModel.startRename(it) },
        onEditTitleChange = { viewModel.setEditTitle(it) },
        onConfirmRename = { viewModel.confirmRename() },
        onCancelRename = { viewModel.cancelRename() },
        onRequestDelete = { viewModel.requestDelete(it.habit.id) },
        onConfirmDelete = { viewModel.confirmDelete() },
        onCancelDelete = { viewModel.cancelDelete() }
    )
}

@Composable
fun HabitsSectionContent(
    state: HabitUiState,
    onNewTitleChange: (String) -> Unit,
    onCreateHabit: () -> Unit,
    onToggleCheckIn: (HabitStreak) -> Unit,
    onStartRename: (HabitStreak) -> Unit,
    onEditTitleChange: (String) -> Unit,
    onConfirmRename: () -> Unit,
    onCancelRename: () -> Unit,
    onRequestDelete: (HabitStreak) -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("habits_section"),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, NudgyCardBorder)
    ) {
        // Batch 8b (H1): explicit spacers per the prototype
        // rhythm (title 17/700 keep, D13; intro = .small ->
        // bodyMedium) instead of one uniform spacedBy(12).
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.habit_title),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = NudgyCharcoal
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.habit_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(14.dp))
            // Add a habit (title only — spec §5: no daily target).
            // The field stays always visible (the prototype's button
            // only reveals one); the soft block button below it is
            // the create action, same callback as before.
            // Batch 8b (G6/D11): field colours/text copy the B7
            // TasksSearchField spec; M3 height residual stays.
            OutlinedTextField(
                value = state.newTitle,
                onValueChange = onNewTitleChange,
                textStyle = TextStyle(fontSize = 15.5.sp, color = NudgyCharcoal),
                placeholder = {
                    Text(
                        stringResource(R.string.habit_new),
                        fontSize = 15.5.sp,
                        color = NudgyDim
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onCreateHabit() }),
                shape = NudgyTokens.fieldRadius,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colorResource(R.color.nudgy_teal),
                    unfocusedBorderColor = NudgyCardBorder,
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedTextColor = NudgyCharcoal,
                    unfocusedTextColor = NudgyCharcoal,
                    cursorColor = colorResource(R.color.nudgy_teal)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("habit_new_title")
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onCreateHabit,
                enabled = state.newTitle.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.nudgy_teal_soft),
                    contentColor = colorResource(R.color.nudgy_teal_dark),
                    // Batch 8b (H2/D13): disabled = grey track +
                    // dim text (was teal-soft, read as enabled).
                    disabledContainerColor = colorResource(R.color.nudgy_track),
                    disabledContentColor = NudgyDim
                ),
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp)
                    .testTag("habit_add")
            ) {
                // Batch 8b (H2): prototype .ic.sm 18 + .btn gap 8.
                Icon(
                    modifier = Modifier.size(18.dp),
                    imageVector = NudgyIcons.Add,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.habit_new),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            if (!state.isLoading && state.habits.isEmpty()) {
                Text(
                    text = stringResource(R.string.habit_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyMuted
                )
            } else {
                // Design fix 23 (HB-5) — the rows live in their own
                // inner Column with 10dp between them (prototype
                // margin-bottom 10px); the outer Column's 12dp
                // spacing stays for the other children.
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    state.habits.forEach { habit ->
                        HabitRow(
                            habit = habit,
                            isEditing = state.editingHabitId == habit.habit.id,
                            editTitle = state.editTitle,
                            isConfirmingDelete =
                                state.confirmingDeleteHabitId == habit.habit.id,
                            onToggleCheckIn = { onToggleCheckIn(habit) },
                            onStartRename = { onStartRename(habit) },
                            onEditTitleChange = onEditTitleChange,
                            onConfirmRename = onConfirmRename,
                            onCancelRename = onCancelRename,
                            onRequestDelete = { onRequestDelete(habit) },
                            onConfirmDelete = onConfirmDelete,
                            onCancelDelete = onCancelDelete
                        )
                    }
                }
            }
            // "This week" dots (Sprint 7 Habits data) — below the
            // habit rows, hidden when there is nothing to show (the
            // hide-when-empty precedent) or when the state carries
            // no full week (a fabricated state must not render a
            // partial card).
            if (!state.isLoading && state.habits.isNotEmpty() && state.weekDates.size == 7) {
                Spacer(modifier = Modifier.height(14.dp))
                HabitWeekCard(
                    habits = state.habits,
                    weekDates = state.weekDates,
                    todayDate = state.todayDate
                )
            }
        }
    }
}

@Composable
private fun HabitRow(
    habit: HabitStreak,
    isEditing: Boolean,
    editTitle: String,
    isConfirmingDelete: Boolean,
    onToggleCheckIn: () -> Unit,
    onStartRename: () -> Unit,
    onEditTitleChange: (String) -> Unit,
    onConfirmRename: () -> Unit,
    onCancelRename: () -> Unit,
    onRequestDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit
) {
    val id = habit.habit.id
    // Design fix 23 (HB-5) — each row is its own card (prototype
    // .habitrow): white surface, 18dp radius, 1dp border, flat
    // (0dp elevation), 14dp padding inside. The habit_row_$id tag
    // stays on the inner Column; habit_row_card_$id is the card.
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, NudgyCardBorder),
        shadowElevation = NudgyTokens.cardElevation,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("habit_row_card_$id")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
                .testTag("habit_row_$id")
            ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                // Batch 8b (H3): gap 6 — the checkbox footprint
                // (40dp target, 22 face) + 6 lands the title at
                // the prototype x (14 pad + 22 + 12 gap).
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                // Batch 7 (D3): shared checkbox system; the
                // habit_checkin_<id> tag is preserved.
                NudgyCheckbox(
                    checked = habit.checkedInToday,
                    onCheckedChange = { onToggleCheckIn() },
                    testTag = "habit_checkin_$id",
                    contentDescription = habit.habit.title
                )
                if (isEditing) {
                    // Batch 8b (G6/D11): colours/text per the B7
                    // TasksSearchField spec; height residual.
                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = onEditTitleChange,
                        textStyle = TextStyle(fontSize = 15.5.sp, color = NudgyCharcoal),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onConfirmRename() }),
                        shape = NudgyTokens.fieldRadius,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colorResource(R.color.nudgy_teal),
                            unfocusedBorderColor = NudgyCardBorder,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedTextColor = NudgyCharcoal,
                            unfocusedTextColor = NudgyCharcoal,
                            cursorColor = colorResource(R.color.nudgy_teal)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("habit_edit_field_$id")
                    )
                } else {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = habit.habit.title,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = NudgyCharcoal
                        )
                        Text(
                            text = streakStatusLabel(habit),
                            style = MaterialTheme.typography.bodySmall,
                            color = NudgyMuted
                        )
                    }
                }
                // Streak chip (prototype): the short count on the right;
                // the tiny line under the name keeps the status ("done
                // today" / "not done today yet" / best). Hidden while
                // editing — the edit field + Save/Cancel take the row.
                if (!isEditing) {
                    Box(
                        modifier = Modifier
                            .background(
                                color = colorResource(R.color.nudgy_cream),
                                shape = RoundedCornerShape(999.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                            .testTag("habit_streak_$id"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = streakChipLabel(habit),
                            fontSize = 12.5.sp,
                            // Batch 8b (H3): prototype .streak 600.
                            fontWeight = FontWeight.SemiBold,
                            color = NudgyCharcoal
                        )
                    }
                }
                if (isEditing) {
                    TextButton(
                        onClick = onConfirmRename,
                        modifier = Modifier.testTag("habit_edit_save_$id")
                    ) {
                        Text(text = stringResource(R.string.common_save), color = NudgyAccent)
                    }
                    TextButton(
                        onClick = onCancelRename,
                        modifier = Modifier.testTag("habit_edit_cancel_$id")
                    ) {
                        Text(text = stringResource(R.string.common_cancel), color = NudgyMuted)
                    }
                } else {
                    // Batch 8b (H3): 40dp targets (prototype
                    // iconbtn), tags/CDs unchanged.
                    IconButton(
                        onClick = onStartRename,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("habit_rename_$id")
                    ) {
                        Icon(
                            modifier = Modifier.size(22.dp),
                            imageVector = NudgyIcons.Pencil,
                            contentDescription = stringResource(R.string.habit_rename),
                            tint = NudgyMuted
                        )
                    }
                    IconButton(
                        onClick = onRequestDelete,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("habit_delete_$id")
                    ) {
                        Icon(
                            modifier = Modifier.size(22.dp),
                            imageVector = NudgyIcons.Trash,
                            contentDescription = stringResource(R.string.habit_delete),
                            tint = NudgyMuted
                        )
                    }
                }
            }
            if (isConfirmingDelete) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.habit_delete_confirm),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyCharcoal
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = onConfirmDelete,
                        modifier = Modifier.testTag("habit_delete_confirm_$id")
                    ) {
                        // Batch 8b (H7/D13): destructive red
                        // (semantic set), was teal accent.
                        Text(text = stringResource(R.string.common_delete), color = NudgyError)
                    }
                    TextButton(
                        onClick = onCancelDelete,
                        modifier = Modifier.testTag("habit_delete_cancel_$id")
                    ) {
                        Text(text = stringResource(R.string.common_cancel), color = NudgyMuted)
                    }
                }
            }
        }
    }
}

/**
 * The streak chip for one habit (prototype): the short count only —
 * "3 day streak", or "No streak" when there is no current streak.
 * The status detail lives in [streakStatusLabel] under the name.
 */
@Composable
private fun streakChipLabel(streak: HabitStreak): String =
    if (streak.currentStreak > 0) stringResource(R.string.habit_streak_chip, streak.currentStreak)
    else stringResource(R.string.habit_no_streak)

/**
 * The streak status line under the habit name (spec §5). The count
 * is the live streak from HabitStreakUseCase: today not checked in
 * yet means "at risk", never 0 while the day is still open — so the
 * label says "not done today yet" next to the count instead of
 * showing a broken streak. A missed day is the only way back to
 * "No current streak".
 */
@Composable
private fun streakStatusLabel(streak: HabitStreak): String {
    val base = when {
        streak.checkedInToday -> stringResource(R.string.habit_status_done_today)
        streak.currentStreak > 0 -> stringResource(R.string.habit_status_not_done)
        else -> stringResource(R.string.habit_status_no_streak)
    }
    return if (streak.longestStreak > 0) {
        "$base · ${stringResource(R.string.habit_best, streak.longestStreak)}"
    } else {
        base
    }
}

/**
 * Sprint 7 (Habits data) — the prototype's "This week" card: one
 * row per habit (same order as the habit rows) with 7 dots Mon..Sun.
 * The dots render REAL check-in dates only
 * (HabitStreak.thisWeekCheckInDates) — never the streak count. The
 * prototype's grace-day footnote is deliberately NOT here (see the
 * file KDoc: it contradicts the no-grace-day rule).
 */
@Composable
private fun HabitWeekCard(
    habits: List<HabitStreak>,
    weekDates: List<String>,
    todayDate: String
) {
    // i18n PR-1 — day names/letters from the Compose locale
    // (Monday-first, matching weekDateStrings order); the call
    // site guarantees weekDates.size == 7.
    val monday = LocalDate.parse(weekDates.first())
    val dayNames = localizedWeekdayNames(monday)
    val dayLetters = localizedWeekdayLetters(monday)
    Surface(
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, NudgyCardBorder),
        shadowElevation = NudgyTokens.cardElevation,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("habit_week_card")
    ) {
        // Batch 8b (H5): prototype rhythm — title, first row
        // margin-top 12, then 10 between rows.
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = stringResource(R.string.habit_this_week),
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                color = NudgyCharcoal
            )
            Spacer(modifier = Modifier.height(12.dp))
            habits.forEachIndexed { index, habit ->
                if (index > 0) {
                    Spacer(modifier = Modifier.height(10.dp))
                }
                HabitWeekRow(
                    habit = habit,
                    weekDates = weekDates,
                    todayDate = todayDate,
                    dayNames = dayNames,
                    dayLetters = dayLetters
                )
            }
        }
    }
}

@Composable
private fun HabitWeekRow(
    habit: HabitStreak,
    weekDates: List<String>,
    todayDate: String,
    dayNames: List<String>,
    dayLetters: List<String>
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("habit_week_row_${habit.habit.id}")
    ) {
        Text(
            text = habit.habit.title,
            // Batch 8b (H5): prototype .small 13.
            fontSize = 13.sp,
            color = NudgyMuted,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            weekDates.forEachIndexed { index, date ->
                HabitWeekDot(
                    habitId = habit.habit.id,
                    index = index,
                    dayName = dayNames[index],
                    dayLetter = dayLetters[index],
                    // A future day is plain, never done: a date in
                    // the set that lies after today cannot be a real
                    // check-in for this week.
                    done = date in habit.thisWeekCheckInDates && date <= todayDate,
                    isToday = date == todayDate
                )
            }
        }
    }
}

/** One 22dp week dot (prototype .weekdot): teal when done, a teal ring on today. */
@Composable
private fun HabitWeekDot(
    habitId: String,
    index: Int,
    dayName: String,
    dayLetter: String,
    done: Boolean,
    isToday: Boolean
) {
    val doneWord = stringResource(R.string.habit_week_done)
    val todayWord = stringResource(R.string.habit_week_today)
    val notDoneWord = stringResource(R.string.habit_week_not_done)
    val description = when {
        done && isToday -> "$dayName, $doneWord, $todayWord"
        done -> "$dayName, $doneWord"
        isToday -> "$dayName, $todayWord"
        else -> "$dayName, $notDoneWord"
    }
    // Batch 8b (H6): prototype outline + offset — the today
    // ring sits OUTSIDE the 22dp face (26dp outer box, 22 face
    // centred, 2dp teal ring), not drawn over the face edge.
    // Every dot takes the 26dp box so rows stay aligned; the
    // semantics/tag stay on the outer box.
    Box(
        modifier = Modifier
            .size(26.dp)
            .then(
                if (isToday) {
                    Modifier.border(2.dp, colorResource(R.color.nudgy_teal), CircleShape)
                } else {
                    Modifier
                }
            )
            .semantics { contentDescription = description }
            .testTag("habit_week_dot_${habitId}_$index"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .background(
                    color = if (done) {
                        colorResource(R.color.nudgy_teal)
                    } else {
                        colorResource(R.color.nudgy_track)
                    },
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = dayLetter,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (done) Color.White else NudgyMuted
            )
        }
    }
}

