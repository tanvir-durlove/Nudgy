package com.nextgentool.nudgy.ai

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.FakeGroupRemoteGateway
import com.nextgentool.nudgy.data.repository.GroupRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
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
import java.time.LocalDate
import java.time.ZoneId

/**
 * Batch 4 PR-1 — engine create-only mode (spec §6.1/§6.4, Q1/Q5).
 * Quick Add executes CREATE_TASK / CREATE_SCHEDULE / CLARIFY /
 * NONE only; edit/cancel/bulk/query/plan/focus/template/group/
 * subtask are refused with the "say it in Chat" note, exact
 * commands get the same note, and guest/cap/401/network outcomes
 * always carry keep-as-task (≤3 pills, keep first). Chat mode
 * regression is ChatEngineTest, unchanged.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChatEngineQuickAddModeTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var taskRepository: TaskRepository
    private lateinit var calendarRepository: CalendarRepository
    private lateinit var groupRepository: GroupRepository
    private var online = true
    private val turnCompletedCalls = mutableListOf<Boolean>()

    private val uid = "quickadd-user"
    private val today: LocalDate = LocalDate.now()
    private val tomorrow: LocalDate = today.plusDays(1)

    private class FakeTransport(
        private val outcomes: ArrayDeque<ProxyHttpResponse>
    ) : ProxyTransport {
        val calls = mutableListOf<Triple<String, String, String?>>()
        override suspend fun execute(
            method: String,
            url: String,
            bearerToken: String,
            jsonBody: String?
        ): ProxyHttpResponse {
            calls.add(Triple(method, url, jsonBody))
            return outcomes.removeFirst()
        }
    }

    private val capJson =
        """{"used":1,"freeLimit":5,"rewardedGranted":0,"remaining":4,"rewardedAvailable":true}"""

    private fun success(
        actions: String,
        reply: String = "ঠিক আছে।",
        clarify: String = "null",
        suggestions: String = "[]"
    ) = ProxyHttpResponse(
        200,
        """{"promptVersion":"v4","language":"bn","reply":"$reply",""" +
            """"actions":$actions,"clarify":$clarify,"suggestions":$suggestions,"cap":$capJson}"""
    )

    private fun engine(transport: FakeTransport) = ChatEngine(
        context = context,
        taskRepository = taskRepository,
        calendarRepository = calendarRepository,
        groupRepository = groupRepository,
        proxyClient = ProxyChatClient(
            tokenProvider = object : IdTokenProvider {
                override suspend fun idToken(forceRefresh: Boolean) = "token"
            },
            transport = transport,
            baseUrl = "https://proxy.example",
            rateLimitRetryDelayMs = 0L,
            sleeper = { }
        ),
        connectivity = LlmConnectivity { online },
        onTurnCompleted = { turnCompletedCalls += it }
    )

    private suspend fun ChatEngine.quickAdd(
        message: String,
        isGuest: Boolean = false,
        appLanguage: String = "bn",
        adsEnabled: Boolean = false
    ) = handle(
        uid, isGuest, message, emptyList(), appLanguage, adsEnabled,
        mode = ChatEngineMode.QUICK_ADD
    )

    private fun millis(date: LocalDate, hour: Int): Long =
        date.atTime(hour, 0).atZone(ZoneId.systemDefault())
            .toInstant().toEpochMilli()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("nudgy_chat_engine", Context.MODE_PRIVATE)
            .edit().clear().apply()
        context.getSharedPreferences("nudgy_auth_prefs", Context.MODE_PRIVATE)
            .edit().putString("active_user_id", uid).apply()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        taskRepository = TaskRepository(context, db)
        calendarRepository = CalendarRepository(context, db)
        groupRepository = GroupRepository(context, db, FakeGroupRemoteGateway())
        online = true
        turnCompletedCalls.clear()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `exact command gets the chat note and zero proxy calls`() = runTest {
        taskRepository.createTask(uid, "মাকে কল", dueEpochMillis = millis(today, 17))
        val transport = FakeTransport(ArrayDeque())
        val outcome = engine(transport).quickAdd("আজকের কাজ দেখাও")
        assertEquals(0, transport.calls.size)
        assertTrue(outcome.replyText.contains("Chat-এ বলো"))
        assertTrue(outcome.turnItems.isEmpty())
        assertTrue(outcome.pills.single().context is PillContext.OpenChat)
        assertNull(outcome.undo)
    }

    @Test
    fun `guest gets keep first then sign in and never reaches proxy`() = runTest {
        val transport = FakeTransport(ArrayDeque())
        val outcome = engine(transport).quickAdd(
            "কাল সকাল ৯টায় মাকে কল", isGuest = true
        )
        assertEquals(0, transport.calls.size)
        assertEquals(2, outcome.pills.size)
        assertTrue(outcome.pills[0].context is PillContext.KeepAsTask)
        assertTrue(outcome.pills[1].context is PillContext.SignIn)
        // The guest text must not promise exact commands here.
        assertFalse(outcome.replyText.contains("নির্দিষ্ট command"))
    }

    @Test
    fun `create and schedule execute, cap and turn hook land`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"},""" +
                            """{"type":"CREATE_SCHEDULE","title":"মিটিং","date":"$tomorrow","time":"11:00"}]"""
                    )
                )
            )
        )
        val outcome = engine(transport).quickAdd("কাল সকাল ৯টায় মাকে কল, ১১টায় মিটিং")
        assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        assertEquals(
            1,
            calendarRepository.observeEventsForDay(uid, millis(tomorrow, 0))
                .first().size
        )
        assertEquals(4, outcome.cap?.remaining)
        assertNotNull(outcome.undo)
        // §6.1: the turn-completed hook fires for Quick Add turns too.
        assertEquals(listOf(true), turnCompletedCalls)
    }

    @Test
    fun `clarify executes with answer pills`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CLARIFY","title":"কল"}]""",
                        clarify = """{"question":"কাকে কল করবে?","options":[{"label":"মাকে"},{"label":"বাবাকে"}]}"""
                    )
                )
            )
        )
        val outcome = engine(transport).quickAdd("কাল কল করতে হবে")
        assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
        assertTrue(outcome.replyText.contains("কাকে কল করবে?"))
        assertEquals(2, outcome.pills.size)
        assertTrue(
            outcome.pills.all { it.context is PillContext.ClarifyAnswer }
        )
    }

    @Test
    fun `edit cancel complete priority query plan focus template group subtask are refused`() =
        runTest {
            val existing = taskRepository.createTask(
                uid, "মাকে কল", dueEpochMillis = millis(today, 17)
            )
            val refusedTypes = listOf(
                "EDIT_TASK", "CANCEL_TASK", "COMPLETE_TASK", "SET_PRIORITY",
                "QUERY", "PLAN_DAY", "FOCUS", "APPLY_TEMPLATE",
                "GROUP_ASSIGN", "CREATE_SUBTASK"
            )
            val actions = refusedTypes.joinToString(",") { type ->
                """{"type":"$type","title":"মাকে কল","targetTaskId":"${existing.id}","date":"$today","time":"18:00","priority":"HIGH","groupName":"DIU"}"""
            }
            val transport = FakeTransport(
                ArrayDeque(listOf(success("[$actions]", reply = "করে দিয়েছি।")))
            )
            val outcome = engine(transport).quickAdd("কাল সব বদলে দাও")
            // Nothing executed: the row is untouched, no event, no plan.
            val tasks = taskRepository.getAllTasksOnce(uid)
            assertEquals(1, tasks.size)
            assertEquals(millis(today, 17), tasks.single().dueDateEpochMillis)
            assertFalse(tasks.single().isCompleted)
            assertTrue(
                calendarRepository.observeEventsForDay(uid, millis(today, 0))
                    .first().isEmpty()
            )
            assertFalse(outcome.planRequested)
            assertNull(outcome.undo)
            // The model's claim is not repeated; the note is the reply.
            assertTrue(outcome.replyText.contains("Chat-এ বলো"))
            assertFalse(outcome.replyText.contains("করে দিয়েছি"))
            assertTrue(outcome.pills.single().context is PillContext.OpenChat)
        }

    @Test
    fun `mixed create and refused executes the create and notes the rest`() = runTest {
        val existing = taskRepository.createTask(
            uid, "পুরনো কাজ", dueEpochMillis = millis(today, 17)
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"},""" +
                            """{"type":"CANCEL_TASK","title":"পুরনো কাজ","targetTaskId":"${existing.id}"}]"""
                    )
                )
            )
        )
        val outcome = engine(transport).quickAdd("কাল মাকে কল আর পুরনোটা বাদ")
        val titles = taskRepository.getAllTasksOnce(uid).map { it.title }
        assertEquals(setOf("পুরনো কাজ", "মাকে কল"), titles.toSet())
        assertTrue(outcome.turnItems.any { it.title.contains("মাকে কল") })
        assertTrue(outcome.turnItems.any { it.title.contains("Chat-এ বলো") })
        assertNotNull(outcome.undo)
    }

    @Test
    fun `bulk cancel never builds a confirm pill in quick add`() = runTest {
        val first = taskRepository.createTask(uid, "এক", dueEpochMillis = millis(today, 9))
        val second = taskRepository.createTask(uid, "দুই", dueEpochMillis = millis(today, 10))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CANCEL_TASK","title":"এক","targetTaskId":"${first.id}"},""" +
                            """{"type":"CANCEL_TASK","title":"দুই","targetTaskId":"${second.id}"}]"""
                    )
                )
            )
        )
        val outcome = engine(transport).quickAdd("কাল সব মুছে দাও")
        assertEquals(2, taskRepository.getAllTasksOnce(uid).size)
        assertTrue(
            outcome.pills.none { it.context is PillContext.BulkDeleteConfirm }
        )
        assertTrue(outcome.replyText.contains("Chat-এ বলো"))
    }

    @Test
    fun `bulk delete clarify gets the note and no answer pills`() = runTest {
        taskRepository.createTask(uid, "এক", dueEpochMillis = millis(today, 9))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CLARIFY","title":"সব"}]""",
                        clarify = """{"question":"সব ১টা কাজ মুছবো?","options":[{"label":"হ্যাঁ"},{"label":"না"}]}"""
                    )
                )
            )
        )
        val outcome = engine(transport).quickAdd("সব কাজ মুছে দাও কাল")
        assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        assertTrue(
            outcome.pills.none { it.context is PillContext.ClarifyAnswer }
        )
        assertTrue(
            outcome.pills.none { it.context is PillContext.BulkDeleteConfirm }
        )
        assertTrue(outcome.turnItems.any { it.title.contains("Chat-এ বলো") })
        assertTrue(outcome.pills.single().context is PillContext.OpenChat)
    }

    @Test
    fun `cap outcome keeps keep pill first and rewarded after it`() = runTest {
        val capDone =
            """{"used":5,"freeLimit":5,"rewardedGranted":0,"remaining":0,"rewardedAvailable":true}"""
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    ProxyHttpResponse(
                        429,
                        """{"error":"cap_exceeded","cap":$capDone}"""
                    ),
                    ProxyHttpResponse(
                        429,
                        """{"error":"cap_exceeded","cap":$capDone}"""
                    )
                )
            )
        )
        val engine = engine(transport)
        // Ads on + grant possible: keep, then rewarded (≤3).
        val withAds = engine.quickAdd("কাল মাকে কল", adsEnabled = true)
        assertEquals(2, withAds.pills.size)
        assertTrue(withAds.pills[0].context is PillContext.KeepAsTask)
        assertTrue(withAds.pills[1].context is PillContext.Rewarded)
        assertEquals(0, withAds.cap?.remaining)
        // Ads off (today's reality): the message + keep only.
        val noAds = engine.quickAdd("কাল মাকে কল", adsEnabled = false)
        assertEquals(1, noAds.pills.size)
        assertTrue(noAds.pills.single().context is PillContext.KeepAsTask)
        // Quick Add cap text never promises exact commands.
        assertFalse(noAds.replyText.contains("নির্দিষ্ট command"))
    }

    @Test
    fun `sign in again and network outcomes carry keep in quick add`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    ProxyHttpResponse(401, """{"error":"unauthorized"}"""),
                    ProxyHttpResponse(401, """{"error":"unauthorized"}""")
                )
            )
        )
        val outcome = engine(transport).quickAdd("কাল মাকে কল")
        assertTrue(outcome.pills[0].context is PillContext.KeepAsTask)
        assertTrue(outcome.pills[1].context is PillContext.SignIn)
    }

    @Test
    fun `offline outcome keeps keep pill`() = runTest {
        online = false
        val transport = FakeTransport(ArrayDeque())
        val outcome = engine(transport).quickAdd("কাল মাকে কল")
        assertEquals(0, transport.calls.size)
        assertTrue(outcome.pills.single().context is PillContext.KeepAsTask)
    }

    @Test
    fun `banglish refused action note mirrors banglish`() = runTest {
        val existing = taskRepository.createTask(
            uid, "ma ke call", dueEpochMillis = millis(today, 17)
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CANCEL_TASK","title":"ma ke call","targetTaskId":"${existing.id}"}]""",
                        reply = "Muche diyechi."
                    )
                )
            )
        )
        val outcome = engine(transport).quickAdd(
            "kal ma ke call ta bad dao", appLanguage = "bn"
        )
        assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        assertTrue(outcome.replyText.contains("Chat-e bolo"))
        assertEquals("Chat kholo", outcome.pills.single().pill.label)
    }

    @Test
    fun `destructive pill contexts never execute from quick add`() = runTest {
        val existing = taskRepository.createTask(
            uid, "মাকে কল", dueEpochMillis = millis(today, 17)
        )
        val engine = engine(FakeTransport(ArrayDeque()))
        val bulk = engine.executePill(
            uid, PillContext.BulkDeleteConfirm(listOf(existing.id)),
            "bn", "সব মুছো", mode = ChatEngineMode.QUICK_ADD
        )
        assertNotNull(bulk)
        assertTrue(bulk!!.replyText.contains("Chat-এ বলো"))
        assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        val templates = engine.executePill(
            uid, PillContext.ShowTemplates, "bn", "template দেখাও",
            mode = ChatEngineMode.QUICK_ADD
        )
        assertTrue(templates!!.replyText.contains("Chat-এ বলো"))
    }

    @Test
    fun `keep pill from quick add creates today task with undo`() = runTest {
        val transport = FakeTransport(ArrayDeque())
        val engine = engine(transport)
        val guest = engine.quickAdd("কাল মাকে কল", isGuest = true)
        val keep = guest.pills.first { it.context is PillContext.KeepAsTask }
        val kept = engine.executePill(
            uid, keep.context, "bn", "কাল মাকে কল",
            mode = ChatEngineMode.QUICK_ADD
        )!!
        val tasks = taskRepository.getAllTasksOnce(uid)
        assertEquals(1, tasks.size)
        assertEquals("কাল মাকে কল", tasks.single().title)
        assertTrue(engine.undo(uid, kept.undo!!))
        assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
    }

    @Test
    fun `held duplicate plus refused cancel does not repeat the model claim`() = runTest {
        // CodeRabbit PR #271: a duplicate pill is not executed
        // work. Nothing ran, so the note is the reply — the
        // add-anyway pill still rides along.
        taskRepository.createTask(uid, "মাকে কল", dueEpochMillis = millis(today, 17))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$today","time":"17:00"},""" +
                            """{"type":"CANCEL_TASK","title":"পুরনো","targetTaskId":"${taskRepository.getAllTasksOnce(uid).single().id}"}]""",
                        reply = "তৈরি করে পুরনোটা মুছে দিয়েছি।",
                        suggestions = """[{"kind":"DUPLICATE","label":"তবু যোগ করো"}]"""
                    )
                )
            )
        )
        val outcome = engine(transport).quickAdd("আজ মাকে কল আর পুরনোটা বাদ")
        assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        assertTrue(outcome.replyText.contains("Chat-এ বলো"))
        assertFalse(outcome.replyText.contains("মুছে দিয়েছি"))
        assertTrue(
            outcome.pills.any { it.context is PillContext.DuplicateCreate }
        )
    }
}
