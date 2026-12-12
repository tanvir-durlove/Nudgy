package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyCream
import com.nextgentool.nudgy.ui.theme.NudgyCreamBorder
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.theme.NudgyTrack
import com.nextgentool.nudgy.ui.viewmodel.TaskListItem
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

/** List vs Board view for the Tasks screen, plus the Matrix view that lives in Today's My Day section only (Sprint 4-3, spec §6/Q10). */
enum class TaskViewMode { LIST, BOARD, MATRIX }

/**
 * Groups filtered list items by Board section. Pure — unit-tested
 * without Compose. The Board shows the SAME filtered items as the List
 * (Feature 2 filters apply in Board too, spec Feature 5).
 *
 * [sortByBoardOrder]: true (default) sorts each section by boardOrder
 * (S1-4g — the Tasks Board's manual order). False keeps the input order
 * (the My Day Board — plannedStart order, the day's plan, not the
 * manual order). sortedWith is stable, so ties (rows that never got a
 * distinct boardOrder, or tests that never set one) keep input order.
 */
fun groupBoardItems(
    items: List<TaskListItem>,
    sortByBoardOrder: Boolean = true
): Map<TaskStatus, List<TaskListItem>> =
    TaskStatus.entries.associateWith { status ->
        val column = items.filter { it.task.status == status }
        if (sortByBoardOrder) column.sortedWith(compareBy { it.task.boardOrder }) else column
    }

/**
 * The drop index among a section's OTHER cards, from MEASURED positions.
 * Pure — unit-tested without Compose.
 *
 * [cardCenterViewportYs] are the other cards' vertical centres in root
 * px; [pointerViewportY] is the pointer in the same space. The index
 * is the count of centres above the pointer: above the first centre
 * → 0, between two centres → between them, below the last centre →
 * size (append). Card heights are never assumed — the centres come
 * from LayoutCoordinates (see TaskBoard).
 */
fun boardDropIndex(cardCenterViewportYs: List<Float>, pointerViewportY: Float): Int =
    cardCenterViewportYs.count { it < pointerViewportY }

/** The result of resolving a Board drop to a position: the dragged task, the target section, and the drop index among that section's OTHER cards. */
data class BoardDropTarget(
    val task: TaskEntity,
    val status: TaskStatus,
    val index: Int
)

/**
 * Resolves a Board drop against the FULL task list, to a POSITION.
 * Pure — unit-tested without Compose.
 *
 * [allItems] is the Board's items in DISPLAY order (the order the user
 * sees — boardOrder for the Tasks Board, plannedStart for My Day);
 * [targetIndex] counts the target section's OTHER cards (dragged card
 * excluded — the UI counts other cards only, see [boardDropIndex]).
 *
 * Returns null for an unknown id, and for a same-section drop at the
 * card's own position (a no-op — no write). Otherwise the index is
 * clamped into the target section: below the last other card appends.
 * Cross-section drops keep the existing setTaskStatus side effects
 * (Done → complete + reminder cancel + recurrence) in the repository.
 */
fun resolveBoardDropPosition(
    allItems: List<TaskListItem>,
    draggedId: String?,
    targetStatus: TaskStatus,
    targetIndex: Int
): BoardDropTarget? {
    if (draggedId == null) return null
    val task = allItems.firstOrNull { it.task.id == draggedId }?.task ?: return null
    val targetColumn = allItems.filter { it.task.status == targetStatus }
    if (task.status == targetStatus) {
        val others = targetColumn.filter { it.task.id != draggedId }
        val currentIndex = targetColumn.indexOfFirst { it.task.id == draggedId }
        if (targetIndex == currentIndex) return null
        return BoardDropTarget(task, targetStatus, targetIndex.coerceIn(0, others.size))
    }
    return BoardDropTarget(task, targetStatus, targetIndex.coerceIn(0, targetColumn.size))
}

