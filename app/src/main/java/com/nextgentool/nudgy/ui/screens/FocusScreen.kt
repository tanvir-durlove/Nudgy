package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.model.FocusSessionKind
import com.nextgentool.nudgy.ui.components.formatMinutesLocalized
import com.nextgentool.nudgy.ui.components.streakDaysLabel
import com.nextgentool.nudgy.focus.PomodoroCycle
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgySwitchOff
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyTrack
import com.nextgentool.nudgy.ui.viewmodel.FocusUiState
import com.nextgentool.nudgy.ui.viewmodel.FocusViewModel
import com.nextgentool.nudgy.ui.viewmodel.PomodoroPhase
import com.nextgentool.nudgy.ui.components.NudgyBackBar
import com.nextgentool.nudgy.ui.components.NudgyIcons

/**
 * Sprint 4-1 — the Pomodoro timer screen (spec §4, Q10=(a)).
 *
 * Reached from the Focus button on Today; NOT a bottom destination
 * (same treatment as Tasks). Full-screen countdown: 25-minute focus
 * / 5-minute break (15 after every 4th completed focus session),
 * pause / resume / cancel, and an optional task to focus on.
 *
 * The wrapper owns the ViewModel; [FocusScreenContent] is pure state
 * + callbacks so the smoke test renders it without Hilt.
 *
 * Sprint 7 — design-only restyle to the prototype (scr-focus):
 * backbar + centered timer card (pill, 64sp timerface, "Focusing
 * on:" line, centered Start/Pause/Cancel buttons) + "Focus
 * statistics" section + the "Focus on" task picker. All text uses
 * the theme tokens (PR #86: never static nudgy_ink/muted on theme
 * surfaces); the buttons follow the prototype (teal primary,
 * teal-soft Pause, ghost Cancel).
 *
 * Sprint 7 (Focus data) — the statistics section is now fully
 * wired: the prototype's 4 statboxes (today / this week /
 * completion % / streak) + the Recent sessions card, all from
 * FocusUiState. CORRECTION to the old KDoc here (it said "the
 * focus_sessions table has no recent-list query"): that was wrong
 * — getCompletedFocusSessionsSince existed all along; what was
 * missing was the ENDED-sessions query + the wiring, both added
 * by the Focus-data task (DAO + repository + ViewModel).
 */
