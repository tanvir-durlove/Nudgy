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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.domain.dayLabel
import com.nextgentool.nudgy.ui.components.formatMinutesLocalized
import com.nextgentool.nudgy.ui.components.priorityDotColor
import com.nextgentool.nudgy.domain.timeLabel
import com.nextgentool.nudgy.ui.components.SampleChip
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.viewmodel.PlanRow
import com.nextgentool.nudgy.ui.viewmodel.PlanViewModel
import com.nextgentool.nudgy.ui.viewmodel.startOfTodayMillis
import com.nextgentool.nudgy.ui.components.NudgyCheckbox
import com.nextgentool.nudgy.ui.components.NudgyBackBar
import com.nextgentool.nudgy.ui.components.NudgyIcons

/**
 * Sprint 1-2 — Plan My Day (Feature 14, spec §6).
 *
 * Full-screen, never auto-opened (Q7): the Today hero's "Plan my day"
 * button and the nudge card open it; back returns to Today. The auto
 * draft (Q1) is carry-over first, then today-due, within an 8h
 * estimate budget; the user picks, unpicks and reorders, then "Start
 * my day" stamps plannedDate = today + plannedStartEpochMillis on the
 * picked tasks — they show in Today My Day. Doing Plan a second time
 * shows the previous picks.
 *
 * Reorder is via the up/down controls on each picked row (see
 * PlanViewModel's note on why there is no long-press drag here).
 *
 * Sprint 7 — rebuilt to the prototype (scr-plan): backbar + intro
 * line (the date moved here from the backbar), cream carry banner
 * (live count, hidden when nothing is carried over), white
 * Time-budget card (total + 9px bar + note), "Draft — in order",
 * "Start my day" 52dp with a play icon + a tiny note below it.
 * Design-only: the ViewModel, pick/unpick/reorder and startMyDay
 * are untouched. One disclosed deviation: the "Not planned" section
 * stays below the draft — the prototype shows no such section, but
 * it is the pick/unpick mechanism; removing it would break behaviour.
 */