/**
 * Resolves a Board drop against the FULL task list. Pure — unit-tested
 * without Compose.
 *
 * Returns the dragged task when it exists and its status differs from
 * the target section, otherwise null (unknown id, or a drop back on
 * the source section — both are no-ops).
 *
 * This is the S1-4b fix for the drop that could never land: the S1-4
 * target looked the dragged id up in the TARGET column's OWN items
 * (`items.firstOrNull { it.task.id == id }`), and a card dragged from
 * another column is never in that list — so every cross-column drop
 * was rejected, and on its own column the status check no-op'd. The
 * drop must resolve against all items, not the target column's.
 */
fun resolveBoardDrop(
    allItems: List<TaskListItem>,
    draggedId: String?,
    targetStatus: TaskStatus
): TaskEntity? {
    if (draggedId == null) return null
    val task = allItems.firstOrNull { it.task.id == draggedId }?.task ?: return null
    if (task.status == targetStatus) return null
    return task
}

/**
 * The section under a pointer in ROOT coordinates, from the sections'
 * measured bounds (Design Batch 5b — the stacked Board's Y-band
 * target, the Matrix `quadrantAtPoint` precedent). Pure — unit-tested
 * without Compose.
 *
 * Bands run from each section's top to the next section's top, so the
 * 16dp gap between sections belongs to the section above it and there
 * is no dead zone mid-drag. A pointer above the first section (over
 * the intro, or dragged up into the seg) clamps to the first section;
 * below the last section it clamps to Done — dropping under the board
 * appends to Done. Returns null only when no section has been laid
 * out yet.
 */
fun boardSectionAt(
    bounds: Map<TaskStatus, Rect>,
    pointRoot: Offset
): TaskStatus? {
    if (bounds.isEmpty()) return null
    val ordered = TaskStatus.entries
        .filter { bounds.containsKey(it) }
        .sortedBy { bounds.getValue(it).top }
    return ordered.lastOrNull { bounds.getValue(it).top <= pointRoot.y }
        ?: ordered.first()
}

/** Page auto-scroll edge zone / step (the Calendar drag precedent: edge 56, step 24). */
internal val BOARD_PAGE_SCROLL_EDGE = 56.dp
internal val BOARD_PAGE_SCROLL_STEP = 24.dp

/**
 * One page auto-scroll step for a Board drag (Design Batch 5b): given
 * the pointer in ROOT coordinates and the host list's viewport bounds
 * in root coordinates, the raw scroll delta for this tick — one step
 * down in the bottom edge zone, one step up in the top zone, zero
 * elsewhere (or when the host has not measured its viewport yet).
 * Pure — unit-tested without Compose; the host applies the delta via
 * LazyListState.dispatchRawDelta (see [boardDragAutoScrollHandler]).
 */
internal fun boardPageAutoScrollDelta(
    pointerRootY: Float,
    viewportBounds: Rect?,
    edgePx: Float,
    stepPx: Float
): Float {
    val bounds = viewportBounds ?: return 0f
    val yInViewport = pointerRootY - bounds.top
    return when {
        yInViewport > bounds.height - edgePx -> stepPx
        yInViewport < edgePx -> -stepPx
        else -> 0f
    }
}

/**
 * The host seam for Board page auto-scroll: TasksScreen owns the
 * LazyColumn, so it owns the scroll — the Board only reports the
 * pointer's root y (on every move, throttled, and on every dwell-loop
 * tick) and this handler turns it into one stepped raw delta.
 * Synchronous on purpose (the S1-4d lesson): dispatchRawDelta applies
 * immediately, clamped by the list, with no coroutine — so the moving
 * phase never depends on the delay loop alone, and a test can drive
 * the exact handler the screen uses against its own LazyColumn.
 */
internal fun boardDragAutoScrollHandler(
    listState: LazyListState,
    viewportBounds: () -> Rect?,
    edgePx: Float,
    stepPx: Float
): (Float) -> Unit = { pointerRootY ->
    val delta = boardPageAutoScrollDelta(pointerRootY, viewportBounds(), edgePx, stepPx)
    if (delta != 0f) listState.dispatchRawDelta(delta)
}

/**
 * In-flight Board drag: the dragged id, the pointer position in ROOT
 * coordinates, and the drop target live-computed from it (target
 * section + index among the target section's OTHER cards, updated on
 * every move and on every auto-scroll tick, so the insertion
 * indicator and the drop always agree with the finger).
 */
