package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.repository.FocusTimeSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * Design fix 5 — gesture test for the Schedule card's dragchips:
 * a long-press drag from a chip drops the task at the measured grid
 * slot, through the SAME four callbacks the S2-2 strip cards use
 * (CalendarDragTest proves the strip side; this pins the chip side).
 *
 * The viewport is 2400 dp tall (w360dp-h2400dp) so the Schedule card
 * and the grid top plus the 01:30 target are in view from the first
 * layout — no scrolling is needed to press the chip, and no scroll
 * mechanism in Robolectric reliably brings it into a pressable state
 * (the CalendarDragTest rounds 9–15 lesson). Week mode, like the
 * strip test. Design Batch 5 (D4a): the month grid co-renders in
 * Week mode now (~350 dp more above the grid) — the 2400 dp
 * viewport still holds the grid top + target clear of the
 * auto-scroll edge zone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h2400dp")
class CalendarScheduleChipDragTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun dayAt(hour: Int, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun task(id: String, due: Long, estimate: Int? = 60) = TaskEntity(
        id = id,
        userId = "test-user-1",
        title = id,
        dueDateEpochMillis = due,
        estimatedMinutes = estimate,
    )

    private fun setContent(
        strip: List<TaskEntity>,
        onDropTask: (TaskEntity, Long) -> Unit = { _, _ -> },
        onDragPositionChanged: ((Offset) -> Unit)? = null,
        onDragSlotChanged: ((Long?) -> Unit)? = null,
    ) {
        composeRule.setContent {
            Box(modifier = Modifier.fillMaxSize()) {
                CalendarScreen(
                    events = emptyList(),
                    stripTasks = strip,
                    suggestedSlot = FocusTimeSlot(
                        startEpochMillis = dayAt(14),
                        endEpochMillis = dayAt(14, 45),
                        durationMinutes = 45,
                        label = "2:00 PM – 2:45 PM",
                        reason = "45 minutes free in your schedule"
                    ),
                    freeSlotStarts = listOf(dayAt(14), dayAt(15), dayAt(16)),
                    onDropTask = onDropTask,
                    onDragPositionChanged = onDragPositionChanged,
                    onDragSlotChanged = onDragSlotChanged,
                )
            }
        }
    }

    /**
     * The chip's position for a drag — measured fresh from the first
     * layout, no scrolling needed. Week mode first (the strip test's
     * prepareDrag), then the chip centre + the grid top, with the
     * same in-view directional checks.
     */
    private fun prepareDrag(): Pair<Offset, Float> {
        composeRule.onNodeWithTag("calendar_view_week").performClick()
        composeRule.runOnIdle { }
        val chipCenter = composeRule.onNodeWithTag("schedule_chip_t1")
            .fetchSemanticsNode().boundsInRoot.center
        val gridTop = composeRule.onNodeWithTag("calendar_grid")
            .fetchSemanticsNode().boundsInRoot.top
        val viewportHeight = composeRule.onRoot()
            .fetchSemanticsNode().boundsInRoot.height
        assertTrue(
            "chip centre y=${chipCenter.y} should be below the top edge",
            chipCenter.y > 0f,
        )
        assertTrue(
            "chip centre y=${chipCenter.y} should be inside the viewport (height $viewportHeight)",
            chipCenter.y < viewportHeight,
        )
        assertTrue(
            "grid top y=$gridTop should be inside the viewport (height $viewportHeight)",
            gridTop < viewportHeight,
        )
        return chipCenter to gridTop
    }

    @Test
    fun `long-press drag from a chip drops at the measured slot`() {
        val t1 = task("t1", dayAt(15))
        val drops = mutableListOf<Pair<TaskEntity, Long>>()
        val positions = mutableListOf<Offset>()
        setContent(
            strip = listOf(t1),
            onDropTask = { task, slot -> drops.add(task to slot) },
            onDragPositionChanged = { positions.add(it) },
        )
        composeRule.runOnIdle { }
        val (chipCenter, gridTop) = prepareDrag()
        val hourPx = with(composeRule.density) { 64.dp.toPx() }
        val targetY = gridTop + 1.5f * hourPx

        composeRule.onNodeWithTag("schedule_chip_t1").performTouchInput {
            down(center)
            advanceEventTime(1000)
            // The delta uses the PRE-MEASURED chip centre, not the
            // live `center`: if the chip shifts when the drag starts
            // (it dims to 0.35 alpha, like the strip cards), the live
            // centre moves and the pointer ends off-target.
            moveBy(Offset(0f, targetY - chipCenter.y))
            up()
        }
        composeRule.runOnIdle { }

        assertTrue("the long-press never started a drag (no position reports)", positions.isNotEmpty())
        assertTrue("the drag should have dropped the task (drops is empty)", drops.isNotEmpty())
        assertEquals(listOf(t1 to dayAt(1, 30)), drops)
    }

    @Test
    fun `chip drag released above the grid drops nothing`() {
        val t1 = task("t1", dayAt(15))
        val drops = mutableListOf<Pair<TaskEntity, Long>>()
        setContent(
            strip = listOf(t1),
            onDropTask = { task, slot -> drops.add(task to slot) },
        )
        composeRule.runOnIdle { }
        prepareDrag()
        val releaseY = with(composeRule.density) { 20.dp.toPx() }

        composeRule.onNodeWithTag("schedule_chip_t1").performTouchInput {
            down(center)
            advanceEventTime(1000)
            moveBy(Offset(0f, releaseY - center.y))
            up()
        }
        composeRule.runOnIdle { }

        assertTrue(drops.isEmpty())
    }
}
