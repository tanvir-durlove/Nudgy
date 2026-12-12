package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.domain.usecase.EisenhowerQuadrant
import com.nextgentool.nudgy.ui.components.EisenhowerMatrix
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.viewmodel.TaskListItem
import com.nextgentool.nudgy.ui.viewmodel.TasksViewModel
import com.nextgentool.nudgy.ui.components.NudgyIcons
import androidx.compose.foundation.layout.size

/**
 * Sprint 7 — Priority matrix screen (spec §4, prototype scr-matrix).
 *
 * The EisenhowerMatrix COMPONENT already existed (Sprint 4-3) but was
 * ORPHANED since Sprint 7 Q3(a) removed the List/Board/Matrix switcher
 * from Today — TodayScreen's KDoc said "Matrix gets its own screen
 * later in the sprint". This screen is that host: backbar + the
 * prototype-verbatim intro + the existing component full-width.
 * Design fix 8 changed the quad headers (prototype labels, no
 * caption or count) and the quadrant enum's labels — design-only;
 * the drag/move behaviour and the ViewModel are untouched.
 *
 * Item scope — ALL tasks (TasksViewModel.uiState.items, default empty
 * filter), NOT My Day only. The My Day scope was an artifact of the
 * matrix living inside Today as a view mode; as a standalone screen
 * the prototype's "the same tasks" is the user's task list, and the
 * Eisenhower triage — including the NEITHER quad's drop-or-delegate
 * purpose — only works over the full list. One ViewModel hosts it
 * all: items + moveTaskToQuadrant + selectTask (the detail sheet
 * lives on the Tasks screen, see below). Design Batch 5b removed the
 * card checkbox (D3), so toggleTask is no longer wired here — the
 * ViewModel toggle stays for the other surfaces.
 *
 * Tap-to-open — the NavHost wires onTaskClick to the established
 * task deep-link (the same searchOpenTaskId pattern Search 2e and
 * the widget 3d use): the tap navigates to Tasks, which opens that
 * task's detail sheet on entry. In Today the tap was a no-op because
 * "the detail sheet lives on the Tasks screen" — that reasoning
 * still holds, so the sheet is NOT duplicated here.
 *
 * Disclosed deviations from the prototype:
 * - The screen scrolls (Focus pattern): backbar + intro + the
 *   content-height matrix can exceed short viewports when a quad is
 *   long. The matrix drag is long-press based and resolves targets
 *   from localToRoot / boundsInRoot, which already carry scroll
 *   offsets — the drag math is scroll-aware.
 *
 * The wrapper owns the ViewModel; [MatrixScreenContent] is pure
 * state + callbacks so the screen test renders it without Hilt or
 * Room (Focus pattern).
 */
@Composable
fun MatrixScreen(
    onBackClick: () -> Unit = {},
    viewModel: TasksViewModel = hiltViewModel(),
    onTaskClick: (TaskEntity) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    MatrixScreenContent(
        items = uiState.items,
        onBackClick = onBackClick,
        onMoveTask = { task, quadrant -> viewModel.moveTaskToQuadrant(task, quadrant) },
        onTaskClick = onTaskClick
    )
}

@Composable
fun MatrixScreenContent(
    items: List<TaskListItem>,
    onBackClick: () -> Unit,
    onMoveTask: (TaskEntity, EisenhowerQuadrant) -> Unit,
    onTaskClick: (TaskEntity) -> Unit
) {
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyCanvas)
            .verticalScroll(scrollState)
            .padding(NudgyTokens.screenPadding)
    ) {
        // Backbar (prototype .backbar, margin 2/0/12/-8): the -8
        // offset puts the 40dp back button at x=10 against the 18dp
        // screen padding — the Groups/Privacy pattern, applied
        // locally (the shared back-bar component is Batch 8).
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .offset(x = (-8).dp)
                .padding(top = 2.dp, bottom = 12.dp)
                .testTag("matrix_backbar")
        ) {
            IconButton(
                onClick = onBackClick,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    modifier = Modifier.size(22.dp),
                    imageVector = NudgyIcons.ChevronLeft,
                    contentDescription = stringResource(R.string.common_back),
                    tint = NudgyCharcoal
                )
            }
            Text(
                text = stringResource(R.string.matrix_title),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 21.sp, fontWeight = FontWeight.ExtraBold
                ),
                color = NudgyCharcoal
            )
        }
        // Prototype intro (.small, margin 0/2/14): 13/19.5 sub.
        Text(
            text = stringResource(R.string.matrix_intro),
            fontSize = 13.sp,
            lineHeight = 19.5.sp,
            color = NudgyMuted,
            modifier = Modifier
                .padding(horizontal = 2.dp)
                .padding(bottom = 14.dp)
        )
        EisenhowerMatrix(
            items = items,
            onMoveTask = onMoveTask,
            onTaskClick = onTaskClick,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
