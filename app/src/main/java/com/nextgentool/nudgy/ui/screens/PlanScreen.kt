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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
 * estimate budget; the user picks and unpicks (seed order stands —
 * carry-over first, then due time; the chevron reorder tower was
 * dropped 2026-12-13, device finding item 5 / D3, so picked rows
 * match the prototype height), then "Start my day" stamps
 * plannedDate = today + plannedStartEpochMillis on the picked tasks
 * — they show in Today My Day. Doing Plan a second time shows the
 * previous picks.
 *
 * Sprint 7 — rebuilt to the prototype (scr-plan): backbar + intro
 * line (the date moved here from the backbar), cream carry banner
 * (live count, hidden when nothing is carried over), white
 * Time-budget card (total + 9px bar + note), "Draft — in order",
 * "Start my day" 52dp with a play icon + a tiny note below it.
 * Device finding item 5 (2026-12-13, D1-D8): the empty states are
 * split by kind with truthful copy — no candidates at all (honest
 * copy + a CTA to Today quick-add, budget/draft/Start chrome
 * trimmed) vs nothing picked (pick from the collapsed "Removed (n)"
 * section below, or start as-is; Start is enabled on empty and
 * stamps/records nothing then). One disclosed deviation stays: the
 * collapsed "Removed (n)" section below the draft — the prototype
 * shows no such section, but it is the pick/unpick mechanism;
 * removing it would break behaviour. Meta FlowRow wrap (vs the
 * prototype's nowrap scroll) is a recorded partial-approved
 * deviation (D6).
 */
@Composable
fun PlanScreen(
    onBackClick: () -> Unit = {},
    // D1: the no-candidates empty CTA — NavHost sets the quick-add
    // focus flag and pops to Today. Defaults to back for call sites
    // that do not wire it (tests render the screen standalone).
    onAddTaskClick: () -> Unit = onBackClick,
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
            // one PICKED row is carried over — hide-when-empty, the
            // app's rule, and the prototype's (it hides when no carry
            // row is in the draft; a removed carry row sits in the
            // collapsed section, not in today's draft). The count is
            // derived from the existing rows; no new state.
            val carryCount = uiState.pickedRows.count { it.isCarryOver }
            if (carryCount > 0) {
                PlanCarryBanner(carryCount = carryCount)
                Spacer(modifier = Modifier.height(14.dp))
            }
            // D7: no candidates at all — nothing to budget, draft or
            // start, so that chrome is trimmed; backbar + intro +
            // honest empty card + CTA only.
            val noCandidates = uiState.pickedRows.isEmpty() &&
                uiState.unpickedRows.isEmpty()
            if (noCandidates) {
                PlanNoCandidatesCard(onAddTaskClick = onAddTaskClick)
                Spacer(modifier = Modifier.height(24.dp))
            } else {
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
                        // Nothing picked, but candidates exist below
                        // (all removed, or the 8h seed left them
                        // unpicked) — copy covers both truthfully and
                        // Start below really is enabled (D2).
                        text = stringResource(R.string.plan_draft_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyMuted,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            } else {
                // Batch 8b (P4): prototype .task margin-bottom 10.
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    uiState.pickedRows.forEach { row ->
                        PlanPickedRow(
                            row = row,
                            startMillis = uiState.startTimes[row.task.id],
                            onUnpick = { viewModel.togglePick(row.task.id) }
                        )
                    }
                }
            }
            // D4: unpicked candidates collapse behind a "Removed (n)"
            // header (prototype-clean default; tap to expand and
            // re-pick). Collapsed state is screen-local.
            var removedExpanded by rememberSaveable { mutableStateOf(false) }
            if (uiState.unpickedRows.isNotEmpty()) {
                Spacer(modifier = Modifier.height(22.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) {
                            removedExpanded = !removedExpanded
                        }
                        .padding(start = 2.dp, top = 4.dp, bottom = 4.dp)
                        .testTag("plan_removed_header")
                ) {
                    Text(
                        text = stringResource(
                            R.string.plan_not_planned,
                            uiState.unpickedRows.size
                        ),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = NudgyCharcoal
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        modifier = Modifier.size(22.dp),
                        imageVector = if (removedExpanded) {
                            NudgyIcons.ChevronUp
                        } else {
                            NudgyIcons.ChevronDown
                        },
                        contentDescription = null,
                        tint = NudgyCharcoal
                    )
                }
                if (removedExpanded) {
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
            }
            // Batch 8b (P6): spacer rule — 8 after the draft list
            // (prototype margin-top 8) and after the collapsed
            // Removed header; 22 after the expanded Removed list
            // (sec rhythm), since Start then closes the screen.
            Spacer(
                modifier = Modifier.height(
                    if (uiState.unpickedRows.isNotEmpty() && removedExpanded) {
                        22.dp
                    } else {
                        8.dp
                    }
                )
            )
            // D2: Start is enabled on empty too (prototype) — tapping
            // it returns to Today and stamps/records nothing (the
            // ViewModel's empty path; ST-3 guard intact).
            Button(
                onClick = { viewModel.startMyDay() },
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
}

/**
 * D1/D7 — the no-candidates empty: honest copy (nothing was removed;
 * there is simply no task for today yet) plus the CTA to Today,
 * where quick-add creates a due-today task that becomes a candidate
 * on return. Same white card as the nothing-picked empty; the CTA is
 * the Start button's teal pill form.
 */
@Composable
private fun PlanNoCandidatesCard(onAddTaskClick: () -> Unit) {
    Surface(
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, NudgyCardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = stringResource(R.string.plan_no_candidates_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = onAddTaskClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.nudgy_teal),
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("plan_add_task_cta")
            ) {
                Text(
                    text = stringResource(R.string.plan_add_task_cta),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White
                )
            }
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
 * A picked row: priority dot + title + meta + a "Remove" ghost
 * button inline right, vertically centred (prototype .task).
 * Design fix 13 (P-1): no checkbox; the button calls the same
 * onUnpick the checkbox used to. D3 (2026-12-13): the chevron
 * reorder tower is dropped — seed order stands — so the row is
 * prototype height (~72dp) instead of ~146dp.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
// Internal so the Batch 8b specimen renders the real row.
internal fun PlanPickedRow(
    row: PlanRow,
    startMillis: Long?,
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
            // Design fix 13 (P-1) — the prototype's small ghost
            // "Remove" button (aria-label verbatim), inline right and
            // vertically centred. Same onUnpick the checkbox called.
            // The description is read here (composable scope) because
            // the semantics block below is not one.
            val removeDescription =
                stringResource(R.string.plan_remove_from_draft, task.title)
            // Batch 8b (P2): prototype .btn-ghost.btn-sm
            // exact — min-height 38, padding 7x14, 14/500.
            OutlinedButton(
                onClick = onUnpick,
                modifier = Modifier
                    .align(Alignment.CenterVertically)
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
 * for unpicked rows; no "Starts"/"Due" labels — the prototype
 * shows just the time. App data can lack a time (the prototype
 * mock cannot), so the time part falls back to "No time set"
 * and the estimate part to "No estimate" — always two parts,
 * the prototype shape.
 */
@Composable
private fun planRowMetaParts(task: TaskEntity, timeMillis: Long?): List<String> {
    val timeText = timeMillis?.let { timeLabel(it) }
        ?: stringResource(R.string.plan_no_time)
    val estimateText = task.estimatedMinutes?.let { formatMinutesLocalized(it) }
        ?: stringResource(R.string.plan_no_estimate)
    return listOf(timeText, estimateText)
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
