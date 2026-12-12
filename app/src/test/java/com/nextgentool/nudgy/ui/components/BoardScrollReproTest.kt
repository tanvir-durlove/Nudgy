package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.ui.viewmodel.TaskListItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Board scroll + preview reproduction tests (S1-4c / S1-4d / S1-4e),
 * ported to the stacked Board in Design Batch 5b.
 *
 * The mechanism changed completely: horizontal columns + per-column
 * scrolls became stacked sections inside the host's LazyColumn, the
 * X-pitch target became a Y-band over measured section bounds, and
 * auto-scroll became page scroll through the host seam
 * ([boardDragAutoScrollHandler]). The bug classes these tests were
 * written for did not change, so each test is ported to the new
 * mechanism or retired with its reason:
 * - a: cross-section drag upward (was: drag from a scrolled column).
 * - b: drag-start root position exact (was: preview under finger when
 *   rendered scrolled — there is no board scroll to render now; the
 *   page-scroll forms are c and m).
 * - c: drag-start exact when the page is scrolled after layout (the
 *   S1-4c cached-offset bug class, new geometry).
 * - d: the auto-scroll tick's edge zones, pure (folds e/f/n — the
 *   four boardAutoScrollTick tests; one delta function now).
 * - g: reported positions reach the bottom edge zone (was: left).
 * - h: one stepped tick on move, not finger-following (was: board).
 * - i: dragging down through the bottom zone scrolls the page
 *   (scroll-on-move; o, the old vertical mirror, is the same test
 *   now and is retired into this one).
 * - j: drag position exact when the page scrolls mid-drag.
 * - l: dragging up through the top zone scrolls the page up (p, the
 *   old vertical mirror, is retired into this one).
 * - m: drag-start exact when the page is rendered pre-scrolled (was:
 *   pre-scrolled column, the S1-4e double-count bug class).
 * - q (new): drag To do → below-fold Done end-to-end — page
 *   auto-scroll on move carries the pointer's target to Done and the
 *   drop lands there. This is the stacked Board's hardest path.
 *
 * Ground rules, learned the hard way (still in force):
 * - Robolectric cannot tick a delay() loop during a held gesture.
 *   The dwell loop is covered by the pure delta test (d) + the
 *   scroll-on-move tests (h/i/l/q) + device.
 * - Assert the LazyListState offset (the ground truth; a value change
 *   always re-places content on device), never bounds, for scroll.
 * - Never read semantics during an active drag — it hangs the test
 *   worker. Never call performScrollTo with the main clock paused —
 *   it hangs. Use the synchronous onDragPositionChanged hook to
 *   observe the drag.
 * - Layout coordinates must be captured FRESH inside the drag gesture
 *   (localToRoot at drag start and on every move). Cached Offsets go
 *   stale the moment anything scrolls.
 * - Keep the clock manual (autoAdvance = false) so a held gesture is
 *   deterministic; event time is advanced with advanceEventTime
 *   inside performTouchInput (the move-scroll throttle reads it).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h1200dp")
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class BoardScrollReproTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun item(id: String, status: TaskStatus, completed: Boolean = false) =
        TaskListItem(
            task = TaskEntity(
                id = id,
                userId = "u1",
                title = id,
                status = status,
                isCompleted = completed
            )
        )

    private fun px(dp: Int): Float = with(composeRule.density) { dp.dp.toPx() }

    /** The board alone, whole thing on-screen (tall viewport). */
    private fun setBoard(
        items: List<TaskListItem>,
        onMoveTask: (TaskEntity, TaskStatus, Int, List<TaskEntity>) -> Unit = { _, _, _, _ -> },
        onDragPositionChanged: ((Offset) -> Unit)? = null
    ) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            Box(modifier = Modifier.fillMaxSize()) {
                TaskBoard(
                    items = items,
                    onMoveTask = onMoveTask,
                    onTaskClick = {},
                    modifier = Modifier.width(360.dp),
                    onDragPositionChanged = onDragPositionChanged
                )
            }
        }
    }

    /**
     * The board as TasksScreen hosts it: one item in a LazyColumn of
     * [viewportHeight], page auto-scroll wired through the exact
     * handler the screen uses.
     */
    private fun setBoardPage(
        items: List<TaskListItem>,
        listState: LazyListState,
        viewportHeight: Dp,
        onMoveTask: (TaskEntity, TaskStatus, Int, List<TaskEntity>) -> Unit = { _, _, _, _ -> },
        onDragPositionChanged: ((Offset) -> Unit)? = null
    ) {
        composeRule.mainClock.autoAdvance = false
        var bounds: Rect? = null
        val edgePx = px(56)
        val stepPx = px(24)
        composeRule.setContent {
            // Mirror TasksScreen exactly: page scroll disabled while a
            // card drag is in flight (Design Batch 5b seam).
            var dragActive by remember { mutableStateOf(false) }
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    userScrollEnabled = !dragActive,
                    modifier = Modifier
                        .width(360.dp)
                        .height(viewportHeight)
                        .onGloballyPositioned { bounds = it.boundsInRoot() }
                ) {
                    item {
                        TaskBoard(
                            items = items,
                            onMoveTask = onMoveTask,
                            onTaskClick = {},
                            onDragPositionChanged = onDragPositionChanged,
                            onDragAutoScroll = boardDragAutoScrollHandler(
                                listState, { bounds }, edgePx, stepPx
                            ),
                            onDragActiveChanged = { dragActive = it }
                        )
                    }
                }
            }
        }
    }

    /** Finger position (root px) of a card's centre, read before any gesture. */
    private fun fingerOf(cardTag: String): Offset =
        composeRule.onNodeWithTag(cardTag).fetchSemanticsNode().boundsInRoot.center

    private fun assertDragStartExact(positions: List<Offset>, finger: Offset) {
        assertTrue("expected at least one drag position report, got none", positions.isNotEmpty())
        val first = positions.first()
        val tolerance = px(8)
        assertTrue(first.x > finger.x - tolerance)
        assertTrue(first.x < finger.x + tolerance)
        assertTrue(first.y > finger.y - tolerance)
        assertTrue(first.y < finger.y + tolerance)
    }

    @Test(timeout = 60_000)
    fun `a_drag up from Done lands in In progress`() {
        val moved = mutableListOf<Pair<TaskEntity, TaskStatus>>()
        val items = listOf(
            item("a", TaskStatus.TODO),
            item("b", TaskStatus.IN_PROGRESS),
            item("c", TaskStatus.DONE, completed = true)
        )
        setBoard(items, onMoveTask = { task, status, _, _ -> moved.add(task to status) })
        composeRule.runOnIdle {}
        val deltaY = fingerOf("board_card_b").y - fingerOf("board_card_c").y
        composeRule.onNodeWithTag("board_card_c").performTouchInput {
            down(center)
            advanceEventTime(1000)
            moveBy(Offset(0f, deltaY))
            up()
        }
        composeRule.runOnIdle {
            assertEquals(
                listOf(items[2].task to TaskStatus.IN_PROGRESS),
                moved
            )
        }
    }

    @Test(timeout = 60_000)
    fun `b_drag start position is the finger root position`() {
        val items = listOf(
            item("a", TaskStatus.TODO),
            item("b", TaskStatus.IN_PROGRESS),
            item("c", TaskStatus.DONE, completed = true)
        )
        val positions = mutableListOf<Offset>()
        setBoard(items, onDragPositionChanged = { positions.add(it) })
        composeRule.runOnIdle {}
        val finger = fingerOf("board_card_a")
        composeRule.onNodeWithTag("board_card_a").performTouchInput {
            down(center)
            advanceEventTime(1000)
            moveBy(Offset(2f, 0f))
            up()
        }
        composeRule.runOnIdle {
            assertDragStartExact(positions, finger)
        }
    }

    @Test(timeout = 60_000)
    fun `c_drag start position exact when page scrolled after layout`() {
        val items = (1..12).map { item("t$it", TaskStatus.TODO) } +
            listOf(
                item("b", TaskStatus.IN_PROGRESS),
                item("c", TaskStatus.DONE, completed = true)
            )
        val positions = mutableListOf<Offset>()
        val listState = LazyListState()
        setBoardPage(
            items, listState, viewportHeight = 600.dp,
            onDragPositionChanged = { positions.add(it) }
        )
        composeRule.runOnIdle {}
        // The device sequence: layout first, THEN scroll, then drag.
        // If the drag-start position does not follow the scroll, it is
        // off by exactly the scroll amount (S1-4c).
        listState.dispatchRawDelta(px(300))
        composeRule.runOnIdle {}
        val finger = fingerOf("board_card_t5")
        composeRule.onNodeWithTag("board_card_t5").performTouchInput {
            down(center)
            advanceEventTime(1000)
            moveBy(Offset(2f, 0f))
            up()
        }
        composeRule.runOnIdle {
            assertDragStartExact(positions, finger)
        }
    }

    @Test(timeout = 60_000)
    fun `d_page auto-scroll delta fires only in the edge zones`() {
        // Pure tick test (folds the old d/e/f/n boardAutoScrollTick
        // tests): viewport root bounds top=100, height=600; edge 56,
        // step 24. Bottom zone steps down, top zone steps up, the
        // middle and the exact zone boundaries step nowhere, and an
        // unmeasured viewport never scrolls.
        val bounds = Rect(0f, 100f, 360f, 700f)
        val edge = 56f
        val step = 24f
        assertEquals(step, boardPageAutoScrollDelta(676f, bounds, edge, step))
        assertEquals(-step, boardPageAutoScrollDelta(124f, bounds, edge, step))
        assertEquals(0f, boardPageAutoScrollDelta(400f, bounds, edge, step))
        // Boundaries are strict: y == height - edge and y == edge are
        // NOT in the zones.
        assertEquals(0f, boardPageAutoScrollDelta(644f, bounds, edge, step))
        assertEquals(0f, boardPageAutoScrollDelta(156f, bounds, edge, step))
        assertEquals(0f, boardPageAutoScrollDelta(676f, null, edge, step))
    }

    @Test(timeout = 60_000)
    fun `g_downward drag reports positions reaching the bottom edge zone`() {
        val items = listOf(
            item("a", TaskStatus.TODO),
            item("b", TaskStatus.IN_PROGRESS),
            item("c", TaskStatus.DONE, completed = true)
        )
        val positions = mutableListOf<Offset>()
        setBoard(items, onDragPositionChanged = { positions.add(it) })
        composeRule.runOnIdle {}
        // Drag the To do card down to 24dp above the window bottom —
        // inside the 56dp bottom edge zone the auto-scroll loop reads.
        // The loop cannot tick during a held gesture in Robolectric,
        // so this asserts the INPUT it would see. Separate assertions
        // on separate lines, so the failing line localises the
        // mechanism (CI strips assertion messages).
        val windowHeight = composeRule.onRoot()
            .fetchSemanticsNode().boundsInRoot.height
        val deltaY = windowHeight - px(24) - fingerOf("board_card_a").y
        composeRule.onNodeWithTag("board_card_a").performTouchInput {
            down(center)
            advanceEventTime(1000)
            moveBy(Offset(0f, deltaY))
            up()
        }
        composeRule.runOnIdle {
            assertTrue(positions.isNotEmpty())
            val lastY = positions.last().y
            assertTrue(lastY > windowHeight - px(100))
            assertTrue(lastY > windowHeight - px(56))
            assertTrue(lastY < windowHeight)
        }
    }

    @Test(timeout = 60_000)
    fun `h_drag scrolls the page by stepped auto-scroll ticks, not by following the finger`() {
        val items = (1..12).map { item("t$it", TaskStatus.TODO) }
        val listState = LazyListState()
        setBoardPage(items, listState, viewportHeight = 600.dp)
        composeRule.runOnIdle {}
        // Long-press the first card and drag it down 500dp in one move
        // event. The pointer lands inside the bottom edge zone, so
        // scroll-on-move fires: stepped 24dp ticks (the move tick,
        // plus at most a dwell-loop tick if a frame runs). A page
        // scroll following the finger would move ~500dp; no scroll at
        // all would be 0.
        composeRule.onNodeWithTag("board_card_t1").performTouchInput {
            down(center)
            advanceEventTime(1000)
            moveBy(Offset(0f, px(500)))
            up()
        }
        composeRule.runOnIdle {
            assertTrue(listState.firstVisibleItemScrollOffset > 0)
            assertTrue(listState.firstVisibleItemScrollOffset < px(100).toInt())
        }
    }

    @Test(timeout = 60_000)
    fun `i_dragging down through the bottom edge zone scrolls the page down (scroll-on-move)`() {
        val items = (1..12).map { item("t$it", TaskStatus.TODO) }
        val listState = LazyListState()
        val positions = mutableListOf<Offset>()
        setBoardPage(
            items, listState, viewportHeight = 400.dp,
            onDragPositionChanged = { positions.add(it) }
        )
        composeRule.runOnIdle {}
        // Drag the first card down in steps, 50ms of event time apart
        // (the move-scroll throttle is 32ms). The third +80dp move
        // puts the pointer inside the bottom edge zone (400 - 56 =
        // 344dp), then two +10dp moves stay in the zone — three ticks
        // in the zone, so 3 x 24dp = 72dp of page scroll, with NO
        // clock advance. The scroll is synchronous on the move event,
        // so the page has already moved when the gesture ends. (The
        // dwell loop cannot tick during a held gesture in Robolectric
        // — the documented harness limit, not a product failure. The
        // loop remains for dwelling and is verified on device; this
        // test proves the move path. No semantics are read while the
        // gesture is held — that hangs the test worker.)
        composeRule.onNodeWithTag("board_card_t1").performTouchInput {
            down(center)
            advanceEventTime(1000)
            repeat(3) {
                moveBy(Offset(0f, px(80)))
                advanceEventTime(50)
            }
            repeat(2) {
                moveBy(Offset(0f, px(10)))
                advanceEventTime(50)
            }
            up()
        }
        composeRule.runOnIdle {
            assertTrue(positions.isNotEmpty())
            assertTrue(listState.firstVisibleItemScrollOffset > px(50).toInt())
        }
    }

    @Test(timeout = 60_000)
    fun `j_drag position stays exact when the page scrolls mid-drag`() {
        val items = (1..12).map { item("t$it", TaskStatus.TODO) }
        val listState = LazyListState()
        val positions = mutableListOf<Offset>()
        setBoardPage(
            items, listState, viewportHeight = 600.dp,
            onDragPositionChanged = { positions.add(it) }
        )
        composeRule.runOnIdle {}
        val startY = fingerOf("board_card_t1").y
        // Drag down 50dp, then scroll the page down 80dp
        // programmatically (the card moves up 80dp under the
        // stationary finger — exactly what page auto-scroll does on a
        // device between motion events), then drag down 50dp more.
        // The pointer is tracked absolutely in root coordinates, so
        // the last reported y is the finger's root position,
        // start + 100dp. If the scroll shift leaked into the reported
        // position, it would read start + 20dp. Range assertions on
        // separate lines so the failing line names the outcome (CI
        // strips assertion messages).
        composeRule.onNodeWithTag("board_card_t1").performTouchInput {
            down(center)
            advanceEventTime(1000)
            moveBy(Offset(0f, px(50)))
            listState.dispatchRawDelta(px(80))
            composeRule.mainClock.advanceTimeBy(100)
            moveBy(Offset(0f, px(50)))
            up()
        }
        composeRule.runOnIdle {
            assertTrue(positions.isNotEmpty())
            val last = positions.last()
            assertTrue(last.y > startY + px(70))
            assertTrue(last.y < startY + px(130))
        }
    }

    @Test(timeout = 60_000)
    fun `l_dragging up through the top edge zone scrolls the page up (scroll-on-move)`() {
        val items = (1..12).map { item("t$it", TaskStatus.TODO) }
        // Page rendered already scrolled down 200dp, so an up tick has
        // room to move.
        val listState = LazyListState(0, px(200).toInt())
        val positions = mutableListOf<Offset>()
        setBoardPage(
            items, listState, viewportHeight = 400.dp,
            onDragPositionChanged = { positions.add(it) }
        )
        composeRule.runOnIdle {}
        // Mirror of q, upward: jump into the top edge zone (y = 20dp
        // of the 400dp viewport), then dwell there with small moves
        // 50ms apart, each one a scroll-on-move tick (24dp up). The
        // earlier stepped form (40/40/10/10dp moves ending in the
        // zone) failed twice in CI with the drag reporting positions
        // but the page not scrolling >= 50dp; q's jump+dwell form is
        // the proven shape in this harness, so l uses it too. 15
        // ticks x 24dp = 360dp of up scroll against 200dp of room —
        // the offset must land near zero; a broken up-tick fails at
        // the full 200dp.
        val startY = fingerOf("board_card_t6").y
        composeRule.onNodeWithTag("board_card_t6").performTouchInput {
            down(center)
            advanceEventTime(1000)
            // Nudge to fire drag start, then pump a frame so the
            // drag-active recomposition (page scroll disabled) lands
            // before the big upward move — with the main clock paused
            // it otherwise never applies mid-gesture and the parent
            // list steals the upward drag (onDrag never fires; CI
            // proved this four runs running). On device frames run
            // continuously, so the seam applies by itself.
            moveBy(Offset(0f, -px(2)))
            composeRule.mainClock.advanceTimeBy(100)
            moveBy(Offset(0f, px(20) - startY))
            repeat(15) {
                advanceEventTime(50)
                moveBy(Offset(0f, -px(2)))
            }
            up()
        }
        composeRule.runOnIdle {
            assertTrue(positions.isNotEmpty())
            assertTrue(positions.size > 1)
            assertTrue(positions.last().y < px(56))
            assertTrue(listState.firstVisibleItemScrollOffset < px(50).toInt())
        }
    }

    @Test(timeout = 60_000)
    fun `m_drag start position exact when page rendered pre-scrolled`() {
        val items = (1..12).map { item("t$it", TaskStatus.TODO) } +
            listOf(
                item("b", TaskStatus.IN_PROGRESS),
                item("c", TaskStatus.DONE, completed = true)
            )
        val positions = mutableListOf<Offset>()
        // Rendered already scrolled: the S1-4e bug class — a drag-start
        // y that double-counts (or ignores) the page scroll is off by
        // exactly the pre-scroll amount (200dp). The x and y assertions
        // are on separate lines, so the failing line localises the
        // mechanism (CI strips assertion messages).
        val listState = LazyListState(0, px(200).toInt())
        setBoardPage(
            items, listState, viewportHeight = 600.dp,
            onDragPositionChanged = { positions.add(it) }
        )
        composeRule.runOnIdle {}
        val finger = fingerOf("board_card_t4")
        composeRule.onNodeWithTag("board_card_t4").performTouchInput {
            down(center)
            advanceEventTime(1000)
            moveBy(Offset(2f, 0f))
            up()
        }
        composeRule.runOnIdle {
            assertDragStartExact(positions, finger)
        }
    }

    @Test(timeout = 60_000)
    fun `q_drag to below-fold Done auto-scrolls the page and lands in Done`() {
        // The stacked Board's hardest path: Done starts below the fold
        // (8 To do cards push it past the 400dp viewport), so the drop
        // can only land there if page auto-scroll carries the sections
        // up under the dwelling finger. Without any scroll the release
        // point is still inside the To do band and the drop would
        // resolve to To do — so DONE here proves the scroll happened,
        // and the offset assertion proves it directly.
        val moved = mutableListOf<Pair<TaskEntity, TaskStatus>>()
        val items = (1..8).map { item("t$it", TaskStatus.TODO) } +
            listOf(item("b", TaskStatus.IN_PROGRESS))
        val listState = LazyListState()
        setBoardPage(
            items, listState, viewportHeight = 400.dp,
            onMoveTask = { task, status, _, _ -> moved.add(task to status) }
        )
        composeRule.runOnIdle {}
        val startY = fingerOf("board_card_t1").y
        composeRule.onNodeWithTag("board_card_t1").performTouchInput {
            down(center)
            advanceEventTime(1000)
            // Into the bottom edge zone (y = 380dp of the 400dp
            // viewport), then dwell there: small moves 50ms apart,
            // each one a scroll-on-move tick (24dp), until the page
            // has scrolled to its end and Done is under the finger.
            moveBy(Offset(0f, px(380) - startY))
            repeat(30) {
                advanceEventTime(50)
                moveBy(Offset(0f, px(2)))
            }
            // Let layout land so the section bounds the drop reads are
            // the scrolled ones (on device frames run continuously;
            // the paused test clock needs this pump).
            composeRule.mainClock.advanceTimeBy(100)
            up()
        }
        composeRule.runOnIdle {
            assertTrue(listState.firstVisibleItemScrollOffset > px(300).toInt())
            assertEquals(
                listOf(items[0].task to TaskStatus.DONE),
                moved
            )
        }
    }
}
