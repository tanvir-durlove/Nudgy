package com.nextgentool.nudgy.ui.viewmodel

import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Simplification PR-A (S1+S3) — the two new visibility rules, pinned
 * as pure functions so they cannot drift with the wall clock or the
 * composition:
 *
 * - S1: the Timeline rail shows only when it adds information My
 *   Day does not already show — at least two distinct start times,
 *   a calendar event, or a timed task that is not in My Day (an
 *   unpicked task must never vanish from Today). One shared time,
 *   everything picked, no event: the rail hides.
 * - S3: the plan nudge is a plan-not-done morning reminder only
 *   (before noon); the hero button is the standing Plan entry.
 */
class TodaySimplificationTest {

    private fun item(id: String) = TaskListItem(
        task = TaskEntity(id = id, userId = "u1", title = id)
    )

    private fun point(id: String, startMillis: Long) =
        TodayTimelineEntry.TaskPoint(item(id), startMillis)

    private fun block(id: String, startMillis: Long) =
        TodayTimelineEntry.TaskBlock(item(id), startMillis, durationMinutes = 30)

    private fun event(startMillis: Long) = TodayTimelineEntry.EventBlock(
        CalendarEventEntity(
            userId = "u1",
            title = "Meeting",
            startEpochMillis = startMillis,
            endEpochMillis = startMillis + 60 * 60 * 1000L
        )
    )

    private val nineAm = 9L * 60 * 60 * 1000L
    private val tenAm = 10L * 60 * 60 * 1000L

    @Test
    fun `S1 - all picked tasks at one shared time hide the rail`() {
        val entries = listOf(
            block("a", nineAm),
            block("b", nineAm),
            TodayTimelineEntry.NowLine(nineAm)
        )
        assertFalse(shouldShowTimelineRail(entries, myDayIds = setOf("a", "b")))
    }

    @Test
    fun `S1 - two distinct start times show the rail`() {
        val entries = listOf(block("a", nineAm), block("b", tenAm))
        assertTrue(shouldShowTimelineRail(entries, myDayIds = setOf("a", "b")))
    }

    @Test
    fun `S1 - a calendar event shows the rail even at one shared time`() {
        val entries = listOf(block("a", nineAm), event(nineAm))
        assertTrue(shouldShowTimelineRail(entries, myDayIds = setOf("a")))
    }

    @Test
    fun `S1 - an unpicked timed task keeps the rail visible`() {
        // The non-duplicate guard: this task is in no other Today
        // section, so hiding the rail would vanish it (S1-1 lesson).
        val entries = listOf(point("unpicked", nineAm))
        assertTrue(shouldShowTimelineRail(entries, myDayIds = emptySet()))
    }

    @Test
    fun `S1 - no timed entries hide the rail`() {
        assertFalse(shouldShowTimelineRail(emptyList(), myDayIds = emptySet()))
        assertFalse(
            shouldShowTimelineRail(
                listOf(TodayTimelineEntry.NowLine(nineAm)),
                myDayIds = emptySet()
            )
        )
    }

    @Test
    fun `S3 - nudge shows on a plan-not-done morning only`() {
        assertTrue(shouldShowPlanNudge(hasPlannedToday = false, hourOfDay = 8))
        assertTrue(shouldShowPlanNudge(hasPlannedToday = false, hourOfDay = 11))
        assertFalse(shouldShowPlanNudge(hasPlannedToday = false, hourOfDay = 12))
        assertFalse(shouldShowPlanNudge(hasPlannedToday = false, hourOfDay = 20))
        assertFalse(shouldShowPlanNudge(hasPlannedToday = true, hourOfDay = 8))
    }
}