@Composable
fun PlanScreen(
    onBackClick: () -> Unit = {},
    viewModel: PlanViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val scrollState = rememberScrollState()

    LaunchedEffect(uiState.planApplied) {
        if (uiState.planApplied) onBackClick()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyCanvas)
            .verticalScroll(scrollState)
            // Batch 8b (G2): prototype .screen padding 6/18.
            .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 18.dp)
    ) {
        // Batch 8a: shared NudgyBackBar; callback unchanged.
        // Screen geometry is 8b.
        NudgyBackBar(
            title = stringResource(R.string.plan_title),
            onBack = onBackClick
        )
        // Intro line (prototype scr-plan): the date moved here from the
        // backbar; the body is the prototype copy, verbatim.
        // Batch 8b: margin 0 2px 14px (backbar supplies the 12
        // above; the 14 below is the existing spacer).
        Text(
            text = "${dayLabel(startOfTodayMillis())} · ${stringResource(R.string.plan_intro_body)}",
            style = MaterialTheme.typography.bodyMedium,
            color = NudgyMuted,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Spacer(modifier = Modifier.height(14.dp))
        if (uiState.isLoading) {
            NudgySkeletonRow()
        } else {
            // Carry banner (prototype .banner, cream): only when at least
            // one row is carried over — hide-when-empty, the app's rule.
            // The count is derived from the existing rows; no new state.
            val carryCount = (uiState.pickedRows + uiState.unpickedRows)
                .count { it.isCarryOver }
            if (carryCount > 0) {
                PlanCarryBanner(carryCount = carryCount)
                Spacer(modifier = Modifier.height(14.dp))
            }
            PlanTimeBudgetCard(totalMinutes = uiState.totalEstimatedMinutes)
            // Batch 8b (P1): prototype .sec-title 17/700,
            // margin 22px 2px 10px.
            Spacer(modifier = Modifier.height(22.dp))
            Text(
                text = stringResource(R.string.plan_draft_title),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = NudgyCharcoal,
                modifier = Modifier.padding(start = 2.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (uiState.pickedRows.isEmpty()) {
                // Batch 8b (P5): prototype empty draft is a white
                // .card (r22, pad 18), not bare text on canvas.
                Surface(
                    shape = NudgyTokens.cardRadius,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = NudgyTokens.cardElevation,
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        // Design fix 13 (P-2) — the prototype's empty-draft
                        // copy, verbatim, as a string resource.
                        text = stringResource(R.string.plan_draft_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyMuted,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            } else {
                // Batch 8b (P4): prototype .task margin-bottom 10.
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    uiState.pickedRows.forEachIndexed { index, row ->
                        PlanPickedRow(
                            row = row,
                            startMillis = uiState.startTimes[row.task.id],
                            canMoveUp = index > 0,
                            canMoveDown = index < uiState.pickedRows.size - 1,
                            onMoveUp = { viewModel.movePicked(row.task.id, -1) },
                            onMoveDown = { viewModel.movePicked(row.task.id, 1) },
                            onUnpick = { viewModel.togglePick(row.task.id) }
                        )
                    }
                }
            }
            if (uiState.unpickedRows.isNotEmpty()) {
                Spacer(modifier = Modifier.height(22.dp))
                Text(
                    text = stringResource(R.string.plan_not_planned),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = NudgyCharcoal,
                    modifier = Modifier.padding(start = 2.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    uiState.unpickedRows.forEach { row ->
                        PlanUnpickedRow(
                            row = row,
                            onPick = { viewModel.togglePick(row.task.id) }
                        )
                    }
                }
            }
            // Batch 8b (P6): spacer rule — 8 after the draft
            // list (prototype margin-top 8); when Not-planned
            // intervenes it is 22 after that list (sec rhythm),
            // since Start then closes the screen, not the draft.
            Spacer(
                modifier = Modifier.height(
                    if (uiState.unpickedRows.isEmpty()) 8.dp else 22.dp
                )
            )
            Button(
                onClick = { viewModel.startMyDay() },
                enabled = uiState.pickedRows.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.nudgy_teal),
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("plan_start_button")
            ) {
                Icon(
                    modifier = Modifier.size(18.dp),
                    imageVector = NudgyIcons.Play,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.plan_start),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.plan_start_note),
                style = MaterialTheme.typography.bodySmall,
                color = NudgyMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

/**
 * Carry banner (prototype .banner, cream): "{N} unfinished from
 * yesterday" + the sub-line. Static copy; only the count is live.
 */
@Composable
private fun PlanCarryBanner(carryCount: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = colorResource(R.color.nudgy_cream),
                shape = NudgyTokens.cardRadius
            )
            .padding(horizontal = 18.dp, vertical = 16.dp)
            .testTag("plan_carry_banner"),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = NudgyIcons.Refresh,
            contentDescription = null,
            tint = colorResource(R.color.nudgy_teal),
            // Batch 8b (P7): prototype banner icon margin-top 2.
            modifier = Modifier
                .padding(top = 2.dp)
                .size(22.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = stringResource(R.string.plan_carry_banner_title, carryCount),
                // Batch 8b (P7): prototype .banner b 15/700.
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = NudgyCharcoal
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.plan_carry_banner_sub),
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted
            )
        }
    }
}

/**
 * Time-budget card (prototype scr-plan): "Time budget" + the picked
 * total as "{Xh Ym} of 8h max" in one Text (so the semantics tree
 * holds the full line), a 9px fully-rounded teal bar on the
 * nudgy_track track (fraction = total / 480, capped at 1.0), and the
 * tiny note. This replaces the old plain "X of 8h planned" line.
 */
@Composable
private fun PlanTimeBudgetCard(totalMinutes: Int) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("plan_time_budget_card"),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.plan_time_budget_title),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = NudgyCharcoal
                )
                Text(
                    text = buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                fontWeight = FontWeight.Bold,
                                color = NudgyCharcoal
                            )
                        ) {
                            append(formatMinutesLocalized(totalMinutes))
                        }
                        append(stringResource(R.string.plan_time_budget_of_max))
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyMuted
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = (totalMinutes / 480f).coerceIn(0f, 1f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(9.dp)
                    .clip(RoundedCornerShape(50))
                    .testTag("plan_time_budget_bar"),
                color = colorResource(R.color.nudgy_teal),
                trackColor = colorResource(R.color.nudgy_track)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.plan_time_budget_note),
                style = MaterialTheme.typography.bodySmall,
                color = NudgyMuted
            )
        }
    }
}

