package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.domain.usecase.EisenhowerQuadrant
import com.nextgentool.nudgy.domain.usecase.groupMatrixItems
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.viewmodel.TaskListItem
import kotlin.math.roundToInt

private val MATRIX_GAP = 10.dp
private val MATRIX_QUAD_MIN_HEIGHT = 128.dp

/**
 * The quadrant under a pointer in ROOT coordinates, from the
 * quadrants' measured bounds. Pure — unit-tested without Compose.
 * Returns null when the pointer is outside every quadrant (a drop
 * there is a no-op). Quadrants never overlap, so the first match is
 * the only match.
 */
fun quadrantAtPoint(
    bounds: Map<EisenhowerQuadrant, Rect>,
    pointRoot: Offset
): EisenhowerQuadrant? =
    EisenhowerQuadrant.entries.firstOrNull { bounds[it]?.contains(pointRoot) == true }

/**
 * In-flight Matrix drag: the dragged id, the pointer position in ROOT
 * coordinates, and the quadrant under it (live-computed from the
 * measured quadrant bounds on every move).
 */
private data class MatrixDrag(
    val taskId: String,
    val pointerRoot: Offset,
    val targetQuadrant: EisenhowerQuadrant?
)

/**
 * Sprint 4-3 — Eisenhower Matrix (spec §6, Q10=(a)): the third view
 * inside Today, next to List / Board, over the SAME items.
 * Design Batch 5b — prototype geometry: content-height quads
 * (min-height 128, row-mates equal height) with divider qitem rows.
 *
 * The quadrants are derived ([quadrantOf]) — the matrix is a view, not
 * a second store. A row is moved with a long-press drag, the same
 * MANUAL drag as the Board (detectDragGesturesAfterLongPress with
 * offset tracking, NOT platform drag-and-drop: the platform session
 * exposes no drag position). There is no scrolling container inside
 * the matrix — a long quad makes the page tall and the host screen
 * scrolls — so there is no auto-scroll and no insertion index: the
 * drop target is simply which quadrant's measured bounds contain the
 * pointer. Dropping calls [onMoveTask]; dropping back on the row's
 * own quadrant, or outside every quadrant, is a no-op. A quadrant
 * move is a priority + due change (spec §6) — the List shows it from
 * the same TaskEntity. There is no checkbox (Design Batch 5b D3,
 * prototype): tap opens the task. The dragged row dims in place and a
 * floating preview follows the finger.
 */
