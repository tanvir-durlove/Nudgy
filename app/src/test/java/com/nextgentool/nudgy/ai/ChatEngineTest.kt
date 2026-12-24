package com.nextgentool.nudgy.ai

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.GroupEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.FakeGroupRemoteGateway
import com.nextgentool.nudgy.data.repository.GroupRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.model.TemplateDraft
import kotlinx.coroutines.async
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
 * Batch 3 PR-3 — router + execution over real in-memory Room and a
 * fake proxy transport. Pins spec §1 order (exact/guest/offline
 * before proxy), §2.5 every action type + Undo, §2.3/§2.4 pills,
 * §3.3 error language, §6.2 admin re-verification, B4/B9/B11.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChatEngineTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var taskRepository: TaskRepository
    private lateinit var calendarRepository: CalendarRepository
    private lateinit var groupRepository: GroupRepository
    private var online = true
    private val turnCompletedCalls = mutableListOf<Boolean>()

    private val uid = "engine-user"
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
        suggestions: String = "[]",
        language: String = "bn"
    ) = ProxyHttpResponse(
        200,
        """{"promptVersion":"v3","language":"$language","reply":"$reply",""" +
            """"actions":$actions,"clarify":$clarify,"suggestions":$suggestions,"cap":$capJson}"""
    )

    private fun engine(
        transport: FakeTransport,
        nowProvider: () -> Long = { System.currentTimeMillis() },
        groupRepo: GroupRepository = groupRepository
    ) = ChatEngine(
        context = context,
        taskRepository = taskRepository,
        calendarRepository = calendarRepository,
        groupRepository = groupRepo,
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
        onTurnCompleted = { turnCompletedCalls += it },
        nowProvider = nowProvider
    )

    private suspend fun ChatEngine.send(
        message: String,
        isGuest: Boolean = false,
        appLanguage: String = "bn",
        adsEnabled: Boolean = false
    ) = handle(uid, isGuest, message, emptyList(), appLanguage, adsEnabled)

    private fun millis(date: LocalDate, hour: Int, minute: Int = 0): Long =
        date.atTime(hour, minute).atZone(ZoneId.systemDefault())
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
    fun `exact command answers locally with zero proxy calls`() = runTest {
        taskRepository.createTask(uid, "মাকে কল", dueEpochMillis = millis(today, 17))
        val transport = FakeTransport(ArrayDeque())
        val outcome = engine(transport).send("আজকের কাজ দেখাও")
        assertEquals(0, transport.calls.size)
        assertTrue(outcome.turnItems.any { it.title.contains("মাকে কল") })
        assertNull(outcome.cap)
    }

    @Test
    fun `guest never reaches the proxy and gets a sign-in pill`() = runTest {
        val transport = FakeTransport(ArrayDeque())
        val outcome = engine(transport).send("কাল মাকে কল করতে হবে", isGuest = true)
        assertEquals(0, transport.calls.size)
        assertTrue(outcome.pills.single().context is PillContext.SignIn)
    }

    @Test
    fun `offline offers keep-as-task and the pill creates with undo`() = runTest {
        online = false
        val transport = FakeTransport(ArrayDeque())
        val engine = engine(transport)
        val outcome = engine.send("বাজার করতে হবে")
        assertEquals(0, transport.calls.size)
        val pill = outcome.pills.single()
        assertTrue(pill.context is PillContext.KeepAsTask)
        val kept = engine.executePill(uid, pill.context, "bn", "বাজার করতে হবে")!!
        assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        assertTrue(engine.undo(uid, kept.undo!!))
        assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
    }

    @Test
    fun `create task executes before reply, cap lands, undo deletes, notice once`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00","priority":"HIGH","confidence":0.95}]"""
                    ),
                    success("""[{"type":"NONE","title":"x"}]""")
                )
            )
        )
        val engine = engine(transport)
        val outcome = engine.send("কাল সকাল ৯টায় মাকে কল")
        val tasks = taskRepository.getAllTasksOnce(uid)
        assertEquals(1, tasks.size)
        assertEquals(Priority.HIGH, tasks.single().priority)
        assertEquals(millis(tomorrow, 9), tasks.single().dueDateEpochMillis)
        assertEquals(4, outcome.cap?.remaining)
        // B11: the one-time privacy notice rides the first reply only.
        assertTrue(outcome.replyText.contains("chat service"))
        assertTrue(outcome.replyText.contains("group"))
        assertTrue(outcome.replyText.contains("template"))
        assertTrue(outcome.replyText.contains("history"))
        assertTrue(engine.undo(uid, outcome.undo!!))
        assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
        val second = engine.send("হ্যালো")
        assertFalse(second.replyText.contains("chat service"))
        // §4.3 hook: first turn of the day, then not.
        assertEquals(listOf(true, false), turnCompletedCalls)
    }

    @Test
    fun `timeless creates spread into different free slots`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"এক","date":"$tomorrow"},""" +
                            """{"type":"CREATE_TASK","title":"দুই","date":"$tomorrow"}]"""
                    )
                )
            )
        )
        engine(transport).send("কাল এক আর দুই")
        val tasks = taskRepository.getAllTasksOnce(uid)
        assertEquals(2, tasks.size)
        val slots = tasks.map { it.plannedStartEpochMillis }
        assertTrue(slots.all { it != null })
        assertEquals(2, slots.distinct().size)
    }

    @Test
    fun `schedule focus query and none execute`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_SCHEDULE","title":"মিটিং","date":"$today","time":"15:00","durationMinutes":60,"location":"Zoom"}]"""
                    ),
                    success("""[{"type":"FOCUS","title":"পড়া","durationMinutes":25}]"""),
                    success("""[{"type":"QUERY","title":"আজ","date":"$today"}]""")
                )
            )
        )
        val engine = engine(transport)
        val schedule = engine.send("আজ ৩টায় মিটিং")
        var events = calendarRepository.observeAllEvents(uid).first()
        assertEquals(1, events.size)
        assertEquals("Zoom", events.single().locationOrLink)
        assertTrue(engine.undo(uid, schedule.undo!!))
        assertEquals(0, calendarRepository.observeAllEvents(uid).first().size)

        val focus = engine.send("২৫ মিনিট পড়ায় ফোকাস")
        events = calendarRepository.observeAllEvents(uid).first()
        assertEquals(1, events.size)
        assertEquals("FOCUS_TIME", events.single().eventType)
        assertTrue(engine.undo(uid, focus.undo!!))

        taskRepository.createTask(uid, "আজকের কাজ", dueEpochMillis = millis(today, 10))
        val query = engine.send("আজ কী আছে বলো তো")
        assertTrue(query.turnItems.any { it.title.contains("আজকের কাজ") })
    }

    @Test
    fun `edit priority complete cancel each undo back`() = runTest {
        val task = taskRepository.createTask(uid, "রিপোর্ট", dueEpochMillis = millis(today, 10))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"EDIT_TASK","title":"রিপোর্ট পাঠাও","date":"$today","time":"12:00","targetTaskId":"${task.id}"}]"""
                    ),
                    success(
                        """[{"type":"SET_PRIORITY","title":"রিপোর্ট পাঠাও","priority":"HIGH","targetTaskId":"${task.id}"}]"""
                    ),
                    success(
                        """[{"type":"COMPLETE_TASK","title":"রিপোর্ট পাঠাও","targetTaskId":"${task.id}"}]"""
                    ),
                    success(
                        """[{"type":"CANCEL_TASK","title":"রিপোর্ট পাঠাও","targetTaskId":"${task.id}"}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val edited = engine.send("রিপোর্টটা ১২টায় সরাও")
        assertEquals(millis(today, 12), taskRepository.getTaskById(task.id)!!.dueDateEpochMillis)
        assertTrue(engine.undo(uid, edited.undo!!))
        assertEquals(millis(today, 10), taskRepository.getTaskById(task.id)!!.dueDateEpochMillis)

        val prioritized = engine.send("রিপোর্টটা জরুরি")
        assertEquals(Priority.HIGH, taskRepository.getTaskById(task.id)!!.priority)
        assertTrue(engine.undo(uid, prioritized.undo!!))
        assertEquals(Priority.MEDIUM, taskRepository.getTaskById(task.id)!!.priority)

        val completed = engine.send("রিপোর্ট হয়ে গেছে")
        assertTrue(taskRepository.getTaskById(task.id)!!.isCompleted)
        assertTrue(engine.undo(uid, completed.undo!!))
        assertFalse(taskRepository.getTaskById(task.id)!!.isCompleted)

        val cancelled = engine.send("রিপোর্ট বাতিল করো")
        assertNull(taskRepository.getTaskById(task.id))
        assertTrue(engine.undo(uid, cancelled.undo!!))
        assertNotNull(taskRepository.getTaskById(task.id))
    }

    @Test
    fun `completing recurring spawns next and undo removes it`() = runTest {
        val task = taskRepository.createTask(
            uid, "ওষুধ", dueEpochMillis = millis(today, 8), recurrenceRule = "DAILY"
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"COMPLETE_TASK","title":"ওষুধ","targetTaskId":"${task.id}"}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val outcome = engine.send("ওষুধ খেয়েছি")
        assertEquals(2, taskRepository.getAllTasksOnce(uid).size)
        assertEquals(1, outcome.undo!!.nextOccurrenceIds.size)
        assertEquals(
            millis(tomorrow, 8),
            taskRepository.getTaskById(
                outcome.undo!!.nextOccurrenceIds.single()
            )!!.dueDateEpochMillis
        )
        assertTrue(engine.undo(uid, outcome.undo!!))
        val remaining = taskRepository.getAllTasksOnce(uid)
        assertEquals(1, remaining.size)
        assertFalse(remaining.single().isCompleted)
    }

    @Test
    fun `recurring cancel asks scope and both scopes undo`() = runTest {
        val task = taskRepository.createTask(
            uid, "ওষুধ", dueEpochMillis = millis(today, 8), recurrenceRule = "DAILY"
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CLARIFY","title":"ওষুধ"}]""",
                        clarify = """{"question":"শুধু আজকেরটা, নাকি সবগুলো?",""" +
                            """"options":[{"label":"শুধু আজকেরটা"},{"label":"সবগুলো"}],""" +
                            """"targetTaskId":"${task.id}"}"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val outcome = engine.send("ওষুধ বাতিল করো")
        assertEquals(2, outcome.pills.size)
        assertTrue(outcome.pills.all { it.context is PillContext.RecurringScope })
        // Nothing deleted before the tap.
        assertNotNull(taskRepository.getTaskById(task.id))
        val todayPill = outcome.pills.first {
            (it.context as PillContext.RecurringScope).cancelAll.not()
        }
        val done = engine.executePill(uid, todayPill.context, "bn", "ওষুধ বাতিল করো")!!
        assertTrue(taskRepository.getTaskById(task.id)!!.isCompleted)
        assertEquals(2, taskRepository.getAllTasksOnce(uid).size)
        assertTrue(engine.undo(uid, done.undo!!))
        assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        assertFalse(taskRepository.getTaskById(task.id)!!.isCompleted)
    }

    @Test
    fun `bulk cancel waits for confirm then undo restores all`() = runTest {
        val a = taskRepository.createTask(uid, "এক", dueEpochMillis = millis(today, 10))
        val b = taskRepository.createTask(uid, "দুই", dueEpochMillis = millis(today, 11))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CANCEL_TASK","title":"এক","targetTaskId":"${a.id}"},""" +
                            """{"type":"CANCEL_TASK","title":"দুই","targetTaskId":"${b.id}"}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val outcome = engine.send("সব মুছো")
        assertEquals(2, taskRepository.getAllTasksOnce(uid).size)
        val confirm = outcome.pills.single()
        assertTrue(confirm.context is PillContext.BulkDeleteConfirm)
        val done = engine.executePill(uid, confirm.context, "bn", "সব মুছো")!!
        assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
        assertTrue(engine.undo(uid, done.undo!!))
        assertEquals(2, taskRepository.getAllTasksOnce(uid).size)
    }

    @Test
    fun `clarify pills carry the label back as the answer`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CLARIFY","title":"কল"}]""",
                        clarify = """{"question":"কাকে কল করবে?","options":""" +
                            """[{"label":"মাকে"},{"label":"বাবাকে"},{"label":"ভাইকে"},{"label":"বোনকে"}]}"""
                    )
                )
            )
        )
        val outcome = engine(transport).send("কল করতে হবে")
        assertEquals(3, outcome.pills.size)
        assertEquals(
            "মাকে",
            (outcome.pills.first().context as PillContext.ClarifyAnswer).label
        )
    }

    @Test
    fun `duplicate suggestion creates nothing until add anyway`() = runTest {
        taskRepository.createTask(uid, "মাকে কল", dueEpochMillis = millis(today, 17))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$today","time":"17:00"}]""",
                        suggestions = """[{"kind":"DUPLICATE","label":"তবু যোগ করো"}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val outcome = engine.send("মাকে কল করতে হবে")
        assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        val pill = outcome.pills.single()
        assertTrue(pill.context is PillContext.DuplicateCreate)
        engine.executePill(uid, pill.context, "bn", "মাকে কল করতে হবে")
        assertEquals(2, taskRepository.getAllTasksOnce(uid).size)
    }

    @Test
    fun `conflict is noted with move pills and move works`() = runTest {
        calendarRepository.addEvent(
            uid, "মিটিং", millis(tomorrow, 17), millis(tomorrow, 18),
            locationOrLink = null, eventType = "EVENT"
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"জিম","date":"$tomorrow","time":"17:30"}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val outcome = engine.send("কাল সাড়ে ৫টায় জিম")
        assertTrue(outcome.turnItems.any { it.title.contains("মিটিং") })
        val move = outcome.pills.first {
            it.context is PillContext.ConflictMoveCreated
        }
        val moved = engine.executePill(uid, move.context, "bn", "কাল সাড়ে ৫টায় জিম")!!
        val task = taskRepository.getAllTasksOnce(uid).single()
        assertTrue(task.dueDateEpochMillis >= millis(tomorrow, 18))
        assertTrue(engine.undo(uid, moved.undo!!))
    }

    @Test
    fun `same-time multi create spreads instead of stacking`() = runTest {
        // Device test 2026-12-22: "আগামীকাল সকালে মাকে, রাহুলকে আর
        // তাসনিমকে আলাদা আলাদা ফোন" — the model fills সকাল as
        // 09:00 on all three; they must spread, not stack.
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"মাকে ফোন","date":"$tomorrow","time":"09:00"},""" +
                            """{"type":"CREATE_TASK","title":"রাহুলকে ফোন","date":"$tomorrow","time":"09:00"},""" +
                            """{"type":"CREATE_TASK","title":"তাসনিমকে ফোন","date":"$tomorrow","time":"09:00"}]"""
                    )
                )
            )
        )
        val outcome = engine(transport).send(
            "আগামীকাল সকালে মাকে, রাহুলকে আর তাসনিমকে আলাদা আলাদা ফোন"
        )
        val tasks = taskRepository.getAllTasksOnce(uid)
            .sortedBy { it.dueDateEpochMillis }
        assertEquals(3, tasks.size)
        assertEquals(
            listOf(millis(tomorrow, 9), millis(tomorrow, 9, 30), millis(tomorrow, 10)),
            tasks.map { it.dueDateEpochMillis }
        )
        assertEquals(
            tasks.map { it.dueDateEpochMillis },
            tasks.map { it.plannedStartEpochMillis }
        )
        // Spread silently: no conflict note for a clash the app
        // itself just resolved.
        assertTrue(outcome.turnItems.none { it.title.contains("খেয়াল করো") })
    }

    @Test
    fun `multi create first keeps stated time and rest spread past pre-existing`() =
        runTest {
            // U9: a pre-existing job at the stated time used to
            // block spreading for every create in the turn.
            calendarRepository.addEvent(
                uid, "মিটিং", millis(tomorrow, 9), millis(tomorrow, 10),
                locationOrLink = null, eventType = "EVENT"
            )
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে ফোন","date":"$tomorrow","time":"09:00"},""" +
                                """{"type":"CREATE_TASK","title":"রাহুলকে ফোন","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            val outcome = engine(transport).send("কাল সকাল ৯টায় মা আর রাহুলকে ফোন")
            // First create keeps the stated time (D7); the second
            // spreads past the meeting to the next free slot.
            val tasks = taskRepository.getAllTasksOnce(uid)
                .sortedBy { it.dueDateEpochMillis }
            assertEquals(2, tasks.size)
            assertEquals("মাকে ফোন", tasks[0].title)
            assertEquals(millis(tomorrow, 9), tasks[0].dueDateEpochMillis)
            assertEquals("রাহুলকে ফোন", tasks[1].title)
            assertEquals(millis(tomorrow, 10), tasks[1].dueDateEpochMillis)
            // Exactly one conflict note for the turn: the summary
            // line naming the existing job; no "ধাক্কা".
            val notes = outcome.turnItems.filter { it.title.contains("খেয়াল করো") }
            assertEquals(1, notes.size)
            // Chat UX PR-2: the conflict warning is a NOTE item,
            // the creates are openable TASK rows with snapshots.
            assertEquals(TurnItemKind.NOTE, notes.single().kind)
            assertNull(notes.single().id)
            val rows = outcome.turnItems.filter {
                it.kind == TurnItemKind.TASK
            }
            assertEquals(tasks.map { it.id }, rows.map { it.id })
            assertEquals(
                listOf(millis(tomorrow, 9), millis(tomorrow, 10)),
                rows.map { it.startMillis }
            )
            assertTrue(rows.all { it.openable })
            assertTrue(notes.single().title.contains("মিটিং"))
            assertTrue(notes.single().title.contains("9:00 AM"))
            assertTrue(notes.single().title.contains("বাকিগুলো"))
            assertTrue(outcome.turnItems.none { it.title.contains("ধাক্কা") })
            // The move pill belongs to the first clash.
            val move = outcome.pills.first {
                it.context is PillContext.ConflictMoveCreated
            }
            assertEquals(
                tasks[0].id,
                (move.context as PillContext.ConflictMoveCreated).taskId
            )
        }

    @Test
    fun `three creates with pre-existing at stated time spread with one note`() =
        runTest {
            // The device case (U9): "মাকে কল" already sits at
            // 09:00 from an earlier turn; three new creates at
            // 09:00 stacked there with three conflict notes.
            taskRepository.createTask(
                uid, "মাকে কল",
                dueEpochMillis = millis(tomorrow, 9),
                estimatedMinutes = 30
            )
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        success(
                            """[{"type":"CREATE_TASK","title":"তাসনিমকে কল","date":"$tomorrow","time":"09:00"},""" +
                                """{"type":"CREATE_TASK","title":"রাহুলকে কল","date":"$tomorrow","time":"09:00"},""" +
                                """{"type":"CREATE_TASK","title":"বাবাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            val outcome = engine(transport).send(
                "কাল সকাল ৯টায় তাসনিম, রাহুল আর বাবাকে কল"
            )
            val created = taskRepository.getAllTasksOnce(uid)
                .filter { it.title != "মাকে কল" }
                .sortedBy { it.dueDateEpochMillis }
            assertEquals(3, created.size)
            assertEquals(
                listOf(
                    millis(tomorrow, 9),
                    millis(tomorrow, 9, 30),
                    millis(tomorrow, 10)
                ),
                created.map { it.dueDateEpochMillis }
            )
            val notes = outcome.turnItems.filter { it.title.contains("খেয়াল করো") }
            assertEquals(1, notes.size)
            assertTrue(notes.single().title.contains("মাকে কল"))
        }

    @Test
    fun `single create clashing with pre-existing does not spread`() = runTest {
        // U9 boundary: spreading past a pre-existing clash is a
        // multi-create rule only; a single create keeps D7.
        calendarRepository.addEvent(
            uid, "মিটিং", millis(tomorrow, 9), millis(tomorrow, 10),
            locationOrLink = null, eventType = "EVENT"
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"মাকে ফোন","date":"$tomorrow","time":"09:00"}]"""
                    )
                )
            )
        )
        val outcome = engine(transport).send("কাল সকাল ৯টায় মাকে ফোন")
        val task = taskRepository.getAllTasksOnce(uid).single()
        assertEquals(millis(tomorrow, 9), task.dueDateEpochMillis)
        val notes = outcome.turnItems.filter { it.title.contains("খেয়াল করো") }
        assertEquals(1, notes.size)
        assertTrue(notes.single().title.contains("মাকে ফোন"))
        assertTrue(notes.single().title.contains("মিটিং"))
        assertTrue(
            outcome.pills.any { it.context is PillContext.ConflictMoveCreated }
        )
    }

    @Test
    fun `long task overlapping from previous evening blocks spread`() = runTest {
        // CodeRabbit PR #267: busy timeline must include a task
        // that starts the previous evening and runs into the day.
        taskRepository.createTask(
            uid, "লম্বা কাজ",
            dueEpochMillis = millis(today, 20),
            estimatedMinutes = 900
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"মাকে ফোন","date":"$tomorrow","time":"09:00"},""" +
                            """{"type":"CREATE_TASK","title":"রাহুলকে ফোন","date":"$tomorrow","time":"09:00"}]"""
                    )
                )
            )
        )
        val outcome = engine(transport).send("কাল ৯টায় মা আর রাহুলকে ফোন")
        val created = taskRepository.getAllTasksOnce(uid)
            .filter { it.title != "লম্বা কাজ" }
            .sortedBy { it.dueDateEpochMillis }
        assertEquals(2, created.size)
        // U9: the first create keeps 09:00 inside the long task's
        // span; the second spreads past its end — the overlapping
        // interval is seen. Expected end is elapsed-span math
        // (20:00 + 900 min), not local 11:00, so a DST switch
        // that night cannot break the pin (CodeRabbit PR #274).
        assertEquals(millis(tomorrow, 9), created[0].dueDateEpochMillis)
        assertEquals(
            millis(today, 20) + 900 * 60_000L,
            created[1].dueDateEpochMillis
        )
        assertTrue(outcome.turnItems.any { it.title.contains("লম্বা কাজ") })
    }

    @Test
    fun `identical conflict pair is noted once in a turn`() = runTest {
        calendarRepository.addEvent(
            uid, "মিটিং", millis(tomorrow, 9), millis(tomorrow, 10),
            locationOrLink = null, eventType = "EVENT"
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"মাকে ফোন","date":"$tomorrow","time":"09:00"},""" +
                            """{"type":"CREATE_TASK","title":"মাকে ফোন","date":"$tomorrow","time":"09:00"}]"""
                    )
                )
            )
        )
        val outcome = engine(transport).send("কাল ৯টায় মাকে ফোন")
        // U9: one note for the turn, and the second identical
        // create spreads past the meeting instead of stacking.
        val notes = outcome.turnItems.filter { it.title.contains("খেয়াল করো") }
        assertEquals(1, notes.size)
        val tasks = taskRepository.getAllTasksOnce(uid)
            .sortedBy { it.dueDateEpochMillis }
        assertEquals(
            listOf(millis(tomorrow, 9), millis(tomorrow, 10)),
            tasks.map { it.dueDateEpochMillis }
        )
    }

    @Test
    fun `banglish conflict note mirrors and names both`() = runTest {
        calendarRepository.addEvent(
            uid, "Meeting", millis(tomorrow, 9), millis(tomorrow, 10),
            locationOrLink = null, eventType = "EVENT"
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"Ma ke call","date":"$tomorrow","time":"09:00"}]""",
                        reply = "Thik ache.",
                        language = "banglish"
                    )
                )
            )
        )
        val outcome = engine(transport).send("kalke sokal 9tay ma ke call")
        val note = outcome.turnItems.single { it.title.contains("Kheyal koro") }
        assertTrue(note.title.contains("Ma ke call"))
        assertTrue(note.title.contains("Meeting"))
        assertTrue(!note.title.contains("dhakka"))
    }

    @Test
    fun `time pill dropped when the task already has a time`() = runTest {
        // Device test 2026-12-22: "সকাল ৯টা?" pill on a task
        // already placed at 09:00 — the model emitted TIME even
        // though it filled the time itself.
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"মাকে ফোন","date":"$tomorrow","time":"09:00"}]""",
                        suggestions = """[{"kind":"TIME","label":"সকাল ৯টা?"}]"""
                    )
                )
            )
        )
        val outcome = engine(transport).send("আগামীকাল সকালে মাকে ফোন")
        assertTrue(outcome.pills.none { it.context is PillContext.PickTime })
        assertTrue(outcome.pills.none { it.pill.label == "সকাল ৯টা?" })
    }

    @Test
    fun `time suggestion opens picker path and reschedule binds evening`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"বাজার","date":"$today"}]""",
                        suggestions = """[{"kind":"TIME","label":"বিকেল ৫টা?"}]"""
                    ),
                    success(
                        """[{"type":"CREATE_TASK","title":"দৌড়","date":"$tomorrow","time":"07:00"}]""",
                        suggestions = """[{"kind":"RESCHEDULE","label":"আজই সন্ধ্যায়?"}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val timed = engine.send("বাজার করতে হবে")
        val pick = timed.pills.single()
        assertTrue(pick.context is PillContext.PickTime)
        val taskId = (pick.context as PillContext.PickTime).taskId
        engine.applyPickedTime(uid, taskId, 17, 0, "bn", "বাজার করতে হবে")
        assertEquals(millis(today, 17), taskRepository.getTaskById(taskId)!!.dueDateEpochMillis)

        val rescheduled = engine.send("সকালে দৌড়")
        val pill = rescheduled.pills.single()
        assertTrue(pill.context is PillContext.RescheduleEvening)
        engine.executePill(uid, pill.context, "bn", "সকালে দৌড়")
        val run = taskRepository.getAllTasksOnce(uid).first { it.title == "দৌড়" }
        assertEquals(millis(today, 19), run.dueDateEpochMillis)
    }

    @Test
    fun `subtask action shows parent card and creates nothing`() = runTest {
        val parent = taskRepository.createTask(uid, "বড় কাজ", dueEpochMillis = millis(today, 10))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_SUBTASK","title":"বড় কাজ","targetTaskId":"${parent.id}"}]"""
                    )
                )
            )
        )
        val outcome = engine(transport).send("বড় কাজটা ভেঙে দাও")
        assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        assertTrue(outcome.turnItems.any { it.title.contains("বড় কাজ") })
        assertTrue(outcome.pills.single().context is PillContext.OpenTask)
    }

    @Test
    fun `template applies spread out and undo removes all`() = runTest {
        taskRepository.createTemplate(
            uid, "সকালের রুটিন",
            listOf(
                TemplateDraft("নামাজ", 20),
                TemplateDraft("ব্যায়াম", 30, subtaskTitles = listOf("দৌড়"))
            )
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"APPLY_TEMPLATE","title":"সকালের রুটিন","date":"$tomorrow"}]"""
                    ),
                    success(
                        """[{"type":"APPLY_TEMPLATE","title":"নেই এমন","date":"$tomorrow"}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val outcome = engine.send("কাল সকালের রুটিন বসাও")
        val tasks = taskRepository.getAllTasksOnce(uid)
        assertEquals(3, tasks.size)
        val slots = tasks.filter { it.parentTaskId == null }
            .map { it.plannedStartEpochMillis }
        assertEquals(2, slots.distinct().size)
        assertTrue(engine.undo(uid, outcome.undo!!))
        assertEquals(0, taskRepository.getAllTasksOnce(uid).size)

        val missing = engine.send("নেই এমন template বসাও")
        assertTrue(missing.pills.single().context is PillContext.ShowTemplates)
    }

    @Test
    fun `group assign re-verifies admin in the app`() = runTest {
        db.groupDao().insertGroup(
            GroupEntity("g1", "DIU ক্লাস", "CODE1", creatorUid = "someone-else")
        )
        db.groupDao().insertGroup(
            GroupEntity("g2", "আমার গ্রুপ", "CODE2", creatorUid = uid)
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"GROUP_ASSIGN","title":"অ্যাসাইনমেন্ট","date":"$tomorrow","groupName":"DIU ক্লাস"}]"""
                    ),
                    success(
                        """[{"type":"GROUP_ASSIGN","title":"অ্যাসাইনমেন্ট","date":"$tomorrow","groupName":"আমার গ্রুপ"}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val member = engine.send("DIU ক্লাসে অ্যাসাইনমেন্ট দাও")
        assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
        assertTrue(member.turnItems.any { it.title.contains("admin") })

        val admin = engine.send("আমার গ্রুপে অ্যাসাইনমেন্ট দাও")
        assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        assertTrue(engine.undo(uid, admin.undo!!))
        assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
    }

    @Test
    fun `brain dump capped note counts group creations`() = runTest {
        db.groupDao().insertGroup(
            GroupEntity("g2", "আমার গ্রুপ", "CODE2", creatorUid = uid)
        )
        val actions = (1..10).joinToString(",") { i ->
            """{"type":"GROUP_ASSIGN","title":"কাজ $i","date":"$tomorrow","groupName":"আমার গ্রুপ"}"""
        }
        val transport = FakeTransport(
            ArrayDeque(listOf(success("[$actions]")))
        )
        // 12 spoken pieces, proxy returns the first 10 as group tasks.
        val message = (1..12).joinToString(". ") { "কাজ নম্বর $it" }
        val outcome = engine(transport).send(message)
        assertEquals(10, outcome.undo!!.groupItems.size)
        // Group creations count toward the cap: the app still says
        // the rest was left for another message.
        assertTrue(outcome.replyText.contains("প্রথম ১০টা"))
    }

    @Test
    fun `merged undo cancels create then delete pair only`() {
        val created = TaskEntity(id = "x", userId = uid, title = "X")
        val preExisting = TaskEntity(id = "y", userId = uid, title = "Y")
        val firstTurn = UndoAction(
            createdTaskIds = listOf("x"),
            expectedCreatedTasks = listOf(created)
        )
        val queuedTurn = UndoAction(
            restoreTasks = listOf(created, preExisting)
        )
        val merged = firstTurn.mergedWith(queuedTurn)
        // X did not exist before either turn: Undo must leave it
        // absent, not resurrect it from the restore record.
        assertTrue(merged.createdTaskIds.isEmpty())
        assertEquals(listOf("y"), merged.restoreTasks.map { it.id })
        assertTrue(merged.expectedCreatedTasks.isEmpty())
    }

    @Test
    fun `merged undo does not absorb an independent edit`() {
        // CodeRabbit PR #275: the receipt row opens Tasks; a
        // rename saved there, then a Time pill on the still-live
        // card, must not fold the renamed row into the creation
        // Undo's expected state — Undo would delete the renamed
        // task and report success.
        val created = TaskEntity(id = "x", userId = uid, title = "X")
        val turn = UndoAction(
            createdTaskIds = listOf("x"),
            expectedCreatedTasks = listOf(created)
        )
        val renamed = created.copy(title = "X renamed in Tasks")
        val pillAfterRename = UndoAction(
            editedTaskSnapshots = listOf(renamed),
            expectedEditedTasks = listOf(
                renamed.copy(dueDateEpochMillis = 123L)
            )
        )
        val merged = turn.mergedWith(pillAfterRename)
        // Expected state stays the turn's own: Undo will refuse
        // the delete piece instead of absorbing the rename.
        assertEquals(
            listOf(created), merged.expectedCreatedTasks
        )
        // Control: a pill edit that began from the created state
        // still updates the expected state, as before.
        val pillFromCreated = UndoAction(
            editedTaskSnapshots = listOf(created),
            expectedEditedTasks = listOf(
                created.copy(dueDateEpochMillis = 123L)
            )
        )
        assertEquals(
            123L,
            turn.mergedWith(pillFromCreated)
                .expectedCreatedTasks.single().dueDateEpochMillis
        )
    }

    @Test
    fun `query then cancel leaves no openable row for the deleted task`() =
        runTest {
            // CodeRabbit PR #275: the QUERY row for a task the
            // same turn then cancels must lose its id/chevron.
            val task = taskRepository.createTask(
                uid, "রিপোর্ট", dueEpochMillis = millis(today, 10)
            )
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        success(
                            """[{"type":"QUERY","title":"আজ","date":"$today"},""" +
                                """{"type":"CANCEL_TASK","title":"রিপোর্ট","targetTaskId":"${task.id}"}]"""
                        )
                    )
                )
            )
            val outcome = engine(transport).send("আজকের কাজ দেখাও, রিপোর্ট বাতিল")
            assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
            val rows = outcome.turnItems.filter {
                it.kind == TurnItemKind.TASK
            }
            assertTrue(rows.isNotEmpty())
            assertTrue(rows.none { it.openable })
            assertTrue(rows.all { it.id == null })
        }

    @Test
    fun `error messages mirror language and cap pill needs ads`() = runTest {
        val capBody = """{"error":"cap_exceeded","cap":""" +
            """{"used":8,"freeLimit":5,"rewardedGranted":3,"remaining":0,"rewardedAvailable":true}}"""
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    ProxyHttpResponse(429, capBody),
                    ProxyHttpResponse(429, capBody),
                    ProxyHttpResponse(401, """{"error":"unauthorized"}"""),
                    ProxyHttpResponse(401, """{"error":"unauthorized"}""")
                )
            )
        )
        val engine = engine(transport)
        val adsOff = engine.send("আরেকটা কাজ", adsEnabled = false)
        assertTrue(adsOff.replyText.contains("free chat শেষ"))
        assertTrue(adsOff.pills.isEmpty())
        assertEquals(0, adsOff.cap?.remaining)
        val adsOn = engine.send("আরেকটা কাজ", adsEnabled = true)
        assertTrue(adsOn.pills.single().context is PillContext.Rewarded)
        // 401: one refresh-retry inside the client, then sign-in pill.
        val unauthorized = engine.send("কাজ দাও")
        assertTrue(unauthorized.pills.single().context is PillContext.SignIn)
    }

    @Test
    fun `banglish error replies in banglish`() = runTest {
        online = false
        val outcome = engine(FakeTransport(ArrayDeque()))
            .send("bazar korte hobe", appLanguage = "bn")
        assertTrue(outcome.replyText.contains("task hishebe rakhbo"))
        assertEquals("Task hishebe rakho", outcome.pills.single().pill.label)
    }

    @Test
    fun `mixed turn executes each action with one undo`() = runTest {
        val seeded = taskRepository.createTask(uid, "আছে", dueEpochMillis = millis(today, 10))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CANCEL_TASK","title":"নেই","targetTaskId":"${seeded.id}"},""" +
                            """{"type":"CREATE_TASK","title":"নতুন","date":"$today","time":"20:00"}]"""
                    )
                )
            )
        )
        // The cancel target exists here, so instead verify the note
        // path via a second turn whose target vanished between
        // context build and execution is not reachable through the
        // client validation; the create still lands either way.
        val outcome = engine(transport).send("নেই বাতিল, নতুন যোগ করো")
        assertTrue(taskRepository.getAllTasksOnce(uid).any { it.title == "নতুন" })
        assertNotNull(outcome.undo)
    }

    @Test
    fun `plan day routes to the plan flow`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(listOf(success("""[{"type":"PLAN_DAY","title":"দিন"}]""")))
        )
        val outcome = engine(transport).send("আজকের দিনটা গুছিয়ে দাও")
        assertTrue(outcome.planRequested)
        val exact = engine(FakeTransport(ArrayDeque())).send("দিন সাজাও")
        assertTrue(exact.planRequested)
    }

    @Test
    fun `suggestion kind ignored three times is muted`() = runTest {
        val engine = engine(FakeTransport(ArrayDeque()))
        repeat(3) { engine.noteSuggestionIgnored("TIME") }
        assertFalse(engine.suggestionAllowed("TIME"))
        assertTrue(engine.suggestionAllowed("RESCHEDULE"))
    }

    @Test
    fun `bulk delete clarify builds confirm pill from context scope`() = runTest {
        val a = taskRepository.createTask(uid, "এক", dueEpochMillis = millis(today, 10))
        val b = taskRepository.createTask(uid, "দুই", dueEpochMillis = millis(tomorrow, 11))
        // The prompted shape: CLARIFY stating the count, never
        // several CANCEL_TASK actions.
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CLARIFY","title":"সব কাজ"}]""",
                        clarify = """{"question":"আজ-কালকের ২টা কাজই মুছে দেব?",""" +
                            """"options":[{"label":"হ্যাঁ, মুছো"},{"label":"না"}]}"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val outcome = engine.send("সব কাজ মুছে দাও")
        assertEquals(2, taskRepository.getAllTasksOnce(uid).size)
        val confirm = outcome.pills.single()
        val context = confirm.context as PillContext.BulkDeleteConfirm
        assertEquals(setOf(a.id, b.id), context.taskIds.toSet())
        val done = engine.executePill(uid, confirm.context, "bn", "সব কাজ মুছে দাও")!!
        assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
        assertTrue(engine.undo(uid, done.undo!!))
        assertEquals(2, taskRepository.getAllTasksOnce(uid).size)
    }

    @Test
    fun `none duplicate offers add anyway and unrelated create executes`() = runTest {
        val existing = taskRepository.createTask(
            uid, "মাকে কল", dueEpochMillis = millis(today, 17)
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"NONE","title":"মাকে কল"},""" +
                            """{"type":"CREATE_TASK","title":"বাজার","date":"$today","time":"18:00"}]""",
                        suggestions = """[{"kind":"DUPLICATE","label":"তবু যোগ করো"}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val outcome = engine.send("মাকে কল আর বাজার")
        // Unrelated create executed; duplicate not created.
        val tasks = taskRepository.getAllTasksOnce(uid)
        assertEquals(2, tasks.size)
        assertEquals(1, tasks.count { it.title == "মাকে কল" })
        val pill = outcome.pills.first { it.context is PillContext.DuplicateCreate }
        val action = (pill.context as PillContext.DuplicateCreate).action
        // Payload rebuilt from the existing row: same date/time.
        assertEquals(existing.title, action.title)
        assertEquals(today.toString(), action.date)
        assertEquals("17:00", action.time)
        engine.executePill(uid, pill.context, "bn", "মাকে কল")
        assertEquals(
            2,
            taskRepository.getAllTasksOnce(uid).count { it.title == "মাকে কল" }
        )
    }

    @Test
    fun `duplicate create holds only the matching create`() = runTest {
        taskRepository.createTask(uid, "মাকে কল", dueEpochMillis = millis(today, 17))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"বাজার","date":"$today","time":"18:00"},""" +
                            """{"type":"CREATE_TASK","title":"মাকে কল","date":"$today","time":"17:00"}]""",
                        suggestions = """[{"kind":"DUPLICATE","label":"তবু যোগ করো"}]"""
                    )
                )
            )
        )
        val outcome = engine(transport).send("বাজার আর মাকে কল")
        val tasks = taskRepository.getAllTasksOnce(uid)
        assertEquals(2, tasks.size)
        assertTrue(tasks.any { it.title == "বাজার" })
        assertEquals(1, tasks.count { it.title == "মাকে কল" })
        assertEquals(
            1, outcome.pills.count { it.context is PillContext.DuplicateCreate }
        )
    }

    @Test
    fun `cancel undo restores attachments and discard deletes files`() = runTest {
        val task = taskRepository.createTask(uid, "রিপোর্ট", dueEpochMillis = millis(today, 10))
        val added = taskRepository.addAttachmentFromStream(
            task.id, "note.txt", "text/plain", 5L
        ) { "hello".byteInputStream() }
        val attachment = (added as TaskRepository.AddAttachmentResult.Added).attachment
        assertTrue(java.io.File(attachment.localPath).exists())
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CANCEL_TASK","title":"রিপোর্ট","targetTaskId":"${task.id}"}]"""
                    ),
                    success(
                        """[{"type":"CANCEL_TASK","title":"রিপোর্ট","targetTaskId":"${task.id}"}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val cancelled = engine.send("রিপোর্ট বাতিল করো")
        assertNull(taskRepository.getTaskById(task.id))
        // File survives while Undo is offered.
        assertTrue(java.io.File(attachment.localPath).exists())
        assertTrue(engine.undo(uid, cancelled.undo!!))
        assertNotNull(taskRepository.getTaskById(task.id))
        assertEquals(1, taskRepository.getAttachmentsOnce(task.id).size)
        assertTrue(java.io.File(attachment.localPath).exists())
        // Discarding the next Undo deletes the held file for good.
        val cancelledAgain = engine.send("রিপোর্ট বাতিল করো")
        engine.discardUndo(cancelledAgain.undo)
        assertFalse(java.io.File(attachment.localPath).exists())
    }

    @Test
    fun `dst transition day boundaries use local dates`() = runTest {
        val savedZone = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/New_York"))
        try {
            val ny = ZoneId.of("America/New_York")
            fun nyMillis(date: LocalDate, hour: Int, minute: Int = 0): Long =
                date.atTime(hour, minute).atZone(ny).toInstant().toEpochMilli()
            val nov1 = LocalDate.of(2026, 11, 1)
            val nov2 = LocalDate.of(2026, 11, 2)
            taskRepository.createTask(uid, "আজ রাত", dueEpochMillis = nyMillis(nov1, 23, 30))
            taskRepository.createTask(uid, "কাল ভোর", dueEpochMillis = nyMillis(nov2, 0, 30))
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        success(
                            """[{"type":"CREATE_TASK","title":"কালকের কাজ","date":"2026-11-02"}]"""
                        )
                    )
                )
            )
            val engine = engine(
                transport, nowProvider = { nyMillis(nov1, 0, 30) }
            )
            val tomorrowList = engine.send("কালকের কাজ দেখাও")
            assertTrue(tomorrowList.turnItems.any { it.title.contains("কাল ভোর") })
            assertFalse(tomorrowList.turnItems.any { it.title.contains("আজ রাত") })
            engine.send("কাল একটা কাজ")
            val created = taskRepository.getAllTasksOnce(uid)
                .first { it.title == "কালকের কাজ" }
            // 09:00 local on the fall-back day, not 08:00.
            assertEquals(nyMillis(nov2, 9), created.dueDateEpochMillis)
            assertEquals(nyMillis(nov2, 9), created.plannedStartEpochMillis)
        } finally {
            java.util.TimeZone.setDefault(savedZone)
        }
    }

    @Test
    fun `schedule target is reported as unsupported not missing`() = runTest {
        val event = calendarRepository.addEvent(
            uid, "মিটিং", millis(today, 15), millis(today, 16),
            locationOrLink = null, eventType = "EVENT"
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CANCEL_TASK","title":"মিটিং","targetTaskId":"${event.id}"}]"""
                    )
                )
            )
        )
        val outcome = engine(transport).send("মিটিং বাতিল করো")
        assertTrue(outcome.turnItems.any { it.title.contains("schedule") })
        assertFalse(outcome.turnItems.any { it.title.contains("পাইনি") })
        assertEquals(1, calendarRepository.observeAllEvents(uid).first().size)
    }

    @Test
    fun `undo restores earliest snapshot after edit then priority`() = runTest {
        val task = taskRepository.createTask(uid, "রিপোর্ট", dueEpochMillis = millis(today, 10))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"EDIT_TASK","title":"রিপোর্ট পাঠাও","date":"$today","time":"12:00","targetTaskId":"${task.id}"},""" +
                            """{"type":"SET_PRIORITY","title":"রিপোর্ট পাঠাও","priority":"HIGH","targetTaskId":"${task.id}"}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val outcome = engine.send("রিপোর্ট ১২টায় সরিয়ে জরুরি করো")
        assertEquals(millis(today, 12), taskRepository.getTaskById(task.id)!!.dueDateEpochMillis)
        assertEquals(Priority.HIGH, taskRepository.getTaskById(task.id)!!.priority)
        assertTrue(engine.undo(uid, outcome.undo!!))
        val restored = taskRepository.getTaskById(task.id)!!
        assertEquals(millis(today, 10), restored.dueDateEpochMillis)
        assertEquals(Priority.MEDIUM, restored.priority)
        assertEquals("রিপোর্ট", restored.title)
    }

    @Test
    fun `conflict move existing uses existing duration`() = runTest {
        val existing = taskRepository.createTask(
            uid, "লম্বা কাজ", dueEpochMillis = millis(tomorrow, 17),
            estimatedMinutes = 120
        )
        taskRepository.createTask(
            uid, "সন্ধ্যার কাজ", dueEpochMillis = millis(tomorrow, 19),
            estimatedMinutes = 30
        )
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"জিম","date":"$tomorrow","time":"17:30","durationMinutes":30}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val outcome = engine.send("কাল সাড়ে ৫টায় জিম")
        val moveOther = outcome.pills.first {
            it.context is PillContext.ConflictMoveExisting
        }
        assertEquals(
            120,
            (moveOther.context as PillContext.ConflictMoveExisting).durationMinutes
        )
        engine.executePill(uid, moveOther.context, "bn", "কাল সাড়ে ৫টায় জিম")
        // 120 minutes cannot fit 18:00-19:00; first real slot 19:30.
        assertEquals(
            millis(tomorrow, 19, 30),
            taskRepository.getTaskById(existing.id)!!.dueDateEpochMillis
        )
    }

    @Test
    fun `provider failure move keeps undo and reports pending sync`() = runTest {
        val event = calendarRepository.addEvent(
            uid, "মিটিং", millis(tomorrow, 17), millis(tomorrow, 18),
            locationOrLink = null, eventType = "EVENT"
        )
        db.calendarDao().insertEvent(event.copy(googleCalendarEventId = 999L))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"জিম","date":"$tomorrow","time":"17:30"}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val outcome = engine.send("কাল সাড়ে ৫টায় জিম")
        val moveOther = outcome.pills.first {
            it.context is PillContext.ConflictMoveExisting
        }
        val moved = engine.executePill(uid, moveOther.context, "bn", "কাল সাড়ে ৫টায় জিম")!!
        assertTrue(moved.replyText.contains("sync"))
        assertNotNull(moved.undo)
        val afterMove = calendarRepository.observeAllEvents(uid).first().single()
        assertEquals(millis(tomorrow, 18), afterMove.startEpochMillis)
        // Undo restores locally; the provider leg stays remaining.
        val result = engine.undoDetailed(uid, moved.undo!!)
        assertFalse(result.success)
        assertNotNull(result.remaining)
        val afterUndo = calendarRepository.observeAllEvents(uid).first().single()
        assertEquals(millis(tomorrow, 17), afterUndo.startEpochMillis)
    }

    @Test
    fun `undo does not overwrite a later user edit`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                    )
                )
            )
        )
        val engine = engine(transport)
        val outcome = engine.send("কাল মাকে কল")
        val created = taskRepository.getAllTasksOnce(uid).single()
        taskRepository.updateTask(created.copy(title = "মাকে ভিডিও কল"))
        val result = engine.undoDetailed(uid, outcome.undo!!)
        assertFalse(result.success)
        assertEquals(
            listOf(created.id), result.remaining!!.createdTaskIds
        )
        assertEquals(
            "মাকে ভিডিও কল",
            taskRepository.getTaskById(created.id)!!.title
        )
    }

    @Test
    fun `cancellation rolls back writes already made`() = runTest {
        db.groupDao().insertGroup(
            GroupEntity("g-cancel", "আমার গ্রুপ", "CODE9", creatorUid = uid)
        )
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        val gating = object :
            com.nextgentool.nudgy.data.repository.GroupRemoteGateway
            by FakeGroupRemoteGateway() {
            override suspend fun writeGroupItem(
                groupId: String,
                itemId: String,
                fields: Map<String, Any>,
                merge: Boolean
            ) {
                entered.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            }
        }
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    success(
                        """[{"type":"CREATE_TASK","title":"আগের কাজ","date":"$today","time":"20:00"},""" +
                            """{"type":"GROUP_ASSIGN","title":"অ্যাসাইনমেন্ট","date":"$tomorrow","groupName":"আমার গ্রুপ"}]"""
                    )
                )
            )
        )
        val engine = engine(
            transport,
            groupRepo = GroupRepository(context, db, gating)
        )
        val job = async {
            engine.send("কাজ আর গ্রুপে অ্যাসাইনমেন্ট")
        }
        entered.await()
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
        // The create before the cancelled group write was compensated.
        assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
    }

    @Test
    fun `template journal records every inserted row before failure`() = runTest {
        taskRepository.createTemplate(
            uid, "রুটিন",
            listOf(
                TemplateDraft("এক", 20, subtaskTitles = listOf("উপ")),
                TemplateDraft("দুই", 30)
            )
        )
        val template = taskRepository.observeTemplates(uid).first().single()
        val journaled = mutableListOf<String>()
        var calls = 0
        try {
            taskRepository.createTasksFromTemplate(
                uid, template, millis(tomorrow, 9),
                onCreated = { task ->
                    journaled += task.id
                    calls++
                    if (calls == 2) throw IllegalStateException("placement failed")
                }
            )
            org.junit.Assert.fail("expected failure")
        } catch (e: IllegalStateException) {
            // expected
        }
        val inDb = taskRepository.getAllTasksOnce(uid).map { it.id }
        assertEquals(journaled.toSet(), inDb.toSet())
        assertEquals(2, inDb.size)
    }

    @Test
    fun `banglish guest example is an accepted exact command`() = runTest {
        val outcome = engine(FakeTransport(ArrayDeque()))
            .send("kalke ma ke call korte hobe", isGuest = true, appLanguage = "bn")
        assertTrue(outcome.replyText.contains("আজকের কাজ দেখাও"))
        assertNotNull(ExactCommandMatcher.match("আজকের কাজ দেখাও"))
        assertNotNull(ExactCommandMatcher.match("দিন সাজাও"))
    }
}