/**
 * A picked row: priority dot + title + times + up/down reorder
 * controls + a "Remove" ghost button. Design fix 13 (P-1): the
 * prototype's row has a priority dot, a "Carried over" chip and a
 * "Remove" button — and no checkbox; the button calls the same
 * onUnpick the checkbox used to, so the behaviour is unchanged.
 * The up/down arrows stay (reorder is approved Sprint 1-2
 * behaviour; the static prototype mock has no reorder UI at all).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
// Internal so the Batch 8b specimen renders the real row.
internal fun PlanPickedRow(
    row: PlanRow,
    startMillis: Long?,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onUnpick: () -> Unit
) {
    val task = row.task
    // Batch 8b (P2): prototype .task — radius 18, padding 14,
    // align top, pdot margin-top 6, gap 12.
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("plan_row_" + task.title),
        shape = NudgyTokens.rowRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, NudgyCardBorder)
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(priorityDotColor(task.priority))
                    .testTag("plan_priority_dot")
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = NudgyCharcoal
                )
                // Batch 8b (P3): prototype .meta FlowRow — time,
                // estimate and chips inline (gap 6x10, margin-top
                // 5), wrapping instead of stacking. Each part is
                // its own node; the joined detail string is gone.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 5.dp)
                ) {
                    planRowMetaParts(task, startMillis).forEach { part ->
                        Text(
                            text = part,
                            fontSize = 12.5.sp,
                            color = NudgyMuted
                        )
                    }
                    if (row.isCarryOver) {
                        PlanCarriedOverChip()
                    }
                    // Sprint 6-3 — the sample chip (Plan is a
                    // picker, so the chip only: the one-tap
                    // delete lives on the task rows in
                    // Today/Tasks).
                    if (task.isSample) {
                        SampleChip()
                    }
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // Batch 8b (P2/D13): chevron targets 40 (was 48);
                // the column shrinks in place, ~118dp residual.
                IconButton(
                    onClick = onMoveUp,
                    enabled = canMoveUp,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        modifier = Modifier.size(22.dp),
                        imageVector = NudgyIcons.ChevronUp,
                        contentDescription = stringResource(R.string.plan_move_up, task.title),
                        tint = if (canMoveUp) {
                            NudgyCharcoal
                        } else {
                            NudgyMuted
                        }
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = canMoveDown,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        modifier = Modifier.size(22.dp),
                        imageVector = NudgyIcons.ChevronDown,
                        contentDescription = stringResource(R.string.plan_move_down, task.title),
                        tint = if (canMoveDown) {
                            NudgyCharcoal
                        } else {
                            NudgyMuted
                        }
                    )
                }
                // Design fix 13 (P-1) — the prototype's small ghost
                // "Remove" button (aria-label verbatim). Same onUnpick
                // the checkbox called — behaviour unchanged. The
                // description is read here (composable scope) because
                // the semantics block below is not one.
                val removeDescription =
                    stringResource(R.string.plan_remove_from_draft, task.title)
                // Batch 8b (P2): prototype .btn-ghost.btn-sm
                // exact — min-height 38, padding 7x14, 14/500.
                OutlinedButton(
                    onClick = onUnpick,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 38.dp)
                        .semantics {
                            contentDescription = removeDescription
                        },
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = NudgyCharcoal
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = stringResource(R.string.plan_remove),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

/** An unpicked candidate row: checkbox + priority dot + title + times. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanUnpickedRow(
    row: PlanRow,
    onPick: () -> Unit
) {
    val task = row.task
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onPick() }
            .testTag("plan_row_" + task.title),
        shape = NudgyTokens.rowRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, NudgyCardBorder)
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            // Batch 7 (D3): shared checkbox system. Always
            // unchecked — this is a pick affordance, not a done
            // state; tapping it (or the row) picks the task.
            // Semantics announce an unchecked checkbox named by
            // the task title.
            NudgyCheckbox(
                checked = false,
                onCheckedChange = { onPick() },
                contentDescription = task.title
            )
            // Design fix 13 (P-1) — the prototype's priority dot,
            // right before the title like TodayScreen's task rows.
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(priorityDotColor(task.priority))
                    .testTag("plan_priority_dot")
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = NudgyCharcoal
                )
                // Batch 8b (P3): same .meta FlowRow as picked
                // rows. Design fix 13 (P-1) — unpicked rows show
                // their due time (when they have one); picked
                // rows show the planned start instead.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 5.dp)
                ) {
                    planRowMetaParts(
                        task,
                        task.dueDateEpochMillis.takeIf {
                            it != 0L && it != startOfTodayMillis()
                        }
                    ).forEach { part ->
                        Text(
                            text = part,
                            fontSize = 12.5.sp,
                            color = NudgyMuted
                        )
                    }
                    if (row.isCarryOver) {
                        PlanCarriedOverChip()
                    }
                    // Sprint 6-3 — the sample chip (see
                    // PlanPickedRow).
                    if (task.isSample) {
                        SampleChip()
                    }
                }
            }
        }
    }
}

/**
 * Design fix 13 (P-1) — the prototype's two-part meta: time and
 * estimate as separate .meta spans (Batch 8b P3 FlowRow; the
 * prototype joins them visually with gap, not a "·" string).
 * The time is the planned start for picked rows, the due time
 * for unpicked rows (null when there is none); no "Starts"/"Due"
 * labels — the prototype shows just the time. No time at all:
 * just the estimate if there is one, else "No time set".
 */