private data class BoardDrag(
    val taskId: String,
    val pointerRoot: Offset,
    val targetStatus: TaskStatus,
    val targetIndex: Int
)

/**
 * Sprint 1-4b — Kanban board (Feature 5, spec §6), drag fixed;
 * Design Batch 5b — stacked full-width sections (prototype .boardcol)
 * with the drag rewritten for Y-band targets.
 *
 * Three sections (To do / In progress / Done) over the SAME `status`
 * column as the List, stacked vertically on the page background — no
 * column card. A card is dragged with a long-press — a MANUAL drag
 * (detectDragGesturesAfterLongPress with offset tracking), NOT
 * platform drag-and-drop: the platform session exposes no drag
 * position, so it can neither auto-scroll nor be driven in a test,
 * and the S1-4 platform drop never landed (see [resolveBoardDrop]).
 *
 * The pointer is tracked in ROOT coordinates, recomputed absolutely
 * on every move from the card's live LayoutCoordinates
 * (localToRoot(change.position)) — never accumulated from deltas and
 * never a cached Offset (the S1-4c lesson: cached positions go stale
 * the moment anything scrolls). The target section is the Y-band
 * containing the pointer ([boardSectionAt] over measured section
 * bounds, the Matrix precedent); the drop index counts measured card
 * centres ([boardDropIndex]). The sections live inside the host's
 * LazyColumn (one item), so dragging To do → Done below the fold
 * needs the PAGE to scroll: the Board reports the pointer's root y
 * through [onDragAutoScroll] on movement (throttled to 32ms, the
 * S1-4d scroll-on-move) and from a 32ms dwell loop, and the host
 * scrolls its list one step per tick near the viewport edges
 * ([boardDragAutoScrollHandler]).
 *
 * Dropping calls [onMoveTask] — the same chain as before the rewrite,
 * so a drop into Done still completes via the repository's single
 * write path and still emits for the interstitial trigger. There is
 * no checkbox on a card (Design Batch 5b D3, prototype): completion
 * on the Board is drag-to-Done only; tap opens the task. The dragged
 * card dims in place (alpha 0.35) and a full-width floating preview
 * follows the finger.
 */
