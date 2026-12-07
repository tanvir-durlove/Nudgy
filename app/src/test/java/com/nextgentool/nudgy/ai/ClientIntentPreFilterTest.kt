package com.nextgentool.nudgy.ai

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.MemoryRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.startOfDayMillis
import com.nextgentool.nudgy.ui.screens.ChatActionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * Sprint 0 test harness — parser / time-logic cases FIRST (test before
 * the parser is rewritten in Sprint 3).
 *
 * Covers the exact bugs that shipped before (2026-11-11 diagnosis):
 *  - a bare hour defaulted to AM ("3 PM doctor" became a 3 AM task)
 *  - Bengali date words ("কালকে") leaked into titles
 *  - a schedule with no time invented one instead of asking
 *  - the reply showed the reminder time (2h before) instead of the
 *    event time
 *
 * Setup: Robolectric + in-memory Room, real repositories, real intent
 * bank asset (context.assets). No Firestore user is signed in, so the
 * cloud-sync paths must no-op; if a creation test ever fails on the
 * sync path, the fix is a guard/fake in the repository — never delete
 * the test.
 *
 * DRAFT: not yet compiled — CI must go green before merge (workflow
 * trigger widening is a separate morning decision).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ClientIntentPreFilterTest {

    private lateinit var db: NudgyDatabase
    private lateinit var preFilter: ClientIntentPreFilter
    private lateinit var tasks: TaskRepository
    private lateinit var calendar: CalendarRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        tasks = TaskRepository(context, db)
        calendar = CalendarRepository(context, db)
        val memories = MemoryRepository(context, db)
        preFilter = ClientIntentPreFilter(tasks, calendar, memories, context.assets)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun hourOf(millis: Long): Int =
        Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.HOUR_OF_DAY)

    // ---- Parser fixes A1/A2/A3 (2026-12-04) ----

    /** Seeds an ACTIVE task via the real repository (no cloud sync in
     *  tests — the cloud paths no-op without a signed-in user). Due
     *  at noon so the +2h default never rolls the day. */
    private suspend fun seedTask(title: String, dueInDays: Int = 0) =
        tasks.createTask(
            userId = "test-user",
            title = title,
            dueEpochMillis = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, dueInDays)
                set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        )

    /** Whole days from today (midnight) to [millis] (midnight).
     *  Steps calendar days instead of dividing by 86_400_000, so a
     *  DST transition never skews the count. */
    private fun dayOffsetOf(millis: Long): Int {
        val cursor = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val target = Calendar.getInstance().apply {
            timeInMillis = millis
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        var offset = 0
        while (cursor.before(target) && offset < 400) {
            cursor.add(Calendar.DAY_OF_YEAR, 1); offset++
        }
        while (cursor.after(target) && offset > -400) {
            cursor.add(Calendar.DAY_OF_YEAR, -1); offset--
        }
        return offset
    }

    /** The Friday offset the A3 resolver must produce: the next
     *  Friday, or today when today IS Friday — except after 22:00,
     *  when the token-less +2h clock lands past midnight and the
     *  draft rolls one day forward (the same backstop as a plain
     *  "call mom" late at night). */
    private fun expectedFridayOffset(now: Calendar): Int {
        val base = (Calendar.FRIDAY - now.get(Calendar.DAY_OF_WEEK) + 7) % 7
        return if (base == 0 && now.get(Calendar.HOUR_OF_DAY) >= 22) 1 else base
    }

    @Test
    fun `bare hour asks AM or PM in English and creates nothing`() = runTest {
        val result = preFilter.tryHandle("test-user", "call tasnim at 5", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertNull(handled.createdTask)
        assertNull(handled.createdEvent)
        assertTrue(handled.responseText.contains("AM or PM"))
        assertEquals(listOf("5 AM", "5 PM"), handled.quickSuggestions)
    }

    @Test
    fun `bare hour asks AM or PM in Bengali and creates nothing`() = runTest {
        val result = preFilter.tryHandle("test-user", "কাল ৩টায় ডাক্তার", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertNull(handled.createdTask)
        assertNull(handled.createdEvent)
        assertTrue(handled.responseText.contains("সকাল নাকি বিকেল"))
    }

    // Sprint 3-2 (Q2 = (a)) — draft-then-confirm: these two tests used
    // to assert immediate creation. The parse now returns a
    // PendingDraft with NOTHING in the DB; the task exists only after
    // confirmDraft. The reason is the point of the sprint: a wrong
    // parse must never silently create a wrong task.

    @Test
    fun `explicit PM drafts a task at 17_00 and creates it only on confirm`() = runTest {
        val result = preFilter.tryHandle("test-user", "call tasnim at 5pm", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertFalse(result.previewText.contains("AM or PM"))
        assertEquals(17, hourOf(draft.startEpochMillis))
        assertTrue(draft.title.contains("tasnim", ignoreCase = true))
        // Nothing is created until Confirm.
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
        val confirmed = preFilter.confirmDraft("test-user", draft)
        assertTrue(confirmed is PreFilterResult.Handled)
        val handled = confirmed as PreFilterResult.Handled
        assertNotNull(handled.createdTask)
        assertEquals(17, hourOf(handled.createdTask!!.dueDateEpochMillis))
        assertTrue(handled.createdTask.title.contains("tasnim", ignoreCase = true))
    }

    @Test
    fun `explicit AM drafts a task in the future and creates it only on confirm`() = runTest {
        val result = preFilter.tryHandle("test-user", "call tasnim at 5am", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(5, hourOf(draft.startEpochMillis))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
        val confirmed = preFilter.confirmDraft("test-user", draft)
        val handled = confirmed as PreFilterResult.Handled
        assertNotNull(handled.createdTask)
        assertEquals(5, hourOf(handled.createdTask!!.dueDateEpochMillis))
        assertTrue(handled.createdTask.dueDateEpochMillis > System.currentTimeMillis())
    }

    @Test
    fun `Bengali date word is stripped from the title`() = runTest {
        val result =
            preFilter.tryHandle("test-user", "কালকে ৫টায় তাসনিমকে কল করো", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertNull(handled.createdTask)
        assertTrue(handled.responseText.contains("তাসনিম"))
        assertFalse(handled.responseText.contains("কালকে"))
    }

    @Test
    fun `schedule with no time asks for the time instead of inventing one`() = runTest {
        val result = preFilter.tryHandle("test-user", "schedule appointment", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertNull(handled.createdTask)
        assertNull(handled.createdEvent)
        assertTrue(handled.responseText.contains("What time"))
    }

    // Device feedback 2026-11-21 (ci-677) — a time-less REMINDER
    // silently defaulted to today 15:00 ("তাসনিমকে কল করো" got a
    // 3 PM card instead of a question). Same never-guess rule as
    // SCHEDULE: ask, create nothing. A reminder WITH a time still
    // drafts at that time (pinned by "reminder draft creates
    // nothing until confirmed" below).
    @Test
    fun `reminder with no time asks for the time instead of inventing 3pm`() = runTest {
        val result = preFilter.tryHandle("test-user", "remind me to buy milk", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertNull(handled.createdTask)
        assertNull(handled.createdEvent)
        assertTrue(handled.responseText.contains("What time"))
    }

    @Test
    fun `bengali reminder with no time asks for the time instead of inventing 3pm`() = runTest {
        val result = preFilter.tryHandle("test-user", "দুধ কিনতে মনে করিয়ে দিও", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertNull(handled.createdTask)
        assertNull(handled.createdEvent)
        assertTrue(handled.responseText.contains("কয়টায়"))
    }

    // Device feedback 2026-11-21 — follow-on: the bare TASK_CREATE
    // bank entries ("buy milk" etc., added so a bare to-do drafts as
    // a task instead of asking) outscore the REMINDER docs for
    // "set a reminder to buy milk" at the bank level, so the
    // explicit-phrase shortcut must catch that family first — the
    // reminder still asks, never drafts.
    @Test
    fun `set a reminder with no time asks for the time instead of drafting as a task`() = runTest {
        val result = preFilter.tryHandle("test-user", "set a reminder to buy milk", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertNull(handled.createdTask)
        assertNull(handled.createdEvent)
        assertTrue(handled.responseText.contains("What time"))
    }

    // Device feedback 2026-11-21 — follow-on: a bare to-do with no
    // reminder wording is a TASK, not a reminder — it drafts at the
    // intended TASK default (now+2h) instead of asking for a time.
    // This is what keeps the voice brain dump drafting "buy milk".
    @Test
    fun `bare to-do buy milk drafts as a task instead of asking for a time`() = runTest {
        val result = preFilter.tryHandle("test-user", "buy milk", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertTrue(draft.title.contains("buy milk", ignoreCase = true))
    }

    // Sprint 3-0 — branch coverage for the paths the ChatViewModel
    // send pipeline now exercises (query / focus / plan / memory /
    // clear / complete). The 6 original tests only covered the parser
    // bugs; these pin the branches the chat actually answers with.

    // Sprint 3-6 — the old "plan my day" summary branch (branch 8)
    // is DELETED: the phrase now really plans the day, and the
    // behaviour lives in ChatViewModel (DayPlanCommandParser +
    // handleAutoScheduleCommand), tested in ChatViewModelTest
    // ("plan my day previews focus slots and creates nothing yet").
    // tryHandle("plan my day") no longer answers with a focus
    // proposal — the ViewModel intercepts it first, so no prefilter
    // test pins it here.

    @Test
    fun `find free time proposes a focus slot without creating an event`() = runTest {
        val result = preFilter.tryHandle("test-user", "find free time", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertNull(handled.createdEvent)
        assertEquals(ChatActionType.FOCUS_TIME_PROPOSAL, handled.actionType)
        assertNotNull(handled.focusStartMillis)
        assertNotNull(handled.focusEndMillis)
        assertTrue(handled.responseText.contains("free focus time"))
    }

    @Test
    fun `block focus time drafts the focus event and creates it only on confirm`() = runTest {
        val result = preFilter.tryHandle("test-user", "block 45m focus", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.FOCUS_EVENT, draft.kind)
        assertTrue(draft.title.contains("Focus"))
        val today = startOfDayMillis(System.currentTimeMillis())
        assertTrue(calendar.observeEventsForDay("test-user", today).first().isEmpty())
        val confirmed = preFilter.confirmDraft("test-user", draft)
        val handled = confirmed as PreFilterResult.Handled
        assertNotNull(handled.createdEvent)
        assertTrue(handled.createdEvent!!.title.contains("Focus"))
    }

    @Test
    fun `remember that stores a memory and recall reads it back`() = runTest {
        val saved = preFilter.tryHandle(
            "test-user", "remember that I like morning workouts", emptyList(), emptyList()
        )
        assertTrue(saved is PreFilterResult.Handled)
        assertTrue((saved as PreFilterResult.Handled).responseText.contains("saved"))
        val recalled = preFilter.tryHandle(
            "test-user", "what do you remember about me", emptyList(), emptyList()
        )
        assertTrue(recalled is PreFilterResult.Handled)
        assertTrue((recalled as PreFilterResult.Handled).responseText.contains("morning workouts"))
    }

    @Test
    fun `show todays tasks lists the created task`() = runTest {
        val drafted = preFilter.tryHandle("test-user", "call tasnim at 5pm", emptyList(), emptyList())
        assertTrue(drafted is PreFilterResult.PendingDraft)
        preFilter.confirmDraft("test-user", (drafted as PreFilterResult.PendingDraft).draft)
        val todayTasks = tasks.getAllTasksOnce("test-user")
        assertEquals(1, todayTasks.size)
        val result = preFilter.tryHandle("test-user", "show today's tasks", todayTasks, emptyList())
        assertTrue(result is PreFilterResult.Handled)
        assertTrue((result as PreFilterResult.Handled).responseText.contains("tasnim", ignoreCase = true))
    }

    @Test
    fun `complete then clear completed removes the task`() = runTest {
        val drafted = preFilter.tryHandle("test-user", "call tasnim at 5pm", emptyList(), emptyList())
        preFilter.confirmDraft("test-user", (drafted as PreFilterResult.PendingDraft).draft)
        val todayTasks = tasks.getAllTasksOnce("test-user")
        assertEquals(1, todayTasks.size)
        val completed = preFilter.tryHandle("test-user", "complete task tasnim", todayTasks, emptyList())
        assertTrue(completed is PreFilterResult.Handled)
        assertTrue((completed as PreFilterResult.Handled).responseText.contains("completed"))
        assertTrue(tasks.getAllTasksOnce("test-user").single().isCompleted)
        // A7 — clearing is a two-step flow now: the first message only
        // ASKS (the count is in the question) and deletes nothing yet.
        val asked = preFilter.tryHandle("test-user", "clear completed tasks", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        assertTrue((asked as PreFilterResult.Handled).responseText.contains("Clear 1 completed task? Reply yes to confirm."))
        assertEquals(1, tasks.getAllTasksOnce("test-user").size)
        val cleared = preFilter.tryHandle("test-user", "yes", emptyList(), emptyList())
        assertTrue(cleared is PreFilterResult.Handled)
        assertTrue((cleared as PreFilterResult.Handled).responseText.contains("cleared"))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    // Sprint 3-2 — draft-then-confirm coverage for every refactored
    // creation branch: the parse returns a PendingDraft, the DB stays
    // empty until confirmDraft, and confirm saves exactly the draft.

    @Test
    fun `schedule draft creates nothing until confirmed`() = runTest {
        val result = preFilter.tryHandle(
            "test-user", "schedule meeting with team tomorrow at 2pm", emptyList(), emptyList()
        )
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.SCHEDULE, draft.kind)
        assertTrue(draft.title.contains("team", ignoreCase = true))
        assertEquals(14, hourOf(draft.startEpochMillis))
        val tomorrow = startOfDayMillis(System.currentTimeMillis() + 86_400_000L)
        assertTrue(calendar.observeEventsForDay("test-user", tomorrow).first().isEmpty())
        val confirmed = preFilter.confirmDraft("test-user", draft)
        val handled = confirmed as PreFilterResult.Handled
        assertNotNull(handled.createdEvent)
        assertEquals(14, hourOf(handled.createdEvent!!.startEpochMillis))
        assertTrue(handled.createdEvent.title.contains("team", ignoreCase = true))
    }

    @Test
    fun `reminder draft creates nothing until confirmed`() = runTest {
        val result = preFilter.tryHandle(
            // NOTE: no "call" verb here — "remind me to call mom"
            // routes to TASK by design (the call-task shortcut runs
            // before the reminder shortcut; a call to a person is a
            // task). "buy milk" reaches the REMINDER branch.
            "test-user", "remind me to buy milk at 6pm", emptyList(), emptyList()
        )
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.REMINDER, draft.kind)
        assertTrue(draft.title.contains("milk", ignoreCase = true))
        assertEquals(18, hourOf(draft.startEpochMillis))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
        val confirmed = preFilter.confirmDraft("test-user", draft)
        val handled = confirmed as PreFilterResult.Handled
        assertNotNull(handled.createdTask)
        assertEquals(18, hourOf(handled.createdTask!!.dueDateEpochMillis))
    }

    @Test
    fun `event fallback drafts the appointment and creates it only on confirm`() = runTest {
        // NOTE: reaching step 4 needs a genuine matcher MISS (score
        // < 0.30). Short English phrases with a time token all score
        // 0.42+ — "Gym session tomorrow at 6am" (0.46) and "Workout
        // tomorrow at 6am" (0.45) are both caught by the bank (step 3).
        // This Bengali phrase scores 0.27 on a faithful replica of
        // IntentBankMatcher (TF-IDF cosine, same tokenize + nukta fold),
        // so the matcher abstains and the step-4 fallback fires. The
        // "gym" keeps hasActionContext true. "বিকেলে" (with ে) matters:
        // bare "বিকেল" is NOT a bengaliDaypartHour key, so
        // isBareHourToken treats "৪টায়" as a bare hour and step 4 asks
        // instead of drafting — "বিকেলে" resolves it to 16:00. Title
        // keeps "আগামীকাল": step 4's \b-anchored Bengali strip does not
        // match on the JVM (Robolectric) — pre-existing quirk.
        val result = preFilter.tryHandle(
            "test-user", "আগামীকাল বিকেলে ৪টায় সাঁতার কাটতে যাব gym-এ বন্ধুর সাথে", emptyList(), emptyList()
        )
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.SCHEDULE, draft.kind)
        // Step 4 (not step 3): an EVENT on the Personal calendar.
        assertEquals("EVENT", draft.scheduleType)
        assertEquals("Personal", draft.scheduleLocation)
        assertTrue(draft.title.contains("সাঁতার"))
        assertEquals(16, hourOf(draft.startEpochMillis))
        val tomorrow = startOfDayMillis(System.currentTimeMillis() + 86_400_000L)
        assertTrue(calendar.observeEventsForDay("test-user", tomorrow).first().isEmpty())
        val confirmed = preFilter.confirmDraft("test-user", draft)
        val handled = confirmed as PreFilterResult.Handled
        assertNotNull(handled.createdEvent)
        assertEquals(16, hourOf(handled.createdEvent!!.startEpochMillis))
        assertTrue(handled.createdEvent.title.contains("সাঁতার"))
    }

    @Test
    fun `catch-all drafts the task and creates it only on confirm`() = runTest {
        val result = preFilter.tryHandle("test-user", "Go for petrol", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertTrue(draft.title.contains("petrol", ignoreCase = true))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
        val confirmed = preFilter.confirmDraft("test-user", draft)
        val handled = confirmed as PreFilterResult.Handled
        assertNotNull(handled.createdTask)
        assertTrue(handled.createdTask!!.title.contains("petrol", ignoreCase = true))
    }

    @Test
    fun `thirty minute reminder drafts before creating`() = runTest {
        val before = System.currentTimeMillis()
        val result = preFilter.tryHandle(
            "test-user", "Remind me in 30 minutes", emptyList(), emptyList()
        )
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals("Follow-up reminder", draft.title)
        assertTrue(draft.reminderAtDue)
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
        val confirmed = preFilter.confirmDraft("test-user", draft)
        val handled = confirmed as PreFilterResult.Handled
        assertNotNull(handled.createdTask)
        val dueInMinutes = (handled.createdTask!!.dueDateEpochMillis - before) / 60_000L
        assertTrue(dueInMinutes in 29..31)
    }

    @Test
    fun `clarification answer completes through the draft path`() = runTest {
        val asked = preFilter.tryHandle("test-user", "call tasnim at 5", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        assertTrue((asked as PreFilterResult.Handled).responseText.contains("AM or PM"))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
        // The hour answer produces a DRAFT — not a saved task.
        val drafted = preFilter.tryHandle("test-user", "5 PM", emptyList(), emptyList())
        assertTrue(drafted is PreFilterResult.PendingDraft)
        val draft = (drafted as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals(17, hourOf(draft.startEpochMillis))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
        val confirmed = preFilter.confirmDraft("test-user", draft)
        val handled = confirmed as PreFilterResult.Handled
        assertNotNull(handled.createdTask)
        assertEquals(17, hourOf(handled.createdTask!!.dueDateEpochMillis))
    }

    @Test
    fun `guessed kind clarification completes through the draft path`() = runTest {
        val asked = preFilter.tryHandle("test-user", "buy milk 5", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        assertTrue((asked as PreFilterResult.Handled).responseText.contains("AM or PM"))
        val kindAsked = preFilter.tryHandle("test-user", "5 PM", emptyList(), emptyList())
        assertTrue(kindAsked is PreFilterResult.Handled)
        assertTrue((kindAsked as PreFilterResult.Handled).responseText.contains("Task or schedule"))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
        val drafted = preFilter.tryHandle("test-user", "Task", emptyList(), emptyList())
        assertTrue(drafted is PreFilterResult.PendingDraft)
        val draft = (drafted as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals(17, hourOf(draft.startEpochMillis))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
        val confirmed = preFilter.confirmDraft("test-user", draft)
        val handled = confirmed as PreFilterResult.Handled
        assertNotNull(handled.createdTask)
        assertEquals(17, hourOf(handled.createdTask!!.dueDateEpochMillis))
    }

    @Test
    fun `edited draft confirms with the edited values`() = runTest {
        val result = preFilter.tryHandle("test-user", "call tasnim at 5pm", emptyList(), emptyList())
        val draft = (result as PreFilterResult.PendingDraft).draft
        val edited = draft
            .withTitle("Call Tasnim about the launch")
            .withStartTime(draft.startEpochMillis + 60 * 60 * 1000L)
        val confirmed = preFilter.confirmDraft("test-user", edited)
        val handled = confirmed as PreFilterResult.Handled
        assertNotNull(handled.createdTask)
        assertEquals("Call Tasnim about the launch", handled.createdTask!!.title)
        assertEquals(18, hourOf(handled.createdTask.dueDateEpochMillis))
    }

    // ---- Sprint 3-5 — the SUBTASK_SPLIT confirm backstop (feature 20) ----

    @Test
    fun `confirmDraft of a split draft under a subtask creates nothing`() = runTest {
        val parent = tasks.createTask(
            userId = "test-user",
            title = "Plan Diwali party",
            dueEpochMillis = System.currentTimeMillis() + 86_400_000L
        )
        val subtask = tasks.createSubtask(parent.id, "Buy flour")
        // A stale or hostile draft naming a subtask as the parent: the
        // one-level rule is enforced HERE, not only in the ViewModel.
        val draft = ChatDraft(
            kind = DraftKind.SUBTASK_SPLIT,
            title = subtask.title,
            startEpochMillis = System.currentTimeMillis(),
            parentTaskId = subtask.id,
            subtaskTitles = listOf("Weigh the flour", "Sift it")
        )
        val confirmed = preFilter.confirmDraft("test-user", draft)
        val handled = confirmed as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("already a subtask"))
        assertTrue(tasks.observeSubtasks(subtask.id).first().isEmpty())
        assertEquals(1, tasks.observeSubtasks(parent.id).first().size)
    }

    @Test
    fun `confirmDraft of a split draft with no titles creates nothing`() = runTest {
        val parent = tasks.createTask(
            userId = "test-user",
            title = "Plan Diwali party",
            dueEpochMillis = System.currentTimeMillis() + 86_400_000L
        )
        val draft = ChatDraft(
            kind = DraftKind.SUBTASK_SPLIT,
            title = parent.title,
            startEpochMillis = System.currentTimeMillis(),
            parentTaskId = parent.id,
            subtaskTitles = emptyList()
        )
        val confirmed = preFilter.confirmDraft("test-user", draft)
        val handled = confirmed as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("couldn't split"))
        assertTrue(tasks.observeSubtasks(parent.id).first().isEmpty())
    }

    // ---- Sprint 3-7 — Bengali commands route to Command results ----

    private suspend fun commandOfSuspend(text: String): PreFilterResult.Command {
        val result = preFilter.tryHandle("test-user", text, emptyList(), emptyList())
        assertTrue("expected a Command for \"$text\", got $result", result is PreFilterResult.Command)
        return result as PreFilterResult.Command
    }

    @Test
    fun `bengali schedule-word command routes to plan-my-day before the schedule shortcut`() = runTest {
        // "দিনটা শিডিউল করো" carries the schedule word "শিডিউল" —
        // without the parser-first check it would fall into the
        // schedule-word shortcut and draft a SCHEDULE_CREATE. The
        // DayPlan parser owns it first.
        val command = commandOfSuspend("দিনটা শিডিউল করো")
        assertEquals(PrefilterCommand.PLAN_DAY, command.command)
        assertEquals("দিনটা শিডিউল করো", command.prompt)
    }

    @Test
    fun `bengali question-word command routes to priority before the question guard`() = runTest {
        // "কোনটা আগে করবো" starts with the question word "কোন" —
        // without the parser-first check Guard 2 would route it to
        // the LLM fallback instead of the priority handler.
        val command = commandOfSuspend("কোনটা আগে করবো")
        assertEquals(PrefilterCommand.PRIORITY_SORT, command.command)
        assertEquals("কোনটা আগে করবো", command.prompt)
    }

    @Test
    fun `bengali split command routes to a split command`() = runTest {
        val command = commandOfSuspend("পার্টির আয়োজনটা ভেঙে দাও")
        assertEquals(PrefilterCommand.SPLIT_TASK, command.command)
        assertEquals("পার্টির আয়োজনটা ভেঙে দাও", command.prompt)
    }

    @Test
    fun `bank-only bengali phrasings route to commands`() = runTest {
        // The parsers miss all three (see IntentBankMatcherTest) —
        // the bank match is the second net, and the prefilter turns
        // it into a Command the ViewModel can route.
        assertEquals(
            PrefilterCommand.SPLIT_TASK,
            commandOfSuspend("টাস্কটা ভেঙে ছোট ছোট subtask বানিয়ে দাও").command
        )
        assertEquals(
            PrefilterCommand.PLAN_DAY,
            commandOfSuspend("আজকের দিনের সব কাজ সাজাও").command
        )
        assertEquals(
            PrefilterCommand.PRIORITY_SORT,
            commandOfSuspend("আজ সবার আগে কোন কাজটা করবো").command
        )
    }

    @Test
    fun `bengali task creation still drafts and confirm creates it`() = runTest {
        val result = preFilter.tryHandle("test-user", "বাজার করতে হবে", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertTrue(draft.title.contains("বাজার"))
        // Nothing is in the DB yet — draft-then-confirm, as in S3-2.
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
        val confirmed = preFilter.confirmDraft("test-user", draft)
        assertTrue(confirmed is PreFilterResult.Handled)
        val created = tasks.getAllTasksOnce("test-user")
        assertEquals(1, created.size)
        assertTrue(created.single().title.contains("বাজার"))
    }

    // ---- Chat fix (2026-12-03) — per-piece parsing for the typed
    // multi-item split. Each split piece parses on its own, exactly
    // as if the user had typed it alone.

    @Test
    fun `single call piece drafts HIGH with reminder at due and plus two hour default`() = runTest {
        val before = System.currentTimeMillis()
        val result = preFilter.tryHandle("test-user", "Call Tasnim", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals("Call Tasnim", draft.title)
        assertEquals(com.nextgentool.nudgy.data.model.Priority.HIGH, draft.priority)
        assertTrue(draft.reminderAtDue)
        // No time in the piece: the TASK default (now + 2h, minute 0).
        val expectedHour = Calendar.getInstance().apply { timeInMillis = before; add(Calendar.HOUR_OF_DAY, 2) }
            .get(Calendar.HOUR_OF_DAY)
        assertEquals(expectedHour, hourOf(draft.startEpochMillis))
        assertEquals(0, Calendar.getInstance().apply { timeInMillis = draft.startEpochMillis }.get(Calendar.MINUTE))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `bengali go-to piece drafts with the place in the title`() = runTest {
        val result = preFilter.tryHandle("test-user", "আজকে স্কুলে যেতে হবে", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertTrue(draft.title.contains("স্কুলে"))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `call piece with its own time keeps that time`() = runTest {
        val result = preFilter.tryHandle("test-user", "call Tasnim at 5pm", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(17, hourOf(draft.startEpochMillis))
    }

    // ---- A1 — cancel guard + confirm-to-delete (2026-12-04) ----

    @Test
    fun `cancelMeetingWithRafi_doesNotCreateTask`() = runTest {
        seedTask("Meeting with Rafi", dueInDays = 1)
        val result = preFilter.tryHandle("test-user", "cancel meeting with Rafi", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("Cancel \"Meeting with Rafi\""))
        // Asked, not deleted: the task is still there, nothing new.
        val remaining = tasks.getAllTasksOnce("test-user")
        assertEquals(1, remaining.size)
        assertEquals("Meeting with Rafi", remaining.single().title)
    }

    @Test
    fun `cancel confirm yes deletes the task`() = runTest {
        seedTask("Meeting with Rafi", dueInDays = 1)
        val asked = preFilter.tryHandle("test-user", "cancel meeting with Rafi", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        val deleted = preFilter.tryHandle("test-user", "yes", emptyList(), emptyList())
        assertTrue(deleted is PreFilterResult.Handled)
        assertTrue((deleted as PreFilterResult.Handled).responseText.contains("Cancelled \"Meeting with Rafi\""))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `cancel with no match creates nothing and deletes nothing`() = runTest {
        seedTask("Buy milk")
        val result = preFilter.tryHandle("test-user", "cancel meeting with Rafi", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        assertTrue((result as PreFilterResult.Handled).responseText.contains("couldn't find an active task"))
        val remaining = tasks.getAllTasksOnce("test-user")
        assertEquals(1, remaining.size)
        assertEquals("Buy milk", remaining.single().title)
    }

    @Test
    fun `dontCancelMeeting_doesNotCancel`() = runTest {
        seedTask("Meeting with Rafi", dueInDays = 1)
        val result = preFilter.tryHandle("test-user", "don't cancel meeting with Rafi", emptyList(), emptyList())
        // The guard must NOT fire: no cancel question, no deletion.
        if (result is PreFilterResult.Handled) {
            assertFalse(result.responseText.contains("Cancel \"Meeting with Rafi\""))
            assertFalse(result.responseText.contains("বাতিল করব?"))
        }
        val remaining = tasks.getAllTasksOnce("test-user")
        assertEquals(1, remaining.size)
        assertEquals("Meeting with Rafi", remaining.single().title)
    }

    @Test
    fun `cancel no answer keeps the task`() = runTest {
        seedTask("Meeting with Rafi", dueInDays = 1)
        val asked = preFilter.tryHandle("test-user", "cancel meeting with Rafi", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        val kept = preFilter.tryHandle("test-user", "no", emptyList(), emptyList())
        assertTrue(kept is PreFilterResult.Handled)
        assertTrue((kept as PreFilterResult.Handled).responseText.contains("kept"))
        assertEquals(1, tasks.getAllTasksOnce("test-user").size)
    }

    @Test
    fun `cancel finds an active task scheduled for another day`() = runTest {
        // Amendment (Product Owner, 2026-12-04): the lookup searches
        // ALL active tasks, not just today's.
        seedTask("Dentist appointment", dueInDays = 3)
        val result = preFilter.tryHandle("test-user", "cancel dentist appointment", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        assertTrue((result as PreFilterResult.Handled).responseText.contains("Cancel \"Dentist appointment\""))
        assertEquals(1, tasks.getAllTasksOnce("test-user").size)
    }

    @Test
    fun `cancel does not find a completed task`() = runTest {
        // Amendment: COMPLETED tasks are excluded from the lookup.
        val done = seedTask("Meeting with Rafi", dueInDays = 1)
        tasks.toggleTaskCompletion(done)
        val result = preFilter.tryHandle("test-user", "cancel meeting with Rafi", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        assertTrue((result as PreFilterResult.Handled).responseText.contains("couldn't find an active task"))
        assertEquals(1, tasks.getAllTasksOnce("test-user").size)
    }

    @Test
    fun `cancel with several matches lists them and a number pick deletes one`() = runTest {
        seedTask("Meeting with Rafi", dueInDays = 1)
        seedTask("Meeting with Rafi", dueInDays = 4)
        val asked = preFilter.tryHandle("test-user", "cancel meeting with Rafi", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        val question = (asked as PreFilterResult.Handled).responseText
        assertTrue(question.contains("1. Meeting with Rafi"))
        assertTrue(question.contains("2. Meeting with Rafi"))
        val deleted = preFilter.tryHandle("test-user", "2", emptyList(), emptyList())
        assertTrue(deleted is PreFilterResult.Handled)
        assertTrue((deleted as PreFilterResult.Handled).responseText.contains("Cancelled \"Meeting with Rafi\""))
        assertEquals(1, tasks.getAllTasksOnce("test-user").size)
    }

    @Test
    fun `bare cancel asks which task and stores no pending state`() = runTest {
        seedTask("Meeting with Rafi", dueInDays = 1)
        val result = preFilter.tryHandle("test-user", "cancel it", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        assertTrue((result as PreFilterResult.Handled).responseText.contains("Which task should I cancel?"))
        // The next message is a fresh command, not a cancel answer:
        // "buy milk" must draft a task, not hit the cancel flow.
        val next = preFilter.tryHandle("test-user", "buy milk", emptyList(), emptyList())
        assertTrue(next is PreFilterResult.PendingDraft)
        assertEquals(1, tasks.getAllTasksOnce("test-user").size)
    }

    @Test
    fun `branch 12 delete completed still clears only completed tasks`() = runTest {
        seedTask("Buy milk")
        val done = seedTask("Old task")
        tasks.toggleTaskCompletion(done)
        // A7 — "delete completed tasks" asks first (the count is in
        // the question) and deletes only on "yes"; the open task
        // survives either way.
        val asked = preFilter.tryHandle("test-user", "delete completed tasks", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        assertTrue((asked as PreFilterResult.Handled).responseText.contains("Clear 1 completed task? Reply yes to confirm."))
        assertEquals(2, tasks.getAllTasksOnce("test-user").size)
        val cleared = preFilter.tryHandle("test-user", "yes", emptyList(), emptyList())
        assertTrue(cleared is PreFilterResult.Handled)
        assertTrue((cleared as PreFilterResult.Handled).responseText.contains("cleared"))
        val remaining = tasks.getAllTasksOnce("test-user")
        assertEquals(1, remaining.size)
        assertEquals("Buy milk", remaining.single().title)
    }

    @Test
    fun `branch 13 complete by title still marks the task done`() = runTest {
        val task = seedTask("Meeting with Rafi")
        val result = preFilter.tryHandle(
            "test-user", "Complete task meeting with Rafi", listOf(task), emptyList()
        )
        assertTrue(result is PreFilterResult.Handled)
        assertTrue((result as PreFilterResult.Handled).responseText.contains("Marked \"Meeting with Rafi\" as completed"))
        val after = tasks.getAllTasksOnce("test-user").single()
        assertTrue(after.isCompleted)
    }

    @Test
    fun `call off does not trigger the cancel guard`() = runTest {
        seedTask("Meeting with Rafi", dueInDays = 1)
        val result = preFilter.tryHandle("test-user", "call off the meeting with Rafi", emptyList(), emptyList())
        if (result is PreFilterResult.Handled) {
            assertFalse(result.responseText.contains("Cancel \"Meeting with Rafi\""))
            assertFalse(result.responseText.contains("বাতিল করব?"))
        }
        assertEquals(1, tasks.getAllTasksOnce("test-user").size)
    }

    // ---- A2 — full-pattern anchor for the 30-minute branch (2026-12-04) ----

    @Test
    fun `thirty minute branch does not fire for a 30 minute workout at 5pm`() = runTest {
        val result = preFilter.tryHandle("test-user", "a 30 minute workout at 5pm", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(17, hourOf(draft.startEpochMillis))
        assertTrue(draft.title.contains("workout", ignoreCase = true))
        assertFalse(draft.title == "Follow-up reminder")
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `remind me in 30 minutes to call mom keeps the title`() = runTest {
        val before = System.currentTimeMillis()
        val result = preFilter.tryHandle("test-user", "remind me in 30 minutes to call mom", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals("call mom", draft.title)
        val dueInMinutes = (draft.startEpochMillis - before) / 60_000L
        assertTrue(dueInMinutes in 29..31)
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `remind me in 30 min alone keeps Follow-up reminder`() = runTest {
        val before = System.currentTimeMillis()
        val result = preFilter.tryHandle("test-user", "remind me in 30 min", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals("Follow-up reminder", draft.title)
        val dueInMinutes = (draft.startEpochMillis - before) / 60_000L
        assertTrue(dueInMinutes in 29..31)
    }

    @Test
    fun `thirty minute branch does not fire when the meeting is 30 minutes long`() = runTest {
        val result = preFilter.tryHandle("test-user", "The meeting is 30 minutes long", emptyList(), emptyList())
        // The old branch fired on any "30 minute" substring and drafted
        // a "Follow-up reminder" — the fix must never produce that.
        if (result is PreFilterResult.PendingDraft) {
            assertFalse(result.draft.title == "Follow-up reminder")
        }
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `bengali thirty minute reminder keeps the title`() = runTest {
        val before = System.currentTimeMillis()
        val result = preFilter.tryHandle(
            "test-user", "৩০ মিনিট পরে মাকে ফোন করতে মনে করিয়ে দিও", emptyList(), emptyList()
        )
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertTrue(draft.title.contains("ফোন"))
        assertFalse(draft.title == "Follow-up reminder")
        val dueInMinutes = (draft.startEpochMillis - before) / 60_000L
        assertTrue(dueInMinutes in 29..31)
    }

    @Test
    fun `thirty minute branch does not fire for a 30 minute Bengali meeting`() = runTest {
        val result = preFilter.tryHandle("test-user", "৩০ মিনিটের মিটিং", emptyList(), emptyList())
        if (result is PreFilterResult.PendingDraft) {
            assertFalse(result.draft.title == "Follow-up reminder")
        }
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `in N hours still asks for the time instead of inventing one`() = runTest {
        // A2 must not break the existing ask-path for "in N hours"
        // (relative-duration parsing itself is the A13 follow-up).
        // NOTE: no "call mom" in the input — the call-task shortcut
        // fires on "call" before the reminder shortcut, so "remind me
        // in 2 hours to call mom" drafts a TASK instead of asking.
        // The ask-path is a REMINDER with no time token.
        val result = preFilter.tryHandle("test-user", "remind me in 2 hours", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("What time is"))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    // ---- A3 — reorder + shared weekday/explicit-date resolver (2026-12-04) ----

    @Test
    fun `day after tomorrow resolves to plus two`() = runTest {
        // The reorder: "day after tomorrow" must be checked BEFORE
        // "tomorrow" (it contains "tomorrow" as a substring).
        val result = preFilter.tryHandle("test-user", "call mom day after tomorrow", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(2, dayOffsetOf(draft.startEpochMillis))
        assertEquals("call mom", draft.title)
    }

    @Test
    fun `tomorrow still resolves to plus one after the reorder`() = runTest {
        val result = preFilter.tryHandle("test-user", "call mom tomorrow", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(1, dayOffsetOf(draft.startEpochMillis))
        assertEquals("call mom", draft.title)
    }

    @Test
    fun `weekday Friday resolves to the next Friday or today`() = runTest {
        // NEVER hardcode "Friday = +N days": the expected offset is
        // computed from today's weekday (the Monday week-boundary
        // lesson). Today-is-Friday means today (offset 0).
        val now = Calendar.getInstance()
        val expectedOffset = expectedFridayOffset(now)
        val result = preFilter.tryHandle("test-user", "call mom on Friday", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(expectedOffset, dayOffsetOf(draft.startEpochMillis))
        assertEquals("call mom", draft.title)
    }

    @Test
    fun `weekday Saturday is stripped from the title`() = runTest {
        val now = Calendar.getInstance()
        val base = (Calendar.SATURDAY - now.get(Calendar.DAY_OF_WEEK) + 7) % 7
        val expectedOffset = if (base == 0 && now.get(Calendar.HOUR_OF_DAY) >= 22) 1 else base
        val result = preFilter.tryHandle("test-user", "call mom on Saturday", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(expectedOffset, dayOffsetOf(draft.startEpochMillis))
        assertEquals("call mom", draft.title)
    }

    @Test
    fun `explicit date 15 December resolves to December 15`() = runTest {
        val now = Calendar.getInstance()
        val thisYear = now.get(Calendar.YEAR)
        val todayMonth = now.get(Calendar.MONTH)
        val todayDay = now.get(Calendar.DAY_OF_MONTH)
        // December 15 this year, rolling to next year once it has
        // passed.
        val dec15Passed = todayMonth == Calendar.DECEMBER && todayDay > 15
        val expectedYear = if (dec15Passed) thisYear + 1 else thisYear
        // Midnight-crossing backstop: on December 15 itself after
        // 22:00 the token-less +2h clock lands past midnight, so the
        // draft rolls one day forward (the same rule as a plain
        // "call mom" late at night).
        val expectedDay = if (todayMonth == Calendar.DECEMBER && todayDay == 15 &&
            now.get(Calendar.HOUR_OF_DAY) >= 22
        ) 16 else 15
        val result = preFilter.tryHandle("test-user", "call mom on 15 December", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        val draftCal = Calendar.getInstance().apply { timeInMillis = draft.startEpochMillis }
        assertEquals(expectedYear, draftCal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, draftCal.get(Calendar.MONTH))
        assertEquals(expectedDay, draftCal.get(Calendar.DAY_OF_MONTH))
        assertEquals("call mom", draft.title)
    }

    @Test
    fun `bengali weekday resolves to Friday`() = runTest {
        val now = Calendar.getInstance()
        val expectedOffset = expectedFridayOffset(now)
        // "কল করো" takes the explicit call-task shortcut (a TASK
        // draft), so the weekday resolution is pinned deterministically.
        // NOTE: "ফোন করো" does NOT work here — the bank matcher
        // classifies "শুক্রবারে মাকে ফোন করো" as a schedule query
        // (its QUERY_SCHEDULE docs are weekday-heavy) and it goes to
        // Gemini Unhandled. That is pre-existing matcher behaviour,
        // not the resolver; the resolver is what this test pins.
        val result = preFilter.tryHandle("test-user", "শুক্রবারে মাকে কল করো", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(expectedOffset, dayOffsetOf(draft.startEpochMillis))
        assertEquals("মাকে কল", draft.title)
    }

    @Test
    fun `weekday schedule query still goes to Gemini`() = runTest {
        // "Show my schedule for Friday" does NOT reach step 3 as a
        // query: the explicit schedule-word shortcut fires on the word
        // "schedule" and it becomes a SCHEDULE creation (which asks
        // for a time). The query test therefore uses a verbatim bank
        // QUERY_SCHEDULE sentence ("ক্যালেন্ডার দেখাও" — no "schedule"
        // word, no question-start word), which deterministically
        // reaches step 3 as a query and mentions Wednesday.
        val result = preFilter.tryHandle("test-user", "প্লিজ বুধবারের ক্যালেন্ডার দেখাও", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Unhandled)
    }

    // ---- Parser polish A7/A14/A15/A16/A17 (2026-12-06) ----

    // A7 — clear-completed is a confirm flow now (A1 pattern), never
    // a silent delete. The two older tests above (`complete then
    // clear completed removes the task`, `branch 12 delete completed
    // still clears only completed tasks`) were rewritten to the new
    // two-step flow; these are the new cases.

    @Test
    fun `clearCompleted_asksToConfirm_first_thenDeletesNothing`() = runTest {
        seedTask("Buy milk")
        val done = seedTask("Old task")
        tasks.toggleTaskCompletion(done)
        val asked = preFilter.tryHandle("test-user", "clear completed tasks", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        assertTrue((asked as PreFilterResult.Handled).responseText.contains("Clear 1 completed task? Reply yes to confirm."))
        // Asked, not deleted: both tasks are still there.
        assertEquals(2, tasks.getAllTasksOnce("test-user").size)
    }

    @Test
    fun `clearCompleted_yes_clearsOnlyCompleted`() = runTest {
        seedTask("Buy milk")
        val done = seedTask("Old task")
        tasks.toggleTaskCompletion(done)
        val asked = preFilter.tryHandle("test-user", "clear completed tasks", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        val cleared = preFilter.tryHandle("test-user", "yes", emptyList(), emptyList())
        assertTrue(cleared is PreFilterResult.Handled)
        assertTrue((cleared as PreFilterResult.Handled).responseText.contains("cleared"))
        val remaining = tasks.getAllTasksOnce("test-user")
        assertEquals(1, remaining.size)
        assertEquals("Buy milk", remaining.single().title)
    }

    @Test
    fun `clearCompleted_no_keepsEverything`() = runTest {
        seedTask("Buy milk")
        val done = seedTask("Old task")
        tasks.toggleTaskCompletion(done)
        val asked = preFilter.tryHandle("test-user", "clear completed tasks", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        val kept = preFilter.tryHandle("test-user", "no", emptyList(), emptyList())
        assertTrue(kept is PreFilterResult.Handled)
        assertTrue((kept as PreFilterResult.Handled).responseText.contains("nothing was cleared"))
        assertEquals(2, tasks.getAllTasksOnce("test-user").size)
    }

    @Test
    fun `dontDeleteCompleted_doesNotDelete`() = runTest {
        seedTask("Buy milk")
        val done = seedTask("Old task")
        tasks.toggleTaskCompletion(done)
        val result = preFilter.tryHandle("test-user", "don't delete completed", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        assertTrue((result as PreFilterResult.Handled).responseText.contains("nothing was cleared"))
        assertEquals(2, tasks.getAllTasksOnce("test-user").size)
        // No pending state was stored: a fresh command drafts normally.
        val next = preFilter.tryHandle("test-user", "buy milk", emptyList(), emptyList())
        assertTrue(next is PreFilterResult.PendingDraft)
    }

    @Test
    fun `dontClearCompleted_bengali_doesNotDelete`() = runTest {
        seedTask("Buy milk")
        val done = seedTask("Old task")
        tasks.toggleTaskCompletion(done)
        val result = preFilter.tryHandle("test-user", "সম্পন্ন কাজ মুছো না", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        assertTrue((result as PreFilterResult.Handled).responseText.contains("কিছু মোছা হয়নি"))
        assertEquals(2, tasks.getAllTasksOnce("test-user").size)
    }

    @Test
    fun `clearCompleted_withNoCompletedTasks_saysNothingToClear`() = runTest {
        seedTask("Buy milk")
        val result = preFilter.tryHandle("test-user", "clear completed tasks", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        assertTrue((result as PreFilterResult.Handled).responseText.contains("no completed tasks to clear"))
        assertEquals(1, tasks.getAllTasksOnce("test-user").size)
        // No question was asked: a fresh command drafts normally.
        val next = preFilter.tryHandle("test-user", "buy milk", emptyList(), emptyList())
        assertTrue(next is PreFilterResult.PendingDraft)
    }

    @Test
    fun `clearCompleted_bengaliQuestion_isBengali`() = runTest {
        seedTask("Buy milk")
        val done = seedTask("Old task")
        tasks.toggleTaskCompletion(done)
        val asked = preFilter.tryHandle("test-user", "সম্পন্ন কাজ মুছুন", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        assertTrue((asked as PreFilterResult.Handled).responseText.contains("মুছে ফেলব?"))
        assertEquals(2, tasks.getAllTasksOnce("test-user").size)
        val cleared = preFilter.tryHandle("test-user", "হ্যাঁ", emptyList(), emptyList())
        assertTrue(cleared is PreFilterResult.Handled)
        assertTrue((cleared as PreFilterResult.Handled).responseText.contains("মুছে ফেলেছি"))
        val remaining = tasks.getAllTasksOnce("test-user")
        assertEquals(1, remaining.size)
        assertEquals("Buy milk", remaining.single().title)
    }

    @Test
    fun `clearCompleted_freshCommandAfterQuestion_isProcessedNormally`() = runTest {
        seedTask("Buy milk")
        val done = seedTask("Old task")
        tasks.toggleTaskCompletion(done)
        val asked = preFilter.tryHandle("test-user", "clear completed tasks", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        // Not a yes/no answer: the pending state clears and the new
        // command drafts normally (A1 step 5 pin).
        val next = preFilter.tryHandle("test-user", "call mom", emptyList(), emptyList())
        assertTrue(next is PreFilterResult.PendingDraft)
        val draft = (next as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertTrue(draft.title.contains("mom", ignoreCase = true))
        assertEquals(2, tasks.getAllTasksOnce("test-user").size)
    }

    // A14 — reminder words must not leak into a call-task title, and
    // an explicit "add task" is a TASK, not a split.

    @Test
    fun `remindMeToCallMom_titleIsCallMom`() = runTest {
        val result = preFilter.tryHandle("test-user", "remind me to call mom", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals("call mom", draft.title)
    }

    @Test
    fun `bengaliCallWithReminder_titleStripsReminder`() = runTest {
        val result = preFilter.tryHandle("test-user", "মাকে কল করতে মনে করিয়ে দিও", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals("মাকে কল", draft.title)
    }

    @Test
    fun `remindMeIn30MinutesToCallMom_stillKeepsTitle`() = runTest {
        // A14(a) regression pin: the 30-minute path's title is
        // untouched by the TASK strip-list change (the REMINDER strip
        // list is unchanged).
        val before = System.currentTimeMillis()
        val result = preFilter.tryHandle("test-user", "remind me in 30 minutes to call mom", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals("call mom", draft.title)
        val dueInMinutes = (draft.startEpochMillis - before) / 60_000L
        assertTrue(dueInMinutes in 29..31)
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `midTitleRemember_isStripped_documented`() = runTest {
        // Documented mangling: "remember" in the middle of a TASK
        // title is stripped too ("Call mom to remember the meeting"
        // -> "Call mom to the meeting"). Pinned so nobody "fixes" it
        // back later — the strip list is a plain substring replace.
        val result = preFilter.tryHandle("test-user", "Call mom to remember the meeting", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals("Call mom to the meeting", draft.title)
    }

    @Test
    fun `addTaskSubmitReport_isTaskNotEvent`() = runTest {
        val result = preFilter.tryHandle("test-user", "add task submit report", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals("submit report", draft.title)
    }

    @Test
    fun `addTaskSubmitTheReport_isTaskNotSplit`() = runTest {
        // The fix's real proof: the bank's TF-IDF let one stopword
        // ("the") flip this to SPLIT_TASK — the explicit shortcut
        // must win.
        val result = preFilter.tryHandle("test-user", "add task submit the report", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals("submit the report", draft.title)
    }

    @Test
    fun `addTaskScheduleMeeting_keepsSchedulePrecedence`() = runTest {
        // The "add task" shortcut sits after the schedule shortcut, so
        // an explicit schedule phrase keeps its precedence.
        val result = preFilter.tryHandle("test-user", "add task schedule a meeting", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        assertTrue((result as PreFilterResult.Handled).responseText.contains("What time is"))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `submitReportAlone_routesToSplitTask_pin`() = runTest {
        // PIN (outside the fix scope): "submit report" alone still
        // reaches the bank matcher, which returns SPLIT_TASK — the
        // "add task" shortcut cannot help a message that never says
        // "add task". Pinned so the behaviour is visible, not fixed
        // here.
        val result = preFilter.tryHandle("test-user", "submit report", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Command)
        assertEquals(PrefilterCommand.SPLIT_TASK, (result as PreFilterResult.Command).command)
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    // A15 — bare "বিকাল" is a daypart now (was in no daypart list).

    @Test
    fun `bikalFiveTa_doesNotAskAmPm`() = runTest {
        val result = preFilter.tryHandle("test-user", "বিকাল ৫টায় মাকে কল করো", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals(17, hourOf(draft.startEpochMillis))
        assertEquals("মাকে কল", draft.title)
    }

    @Test
    fun `bikeleFiveTa_stillWorks`() = runTest {
        // Control: "বিকেলে" worked before the fix too.
        val result = preFilter.tryHandle("test-user", "বিকেলে ৫টায় মাকে কল করো", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(17, hourOf(draft.startEpochMillis))
        assertEquals("মাকে কল", draft.title)
    }

    @Test
    fun `daypartOnlyBikele_resolvesToFivePm`() = runTest {
        // The bare-"বিকেল" map-key gap: a daypart-only "বিকেলে"
        // used to get no time token (now+2h) — now it resolves to 17:00.
        val result = preFilter.tryHandle("test-user", "বিকেলে মাকে কল করো", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(17, hourOf(draft.startEpochMillis))
        assertEquals("মাকে কল", draft.title)
    }

    @Test
    fun `daypartOnlyBikal_resolvesToFivePm`() = runTest {
        val result = preFilter.tryHandle("test-user", "বিকাল মাকে কল করো", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(17, hourOf(draft.startEpochMillis))
        assertEquals("মাকে কল", draft.title)
    }

    @Test
    fun `daypartOnlySokale_stillNineAm`() = runTest {
        // Control: "সকালে" worked before the fix too.
        val result = preFilter.tryHandle("test-user", "সকালে মাকে কল করো", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(9, hourOf(draft.startEpochMillis))
        assertEquals("মাকে কল", draft.title)
    }

    @Test
    fun `bikalbela_titleStripped`() = runTest {
        val result = preFilter.tryHandle("test-user", "বিকালবেলা মাকে কল করো", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(17, hourOf(draft.startEpochMillis))
        assertEquals("মাকে কল", draft.title)
    }

    // A16 — a bare "am"/"pm" answers the AM/PM question. (The "5 PM"
    // typed answer is already pinned by `clarification answer
    // completes through the draft path` above — not duplicated here.)

    @Test
    fun `barePmAnswersAmPmQuestion`() = runTest {
        val asked = preFilter.tryHandle("test-user", "call tasnim at 5", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        assertTrue((asked as PreFilterResult.Handled).responseText.contains("AM or PM"))
        val drafted = preFilter.tryHandle("test-user", "pm", emptyList(), emptyList())
        assertTrue(drafted is PreFilterResult.PendingDraft)
        val draft = (drafted as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals(17, hourOf(draft.startEpochMillis))
    }

    @Test
    fun `bareAmAnswersAmPmQuestion`() = runTest {
        val asked = preFilter.tryHandle("test-user", "call tasnim at 5", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        val drafted = preFilter.tryHandle("test-user", "am", emptyList(), emptyList())
        assertTrue(drafted is PreFilterResult.PendingDraft)
        val draft = (drafted as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals(5, hourOf(draft.startEpochMillis))
    }

    @Test
    fun `barePmWithDotsAnswers`() = runTest {
        val asked = preFilter.tryHandle("test-user", "call tasnim at 5", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        val drafted = preFilter.tryHandle("test-user", "p.m.", emptyList(), emptyList())
        assertTrue(drafted is PreFilterResult.PendingDraft)
        assertEquals(17, hourOf((drafted as PreFilterResult.PendingDraft).draft.startEpochMillis))
        // Trailing punctuation ("pm.") works the same way.
        val askedAgain = preFilter.tryHandle("test-user", "call tasnim at 5", emptyList(), emptyList())
        assertTrue(askedAgain is PreFilterResult.Handled)
        val draftedAgain = preFilter.tryHandle("test-user", "pm.", emptyList(), emptyList())
        assertTrue(draftedAgain is PreFilterResult.PendingDraft)
        assertEquals(17, hourOf((draftedAgain as PreFilterResult.PendingDraft).draft.startEpochMillis))
    }

    @Test
    fun `barePmInBengaliChatAnswers`() = runTest {
        val asked = preFilter.tryHandle("test-user", "কাল ৩টায় ডাক্তার", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        assertTrue((asked as PreFilterResult.Handled).responseText.contains("সকাল নাকি বিকেল"))
        // The kind is only a matcher guess (SCHEDULE_CREATE 0.465),
        // so the hour answer asks task-vs-schedule once before
        // drafting — the `guessed kind clarification...` pin pattern.
        val kindAsked = preFilter.tryHandle("test-user", "pm", emptyList(), emptyList())
        assertTrue(kindAsked is PreFilterResult.Handled)
        assertTrue((kindAsked as PreFilterResult.Handled).responseText.contains("টাস্ক নাকি শিডিউল?"))
        val drafted = preFilter.tryHandle("test-user", "টাস্ক", emptyList(), emptyList())
        assertTrue(drafted is PreFilterResult.PendingDraft)
        val draft = (drafted as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals(15, hourOf(draft.startEpochMillis))
    }

    @Test
    fun `daypartWordAnswerStillWorks`() = runTest {
        // A bare daypart word answers the AM/PM question too: the
        // question is about 5 o'clock, so "বিকেল" means 17:00. Same
        // matcher-guess kind question as above before drafting.
        val asked = preFilter.tryHandle("test-user", "কাল ৫টায় ডাক্তার", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        assertTrue((asked as PreFilterResult.Handled).responseText.contains("সকাল নাকি বিকেল"))
        val kindAsked = preFilter.tryHandle("test-user", "বিকেল", emptyList(), emptyList())
        assertTrue(kindAsked is PreFilterResult.Handled)
        assertTrue((kindAsked as PreFilterResult.Handled).responseText.contains("টাস্ক নাকি শিডিউল?"))
        val drafted = preFilter.tryHandle("test-user", "টাস্ক", emptyList(), emptyList())
        assertTrue(drafted is PreFilterResult.PendingDraft)
        val draft = (drafted as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals(17, hourOf(draft.startEpochMillis))
    }

    // A17 — an impossible time is named and asked again, never
    // silently dropped or normalised.

    @Test
    fun `remindMeAt25_00_namesInvalidTimeAndAsks`() = runTest {
        val result = preFilter.tryHandle("test-user", "remind me at 25:00", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("25:00"))
        assertTrue(handled.responseText.contains("isn't a valid time"))
        assertTrue(handled.responseText.contains("\"Reminder\""))
        assertNull(handled.createdTask)
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `remindMeAt25_00_bengali`() = runTest {
        val result = preFilter.tryHandle("test-user", "২৫:০০-এ মনে করিয়ে দিও", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        // Two separate contains: the question wraps the token in
        // quotes ("২৫:০০" বৈধ সময় নয়), so the unquoted phrase
        // "২৫:০০ বৈধ সময় নয়" never appears as one substring.
        assertTrue(handled.responseText.contains("২৫:০০"))
        assertTrue(handled.responseText.contains("বৈধ সময় নয়"))
        assertFalse(handled.responseText.contains("রিমাইন্ডার"))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `callMomAt25_00_asksInsteadOfDefaulting`() = runTest {
        val result = preFilter.tryHandle("test-user", "call mom at 25:00", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("25:00"))
        assertTrue(handled.responseText.contains("isn't a valid time"))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `remindMeAt24_00_isInvalid`() = runTest {
        // 24:00 is invalid — midnight is 00:00 / 12 AM (PO decision 3).
        val result = preFilter.tryHandle("test-user", "remind me at 24:00", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("24:00"))
        assertTrue(handled.responseText.contains("isn't a valid time"))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `remindMeAt13_60_isInvalid`() = runTest {
        val result = preFilter.tryHandle("test-user", "remind me at 13:60", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("13:60"))
        assertTrue(handled.responseText.contains("isn't a valid time"))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `remindMeAt25pm_isInvalid`() = runTest {
        val result = preFilter.tryHandle("test-user", "remind me at 25pm", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("25pm"))
        assertTrue(handled.responseText.contains("isn't a valid time"))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `remindMeAt23_59_isValid`() = runTest {
        // Control: 23:59 is a real time and drafts as-is.
        val result = preFilter.tryHandle("test-user", "remind me at 23:59", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.REMINDER, draft.kind)
        assertEquals(23, hourOf(draft.startEpochMillis))
        assertEquals(59, Calendar.getInstance().apply { timeInMillis = draft.startEpochMillis }.get(Calendar.MINUTE))
    }

    @Test
    fun `remindMeAt12_30_isValid`() = runTest {
        // Control: 12:30 is a real time and drafts as-is.
        val result = preFilter.tryHandle("test-user", "remind me at 12:30", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.REMINDER, draft.kind)
        assertEquals(12, hourOf(draft.startEpochMillis))
        assertEquals(30, Calendar.getInstance().apply { timeInMillis = draft.startEpochMillis }.get(Calendar.MINUTE))
    }

    @Test
    fun `buyMilkWithoutTime_stillDefaultsToPlusTwoHours`() = runTest {
        // A time-less "buy milk" still defaults to now+2h — the A17
        // invalid-time question fires ONLY when a wrong time exists.
        // (The older `bare to-do buy milk...` test pins the draft;
        // this one pins the +2h hour.)
        val before = System.currentTimeMillis()
        val result = preFilter.tryHandle("test-user", "buy milk", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        val expectedHour = Calendar.getInstance().apply { timeInMillis = before; add(Calendar.HOUR_OF_DAY, 2) }
            .get(Calendar.HOUR_OF_DAY)
        assertEquals(expectedHour, hourOf(draft.startEpochMillis))
        assertEquals(0, Calendar.getInstance().apply { timeInMillis = draft.startEpochMillis }.get(Calendar.MINUTE))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `bareInvalidTimeAlone_createsNoTask`() = runTest {
        // NOTE (brief correction): a bare "25:00" does NOT parse to
        // UNKNOWN — the bank matcher returns REMINDER 0.63 (best doc
        // "২৫ মিনিট পরে মনে করিয়ে দিও"), so the step-3 invalid-time
        // question fires instead of Unhandled. Nothing is created
        // either way: the question asks for a valid time, no draft.
        val result = preFilter.tryHandle("test-user", "25:00", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("25:00"))
        assertTrue(handled.responseText.contains("isn't a valid time"))
        assertNull(handled.createdTask)
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `invalidTimeAnswer_thenValidTime_completes`() = runTest {
        val asked = preFilter.tryHandle("test-user", "remind me at 25:00", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        assertTrue((asked as PreFilterResult.Handled).responseText.contains("isn't a valid time"))
        val drafted = preFilter.tryHandle("test-user", "5 PM", emptyList(), emptyList())
        assertTrue(drafted is PreFilterResult.PendingDraft)
        val draft = (drafted as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.REMINDER, draft.kind)
        assertEquals(17, hourOf(draft.startEpochMillis))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    // ---- A6 — focus is phrase-gated, not a bare word (2026-12-06) ----

    @Test
    fun `focusMusic_isNotAFocusBlock`() = runTest {
        // "ফোকাস" alone must not block focus time — listening to
        // focus music is a task, not a calendar block.
        val result = preFilter.tryHandle("test-user", "ফোকাস মিউজিক শুনতে হবে", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertFalse(draft.kind == DraftKind.FOCUS_EVENT)
    }

    @Test
    fun `improveFocus_isNotAFocusBlock`() = runTest {
        val result = preFilter.tryHandle("test-user", "ফোকাস বাড়াতে হবে", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
    }

    @Test
    fun `focusTimePhrase_stillBlocksFocus`() = runTest {
        val result = preFilter.tryHandle("test-user", "ফোকাস টাইম যোগ করো", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        assertEquals(DraftKind.FOCUS_EVENT, (result as PreFilterResult.PendingDraft).draft.kind)
    }

    @Test
    fun `focusBlockPhrase_stillBlocksFocus`() = runTest {
        val result = preFilter.tryHandle("test-user", "ফোকাস ব্লক করো", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        assertEquals(DraftKind.FOCUS_EVENT, (result as PreFilterResult.PendingDraft).draft.kind)
    }

    @Test
    fun `focusSlotPhrase_stillBlocksFocus`() = runTest {
        val result = preFilter.tryHandle("test-user", "ফোকাসের সময় দাও", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        assertEquals(DraftKind.FOCUS_EVENT, (result as PreFilterResult.PendingDraft).draft.kind)
    }

    // ---- A8 — question words match by word, not by prefix (2026-12-06) ----

    @Test
    fun `kinteHobe_isATaskNotAQuestion`() = runTest {
        // "কিনতে" starts with "কি" but is not a question — buying
        // milk is a task. Guard 2 must not hijack it (it used to
        // go UNKNOWN -> Unhandled and waste a Gemini turn).
        val result = preFilter.tryHandle("test-user", "কিনতে হবে দুধ", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertTrue(draft.title.contains("দুধ"))
    }

    @Test
    fun `cake_isATaskNotAQuestion`() = runTest {
        // "কেক" starts with "কে" but is not a question.
        val result = preFilter.tryHandle("test-user", "কেক বানাতে হবে", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertTrue(draft.title.contains("কেক"))
    }

    @Test
    fun `kichuKinte_isATask`() = runTest {
        val result = preFilter.tryHandle("test-user", "কিছু কিনতে হবে", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        assertEquals(DraftKind.TASK, (result as PreFilterResult.PendingDraft).draft.kind)
    }

    @Test
    fun `kenakata_isATask`() = runTest {
        val result = preFilter.tryHandle("test-user", "কেনাকাটা করতে হবে", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        assertEquals(DraftKind.TASK, (result as PreFilterResult.PendingDraft).draft.kind)
    }

    @Test
    fun `kokhono_isNotAQuestion`() = runTest {
        // "কখনো" (sometime) starts with "কখন" but is not a
        // question — the ো (Mc) after "কখন" is a word part, and the
        // \p{M} boundary in startsWithWord catches exactly that.
        val result = preFilter.tryHandle("test-user", "কখনো বাজারে যাবো", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        assertEquals(DraftKind.TASK, (result as PreFilterResult.PendingDraft).draft.kind)
    }

    @Test
    fun `konoKaj_isNotAQuestion`() = runTest {
        // "কোনো" (some) starts with "কোন" but is not a question.
        // It must not be Unhandled via Guard 2 (a TASK draft or the
        // statement path — at least the question guard no longer
        // blocks it).
        val result = preFilter.tryHandle("test-user", "কোনো কাজ থাকলে বলো", emptyList(), emptyList())
        assertFalse(result is PreFilterResult.Unhandled)
    }

    @Test
    fun `kontaKinbo_stillAQuestion`() = runTest {
        // "কোনটা" IS a real question word (explicit entry) — it
        // still routes to the question path, not a task draft.
        val result = preFilter.tryHandle("test-user", "কোনটা কিনবো", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Unhandled)
    }

    @Test
    fun `kivabe_stillAQuestion`() = runTest {
        val result = preFilter.tryHandle("test-user", "কিভাবে করবো", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Unhandled)
    }

    @Test
    fun `kiKhobor_stillAQuestion`() = runTest {
        // Standalone "কি" + space is still a question.
        val result = preFilter.tryHandle("test-user", "কি খবর", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Unhandled)
    }

    @Test
    fun `keAsche_stillAQuestion`() = runTest {
        val result = preFilter.tryHandle("test-user", "কে আসছে?", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Unhandled)
    }

    @Test
    fun `wholesale_isNotAQuestion`() = runTest {
        // "wholesale" starts with "who" but is not a question.
        // Guard 2 must not block it — whatever the matcher /
        // catch-all does with it, it is not a question (not
        // Unhandled via the question guard).
        val result = preFilter.tryHandle("test-user", "wholesale price জানাও", emptyList(), emptyList())
        assertFalse(result is PreFilterResult.Unhandled)
    }

    @Test
    fun `whatever_isNotAQuestion`() = runTest {
        // "whatever" starts with "what" but is not a question.
        val result = preFilter.tryHandle("test-user", "whatever you want করো", emptyList(), emptyList())
        assertFalse(result is PreFilterResult.Unhandled)
    }

    @Test
    fun `doMyHomework_isATask`() = runTest {
        // "do my homework" is an imperative, not a question — bare
        // "do " is no longer in the question list (only pronoun
        // forms like "do you " are).
        val result = preFilter.tryHandle("test-user", "do my homework", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        assertEquals(DraftKind.TASK, (result as PreFilterResult.PendingDraft).draft.kind)
    }

    @Test
    fun `doYouHaveMilk_stillAQuestion`() = runTest {
        // "do you " (pronoun form) is still a real question.
        val result = preFilter.tryHandle("test-user", "do you have milk", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Unhandled)
    }

    @Test
    fun `whomDidYouMeet_stillAQuestion`() = runTest {
        // "whom" is an explicit entry — "who" + boundary would miss it.
        val result = preFilter.tryHandle("test-user", "whom did you meet", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Unhandled)
    }

    @Test
    fun `whatTimeIsIt_stillAQuestion`() = runTest {
        val result = preFilter.tryHandle("test-user", "what time is it", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Unhandled)
    }

    // ---- A9(b) — bare small talk answers locally, no Gemini turn (2026-12-06) ----
    // Guard 1 matches small-talk phrases EXACTLY (after trimming
    // trailing punctuation) and the step-3 dispatch answers them from
    // the local reply map — a bare "hi" never reaches the LLM.

    @Test
    fun `bareHi_isHandledLocally`() = runTest {
        val result = preFilter.tryHandle("test-user", "hi", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("Ready to get things done"))
    }

    @Test
    fun `hiWithExclamation_isHandledLocally`() = runTest {
        // Trailing punctuation is trimmed before the exact match.
        val result = preFilter.tryHandle("test-user", "hi!", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("Ready to get things done"))
    }

    @Test
    fun `hello_isHandledLocally`() = runTest {
        val result = preFilter.tryHandle("test-user", "hello", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("Ready to get things done"))
    }

    @Test
    fun `hey_isHandledLocally`() = runTest {
        val result = preFilter.tryHandle("test-user", "hey", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("Ready to get things done"))
    }

    @Test
    fun `goodMorning_isHandledLocally`() = runTest {
        val result = preFilter.tryHandle("test-user", "good morning", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("Ready to get things done"))
    }

    @Test
    fun `bengaliHai_isHandledLocally`() = runTest {
        val result = preFilter.tryHandle("test-user", "হাই", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("আজ কী করতে চাও"))
    }

    @Test
    fun `salam_isHandledLocally`() = runTest {
        val result = preFilter.tryHandle("test-user", "আসসালামু আলাইকুম", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("আজ কী করতে চাও"))
    }

    @Test
    fun `thanks_isHandledLocally`() = runTest {
        val result = preFilter.tryHandle("test-user", "thanks", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("You're welcome"))
    }

    @Test
    fun `thankYou_isHandledLocally`() = runTest {
        val result = preFilter.tryHandle("test-user", "thank you", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("You're welcome"))
    }

    @Test
    fun `bye_isHandledLocally`() = runTest {
        val result = preFilter.tryHandle("test-user", "bye", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("Goodbye!"))
    }

    @Test
    fun `ok_isHandledLocally`() = runTest {
        val result = preFilter.tryHandle("test-user", "ok", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertTrue(handled.responseText.contains("Got it!"))
    }

    @Test
    fun `thisIsMyTask_doesNotGreet`() = runTest {
        // "this" contains "hi" — but only as a substring. The real
        // bank matcher routes it to QUERY_SCHEDULE (today's schedule),
        // which is a matcher near-miss pinned here, NOT a greeting
        // and NOT this PR's scope to fix.
        val result = preFilter.tryHandle("test-user", "this is my task", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.Handled)
        val handled = result as PreFilterResult.Handled
        assertFalse(handled.responseText.contains("Ready to get things done"))
    }

    @Test
    fun `hiCommaAddTask_stillReachesLlm`() = runTest {
        // A greeting PREFIX must not swallow the command. The exact-
        // only Guard 1 does not match "hi, add a task..." — the
        // message keeps going and the A14(b) "add task" shortcut
        // drafts the task. (The name keeps the brief's intent — the
        // command survives the greeting — but the real path is the
        // shortcut, not the LLM.)
        val result = preFilter.tryHandle("test-user", "hi, add a task to buy milk", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertTrue(draft.title.contains("buy milk"))
    }

    @Test
    fun `okayAddTask_isNotSwallowedByGreeting`() = runTest {
        // Same as above for "okay, ...": the ack word must not eat
        // the command that follows it.
        val result = preFilter.tryHandle("test-user", "okay, add a task to buy milk", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertTrue(draft.title.contains("buy milk"))
    }

    @Test
    fun `history_doesNotGreet`() = runTest {
        // "history" contains "hi" as a substring — it must never be
        // answered with the greeting.
        val result = preFilter.tryHandle("test-user", "history", emptyList(), emptyList())
        assertFalse(
            result is PreFilterResult.Handled &&
                (result as PreFilterResult.Handled).responseText.contains("Ready to get things done")
        )
    }

    @Test
    fun `high_doesNotGreet`() = runTest {
        // "high" starts with "hi" — same substring trap as "history".
        val result = preFilter.tryHandle("test-user", "high", emptyList(), emptyList())
        assertFalse(
            result is PreFilterResult.Handled &&
                (result as PreFilterResult.Handled).responseText.contains("Ready to get things done")
        )
    }

    // ---- A11 — priority/category match by word, not substring (2026-12-06) ----
    // These assert ONLY draft priority/category — titles and hours
    // are already pinned by the existing tests for the same inputs.

    @Test
    fun `highway_isNotHighPriority`() = runTest {
        // NOTE: the brief's input "take the highway at 5" carries a
        // bare hour, which asks AM/PM instead of drafting — "5pm"
        // keeps the same word ("highway") and produces the draft
        // whose priority is the point of this test.
        // NOTE 2 (CI round 1): the matcher drafts this as a
        // REMINDER, not a TASK — the kind is the matcher's business,
        // the priority is the fix's. Assert priority only, never kind.
        val result = preFilter.tryHandle("test-user", "take the highway at 5pm", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(com.nextgentool.nudgy.data.model.Priority.MEDIUM, draft.priority)
    }

    @Test
    fun `workout_isNotWorkCategory`() = runTest {
        // NOTE (CI round 1): the matcher drafts this as a SCHEDULE,
        // not a TASK — assert category only, never kind.
        val result = preFilter.tryHandle("test-user", "30 minute workout at 5pm", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(com.nextgentool.nudgy.data.model.TaskCategory.PERSONAL, draft.category)
    }

    @Test
    fun `homework_isStudyCategory`() = runTest {
        // "homework" no longer matches "work" (boundary) — and it is
        // STUDY, not PERSONAL: the new explicit entry.
        val result = preFilter.tryHandle("test-user", "do my homework", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals(com.nextgentool.nudgy.data.model.TaskCategory.STUDY, draft.category)
    }

    @Test
    fun `facebook_isNotStudyCategory`() = runTest {
        // "facebook" contains "book" as a substring — boundary
        // matching must not call it STUDY.
        // NOTE (CI round 1): the brief's bare "post on facebook"
        // does not draft at all — the matcher returns SCHEDULE with
        // no time, so step 3 asks for the time instead. "at 5pm"
        // keeps the same word ("facebook") and produces the draft
        // whose category is the point of this test. The matcher
        // drafts it as a SCHEDULE, not a TASK — assert category
        // only, never kind.
        val result = preFilter.tryHandle("test-user", "post on facebook at 5pm", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(com.nextgentool.nudgy.data.model.TaskCategory.PERSONAL, draft.category)
    }

    @Test
    fun `projector_isNotWorkCategory`() = runTest {
        // "projector" contains "project" as a substring.
        val result = preFilter.tryHandle("test-user", "buy a projector", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals(com.nextgentool.nudgy.data.model.TaskCategory.PERSONAL, draft.category)
    }

    @Test
    fun `urgent_stillHighPriority`() = runTest {
        // Whole-word "urgent" still means HIGH (regression pin).
        val result = preFilter.tryHandle("test-user", "urgent: pay the bill", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals(com.nextgentool.nudgy.data.model.Priority.HIGH, draft.priority)
    }

    @Test
    fun `urgently_stillHighPriority`() = runTest {
        // "urgently" is the new explicit entry — "urgent" alone
        // would no longer match inside it.
        val result = preFilter.tryHandle("test-user", "urgently pay the bill", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals(com.nextgentool.nudgy.data.model.Priority.HIGH, draft.priority)
    }

    @Test
    fun `realWork_stillWorkCategory`() = runTest {
        // Whole-word "work" still means WORK (regression pin).
        val result = preFilter.tryHandle("test-user", "finish the work report", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(DraftKind.TASK, draft.kind)
        assertEquals(com.nextgentool.nudgy.data.model.TaskCategory.WORK, draft.category)
    }

    @Test
    fun `classroom_isStudyCategory`() = runTest {
        // NOTE: the brief's input "classroom setup at 9" carries a
        // bare hour, which asks AM/PM instead of drafting — "9am"
        // keeps the same word ("classroom") and produces the draft.
        // NOTE 2 (CI round 1): the matcher drafts this as a
        // SCHEDULE, not a TASK — assert category only, never kind.
        val result = preFilter.tryHandle("test-user", "classroom setup at 9am", emptyList(), emptyList())
        assertTrue(result is PreFilterResult.PendingDraft)
        val draft = (result as PreFilterResult.PendingDraft).draft
        assertEquals(com.nextgentool.nudgy.data.model.TaskCategory.STUDY, draft.category)
    }

    // ---- A12 — 24-hour expiry on a pending clarification (2026-12-06) ----

    /** Seats the stored pending with a forged age (via the test seam)
     *  so the expiry check is testable without waiting. Fails the test
     *  if no pending is stored — every expiry test stores one first. */
    private fun ageStoredPending(hoursAgo: Long) {
        val stored = preFilter.pendingClarificationForTest()
        assertNotNull(stored)
        preFilter.setPendingClarificationForTest(
            stored!!.copy(createdAtEpochMillis = System.currentTimeMillis() - hoursAgo * 60 * 60 * 1000L)
        )
    }

    @Test
    fun `expiredPending_isNotAnswered`() = runTest {
        seedTask("Meeting with Rafi", dueInDays = 1)
        val asked = preFilter.tryHandle("test-user", "cancel meeting with Rafi", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        assertTrue(preFilter.hasPendingClarification())
        // 25 hours old: past the 24-hour expiry.
        ageStoredPending(25)
        val answered = preFilter.tryHandle("test-user", "yes", emptyList(), emptyList())
        // The stale question is never answered: the task survives, the
        // pending is gone, and "yes" is processed as a fresh message.
        assertFalse(preFilter.hasPendingClarification())
        val remaining = tasks.getAllTasksOnce("test-user")
        assertEquals(1, remaining.size)
        assertEquals("Meeting with Rafi", remaining.single().title)
        if (answered is PreFilterResult.Handled) {
            assertFalse(answered.responseText.contains("Cancelled \"Meeting with Rafi\""))
        }
    }

    @Test
    fun `freshPending_isStillAnswered`() = runTest {
        seedTask("Meeting with Rafi", dueInDays = 1)
        val asked = preFilter.tryHandle("test-user", "cancel meeting with Rafi", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        // 1 hour old: well inside the 24-hour expiry — the question
        // still answers exactly as before.
        ageStoredPending(1)
        val deleted = preFilter.tryHandle("test-user", "yes", emptyList(), emptyList())
        assertTrue(deleted is PreFilterResult.Handled)
        assertTrue((deleted as PreFilterResult.Handled).responseText.contains("Cancelled \"Meeting with Rafi\""))
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `expiredAmPm_isNotAnswered`() = runTest {
        val asked = preFilter.tryHandle("test-user", "call mom at 5", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        assertTrue(preFilter.hasPendingClarification())
        // 25 hours old: the AM/PM answer must not build a draft from
        // the stale title — "5 PM" is processed as a fresh message.
        ageStoredPending(25)
        val answered = preFilter.tryHandle("test-user", "5 PM", emptyList(), emptyList())
        assertFalse(preFilter.hasPendingClarification())
        if (answered is PreFilterResult.PendingDraft) {
            assertFalse(answered.draft.title.contains("call mom", ignoreCase = true))
        }
        assertTrue(tasks.getAllTasksOnce("test-user").isEmpty())
    }

    @Test
    fun `resetPendingState_clearsTheQuestion`() = runTest {
        seedTask("Meeting with Rafi", dueInDays = 1)
        val asked = preFilter.tryHandle("test-user", "cancel meeting with Rafi", emptyList(), emptyList())
        assertTrue(asked is PreFilterResult.Handled)
        assertTrue(preFilter.hasPendingClarification())
        // The reset entry the ChatViewModel calls on a uid flip.
        preFilter.clearPendingClarification()
        assertFalse(preFilter.hasPendingClarification())
        // "yes" afterwards is an ordinary message: nothing is deleted.
        preFilter.tryHandle("test-user", "yes", emptyList(), emptyList())
        val remaining = tasks.getAllTasksOnce("test-user")
        assertEquals(1, remaining.size)
        assertEquals("Meeting with Rafi", remaining.single().title)
    }
}