@Composable
private fun planRowMetaParts(task: TaskEntity, timeMillis: Long?): List<String> {
    val estimateMinutes = task.estimatedMinutes
    val estimateText = estimateMinutes?.let { formatMinutesLocalized(it) }
        ?: stringResource(R.string.plan_no_estimate)
    return when {
        timeMillis != null -> listOf(timeLabel(timeMillis), estimateText)
        estimateMinutes != null -> listOf(formatMinutesLocalized(estimateMinutes))
        else -> listOf(stringResource(R.string.plan_no_time))
    }
}

/**
 * Design fix 13 (P-1) — the prototype's "Carried over" tagchip
 * (cream bg, #FBE3D3 border, ink text), the tagchip-family
 * pattern (Batch 7 SampleChip is the same family).
 */
@Composable
private fun PlanCarriedOverChip(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(colorResource(R.color.nudgy_cream))
            .border(
                BorderStroke(1.dp, colorResource(R.color.nudgy_cream_dark)),
                CircleShape
            )
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .testTag("plan_carried_chip")
    ) {
        Text(
            text = stringResource(R.string.plan_carried_over),
            // Batch 8b (P3): tagchip spec 11.5/500 (SampleChip).
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = NudgyCharcoal
        )
    }
}

/**
 * Design fix 13 (P-1) — the prototype's .pdot: high coral, medium
 * teal, low muted — the same mapping as TodayScreen's task rows
 * (high coral is allowed by the design law: priority dots only).
 */