@Composable
fun FocusScreen(
    onBackClick: () -> Unit = {},
    viewModel: FocusViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    FocusScreenContent(
        state = uiState,
        onBackClick = onBackClick,
        onStartFocus = { viewModel.startFocus() },
        onStartBreak = { viewModel.startBreak() },
        onPause = { viewModel.pause() },
        onResume = { viewModel.resume() },
        onCancel = { viewModel.cancelCurrent() },
        onSelectTask = { viewModel.selectTask(it) },
        onDismissFinished = { viewModel.clearJustFinished() }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusScreenContent(
    state: FocusUiState,
    onBackClick: () -> Unit,
    onStartFocus: () -> Unit,
    onStartBreak: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onSelectTask: (String?) -> Unit,
    onDismissFinished: () -> Unit
) {
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyCanvas)
            .verticalScroll(scrollState)
            // Batch 8b (G2): prototype .screen padding 6/18 —
            // top 6, sides 18 (bottom stays 18; the 110 nav
            // clearance is host-owned, partial residual).
            .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 18.dp)
    ) {
        // Backbar (Sprint 7 — "Focus"). Batch 8a: shared
        // NudgyBackBar (40dp target, D8); focus_back tag on the
        // back button + callback unchanged. Screen geometry is 8b.
        NudgyBackBar(
            title = stringResource(R.string.focus_title),
            onBack = onBackClick,
            backTestTag = "focus_back"
        )
        // Timer card (prototype: centered, padding 26px/18px).
        Surface(
            shape = NudgyTokens.cardRadius,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 26.dp, horizontal = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Pill — describes the timer face (kind + duration).
                val pillMinutes = (state.totalMillis / 60_000L).toInt()
                val pillText = if (state.kind == FocusSessionKind.FOCUS) {
                    stringResource(R.string.focus_pill_focus, pillMinutes)
                } else {
                    stringResource(R.string.focus_pill_break, pillMinutes)
                }
                Box(
                    modifier = Modifier
                        .background(
                            color = colorResource(R.color.nudgy_teal_soft),
                            shape = RoundedCornerShape(999.dp)
                        )
                        .padding(horizontal = 11.dp, vertical = 5.dp)
                        .testTag("focus_pill"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = pillText,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = colorResource(R.color.nudgy_teal_dark)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                // Batch 8b (F1): prototype .timerface explicit —
                // 64/900, letter-spacing -.02em (-1.28sp), tabular
                // numerals; lineHeight 75 so the 64sp face is not
                // clipped by the old displayLarge lh32 box.
                Text(
                    text = PomodoroCycle.formatRemaining(state.remainingMillis),
                    fontSize = 64.sp,
                    lineHeight = 75.sp,
                    letterSpacing = (-1.28).sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                    color = NudgyCharcoal,
                    modifier = Modifier.testTag("focus_countdown")
                )
                Spacer(modifier = Modifier.height(4.dp))
                // "Focusing on:" — one Text node so the full string
                // stays searchable; the task name is bold ink.
                if (state.selectedTaskTitle != null) {
                    Text(
                        text = buildAnnotatedString {
                            append(stringResource(R.string.focus_focusing_on))
                            append(" ")
                            withStyle(
                                SpanStyle(
                                    fontWeight = FontWeight.Bold,
                                    color = NudgyCharcoal
                                )
                            ) {
                                append(state.selectedTaskTitle)
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyMuted
                    )
                } else {
                    Text(
                        text = stringResource(R.string.focus_standalone),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyMuted
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))
                LinearProgressIndicator(
                    progress = progressOf(state),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("focus_progress"),
                    color = colorResource(R.color.nudgy_teal),
                    // Batch 8b (F8): track = NudgyTrack #E7ECEA
                    // (was white NudgyCard, invisible on the card).
                    trackColor = NudgyTrack
                )
                // Session-complete prompt (Q4=(a): the break never auto-starts).
                if (state.phase == PomodoroPhase.IDLE && state.justFinishedKind != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = if (state.justFinishedKind == FocusSessionKind.FOCUS) {
                            stringResource(R.string.focus_complete)
                        } else {
                            stringResource(R.string.focus_break_over)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = NudgyCharcoal,
                        modifier = Modifier.testTag("focus_finished_prompt")
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))
                // Controls by phase — centered row (wraps on narrow
                // screens); every state and testTag kept.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(
                        10.dp,
                        Alignment.CenterHorizontally
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    when (state.phase) {
                        PomodoroPhase.IDLE -> {
                            if (state.justFinishedKind == FocusSessionKind.FOCUS) {
                                TealButton(
                                    text = stringResource(R.string.focus_start_break, state.nextBreakMinutes),
                                    onClick = onStartBreak,
                                    modifier = Modifier.testTag("focus_start_break")
                                )
                                GhostButton(
                                    text = stringResource(R.string.focus_start_instead),
                                    onClick = onStartFocus,
                                    modifier = Modifier.testTag("focus_start")
                                )
                                GhostButton(
                                    text = stringResource(R.string.focus_dismiss),
                                    onClick = onDismissFinished,
                                    modifier = Modifier.testTag("focus_dismiss_finished")
                                )
                            } else {
                                TealButton(
                                    text = stringResource(R.string.focus_start, 25),
                                    onClick = onStartFocus,
                                    modifier = Modifier.testTag("focus_start")
                                )
                            }
                        }
                        PomodoroPhase.RUNNING -> {
                            SoftButton(
                                text = stringResource(R.string.focus_pause),
                                onClick = onPause,
                                modifier = Modifier.testTag("focus_pause")
                            )
                            GhostButton(
                                text = stringResource(R.string.focus_cancel_session),
                                onClick = onCancel,
                                modifier = Modifier.testTag("focus_cancel")
                            )
                        }
                        PomodoroPhase.PAUSED -> {
                            TealButton(
                                text = stringResource(R.string.focus_resume),
                                onClick = onResume,
                                modifier = Modifier.testTag("focus_resume")
                            )
                            GhostButton(
                                text = stringResource(R.string.focus_cancel_session),
                                onClick = onCancel,
                                modifier = Modifier.testTag("focus_cancel")
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(22.dp))
        // Focus statistics — the prototype's 2-column statgrid
        // (Sprint 7 design; wired with real data by the Focus-data
        // task: week minutes, completion %, streak, recent sessions).
        Text(
            text = stringResource(R.string.focus_statistics),
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = NudgyCharcoal,
            modifier = Modifier
                .padding(start = 2.dp)
                .testTag("focus_statistics_title")
        )
        Spacer(modifier = Modifier.height(10.dp))
        // Batch 8b (F4): prototype .statgrid gap 12.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FocusStatBox(
                value = formatMinutesLocalized(state.todaysFocusMinutes),
                label = stringResource(R.string.focus_today_label, state.completedFocusToday),
                modifier = Modifier.weight(1f).testTag("focus_today_statbox"),
                valueTestTag = "focus_today_minutes"
            )
            FocusStatBox(
                value = formatMinutesLocalized(state.weekFocusMinutes),
                label = stringResource(R.string.focus_week_label),
                modifier = Modifier.weight(1f).testTag("focus_week_statbox"),
                valueTestTag = "focus_week_minutes"
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FocusStatBox(
                // Null = nothing ended this week yet: "–", never a
                // fabricated 0% or 100% (Stats bar-chart precedent).
                value = state.weekCompletionPercent?.let { "$it%" } ?: "–",
                label = stringResource(R.string.focus_sessions_completed),
                modifier = Modifier.weight(1f).testTag("focus_completion_statbox"),
                valueTestTag = "focus_completion_percent"
            )
            FocusStatBox(
                value = streakDaysLabel(state.focusStreakDays),
                label = stringResource(R.string.focus_streak),
                modifier = Modifier.weight(1f).testTag("focus_streak_statbox"),
                valueTestTag = "focus_streak_days"
            )
        }
        // Recent sessions — hidden when there are none yet (the
        // hide-when-empty precedent: the Timeline section).
        if (state.recentSessions.isNotEmpty()) {
            Spacer(modifier = Modifier.height(14.dp))
            Surface(
                shape = NudgyTokens.cardRadius,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("focus_recent_sessions")
            ) {
                // Batch 8b (F6): prototype .card padding 18.
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = stringResource(R.string.focus_recent_sessions),
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = NudgyCharcoal
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    // Batch 8b (F6): prototype .kv rows — padding
                    // 9/0, 1px divider except before the first row,
                    // 14sp both sides (value 500, right-aligned).
                    state.recentSessions.forEachIndexed { index, session ->
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(NudgyCardBorder)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${session.dayLabel} · ${session.title ?: stringResource(R.string.focus_standalone)}",
                                fontSize = 14.sp,
                                color = NudgyMuted,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            )
                            Text(
                                text = formatMinutesLocalized(session.durationMinutes) + " · " +
                                    if (session.completed) stringResource(R.string.focus_session_done) else stringResource(R.string.focus_session_stopped),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = NudgyCharcoal,
                                textAlign = TextAlign.End
                            )
                        }
                    }
                }
            }
        }
        // Task picker (Q3=(a)) — only while idle; a running session
        // keeps the task it started with.
        if (state.phase == PomodoroPhase.IDLE) {
            Spacer(modifier = Modifier.height(22.dp))
            Text(
                text = stringResource(R.string.focus_on),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = NudgyCharcoal,
                modifier = Modifier.padding(start = 2.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            TaskPickerRow(
                title = stringResource(R.string.focus_no_task),
                selected = state.selectedTaskId == null,
                onClick = { onSelectTask(null) },
                modifier = Modifier.testTag("focus_task_none")
            )
            state.availableTasks.forEach { task ->
                TaskPickerRow(
                    title = task.title,
                    selected = state.selectedTaskId == task.id,
                    onClick = { onSelectTask(task.id) },
                    modifier = Modifier.testTag("focus_task_${task.id}")
                )
            }
        }
    }
}

private fun progressOf(state: FocusUiState): Float {
    if (state.totalMillis <= 0L) return 0f
    return (state.remainingMillis.toFloat() / state.totalMillis.toFloat()).coerceIn(0f, 1f)
}

/**
 * Sprint 7 (Focus data) — one prototype .statbox: big value + muted
 * label on a white 22dp card. The testTag lives on the Surface; the
 * value's own tag (when given) lives on the value Text.
 */
@Composable
private fun FocusStatBox(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    valueTestTag: String? = null
) {
    // Batch 8b (F2/G9): prototype .statbox has no border (white
    // on canvas, shadow only) — the B1 border-removal half.
    Surface(
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Batch 8b (F5/D12): number 26/900 + unit suffix
            // 15/500 in ONE Text node (prototype "75 min"), so
            // the full value string stays searchable.
            Text(
                text = statValueWithUnitSuffix(value),
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
                color = NudgyCharcoal,
                modifier = if (valueTestTag != null) Modifier.testTag(valueTestTag) else Modifier
            )
            Text(
                text = label,
                fontSize = 13.sp,
                color = NudgyMuted
            )
        }
    }
}

/**
 * Batch 8b (F5/D12) — trailing-unit shrink: letter runs (the
 * unit suffixes: "min", "h"/"m", "days", Bengali unit words)
 * render 15/500 inside the 26/900 value; digits, "%" and "–"
 * stay full size. One annotated string, so the semantics text
 * is the unchanged full value.
 */
private fun statValueWithUnitSuffix(value: String) = buildAnnotatedString {
    var index = 0
    while (index < value.length) {
        if (value[index].isLetter()) {
            var end = index
            while (end < value.length && value[end].isLetter()) end++
            withStyle(
                SpanStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium)
            ) {
                append(value.substring(index, end))
            }
            index = end
        } else {
            append(value[index])
            index++
        }
    }
}

@Composable
private fun TealButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = colorResource(R.color.nudgy_teal),
            contentColor = Color.White
        ),
        shape = RoundedCornerShape(999.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
        modifier = modifier.defaultMinSize(minWidth = 118.dp, minHeight = 44.dp)
    ) {
        Text(text = text, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White)
    }
}

@Composable
private fun SoftButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = colorResource(R.color.nudgy_teal_soft),
            contentColor = colorResource(R.color.nudgy_teal_dark)
        ),
        shape = RoundedCornerShape(999.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
        modifier = modifier.defaultMinSize(minWidth = 118.dp, minHeight = 44.dp)
    ) {
        Text(text = text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = NudgyCharcoal
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(999.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
        modifier = modifier.defaultMinSize(minHeight = 44.dp)
    ) {
        Text(text = text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun TaskPickerRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp)
    ) {
        // Batch 8b: picker dot (approved extra, restyled) —
        // selected = teal fill, unselected = white face with a
        // switch-off ring (was a white fill, invisible on canvas).
        Box(
            modifier = Modifier
                .size(12.dp)
                .background(
                    color = if (selected) colorResource(R.color.nudgy_teal) else NudgyCard,
                    shape = CircleShape
                )
                .then(
                    if (selected) {
                        Modifier
                    } else {
                        Modifier.border(1.5.dp, NudgySwitchOff, CircleShape)
                    }
                )
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) NudgyCharcoal else NudgyMuted
        )
    }
}