@Composable
fun EisenhowerMatrix(
    items: List<TaskListItem>,
    onMoveTask: (TaskEntity, EisenhowerQuadrant) -> Unit,
    onTaskClick: (TaskEntity) -> Unit,
    modifier: Modifier = Modifier,
    // Test observability (S1-4c, same rationale as the Board): reports
    // the live drag pointer position (root px) at drag start and on
    // every move. Null in production — no behaviour change. The
    // floating preview is centered on exactly this value, so asserting
    // it asserts the preview position without reading semantics
    // mid-gesture (which hangs the test worker). Invoked synchronously
    // from the gesture callbacks, never via recomposition.
    onDragPositionChanged: ((Offset) -> Unit)? = null
) {
    val density = LocalDensity.current
    val gapPx = with(density) { MATRIX_GAP.toPx() }
    val previewYOffsetPx = with(density) { 28.dp.toPx() }

    val dragState = remember { mutableStateOf<MatrixDrag?>(null) }
    val drag = dragState.value
    var matrixCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var matrixSize by remember { mutableStateOf(IntSize.Zero) }
    // Every quadrant's live bounds in root coordinates, by quadrant —
    // written by each quadrant's onGloballyPositioned. The drag
    // resolves its target against these, never against an assumed
    // layout (the quadrants are half the screen width, which varies
    // by device, and their heights are content-driven).
    val quadrantBounds = remember { mutableStateMapOf<EisenhowerQuadrant, Rect>() }
    val grouped = remember(items) { groupMatrixItems(items) }

    // Fresh reads for the gesture callbacks (the pointerInput block is
    // keyed on the task id only, so it must not close over stale values).
    val onMoveTaskState = rememberUpdatedState(onMoveTask)

    val draggedTask = drag?.let { d -> items.firstOrNull { it.task.id == d.taskId }?.task }

    Box(
        modifier = modifier
            .testTag("eisenhower_matrix")
            .onSizeChanged { matrixSize = it }
    ) {
        // Prototype .matrix: 1fr/1fr grid, gap 10. Each row is as tall
        // as its tallest quad (IntrinsicSize.Min + fillMaxHeight on
        // the quads), so row-mates always share a height.
        Column(
            verticalArrangement = Arrangement.spacedBy(MATRIX_GAP),
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { matrixCoords = it }
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(MATRIX_GAP),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
            ) {
                MatrixQuadrant(
                    quadrant = EisenhowerQuadrant.Q1,
                    items = grouped.getValue(EisenhowerQuadrant.Q1),
                    dragState = dragState,
                    quadrantBounds = quadrantBounds,
                    onMoveTaskState = onMoveTaskState,
                    onDragPositionChanged = onDragPositionChanged,
                    onTaskClick = onTaskClick,
                    modifier = Modifier.weight(1f)
                )
                MatrixQuadrant(
                    quadrant = EisenhowerQuadrant.Q2,
                    items = grouped.getValue(EisenhowerQuadrant.Q2),
                    dragState = dragState,
                    quadrantBounds = quadrantBounds,
                    onMoveTaskState = onMoveTaskState,
                    onDragPositionChanged = onDragPositionChanged,
                    onTaskClick = onTaskClick,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(MATRIX_GAP),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
            ) {
                MatrixQuadrant(
                    quadrant = EisenhowerQuadrant.Q3,
                    items = grouped.getValue(EisenhowerQuadrant.Q3),
                    dragState = dragState,
                    quadrantBounds = quadrantBounds,
                    onMoveTaskState = onMoveTaskState,
                    onDragPositionChanged = onDragPositionChanged,
                    onTaskClick = onTaskClick,
                    modifier = Modifier.weight(1f)
                )
                MatrixQuadrant(
                    quadrant = EisenhowerQuadrant.Q4,
                    items = grouped.getValue(EisenhowerQuadrant.Q4),
                    dragState = dragState,
                    quadrantBounds = quadrantBounds,
                    onMoveTaskState = onMoveTaskState,
                    onDragPositionChanged = onDragPositionChanged,
                    onTaskClick = onTaskClick,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        // Floating preview under the finger while dragging.
        if (drag != null && draggedTask != null) {
            val origin = matrixCoords?.localToRoot(Offset.Zero) ?: Offset.Zero
            val previewWidthPx = (matrixSize.width - gapPx) / 2f
            Surface(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (drag.pointerRoot.x - origin.x - previewWidthPx / 2f).roundToInt(),
                            (drag.pointerRoot.y - origin.y - previewYOffsetPx).roundToInt()
                        )
                    }
                    .width(with(density) { previewWidthPx.toDp() })
                    .testTag("matrix_drag_preview"),
                shape = NudgyTokens.boardRadius,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = NudgyTokens.cardElevation,
                border = BorderStroke(1.dp, NudgyCardBorder)
            ) {
                Text(
                    text = draggedTask.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = NudgyCharcoal,
                    maxLines = 2,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun MatrixQuadrant(
    quadrant: EisenhowerQuadrant,
    items: List<TaskListItem>,
    dragState: MutableState<MatrixDrag?>,
    quadrantBounds: SnapshotStateMap<EisenhowerQuadrant, Rect>,
    onMoveTaskState: State<(TaskEntity, EisenhowerQuadrant) -> Unit>,
    onDragPositionChanged: ((Offset) -> Unit)?,
    onTaskClick: (TaskEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    // The quadrant under the pointer highlights while a row is dragged
    // over it — the same affordance the Board sections have.
    val hovered = dragState.value?.targetQuadrant == quadrant
    Surface(
        modifier = modifier
            .fillMaxHeight()
            .heightIn(min = MATRIX_QUAD_MIN_HEIGHT)
            .testTag("matrix_quadrant_${quadrant.name}")
            .onGloballyPositioned { quadrantBounds[quadrant] = it.boundsInRoot() },
        // Prototype .quad: white, radius 18, padding 13, min-height
        // 128. The 1dp border is the TH-4 flat substitute for the
        // prototype shadow.
        shape = NudgyTokens.rowRadius,
        color = if (hovered) {
            NudgyTealSoft
        } else {
            MaterialTheme.colorScheme.surface
        },
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, NudgyCardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(13.dp)
        ) {
            // Design fix 8 — prototype h4: 12.5sp Bold, .02em tracking,
            // margin-bottom 8, no caption, no count.
            Text(
                text = stringResource(quadrant.labelRes),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.02.em,
                color = NudgyCharcoal,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (items.isEmpty()) {
                Text(
                    text = stringResource(R.string.common_no_tasks_here),
                    fontSize = 13.sp,
                    color = NudgyMuted,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            } else {
                items.forEachIndexed { index, item ->
                    // Prototype .qitem: border-top 1px line, the first
                    // row has none.
                    if (index > 0) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = NudgyCardBorder
                        )
                    }
                    MatrixTaskRow(
                        item = item,
                        quadrant = quadrant,
                        dragState = dragState,
                        quadrantBounds = quadrantBounds,
                        onMoveTaskState = onMoveTaskState,
                        onDragPositionChanged = onDragPositionChanged,
                        isDragging = dragState.value?.taskId == item.task.id,
                        onClick = { onTaskClick(item.task) }
                    )
                }
            }
            // The NEITHER quad's prototype line, always shown as the
            // final divider row (.tiny 12): a description of the quad,
            // items or no items.
            if (quadrant == EisenhowerQuadrant.Q4) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = NudgyCardBorder
                )
                Text(
                    text = stringResource(R.string.matrix_neither_note),
                    fontSize = 12.sp,
                    color = NudgyMuted,
                    modifier = Modifier
                        .padding(vertical = 6.dp)
                        .testTag("matrix_neither_note")
                )
            }
        }
    }
}

@Composable
private fun MatrixTaskRow(
    item: TaskListItem,
    quadrant: EisenhowerQuadrant,
    dragState: MutableState<MatrixDrag?>,
    quadrantBounds: SnapshotStateMap<EisenhowerQuadrant, Rect>,
    onMoveTaskState: State<(TaskEntity, EisenhowerQuadrant) -> Unit>,
    onDragPositionChanged: ((Offset) -> Unit)?,
    isDragging: Boolean,
    onClick: () -> Unit
) {
    val task = item.task
    // Keep the row's LayoutCoordinates, not a cached Offset. The drag
    // evaluates localToRoot fresh on start and on every move, so the
    // pointer position follows the host page's current scroll (the
    // Board's S1-4c lesson).
    var rowCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // Prototype .qitem: 13px, padding 6/0, gap 7 — 9px priority dot +
    // title only. Tap opens the task; long-press drags it. The
    // testTag and the clickable's OnClick semantics live on this row
    // node itself (MatrixScreenTest pins both).
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (isDragging) 0.35f else 1f }
            .onGloballyPositioned { rowCoords = it }
            .pointerInput(task.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { offsetInRow ->
                        // Pointer in ROOT coordinates, evaluated fresh
                        // from the live coordinates. The row and the
                        // quadrants share the same root, and
                        // localToRoot already carries the host page's
                        // scroll — so no scroll correction is needed.
                        val startRoot = rowCoords?.localToRoot(offsetInRow)
                            ?: offsetInRow
                        dragState.value = MatrixDrag(
                            task.id,
                            startRoot,
                            quadrantAtPoint(quadrantBounds, startRoot)
                        )
                        onDragPositionChanged?.invoke(startRoot)
                    },
                    // Required by the detector (no default in 1.7).
                    onDrag = { change, dragAmount ->
                        val current = dragState.value
                        if (current != null && current.taskId == task.id) {
                            // Absolute pointer, recomputed from the live
                            // coordinates — not accumulated deltas (the
                            // Board rewrite's rule; immune to the page
                            // scrolling under the finger).
                            val pointer = rowCoords?.localToRoot(change.position)
                                ?: (current.pointerRoot + dragAmount)
                            val next = current.copy(
                                pointerRoot = pointer,
                                targetQuadrant = quadrantAtPoint(quadrantBounds, pointer)
                            )
                            dragState.value = next
                            onDragPositionChanged?.invoke(next.pointerRoot)
                        }
                    },
                    onDragEnd = {
                        val info = dragState.value
                        dragState.value = null
                        if (info != null && info.taskId == task.id) {
                            // Recompute the target from the FINAL
                            // pointer and the LIVE bounds — the page may
                            // have scrolled under a dwelling pointer
                            // since the last move.
                            val target = quadrantAtPoint(quadrantBounds, info.pointerRoot)
                            if (target != null && target != quadrant) {
                                onMoveTaskState.value(task, target)
                            }
                        }
                    },
                    onDragCancel = {
                        if (dragState.value?.taskId == task.id) dragState.value = null
                    }
                )
            }
            .clickable { onClick() }
            .padding(vertical = 6.dp)
            .testTag("matrix_card_${task.id}")
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(priorityDotColor(task.priority))
        )
        Text(
            text = task.title,
            fontSize = 13.sp,
            color = NudgyCharcoal,
            modifier = Modifier.weight(1f)
        )
    }
}

