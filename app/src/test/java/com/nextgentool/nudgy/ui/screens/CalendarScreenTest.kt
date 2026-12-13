package com.nextgentool.nudgy.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.SemanticsActions
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.repository.FocusTimeSlot
import com.nextgentool.nudgy.domain.CalendarWeekItem
import com.nextgentool.nudgy.domain.dateStringOf
import com.nextgentool.nudgy.domain.startOfDayMillis
import com.nextgentool.nudgy.domain.startOfWeekMillis
import com.nextgentool.nudgy.intent.IncomingIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Sprint 2-1 — smoke tests for the wired Calendar screen: it renders
 * its events + the repository-rule suggested slot, tapping a personal
 * event opens the edit dialog prefilled (Q8(a)), and sync/edit
 * failures are shown with a dismiss action. Group rows are never
 * editable from here — that rule is pinned at the repository level.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CalendarScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun todayAt(hour: Int, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun sampleEvent(): CalendarEventEntity {
        val start = todayAt(10)
        return CalendarEventEntity(
            id = "e1",
            userId = "test-user-1",
            title = "Design review",
            startEpochMillis = start,
            endEpochMillis = start + 60 * 60 * 1000L,
            locationOrLink = "Room 4B",
            eventType = "MEETING",
            isFromGoogleCalendar = true
        )
    }

    private fun sampleSlot(): FocusTimeSlot {
        val start = todayAt(14)
        return FocusTimeSlot(
            startEpochMillis = start,
            endEpochMillis = start + 45 * 60 * 1000L,
            durationMinutes = 45,
            label = "2:00 PM – 2:45 PM",
            reason = "45 minutes free in your schedule"
        )
    }

    @Test
    fun `screen renders the day events and the suggested focus card`() {
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleEvent()),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        // The event list and the focus card sit below the fold in the
        // test viewport: assertExists (in the tree), not assertIsDisplayed.
        // The title is asserted by testTag: the S2-2 grid renders the
        // same event title as a block, so onNodeWithText would match twice.
        composeRule.onNodeWithTag("schedule_event_e1").assertExists()
        composeRule.onNodeWithText("SUGGESTED FOCUS TIME").assertExists()
        // Design fix 16 (C9-1) — the Connect & Sync card is gone; the
        // sync pill is the only sync entry point on this screen.
        composeRule.onNodeWithTag("calendar_sync_pill").assertExists()
    }

    @Test
    fun `tapping a personal event opens the prefilled edit dialog`() {
        var updatedId: String? = null
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleEvent()),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true,
                onUpdateEvent = { eventId, _, _, _, _, _ -> updatedId = eventId }
            )
        }
        composeRule.onNodeWithTag("schedule_event_e1").performScrollTo()
        composeRule.onNodeWithTag("schedule_event_e1").performClick()
        // The dialog title and the Save label are unique (the event
        // title itself now appears three times: schedule list + grid
        // block + text field).
        composeRule.onNodeWithText("Edit event").assertIsDisplayed()
        composeRule.onNodeWithText("Save").assertIsDisplayed()
        composeRule.onNodeWithText("Save").performClick()
        assertTrue(updatedId == "e1")
    }

    @Test
    fun `error banner shows and dismisses`() {
        var dismissed = false
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                suggestedSlot = null,
                isCalendarConnected = true,
                errorMessage = "Saved on this device — Google Calendar will update on the next sync.",
                onDismissError = { dismissed = true }
            )
        }
        composeRule.onNodeWithText(
            "Saved on this device — Google Calendar will update on the next sync."
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Dismiss").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun `disconnected state shows the not-connected pill, no connect card`() {
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                suggestedSlot = null,
                isCalendarConnected = false
            )
        }
        // Design fix 16 (C9-1) — the Connect & Sync card is gone; the
        // disconnected state is only the sync pill ("Google Calendar ·
        // not connected"). Sprint 7's below-the-fold note still applies
        // to the pill, so assertExists, not assertIsDisplayed.
        composeRule.onNodeWithText("Google Calendar · not connected").assertExists()
        composeRule.onNodeWithText("Allow access").assertDoesNotExist()
    }

    @Test
    fun `pill tap while syncing does not re-trigger sync`() {
        var syncCalls = 0
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                suggestedSlot = null,
                isCalendarConnected = true,
                isSyncing = true,
                onSyncNow = { syncCalls++ }
            )
        }
        // Design fix 16 (C9-1) — the card's "Syncing…" button is gone,
        // so the pill keeps its !isSyncing guard: a tap mid-sync must
        // not call onSyncNow again.
        composeRule.onNodeWithTag("calendar_sync_pill").performScrollTo()
        composeRule.onNodeWithTag("calendar_sync_pill").performClick()
        assertEquals(0, syncCalls)
    }

    // ------------------------------------------------------ Sprint 2-4

    @Test
    fun `date link jumps to the link day and highlights its slot`() {
        // Target: five days from today (next week), 15:00 slot.
        val target = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 5) }
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(target.time)
        var selectedDay = -1L
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                pendingDateLink = IncomingIntent.DateLink(
                    date = dateStr,
                    time = "15:00",
                    title = null
                ),
                onSelectDay = { selectedDay = it }
            )
        }
        composeRule.waitForIdle()

        // Sprint 7 — the "'s schedule" header is gone; the jump is
        // proven by the selection itself (onSelectDay fires with the
        // link's day), and the grid carries the 15:00 highlight.
        composeRule.waitUntil(timeoutMillis = 5_000) {
            selectedDay != -1L &&
                startOfDayMillis(selectedDay) == startOfDayMillis(target.timeInMillis)
        }
        composeRule.onNodeWithText("3:00 – 3:30 PM").assertExists()
    }

    @Test
    fun `date link without a time jumps to the day with no slot highlight`() {
        val target = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 5) }
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(target.time)
        var selectedDay = -1L
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                pendingDateLink = IncomingIntent.DateLink(
                    date = dateStr,
                    time = null,
                    title = null
                ),
                onSelectDay = { selectedDay = it }
            )
        }
        composeRule.waitForIdle()

        // Sprint 7 — same replacement as the test above: the "'s
        // schedule" header is gone, the selection proves the jump.
        composeRule.waitUntil(timeoutMillis = 5_000) {
            selectedDay != -1L &&
                startOfDayMillis(selectedDay) == startOfDayMillis(target.timeInMillis)
        }
        composeRule.onNodeWithText("3:00 – 3:30 PM").assertDoesNotExist()
    }

    // ------------------------------------------------------ Sprint 2-1b

    private fun sampleAllDayEvent(): CalendarEventEntity {
        val start = todayAt(0)
        return CalendarEventEntity(
            id = "e2",
            userId = "test-user-1",
            title = "Thanksgiving",
            startEpochMillis = start,
            endEpochMillis = start + 24 * 60 * 60 * 1000L,
            locationOrLink = "Google Calendar",
            eventType = "MEETING",
            isAllDay = true,
            isFromGoogleCalendar = true
        )
    }

    @Test
    fun `all-day event shows as a label chip and stays out of the schedule count`() {
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleEvent(), sampleAllDayEvent()),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        // The label chip row exists, with the holiday title once.
        composeRule.onNodeWithTag("all_day_row").assertExists()
        composeRule.onNodeWithTag("all_day_label_e2").assertExists()
        composeRule.onNodeWithText("Thanksgiving").assertExists()
        // Design fix 5 — the "Schedule · N items" count is gone with
        // the UP NEXT header; the day title is the selected day.
        composeRule.onNodeWithText("Schedule · 1 items").assertDoesNotExist()
        composeRule.onNodeWithText("UP NEXT").assertDoesNotExist()
        val dayTitle = SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(Date())
        composeRule.onNodeWithText(dayTitle).assertExists()
        // The timed event is still listed; the all-day one never is.
        composeRule.onNodeWithTag("schedule_event_e1").assertExists()
        composeRule.onNodeWithTag("schedule_event_e2").assertDoesNotExist()
    }

    @Test
    fun `no all-day events means no label row`() {
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleEvent()),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        composeRule.onNodeWithTag("all_day_row").assertDoesNotExist()
    }

    @Test
    fun `all-day event does not block the suggested focus slot`() {
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleAllDayEvent()),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        // Before the fix the 00:00–24:00 label marked the 2:00 PM slot
        // "Blocked" and disabled the button; now it stays bookable.
        composeRule.onNodeWithText("SUGGESTED FOCUS TIME").assertExists()
        composeRule.onNodeWithText("Block time").assertExists()
        composeRule.onNodeWithText("Blocked").assertDoesNotExist()
    }

    @Test
    fun `create-event intent opens the add-event dialog prefilled`() {
        val begin = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_MONTH, 2)
            set(Calendar.HOUR_OF_DAY, 14)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                pendingInsertEvent = IncomingIntent.InsertEvent(
                    title = "Design review",
                    beginMillis = begin,
                    endMillis = begin + 60 * 60_000L,
                    location = "Room 4B",
                    description = null
                )
            )
        }
        composeRule.waitForIdle()

        // The dialog opened, prefilled from the intent. The title is
        // "Schedule Event" (the create title, line 1134 — not "Add
        // Event"); the intent's values appear once each, in the dialog
        // fields only (no events are passed, so nothing else matches).
        composeRule.onNodeWithText("Schedule Event").assertIsDisplayed()
        composeRule.onNodeWithText("Design review").assertExists()
        composeRule.onNodeWithText("Room 4B").assertExists()
    }

    // ------------------------------------------------------ Sprint 7

    @Test
    fun `header shows the month title and the connected sync pill`() {
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                isCalendarConnected = true
            )
        }
        composeRule.waitForIdle()
        val monthTitle = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(Date())
        composeRule.onNodeWithText(monthTitle).assertExists()
        composeRule.onNodeWithText("Google Calendar · 2-way sync").assertExists()
        composeRule.onNodeWithTag("calendar_month_grid").assertExists()
    }

    @Test
    fun `not connected shows the muted pill and tapping it connects`() {
        var connected = 0
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                isCalendarConnected = false,
                onConnectGoogleCalendar = { connected++ }
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Google Calendar · not connected").assertExists()
        composeRule.onNodeWithTag("calendar_sync_pill").performClick()
        assertEquals(1, connected)
    }

    @Test
    fun `connected pill tap calls sync now`() {
        var synced = 0
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                isCalendarConnected = true,
                onSyncNow = { synced++ }
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("calendar_sync_pill").performClick()
        assertEquals(1, synced)
    }

    @Test
    fun `seg switches Month to Week and back`() {
        composeRule.setContent { CalendarScreen(events = emptyList()) }
        composeRule.waitForIdle()
        // Default is Month: the grid is there, the strip is not.
        composeRule.onNodeWithTag("calendar_month_grid").assertExists()
        composeRule.onNodeWithTag("calendar_week_strip").assertDoesNotExist()
        composeRule.onNodeWithTag("calendar_week_card").assertDoesNotExist()
        composeRule.onNodeWithTag("calendar_view_week").performClick()
        composeRule.waitForIdle()
        // PO decision 2026-12-13 (overriding the prototype and
        // Design Batch 5 D4a): Week shows the strip + week card
        // and hides the month grid.
        composeRule.onNodeWithTag("calendar_week_strip").assertExists()
        composeRule.onNodeWithTag("calendar_week_card").assertExists()
        composeRule.onNodeWithTag("calendar_month_grid").assertDoesNotExist()
        composeRule.onNodeWithTag("calendar_view_month").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("calendar_month_grid").assertExists()
        composeRule.onNodeWithTag("calendar_week_strip").assertDoesNotExist()
        composeRule.onNodeWithTag("calendar_week_card").assertDoesNotExist()
    }

    /**
     * The Sunday-wrap bug (device report 2026-12-06): the strip's 7
     * day columns had intrinsic width in a SpaceBetween Row between
     * two 48dp chevrons — on a 360dp screen they needed ~287dp for
     * ~228dp, so the last column (Sunday) soft-wrapped both its
     * texts ("Sun" → "Su/n", "22" → "2/2"). The fix gives every
     * column weight(1f) and single-line texts. assertExists cannot
     * catch this — soft-wrap leaves the semantics text unchanged —
     * only the layout result's lineCount can.
     */
    @Test
    @Config(qualifiers = "w360dp-h1000dp")
    fun `week strip day headers render on one line`() {
        composeRule.setContent { CalendarScreen(events = emptyList()) }
        composeRule.onNodeWithTag("calendar_view_week").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("calendar_week_strip").assertExists()

        // The strip shows this week, Monday first — computed from
        // today, never hardcoded (weekday-proof).
        val monday = startOfWeekMillis(System.currentTimeMillis())
        val dayFormat = SimpleDateFormat("EEE", Locale.getDefault())
        val dayNames = (0 until 7).map { offset ->
            dayFormat.format(Date(monday + offset * 24 * 60 * 60_000L))
        }
        val dayNumbers = (0 until 7).map { offset ->
            val cal = Calendar.getInstance().apply {
                timeInMillis = monday + offset * 24 * 60 * 60_000L
            }
            "${cal.get(Calendar.DAY_OF_MONTH)}"
        }
        // The Texts live inside clickable Columns, so read them from
        // the unmerged tree (the TodayScreenS7Test textColor pattern).
        // The month grid is hidden in Week mode (PO, 2026-12-13),
        // but a day number can still repeat across the strip and
        // the day section, so a single-node lookup may be
        // ambiguous — assert EVERY matching node is one line; the
        // strip's nodes are among them, so a Sunday wrap still
        // fails here.
        (dayNames + dayNumbers).forEach { text ->
            val nodes = composeRule.onAllNodesWithText(text, useUnmergedTree = true)
            val count = nodes.fetchSemanticsNodes().size
            assertTrue("expected '$text' to exist on the strip", count > 0)
            for (i in 0 until count) {
                val results = mutableListOf<TextLayoutResult>()
                nodes[i].performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                    it(results)
                }
                assertTrue(
                    "expected '$text' on one line, got ${results.map { it.lineCount }}",
                    results.isNotEmpty() && results.all { it.lineCount == 1 }
                )
            }
        }
    }

    @Test
    fun `month grid shows Mon to Sun and dots on days with items`() {
        val plusTwo = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 2) }
        val plusTwoStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(plusTwo.time)
        val plusThree = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 3) }
        val plusThreeStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(plusThree.time)
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                daysWithItems = setOf(startOfDayMillis(plusTwo.timeInMillis))
            )
        }
        composeRule.waitForIdle()
        // Weekday header, Monday first.
        listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach { label ->
            composeRule.onNodeWithText(label).assertExists()
        }
        // The note under the grid (prototype-verbatim).
        composeRule.onNodeWithText("Weeks run Monday–Sunday. Dots mark days with tasks or events.").assertExists()
        // The dot lives inside the clickable day cell, so
        // Modifier.clickable merges it out of the merged tree (the
        // S6-3 lesson) — read it from the unmerged tree. The
        // assertDoesNotExist needs it too: a merged-tree lookup
        // would pass even if a dot existed.
        composeRule.onNodeWithTag("calendar_month_dot_$plusTwoStr", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("calendar_month_dot_$plusThreeStr", useUnmergedTree = true).assertDoesNotExist()
    }

    /**
     * The tap target must NOT sit in the grid's last row. Row-6
     * diagnosis, proven by merge run 1132 (attempts 1+2): PR #157
     * fixed this as "cross-week" — that was CONFOUNDED, every
     * cross-week target was coincidentally a last-row (row 6)
     * target. All 7 failures (Sat 28 Nov runs 1063×2, 1064, 1065,
     * 1066 + Mon 30 Nov run 1132×2) had row-6 targets (Nov 30 /
     * Dec 2); all passes were row ≤5 (Nov 27/28/29). Geometry: row 6
     * sits ~434–478dp down a verticalScroll screen; Robolectric's
     * default viewport is 320×470dp, so a click on a row-6 cell lands
     * silently as a no-op (selectedDay stays on today; no exception).
     * The target is therefore the last in-month day of the current
     * Mon–Sun week that is NOT in the last row and NOT today (today
     * would pass vacuously — LaunchedEffect fires onSelectDay(today)
     * on composition). Degenerate week (the last-row week of a 6-row
     * month, e.g. Mon 30 Nov 2026: the week's only in-month day IS
     * row 6): fall back to the week's last day that isn't today — a
     * trailing day in the SAME week, so still no week jump — and the
     * tall viewport below makes the row-6 click land. The product's
     * cross-week jump (jumpToDay weekOffset/index) is correct on
     * paper and is NOT assertable in CI, so it is verified on a real
     * device instead (Phase 3 checklist A-8). The assertion is
     * unchanged: the tapped day must be exactly the selected day.
     */
    @Test
    @Config(qualifiers = "w360dp-h1000dp")
    fun `tapping a grid day selects it`() {
        // Last in-month day of this week, skipping the last row and
        // today itself; see the KDoc above for why.
        val today = Calendar.getInstance()
        val todayStart = startOfDayMillis(today.timeInMillis)
        val cells = monthGridCells(today.timeInMillis)
        val lastRow = cells.size / 7 - 1
        val weekStart = startOfWeekMillis(today.timeInMillis)
        var targetMillis: Long? = null
        for (offset in 6 downTo 0) {
            val day = startOfDayMillis(weekStart + offset * 24 * 60 * 60 * 1000L)
            val index = cells.indexOfFirst { it.dayStartMillis == day }
            if (index >= 0 && cells[index].isInMonth && day != todayStart &&
                index / 7 < lastRow
            ) {
                targetMillis = day
                break
            }
        }
        // Degenerate week: the week's only in-month day is row 6 (or
        // today) — take the week's last day that isn't today. A
        // trailing day is clickable (every grid cell is) and in the
        // same week, so the tap still proves the selection moves.
        if (targetMillis == null) {
            for (offset in 6 downTo 0) {
                val day = startOfDayMillis(weekStart + offset * 24 * 60 * 60 * 1000L)
                if (day != todayStart) {
                    targetMillis = day
                    break
                }
            }
        }
        val target = Calendar.getInstance().apply { timeInMillis = targetMillis ?: todayStart }
        val targetStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(target.time)
        var selectedDay = -1L
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                onSelectDay = { selectedDay = it }
            )
        }
        composeRule.waitForIdle()
        // performClick, not performSemanticsAction: the semantics
        // action does not reliably deliver the click for a same-week
        // grid-day tap — the identical tap timed out twice on CI
        // (runs 45799918492, 45803759272), while the same tap with
        // performClick passed on run 45803759272 and a cross-week
        // semantics-action tap also passed there. It is a harness
        // delivery quirk, not a product defect: the same onDayClick
        // → jumpToDay → LaunchedEffect chain moves the selection in
        // all three cases. performClick is also the path the
        // sync-pill and seg tests use on this screen. The selection
        // assertion below is unchanged.
        composeRule.onNodeWithTag("calendar_month_day_$targetStr").performClick()
        // Stuck-state failure message (restored — c4a57db removed the
        // probe version once the cause was thought known; the cause
        // turned out to be the last row, not cross-week, so the
        // message earns its keep): selectedDay -1L = onSelectDay
        // never fired at all; selectedDay == today = the effect fired
        // on composition but the tap never changed the selection;
        // selectedDay == the expected day = the comparison itself is
        // wrong.
        var reached = false
        try {
            composeRule.waitUntil(timeoutMillis = 5_000) {
                selectedDay != -1L &&
                    startOfDayMillis(selectedDay) == startOfDayMillis(target.timeInMillis)
            }
            reached = true
        } catch (_: Throwable) {
            // Timeout: fall through to the failure below.
            // Throwable, not Exception: ComposeTimeoutException is an
            // AssertionError (an Error), so `catch (_: Exception)` let
            // it escape and the stuck-state message never appeared
            // (run 1065).
        }
        val stuckDay = if (selectedDay == -1L) "never-called" else dateStringOf(selectedDay)
        assertTrue(
            "Grid-day tap stuck: selectedDay=$stuckDay expected=$targetStr",
            reached
        )
    }

    // Month-grid math (pure — no Compose needed): the Monday-start
    // grid, pinned for a Sunday-start month, a Monday-start month
    // and a short February.

    @Test
    fun `month grid math November 2026 starts on Sunday with six leading days`() {
        val november = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 15, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val cells = monthGridCells(november)
        // 6 leading (Mon 26 Oct – Sat 31 Oct) + 30 November days = 36,
        // padded to 42 (6 whole weeks).
        assertEquals(42, cells.size)
        assertEquals(26, cells.first().dayOfMonth)
        assertFalse(cells.first().isInMonth)
        assertEquals(1, cells[6].dayOfMonth)
        assertTrue(cells[6].isInMonth)
        assertEquals(30, cells[35].dayOfMonth)
        assertTrue(cells[35].isInMonth)
        assertEquals(6, cells[41].dayOfMonth)
        assertFalse(cells[41].isInMonth)
        assertEquals(42, cells.map { it.dayStartMillis }.toSet().size)
    }

    @Test
    fun `month grid math a Monday-start month has no leading days`() {
        val september = Calendar.getInstance().apply {
            set(2025, Calendar.SEPTEMBER, 10, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val cells = monthGridCells(september)
        // 0 leading + 30 days = 30, padded to 35 (5 whole weeks).
        assertEquals(35, cells.size)
        assertEquals(1, cells.first().dayOfMonth)
        assertTrue(cells.first().isInMonth)
        assertEquals(5, cells.last().dayOfMonth)
        assertFalse(cells.last().isInMonth)
    }

    @Test
    fun `month grid math February 2026 is five weeks`() {
        val february = Calendar.getInstance().apply {
            set(2026, Calendar.FEBRUARY, 14, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val cells = monthGridCells(february)
        // Feb 1 2026 is a Sunday: 6 leading + 28 = 34, padded to 35.
        assertEquals(35, cells.size)
        assertEquals(26, cells.first().dayOfMonth)
        assertFalse(cells.first().isInMonth)
        assertEquals(1, cells[6].dayOfMonth)
        assertTrue(cells[6].isInMonth)
        assertEquals(28, cells[33].dayOfMonth)
        assertTrue(cells[33].isInMonth)
    }

    // ------------------------------------------------------ Sprint 7-2b (Calendar-2)

    @Test
    fun `day event row shows the prototype kv shape`() {
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleEvent()),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        // The row keeps its tag; the Google marker is now a tagchip
        // ("Google Calendar event"), not the old "· Google Calendar"
        // inline text; the location survives in the meta row.
        composeRule.onNodeWithTag("schedule_event_e1").assertExists()
        composeRule.onNodeWithText("Google Calendar event").assertExists()
        composeRule.onNodeWithText("· Google Calendar").assertDoesNotExist()
        composeRule.onNodeWithText("Room 4B").assertExists()
        // The meta time appears exactly twice: the row AND the hour
        // grid block (same event, same range). One would mean the row
        // lost its time.
        assertEquals(
            2,
            composeRule.onAllNodesWithText("10:00 – 11:00 AM")
                .fetchSemanticsNodes().size
        )
    }

    @Test
    fun `group event row shows the group tagchip and no delete button`() {
        val start = todayAt(17)
        val groupEvent = CalendarEventEntity(
            id = "e3",
            userId = "test-user-1",
            title = "DIU class group meeting",
            startEpochMillis = start,
            endEpochMillis = start + 60 * 60 * 1000L,
            eventType = "MEETING",
            groupId = "g1"
        )
        composeRule.setContent {
            CalendarScreen(
                events = listOf(groupEvent),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true,
                groupNames = mapOf("g1" to "DIU class group")
            )
        }
        composeRule.onNodeWithTag("schedule_event_e3").assertExists()
        // The group name is a cream grp tagchip in the meta row now,
        // not the separate badge below it. Exact match: the title is
        // "DIU class group meeting", a different node.
        composeRule.onNodeWithText("DIU class group").assertExists()
        // Group rows are never deleted from here (established rule):
        // with only a group event on screen, no delete button exists.
        composeRule.onNodeWithContentDescription("Delete event").assertDoesNotExist()
    }

    @Test
    fun `suggested slot card carries the Schedule a task section title`() {
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleEvent()),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        // The prototype's section title, above the card; the card's
        // own copy and its Block time button are unchanged.
        composeRule.onNodeWithText("Schedule a task").assertExists()
        composeRule.onNodeWithText("SUGGESTED FOCUS TIME").assertExists()
        composeRule.onNodeWithText("Block time").assertExists()
    }

    // ------------------------------------------------------ Design fix 5

    private fun sampleTask(
        id: String,
        dueHour: Int,
        dueMinute: Int = 0,
        estimate: Int? = 45,
    ) = TaskEntity(
        id = id,
        userId = "test-user-1",
        title = id,
        dueDateEpochMillis = todayAt(dueHour, dueMinute),
        estimatedMinutes = estimate,
    )

    private fun dayTitleOf(millis: Long): String =
        SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(Date(millis))

    @Test
    fun `day title is the selected day not UP NEXT`() {
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleEvent()),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        composeRule.onNodeWithText(dayTitleOf(System.currentTimeMillis())).assertExists()
        composeRule.onNodeWithText("UP NEXT").assertDoesNotExist()
        composeRule.onNodeWithText("Schedule · 1 items").assertDoesNotExist()
    }

    @Test
    fun `day task rows show the estimate chip and the time range`() {
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleEvent()),
                stripTasks = listOf(sampleTask("groceries", 10, 30, 45)),
                placedTasks = emptyList(),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        // The row keeps its tag; the chip carries the estimate, the
        // meta the due time to due + estimate. The strip task renders
        // in no hour-grid block, so the range appears exactly once.
        composeRule.onNodeWithTag("calendar_task_row_groceries").assertExists()
        composeRule.onNodeWithText("Task · 45 min").assertExists()
        composeRule.onNodeWithText("10:30 – 11:15 AM").assertExists()
        // The event row still renders alongside, in time order.
        composeRule.onNodeWithTag("schedule_event_e1").assertExists()
    }

    @Test
    fun `day task row without an estimate invents no minutes`() {
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                stripTasks = listOf(sampleTask("call-tasnim", 17, 0, null)),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        composeRule.onNodeWithTag("calendar_task_row_call-tasnim").assertExists()
        // The chip reads bare "Task" and the meta only the start time.
        // "5:00 PM" also appears on the strip card's due label, so a
        // global text search matches two nodes — scope it to the row.
        // The row is a merged clickable node (tag + texts merged in),
        // so the tag and the meta text match the same node.
        composeRule.onNodeWithText("Task").assertExists()
        composeRule.onNode(
            hasTestTag("calendar_task_row_call-tasnim") and hasText("5:00 PM", substring = true)
        ).assertExists()
        composeRule.onNodeWithText("Task · 30 min").assertDoesNotExist()
        composeRule.onNodeWithText("Task · 45 min").assertDoesNotExist()
    }

    @Test
    fun `tapping a day task row opens its detail`() {
        var opened: String? = null
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                stripTasks = listOf(sampleTask("groceries", 10, 30, 45)),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true,
                onTaskClick = { opened = it.id }
            )
        }
        composeRule.onNodeWithTag("calendar_task_row_groceries").performScrollTo()
        composeRule.onNodeWithTag("calendar_task_row_groceries").performClick()
        assertEquals("groceries", opened)
    }

    // ------------------------------------------------- Design fix 16 (C7/C8/C9)

    @Test
    fun `cross-meridiem range keeps both meridiems in row and grid`() {
        val start = todayAt(11, 30)
        val event = CalendarEventEntity(
            id = "e2",
            userId = "test-user-1",
            title = "Cross noon",
            startEpochMillis = start,
            endEpochMillis = start + 60 * 60 * 1000L,
            eventType = "MEETING"
        )
        composeRule.setContent {
            CalendarScreen(
                events = listOf(event),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        // Row AND grid block, same string — one would mean a site
        // still formats the range the old way.
        assertEquals(
            2,
            composeRule.onAllNodesWithText("11:30 AM – 12:30 PM")
                .fetchSemanticsNodes().size
        )
    }

    @Test
    fun `suggested focus row shows the range with one meridiem`() {
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleEvent()),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        composeRule.onNodeWithText("2:00 – 2:45 PM").assertExists()
    }

    @Test
    fun `blocked suggested focus row keeps the Blocked prefix`() {
        val start = todayAt(14, 15)
        val blocking = CalendarEventEntity(
            id = "e4",
            userId = "test-user-1",
            title = "Overlapping call",
            startEpochMillis = start,
            endEpochMillis = start + 45 * 60 * 1000L,
            eventType = "MEETING"
        )
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleEvent(), blocking),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        composeRule.onNodeWithText("Blocked: 2:00 – 2:45 PM").assertExists()
    }

    @Test
    fun `edit dialog schedule summary uses the one-meridiem range`() {
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleEvent()),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        composeRule.onNodeWithTag("schedule_event_e1").performScrollTo()
        composeRule.onNodeWithTag("schedule_event_e1").performClick()
        // Edit prefills 10:00 for 60 min — deterministic, unlike the
        // add dialog's now+1 default.
        composeRule.onNodeWithText("Slot: 10:00 – 11:00 AM (60 min)").assertExists()
    }

    @Test
    fun `empty day and empty week show no empty-state line`() {
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                suggestedSlot = null,
                isCalendarConnected = true
            )
        }
        composeRule.onNodeWithText(dayTitleOf(System.currentTimeMillis())).assertExists()
        composeRule.onNodeWithText("No items scheduled for this day.").assertDoesNotExist()
        // Design Batch 5 (D5): with no suggested slot the Schedule
        // card still renders (intro + note, existing strings); the
        // suggested-focus row alone is absent.
        composeRule.onNodeWithText("Schedule a task").assertExists()
        composeRule.onNodeWithText("Drag a task into a free slot — or tap a task, then tap a slot.").assertExists()
        composeRule.onNodeWithText("SUGGESTED FOCUS TIME").assertDoesNotExist()
        // The week card only renders in Week mode — switch to it so
        // the absence is a real assertion, not a trivial one.
        composeRule.onNodeWithTag("calendar_view_week").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Nothing scheduled this week.").assertDoesNotExist()
    }

    @Test
    fun `connect and sync card is gone when connected`() {
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                suggestedSlot = null,
                isCalendarConnected = true
            )
        }
        composeRule.onNodeWithText("Calendar synced").assertDoesNotExist()
        composeRule.onNodeWithText("Sync now").assertDoesNotExist()
    }

    @Test
    fun `connect and sync card is gone when disconnected`() {
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                suggestedSlot = null,
                isCalendarConnected = false
            )
        }
        composeRule.onNodeWithText("Bring your calendar in").assertDoesNotExist()
        composeRule.onNodeWithText("Allow access").assertDoesNotExist()
    }

    @Test
    fun `time grid headings are gone but the grid still renders`() {
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleEvent()),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        composeRule.onNodeWithText("TIME GRID").assertDoesNotExist()
        composeRule.onNodeWithText("Your day, hour by hour").assertDoesNotExist()
        composeRule.onNodeWithTag("grid_event_e1").assertExists()
    }

    @Test
    fun `header add button opens the schedule event dialog`() {
        composeRule.setContent {
            CalendarScreen(
                events = listOf(sampleEvent()),
                suggestedSlot = sampleSlot(),
                isCalendarConnected = true
            )
        }
        composeRule.onNodeWithContentDescription("Add event").assertExists()
        composeRule.onNodeWithTag("calendar_add_event_button").performClick()
        composeRule.onNodeWithText("Schedule Event").assertIsDisplayed()
    }

    @Test
    fun `single times still carry their meridiem`() {
        val monday = startOfWeekMillis(System.currentTimeMillis())
        val mondayNine = monday + 9 * 60 * 60_000L
        val expectedKv = SimpleDateFormat("EEE d", Locale.getDefault())
            .format(Date(mondayNine)) + " · 9:00 AM"
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                suggestedSlot = sampleSlot(),
                freeSlotStarts = listOf(todayAt(15)),
                weekItems = listOf(
                    CalendarWeekItem(mondayNine, "Team standup", isEvent = true)
                ),
                isCalendarConnected = true
            )
        }
        composeRule.onNodeWithText("3:00 PM — free slot").assertExists()
        composeRule.onNodeWithTag("calendar_view_week").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(expectedKv).assertExists()
    }

    @Test
    fun `week card shows in Week mode only with event suffix`() {
        val monday = startOfWeekMillis(System.currentTimeMillis())
        val weekItems = listOf(
            CalendarWeekItem(monday + 9 * 60 * 60_000L, "Team standup", isEvent = true),
            CalendarWeekItem(monday + 2 * 24 * 60 * 60_000L + 10 * 60 * 60_000L + 30 * 60_000L, "Buy groceries", isEvent = false),
        )
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                weekItems = weekItems,
                isCalendarConnected = true
            )
        }
        composeRule.waitForIdle()
        // Month mode: no card at all.
        composeRule.onNodeWithTag("calendar_week_card").assertDoesNotExist()
        composeRule.onNodeWithTag("calendar_view_week").performClick()
        composeRule.waitForIdle()
        // Week mode: the card, its title, the event with its
        // " (event)" suffix and the task without one.
        composeRule.onNodeWithTag("calendar_week_card").assertExists()
        composeRule.onNodeWithText("Week of", substring = true).assertExists()
        composeRule.onNodeWithText("Team standup (event)").assertExists()
        composeRule.onNodeWithText("Buy groceries").assertExists()
        composeRule.onNodeWithText("Buy groceries (event)").assertDoesNotExist()
    }

    @Test
    fun `schedule card shows chips slots and note`() {
        val slot0 = todayAt(14)
        val slot1 = todayAt(15)
        val slot2 = todayAt(16)
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                stripTasks = listOf(sampleTask("bill", 12, 0, 30), sampleTask("ticket", 13, 0, 30)),
                suggestedSlot = sampleSlot(),
                freeSlotStarts = listOf(slot0, slot1, slot2),
                isCalendarConnected = true
            )
        }
        // The prototype's intro and note, verbatim.
        composeRule.onNodeWithText("Drag a task into a free slot — or tap a task, then tap a slot.").assertExists()
        composeRule.onNodeWithText("Free slots come from your calendar — busy times are never offered.").assertExists()
        // The dragchips (strip tasks) and the three slot buttons.
        composeRule.onNodeWithTag("schedule_chip_bill").assertExists()
        composeRule.onNodeWithTag("schedule_chip_ticket").assertExists()
        composeRule.onNodeWithText("2:00 PM — free slot").assertExists()
        composeRule.onNodeWithText("3:00 PM — free slot").assertExists()
        composeRule.onNodeWithText("4:00 PM — free slot").assertExists()
        // The established suggested row + Block time stay.
        composeRule.onNodeWithText("SUGGESTED FOCUS TIME").assertExists()
        composeRule.onNodeWithText("Block time").assertExists()
    }

    @Test
    fun `tap-tap schedules the selected chip at the tapped slot`() {
        val slot0 = todayAt(14)
        val slot1 = todayAt(15)
        val slot2 = todayAt(16)
        val bill = sampleTask("bill", 12, 0, 30)
        val drops = mutableListOf<Pair<TaskEntity, Long>>()
        composeRule.setContent {
            CalendarScreen(
                events = emptyList(),
                stripTasks = listOf(bill, sampleTask("ticket", 13, 0, 30)),
                suggestedSlot = sampleSlot(),
                freeSlotStarts = listOf(slot0, slot1, slot2),
                isCalendarConnected = true,
                onDropTask = { task, slot -> drops.add(task to slot) }
            )
        }
        // No chip selected: a slot tap schedules nothing.
        composeRule.onNodeWithTag("schedule_slot_0").performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(drops.isEmpty())
        // Chip tap selects, slot tap schedules through the drop path.
        // Semantics actions, not performClick: the card sits below the
        // fold and the chip is inside a horizontalScroll row, where
        // performScrollTo leaves the bounds stale (the S12 lesson).
        composeRule.onNodeWithTag("schedule_chip_bill").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithTag("schedule_slot_0").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(bill to slot0), drops)
    }
}