@Composable
fun TaskBoard(
    items: List<TaskListItem>,
    onMoveTask: (TaskEntity, TaskStatus, Int, List<TaskEntity>) -> Unit,
    onTaskClick: (TaskEntity) -> Unit,
    // Sprint 6-3 — the sample row's one-tap delete (spec §6): null
    // in older call sites (no delete button renders); the list rows
    // are the primary delete surface, the board card carries it too
    // (safe: the drag starts on long-press, the button takes taps).
    onDeleteSample: ((TaskEntity) -> Unit)? = null,
    modifier: Modifier = Modifier,
    // Test observability (S1-4c): reports the live drag pointer
    // position (root px) at drag start and on every move. Null in
    // production — no behaviour change. The floating preview follows
    // exactly this value, so asserting it asserts the preview position
    // without reading semantics mid-gesture (which hangs the test
    // worker). Invoked synchronously from the gesture callbacks, never
    // via recomposition.
    onDragPositionChanged: ((Offset) -> Unit)? = null,
    // Design Batch 5b — page auto-scroll seam: reports the pointer's
    // root y while a drag dwells/moves near the host viewport's edge;
    // the host scrolls its list (see boardDragAutoScrollHandler).
    // Null = no page scroll (a board that fits on screen).
    onDragAutoScroll: ((Float) -> Unit)? = null,
    // Design Batch 5b — drag-active seam: the host disables its own
    // list scrolling while a card drag is in flight, so the page
    // scroll gesture cannot fight (or steal) the card drag; page
    // movement during the drag is the auto-scroll seam's job alone.
    // True on drag start, false on end/cancel.
    onDragActiveChanged: ((Boolean) -> Unit)? = null,
    // S1-4g — the Board's display order. True (default): sections sort
    // by boardOrder (Tasks Board). False: the input order is kept (My
    // Day Board — plannedStart order, the day's plan, not the manual
    // order). The drop index is always counted in display order.
    sortByBoardOrder: Boolean = true
) {
    val density = LocalDensity.current
    val previewYOffsetPx = with(density) { 28.dp.toPx() }

    val dragState = remember { mutableStateOf<BoardDrag?>(null) }
    val drag = dragState.value
    // The board's LayoutCoordinates, evaluated at drag time — never a
    // cached Offset (S1-4c). Used to place the floating preview.
    var boardCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var boardSize by remember { mutableStateOf(IntSize.Zero) }
    // Every section's live bounds in root coordinates, by status —
    // written by each section's onGloballyPositioned. The drag
    // resolves its target against these, never against an assumed
    // layout (section heights are content-driven).
    val sectionBounds = remember { mutableStateMapOf<TaskStatus, Rect>() }
    // S1-4g: every card's live LayoutCoordinates, by id — the drop
    // index is computed from MEASURED card centres (never an assumed
    // card height). Written by each card's onGloballyPositioned,
    // removed on dispose, so a dropped card's stale position can never
    // be counted.
    val cardCoordsById = remember { mutableStateMapOf<String, LayoutCoordinates>() }
    val grouped = remember(items, sortByBoardOrder) {
        groupBoardItems(items, sortByBoardOrder)
    }

    // Fresh reads for the gesture callbacks (the pointerInput block is
    // keyed on the task id only, so it must not close over stale values).
    val onMoveTaskState = rememberUpdatedState(onMoveTask)
    val groupedState = rememberUpdatedState(grouped)
    val onDragAutoScrollState = rememberUpdatedState(onDragAutoScroll)
    val onDragActiveChangedState = rememberUpdatedState(onDragActiveChanged)

    // The drop target (section + index among OTHER cards) for a pointer
    // in root coordinates. Section from the Y-band over measured
    // section bounds; index from the target section's MEASURED card
    // centres in the same root space — the dragged card excluded. A
    // card with no coordinates yet (not laid out) is skipped, never
    // guessed.
    val computeDropTarget: (String, Offset) -> Pair<TaskStatus, Int> =
        { draggedId, pointerRoot ->
            val target = boardSectionAt(sectionBounds, pointerRoot) ?: TaskStatus.TODO
            val centers = grouped[target].orEmpty()
                .filter { it.task.id != draggedId }
                .mapNotNull { item ->
                    val coords = cardCoordsById[item.task.id] ?: return@mapNotNull null
                    coords.localToRoot(
                        Offset(coords.size.width / 2f, coords.size.height / 2f)
                    ).y
                }
            target to boardDropIndex(centers, pointerRoot.y)
        }
    val computeDropTargetState = rememberUpdatedState(computeDropTarget)

    // Scroll-on-move (S1-4d): the delay loop is the only scroll
    // mechanism that fires while the pointer dwells, but it cannot be
    // driven in a test and it is the single point of failure for the
    // moving phase. So the drag also scrolls synchronously on
    // movement: each move event whose pointer sits in an edge zone
    // scrolls one step, throttled to the loop's 32ms cadence by event
    // time (change.uptimeMillis). The host's handler is synchronous
    // (dispatchRawDelta) so this runs inside onDrag with no coroutine;
    // the loop stays for dwelling.
    // Throttle state is a nullable Long, NOT Long.MIN_VALUE: the
    // first subtraction (eventTime - MIN_VALUE) overflows to a
    // negative number for any non-negative uptime, so a MIN_VALUE
    // sentinel would never fire at all (caught by tests h/l in
    // S1-4d round 4 — scroll-on-move never ran). null means "no move
    // scrolled yet", so the first move always fires.
    val lastMoveScrollUptime = remember { mutableStateOf<Long?>(null) }
    val requestMoveScroll: (Float, Long) -> Unit = { pointerRootY, eventTimeMillis ->
        val last = lastMoveScrollUptime.value
        if (last == null || eventTimeMillis - last >= 32) {
            lastMoveScrollUptime.value = eventTimeMillis
            onDragAutoScrollState.value?.invoke(pointerRootY)
        }
    }
    val requestMoveScrollState = rememberUpdatedState(requestMoveScroll)

    // Auto-scroll while dragging. A drag session scrolls nothing by
    // itself, and the pointer can sit still at an edge waiting for the
    // page to come to it — so this is a loop, not only a per-move
    // scroll: it ticks while a drag is in flight and scrolls whenever
    // the pointer dwells near an edge. (S1-4d: the same tick is also
    // called synchronously from onDrag — requestMoveScroll — so the
    // moving phase no longer depends on this loop alone; the loop
    // remains for dwelling.) The target is recomputed BEFORE the
    // scroll tick each iteration, so it reads bounds laid out after
    // the previous tick — the insertion indicator (and the eventual
    // drop, which recomputes at release) stays live under a dwelling
    // finger as sections move beneath it.
    LaunchedEffect(drag?.taskId) {
        if (drag == null) return@LaunchedEffect
        while (true) {
            val current = dragState.value ?: break
            val (targetStatus, targetIndex) = computeDropTargetState.value(
                current.taskId, current.pointerRoot
            )
            if (targetStatus != current.targetStatus || targetIndex != current.targetIndex) {
                dragState.value = current.copy(
                    targetStatus = targetStatus,
                    targetIndex = targetIndex
                )
            }
            onDragAutoScrollState.value?.invoke(current.pointerRoot.y)
            delay(32)
        }
    }

    val draggedTask = drag?.let { d -> items.firstOrNull { it.task.id == d.taskId }?.task }

    Box(
        modifier = modifier
            .testTag("task_board")
            .onSizeChanged { boardSize = it }
            .onGloballyPositioned { boardCoords = it }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Prototype in-board intro (.small, margin 0/2/12). The seg
            // hint above the board is its own string (D11).
            Text(
                text = stringResource(R.string.tasks_view_hint_board),
                fontSize = 13.sp,
                lineHeight = 19.5.sp,
                color = NudgyMuted,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp)
                    .padding(bottom = 12.dp)
            )
            TaskStatus.entries.forEach { status ->
                BoardSection(
                    status = status,
                    items = grouped[status].orEmpty(),
                    dragState = dragState,
                    // The target section gets a teal-soft wash behind
                    // it while dragging (brief §3 recommendation), on
                    // top of the insertion indicator inside it.
                    hovered = drag?.targetStatus == status,
                    onSectionBounds = { sectionBounds[status] = it },
                    onMoveTaskState = onMoveTaskState,
                    onDragPositionChanged = onDragPositionChanged,
                    onDragActiveChangedState = onDragActiveChangedState,
                    requestMoveScrollState = requestMoveScrollState,
                    // The live insertion indicator lives only in the
                    // section under the pointer, at the computed index.
                    insertionIndex = if (drag?.targetStatus == status) {
                        drag.targetIndex
                    } else {
                        null
                    },
                    groupedState = groupedState,
                    computeDropTargetState = computeDropTargetState,
                    cardCoordsById = cardCoordsById,
                    onTaskClick = onTaskClick,
                    // Sprint 6-3 — the sample row's one-tap delete.
                    onDeleteSample = onDeleteSample
                )
            }
        }
        // Floating preview under the finger while dragging: full
        // section width (the sections have no horizontal padding, so
        // preview width = section width), pinned to the board's left
        // edge, following the pointer's y.
        if (drag != null && draggedTask != null) {
            val boardTop = boardCoords?.localToRoot(Offset.Zero)?.y ?: 0f
            Surface(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            0,
                            (drag.pointerRoot.y - boardTop - previewYOffsetPx).roundToInt()
                        )
                    }
                    .width(with(density) { boardSize.width.toDp() })
                    .testTag("board_drag_preview"),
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
private fun BoardSection(
    status: TaskStatus,
    items: List<TaskListItem>,
    dragState: MutableState<BoardDrag?>,
    hovered: Boolean,
    onSectionBounds: (Rect) -> Unit,
    onMoveTaskState: State<(TaskEntity, TaskStatus, Int, List<TaskEntity>) -> Unit>,
    onDragPositionChanged: ((Offset) -> Unit)?,
    onDragActiveChangedState: State<((Boolean) -> Unit)?>,
    requestMoveScrollState: State<(Float, Long) -> Unit>,
    // The live drop position in THIS section (null = not the section
    // under the pointer) — the insertion indicator renders here.
    insertionIndex: Int?,
    groupedState: State<Map<TaskStatus, List<TaskListItem>>>,
    computeDropTargetState: State<(String, Offset) -> Pair<TaskStatus, Int>>,
    cardCoordsById: SnapshotStateMap<String, LayoutCoordinates>,
    onTaskClick: (TaskEntity) -> Unit,
    // Sprint 6-3 — plumbed from TaskBoard: the sample row's one-tap
    // delete (null = no delete button renders).
    onDeleteSample: ((TaskEntity) -> Unit)? = null
) {
    // Prototype .boardcol: margin-bottom 16, header + cards directly
    // on the page background — no column card. The hover wash is drawn
    // behind the content box, expanded past it, so it never shifts
    // layout when it appears.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (hovered) {
                        val expandX = 8.dp.toPx()
                        val expandY = 6.dp.toPx()
                        drawRoundRect(
                            color = NudgyTealSoft,
                            topLeft = Offset(-expandX, -expandY),
                            size = Size(size.width + 2 * expandX, size.height + 2 * expandY),
                            cornerRadius = CornerRadius(16.dp.toPx())
                        )
                    }
                }
                .testTag("board_column_${status.name}")
                .onGloballyPositioned { onSectionBounds(it.boundsInRoot()) }
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Prototype h4: 14/700, gap 8, margin-bottom 8; 9px dot
                // (To do teal, In progress teal, Done muted) + count
                // pill #E7ECEA radius 999, 12px, padding 1/8.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(
                                when (status) {
                                    TaskStatus.TODO -> NudgyPrimary
                                    TaskStatus.IN_PROGRESS -> NudgyPrimary
                                    TaskStatus.DONE -> NudgyDim
                                }
                            )
                    )
                    Text(
                        text = stringResource(
                            when (status) {
                                TaskStatus.TODO -> R.string.task_detail_status_todo
                                TaskStatus.IN_PROGRESS -> R.string.task_detail_status_in_progress
                                TaskStatus.DONE -> R.string.task_detail_status_done
                            }
                        ),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = NudgyCharcoal
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(NudgyTrack)
                            .padding(horizontal = 8.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "${items.size}",
                            fontSize = 12.sp,
                            color = NudgyMuted
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // Live insertion indicator: a teal pill at the
                    // computed drop index, updated on every move. The
                    // index counts the section's OTHER cards, so the
                    // indicator is placed by counting non-dragged cards
                    // as they render — placing it by raw list position
                    // would sit one slot too high whenever the dragged
                    // card is above the drop point in its own section.
                    // In an empty section the pill sits above the empty
                    // text (index 0).
                    if (items.isEmpty()) {
                        if (insertionIndex == 0) BoardInsertionIndicator()
                        Text(
                            text = stringResource(R.string.common_no_tasks_here),
                            fontSize = 13.sp,
                            color = NudgyMuted,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        var othersSeen = 0
                        for (item in items) {
                            val isDragged = dragState.value?.taskId == item.task.id
                            if (!isDragged && insertionIndex == othersSeen) {
                                BoardInsertionIndicator()
                            }
                            BoardTaskCard(
                                item = item,
                                dragState = dragState,
                                onMoveTaskState = onMoveTaskState,
                                onDragPositionChanged = onDragPositionChanged,
                                onDragActiveChangedState = onDragActiveChangedState,
                                requestMoveScrollState = requestMoveScrollState,
                                groupedState = groupedState,
                                computeDropTargetState = computeDropTargetState,
                                cardCoordsById = cardCoordsById,
                                isDragging = isDragged,
                                onClick = { onTaskClick(item.task) },
                                onDeleteSample = onDeleteSample?.let { delete ->
                                    { delete(item.task) }
                                }
                            )
                            if (!isDragged) othersSeen++
                        }
                        if (insertionIndex == othersSeen) BoardInsertionIndicator()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoardTaskCard(
    item: TaskListItem,
    dragState: MutableState<BoardDrag?>,
    onMoveTaskState: State<(TaskEntity, TaskStatus, Int, List<TaskEntity>) -> Unit>,
    onDragPositionChanged: ((Offset) -> Unit)?,
    onDragActiveChangedState: State<((Boolean) -> Unit)?>,
    requestMoveScrollState: State<(Float, Long) -> Unit>,
    groupedState: State<Map<TaskStatus, List<TaskListItem>>>,
    computeDropTargetState: State<(String, Offset) -> Pair<TaskStatus, Int>>,
    cardCoordsById: SnapshotStateMap<String, LayoutCoordinates>,
    isDragging: Boolean,
    onClick: () -> Unit,
    // Sprint 6-3 — bound by the caller (null = no sample delete).
    onDeleteSample: (() -> Unit)? = null
) {
    val task = item.task
    // Keep the card's LayoutCoordinates, not a cached Offset. The drag
    // evaluates localToRoot fresh on start and on every move, so the
    // pointer position follows the page's current scroll (S1-4c).
    var cardCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // Publish these coordinates for the drop-index computation
    // (measured centres) and remove them on dispose.
    DisposableEffect(task.id) {
        onDispose { cardCoordsById.remove(task.id) }
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (isDragging) 0.35f else 1f }
            .onGloballyPositioned {
                cardCoords = it
                cardCoordsById[task.id] = it
            }
            .pointerInput(task.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { offsetInCard ->
                        // Pointer in ROOT coordinates, evaluated fresh
                        // from the live coordinates — the card and the
                        // sections share the same root, and localToRoot
                        // already carries the host list's scroll, so no
                        // scroll correction is needed.
                        val startRoot = cardCoords?.localToRoot(offsetInCard)
                            ?: offsetInCard
                        // The drop target at drag start — the card's own
                        // slot, so the insertion indicator is already
                        // showing where it sits.
                        val (startTarget, startIndex) =
                            computeDropTargetState.value(task.id, startRoot)
                        dragState.value = BoardDrag(
                            task.id, startRoot, startTarget, startIndex
                        )
                        onDragActiveChangedState.value?.invoke(true)
                        onDragPositionChanged?.invoke(startRoot)
                    },
                    // Required by the detector (no default in 1.7).
                    onDrag = { change, dragAmount ->
                        val current = dragState.value
                        if (current != null && current.taskId == task.id) {
                            // Absolute pointer, recomputed from the live
                            // coordinates — not accumulated deltas. If
                            // the page auto-scrolled under a stationary
                            // finger, no move event fires and the root
                            // pointer is still right; when the finger
                            // moves, change.position is in the card's
                            // current local space and localToRoot maps
                            // it to the true root position either way.
                            val pointer = cardCoords?.localToRoot(change.position)
                                ?: (current.pointerRoot + dragAmount)
                            val (targetStatus, targetIndex) =
                                computeDropTargetState.value(task.id, pointer)
                            val next = current.copy(
                                pointerRoot = pointer,
                                targetStatus = targetStatus,
                                targetIndex = targetIndex
                            )
                            dragState.value = next
                            onDragPositionChanged?.invoke(next.pointerRoot)
                            requestMoveScrollState.value(
                                next.pointerRoot.y, change.uptimeMillis
                            )
                        }
                    },
                    onDragEnd = {
                        val info = dragState.value
                        dragState.value = null
                        onDragActiveChangedState.value?.invoke(false)
                        if (info != null && info.taskId == task.id) {
                            // Recompute the target from the FINAL pointer
                            // and the LIVE bounds/centres — the page may
                            // have auto-scrolled under a dwelling pointer
                            // since the last move. The drop resolves to a
                            // POSITION (resolveBoardDrop stays as the
                            // S1-4b regression pin, tested pure).
                            val (targetStatus, targetIndex) =
                                computeDropTargetState.value(task.id, info.pointerRoot)
                            val displayedItems = TaskStatus.entries.flatMap {
                                groupedState.value[it].orEmpty()
                            }
                            val visibleOthers = groupedState.value[targetStatus].orEmpty()
                                .filter { it.task.id != info.taskId }
                                .map { it.task }
                            resolveBoardDropPosition(
                                displayedItems, info.taskId, targetStatus, targetIndex
                            )?.let { target ->
                                onMoveTaskState.value(
                                    target.task, target.status, target.index, visibleOthers
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        if (dragState.value?.taskId == task.id) dragState.value = null
                        onDragActiveChangedState.value?.invoke(false)
                    }
                )
            }
            .testTag("board_card_${task.id}"),
        // Prototype .bcard: white, radius 16, padding 12/14, margin-
        // bottom 8 (the section's spacedBy). The 1dp border is the
        // TH-4 flat substitute for the prototype shadow.
        shape = NudgyTokens.boardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, NudgyCardBorder)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            // Sprint 6-3 (round 2) — the card's tap area is this inner
            // Column, NOT the card (see TaskRow: clickable merges
            // descendants). The clickable sits BEFORE the padding, so
            // the 12/14 padding stays inside the tap area. The drag
            // detector stays on the Surface above, untouched.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onClick() }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        textDecoration = if (task.isCompleted) {
                            TextDecoration.LineThrough
                        } else {
                            TextDecoration.None
                        }
                    ),
                    color = if (task.isCompleted) {
                        NudgyMuted
                    } else {
                        NudgyCharcoal
                    },
                    maxLines = 2
                )
                Spacer(modifier = Modifier.height(4.dp))
                // Prototype bcard meta: flex gap 8, 12.5 sub, margin-top
                // 4 — priority dot + due + estimate + group cream chip.
                // FlowRow, not Row: with subtask count and assignee also
                // kept (D11), the full set can exceed the card width and
                // must wrap instead of clipping the assignee.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(priorityDotColor(task.priority))
                    )
                    Text(
                        text = boardDueLabel(task),
                        style = MaterialTheme.typography.bodySmall,
                        color = NudgyMuted
                    )
                    task.estimatedMinutes?.let { estimate ->
                        Text(
                            text = formatMinutesLocalized(estimate),
                            style = MaterialTheme.typography.bodySmall,
                            color = NudgyMuted
                        )
                    }
                    if (item.subtaskTotal > 0) {
                        Text(
                            text = "· ${item.subtaskDone}/${item.subtaskTotal}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NudgyMuted
                        )
                    }
                    if (task.groupId != null) {
                        // Prototype .tagchip.grp: cream fill, cream
                        // border, ink 11.5/500, padding 2/8. Generic
                        // "Group" — the group name is not on TaskListItem
                        // and D11 keeps it that way (no plumbing).
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(NudgyCream)
                                .border(1.dp, NudgyCreamBorder, CircleShape)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.tasks_filter_group),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = NudgyCharcoal
                            )
                        }
                        // Sprint 5-5 (feature 36): the assignee's name,
                        // denormalized on the row — blank reads "Member".
                        if (task.assigneeUid != null) {
                            Text(
                                text = "· " + (task.assigneeName?.ifBlank {
                                        stringResource(R.string.group_member_fallback)
                                    } ?: stringResource(R.string.group_member_fallback)),
                                style = MaterialTheme.typography.bodySmall,
                                color = NudgyMuted
                            )
                        }
                    }
                }
            }
            // Sprint 6-3 (round 2) — the sample marker + one-tap
            // delete live OUTSIDE the clickable (see above): their
            // testTags are findable in the merged tree and TalkBack
            // sees the delete as its own element. Only sample cards
            // gain this edge zone.
            if (task.isSample && onDeleteSample != null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(end = 12.dp)
                ) {
                    SampleChip()
                    SampleDeleteButton(task = task, onDeleteSample = onDeleteSample)
                }
            }
        }
    }
}

/**
 * Live insertion indicator: a 4dp teal pill showing exactly where the
 * dragged card will land, at the computed drop index. Rendered inside
 * the target section on every move (and on every auto-scroll tick
 * while dwelling). Live reflow of the other cards is a follow-up.
 */
@Composable
private fun BoardInsertionIndicator() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
            .background(NudgyPrimary, CircleShape)
            .testTag("board_insertion_indicator")
    )
}

@Composable
private fun boardDueLabel(task: TaskEntity): String {
    if (task.dueDateEpochMillis == TaskRepository.NO_DUE_DATE) {
        return stringResource(R.string.today_no_date)
    }
    return SimpleDateFormat("EEE, MMM d", Locale.getDefault())
        .format(task.dueDateEpochMillis)
}
