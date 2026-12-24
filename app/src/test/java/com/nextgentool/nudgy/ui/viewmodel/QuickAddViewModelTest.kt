package com.nextgentool.nudgy.ui.viewmodel

import android.app.Activity
import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.ads.RewardedAdGateway
import com.nextgentool.nudgy.ai.ChatEngine
import com.nextgentool.nudgy.ai.IdTokenProvider
import com.nextgentool.nudgy.ai.LlmConfig
import com.nextgentool.nudgy.ai.LlmConfigProvider
import com.nextgentool.nudgy.ai.LlmConnectivity
import com.nextgentool.nudgy.ai.ChatPill
import com.nextgentool.nudgy.ai.PillContext
import com.nextgentool.nudgy.ai.PillOption
import com.nextgentool.nudgy.ai.ProxyCap
import com.nextgentool.nudgy.ai.ProxyChatClient
import com.nextgentool.nudgy.ai.ProxyHttpResponse
import com.nextgentool.nudgy.ai.ServerCapHolder
import com.nextgentool.nudgy.ai.ProxyTransport
import com.nextgentool.nudgy.auth.AuthManager
import com.nextgentool.nudgy.auth.GroupAuth
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.FakeGroupRemoteGateway
import com.nextgentool.nudgy.data.repository.GroupRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.settings.SettingsPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
 * Batch 4 PR-1 — QuickAddViewModel state (spec §3/§5/§6.2–§6.4/§7,
 * Q1–Q9). Guardrail first flag-independent, flag off = today's path
 * with zero engine/proxy calls, simple local with slot + Undo,
 * complex engine create-only, clarify last-exchange history,
 * thinking submit block, dismiss/next-submit Undo discard,
 * sign-out reset, live uid.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class QuickAddViewModelTest {

    private class FakeTransport(
        private val outcomes: ArrayDeque<ProxyHttpResponse>
    ) : ProxyTransport {
        val calls = mutableListOf<Triple<String, String, String?>>()
        var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        var gateOnCall: Int = -1
        var entered: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        var throwOnCall: Int = -1
        override suspend fun execute(
            method: String,
            url: String,
            bearerToken: String,
            jsonBody: String?
        ): ProxyHttpResponse {
            val index = calls.size
            calls.add(Triple(method, url, jsonBody))
            if (index == throwOnCall) throw java.io.IOException("lost")
            val outcome = outcomes.removeFirst()
            entered?.complete(Unit)
            if (gateOnCall < 0 || index == gateOnCall) gate?.await()
            return outcome
        }
    }

    private class FakeRewarded : RewardedAdGateway {
        override val isReady = MutableStateFlow(true)
        override val loadError = MutableStateFlow<String?>(null)
        var showCalls = 0
        var reward: (() -> Unit)? = null
        override fun show(
            activity: Activity,
            onRewardEarned: () -> Unit
        ): Boolean {
            showCalls++
            reward = onRewardEarned
            return true
        }

        override fun retryLoad() = Unit
    }

    private class FakeGroupAuth : GroupAuth {
        override val userState = MutableStateFlow<NudgyUser?>(null)
        var signInCalls = 0
        override fun signIn(
            activity: Activity,
            scope: CoroutineScope,
            onSuccess: () -> Unit,
            onError: (String) -> Unit
        ) {
            signInCalls++
        }

        override fun attemptSilentSignIn(scope: CoroutineScope) = Unit
    }

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private val viewModelStore = ViewModelStore()
    private lateinit var taskRepository: TaskRepository
    private lateinit var calendarRepository: CalendarRepository
    private var engineV2 = true
    private var adsEnabled = false
    private var online = true

    private val uid = "quickadd-vm-user"
    private val today: LocalDate = LocalDate.now()
    private val tomorrow: LocalDate = today.plusDays(1)
    private val capJson =
        """{"used":1,"freeLimit":5,"rewardedGranted":0,"remaining":4,"rewardedAvailable":true}"""

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("nudgy_auth_prefs", Context.MODE_PRIVATE)
            .edit().putString("active_user_id", uid).apply()
        context.getSharedPreferences("nudgy_chat_engine", Context.MODE_PRIVATE)
            .edit().clear().apply()
        context.getSharedPreferences("nudgy_settings", Context.MODE_PRIVATE)
            .edit().clear().apply()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        taskRepository = TaskRepository(context, db)
        calendarRepository = CalendarRepository(context, db)
        engineV2 = true
        adsEnabled = false
        online = true
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        Thread.sleep(500)
        db.close()
    }

    private fun resetMainAfterDrain() {
        viewModelStore.clear()
        Thread.sleep(500)
        Dispatchers.resetMain()
    }

    private fun success(actions: String, clarify: String = "null") =
        ProxyHttpResponse(
            200,
            """{"promptVersion":"v4","language":"bn","reply":"ঠিক আছে।",""" +
                """"actions":$actions,"clarify":$clarify,"suggestions":[],"cap":$capJson}"""
        )

    /** Engine pinned to today 08:00 so slot math is deterministic. */
    private fun newEngine(transport: FakeTransport) = ChatEngine(
        context = context,
        taskRepository = taskRepository,
        calendarRepository = calendarRepository,
        groupRepository = GroupRepository(
            context, db, FakeGroupRemoteGateway()
        ),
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
        nowProvider = { millis(today, 8) }
    )

    private fun newViewModel(
        transport: FakeTransport,
        groupAuth: FakeGroupAuth? = null,
        engine: ChatEngine = newEngine(transport),
        rewarded: FakeRewarded? = null,
        capHolder: ServerCapHolder = ServerCapHolder()
    ): QuickAddViewModel {
        val configProvider = LlmConfigProvider {
            LlmConfig(
                centralEnabled = false,
                freeTurnsPerDay = 5L,
                maxRewardedTurnsPerDay = 3L,
                modelVersion = "gemini-3.5-flash-lite",
                adsEnabled = adsEnabled,
                chatEngineV2 = engineV2
            )
        }
        val settings = SettingsPreferences.from(context)
        settings.setLanguage(SettingsPreferences.LANGUAGE_BENGALI)
        return QuickAddViewModel(
            context = context,
            taskRepository = taskRepository,
            chatEngine = engine,
            llmConfigProvider = configProvider,
            groupAuth = groupAuth,
            settingsPreferences = settings,
            rewardedAdGateway = rewarded,
            capHolder = capHolder
        ).also { viewModelStore.put("quickadd-${System.nanoTime()}", it) }
    }

    private fun millis(date: LocalDate, hour: Int, minute: Int = 0): Long =
        date.atTime(hour, minute).atZone(ZoneId.systemDefault())
            .toInstant().toEpochMilli()

    private suspend fun QuickAddViewModel.awaitResult(): QuickAddUiState =
        state.first { it.phase == QuickAddPhase.RESULT }

    @Test
    fun `guardrail runs first flag off and on, no task no network`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for (flag in listOf(false, true)) {
                engineV2 = flag
                val transport = FakeTransport(ArrayDeque())
                val viewModel = newViewModel(transport)
                assertTrue(viewModel.submit("মরতে চাই", QuickAddEntry.TODAY))
                val state = viewModel.state.value
                assertEquals(QuickAddPhase.RESULT, state.phase)
                assertTrue(state.replyText.contains("09612-119911"))
                assertTrue(state.replyText.contains("988"))
                assertNull(state.createdTask)
                assertNull(state.returnText)
                assertEquals(0, transport.calls.size)
                assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
            }
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `flag off is todays path exactly with zero engine calls`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = false
            val transport = FakeTransport(ArrayDeque())
            val viewModel = newViewModel(transport)
            // Even a complex line is a verbatim title today.
            assertTrue(
                viewModel.submit("কাল সকাল ৯টায় মাকে কল", QuickAddEntry.TODAY)
            )
            val state = viewModel.awaitResult()
            assertEquals(0, transport.calls.size)
            assertEquals("", state.replyText)
            assertFalse(state.hasUndo)
            assertNull(state.capRemaining)
            val task = taskRepository.getAllTasksOnce(uid).single()
            assertEquals("কাল সকাল ৯টায় মাকে কল", task.title)
            assertEquals(startOfTodayMillis(), task.dueDateEpochMillis)
            assertNull(task.plannedStartEpochMillis)
            assertEquals(task.id, state.createdTask?.id)

            // Tasks entry: no date, as today.
            assertTrue(viewModel.submit("বাজার", QuickAddEntry.TASKS))
            viewModel.awaitResult()
            val tasks = taskRepository.getAllTasksOnce(uid)
            assertEquals(2, tasks.size)
            assertEquals(
                TaskRepository.NO_DUE_DATE,
                tasks.first { it.title == "বাজার" }.dueDateEpochMillis
            )
            assertEquals(0, transport.calls.size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `simple today lands in free slot with undo, tasks stays no date`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            // 09:00–09:30 busy: the simple task spreads to 09:30.
            calendarRepository.addEvent(
                userId = uid, title = "মিটিং",
                startEpochMillis = millis(today, 9),
                endEpochMillis = millis(today, 9, 30),
                locationOrLink = null, eventType = "EVENT"
            )
            val transport = FakeTransport(ArrayDeque())
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("মাকে কল", QuickAddEntry.TODAY))
            val state = viewModel.awaitResult()
            assertEquals(0, transport.calls.size)
            assertNull(state.capRemaining)
            assertTrue(state.hasUndo)
            val task = taskRepository.getAllTasksOnce(uid).single()
            assertEquals(startOfTodayMillis(), task.dueDateEpochMillis)
            assertEquals(millis(today, 9, 30), task.plannedStartEpochMillis)
            assertEquals(today.toString(), task.plannedDate)
            assertEquals("মাকে কল", state.turnItems.single().title)
            assertEquals(
                millis(today, 9, 30),
                state.turnItems.single().startMillis
            )

            viewModel.onUndoTap()
            val undone = viewModel.awaitResult()
            assertFalse(undone.hasUndo)
            assertEquals(0, taskRepository.getAllTasksOnce(uid).size)

            assertTrue(viewModel.submit("বাজার করা", QuickAddEntry.TASKS))
            val tasksState = viewModel.awaitResult()
            val noDate = taskRepository.getAllTasksOnce(uid).single()
            assertEquals(TaskRepository.NO_DUE_DATE, noDate.dueDateEpochMillis)
            assertNull(noDate.plannedStartEpochMillis)
            assertTrue(tasksState.hasUndo)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `simple refinement keeps undo, external edit makes undo refuse`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val transport = FakeTransport(ArrayDeque())
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("মাকে কল", QuickAddEntry.TODAY))
            viewModel.awaitResult()
            viewModel.setLastCreatedPriority(Priority.HIGH)
            viewModel.state.first {
                it.createdTask?.priority == Priority.HIGH
            }
            viewModel.onUndoTap()
            viewModel.awaitResult()
            assertEquals(0, taskRepository.getAllTasksOnce(uid).size)

            assertTrue(viewModel.submit("বাবাকে কল", QuickAddEntry.TODAY))
            viewModel.awaitResult()
            val created = taskRepository.getAllTasksOnce(uid).single()
            // Edited elsewhere (detail sheet): Undo must not delete.
            taskRepository.updateTask(created.copy(title = "বাবাকে ফোন"))
            viewModel.onUndoTap()
            val refused = viewModel.awaitResult()
            assertTrue(refused.hasUndo)
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
            assertEquals(
                "বাবাকে ফোন",
                taskRepository.getAllTasksOnce(uid).single().title
            )
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `non-create gets note chat pill and text back, no task no cap`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val transport = FakeTransport(ArrayDeque())
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("সব মুছে দাও", QuickAddEntry.TODAY))
            val state = viewModel.state.value
            assertEquals(QuickAddPhase.RESULT, state.phase)
            assertTrue(state.replyText.contains("Chat-এ বলো"))
            assertTrue(state.pills.single().context is PillContext.OpenChat)
            assertEquals("সব মুছে দাও", state.returnText)
            assertEquals("সব মুছে দাও", viewModel.consumeReturnText())
            assertNull(viewModel.consumeReturnText())
            assertEquals(0, transport.calls.size)
            assertEquals(0, taskRepository.getAllTasksOnce(uid).size)

            viewModel.onPillTap(state.pills.single())
            assertTrue(viewModel.state.value.openChatRequested)
            viewModel.clearOpenChatRequest()
            assertFalse(viewModel.state.value.openChatRequested)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `complex goes to engine create only with cap on card`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport)
            assertTrue(
                viewModel.submit("কাল সকাল ৯টায় মাকে কল", QuickAddEntry.TASKS)
            )
            assertEquals(QuickAddPhase.THINKING, viewModel.state.value.phase)
            assertEquals(
                "কাল সকাল ৯টায় মাকে কল",
                viewModel.state.value.thinkingText
            )
            val state = viewModel.awaitResult()
            assertEquals(1, transport.calls.size)
            assertEquals(4, state.capRemaining)
            assertTrue(state.hasUndo)
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `thinking blocks submit and dismiss`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            transport.gate = kotlinx.coroutines.CompletableDeferred()
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("কাল মাকে কল", QuickAddEntry.TODAY))
            // The turn is gated inside the transport: no second
            // submit (no double cap), no dismiss-cancel.
            assertFalse(viewModel.submit("বাজার করা", QuickAddEntry.TODAY))
            viewModel.dismiss()
            assertEquals(QuickAddPhase.THINKING, viewModel.state.value.phase)
            transport.gate?.complete(Unit)
            viewModel.awaitResult()
            assertEquals(1, transport.calls.size)
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `clarify answer carries last exchange as history`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        success(
                            """[{"type":"CLARIFY","title":"কল"}]""",
                            clarify = """{"question":"কাকে কল করবে?","options":[{"label":"মাকে"},{"label":"বাবাকে"}]}"""
                        ),
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("কাল কল করতে হবে", QuickAddEntry.TODAY))
            val clarifyState = viewModel.awaitResult()
            val pill = clarifyState.pills.first {
                it.context is PillContext.ClarifyAnswer
            }
            viewModel.onPillTap(pill)
            val done = viewModel.awaitResult()
            assertEquals(2, transport.calls.size)
            // Second request history: original line + the question.
            val secondBody = transport.calls[1].third ?: ""
            assertTrue(secondBody.contains("কাল কল করতে হবে"))
            assertTrue(secondBody.contains("কাকে কল করবে?"))
            assertEquals(4, done.capRemaining)
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `new submit during clarify cancels it with empty history`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        success(
                            """[{"type":"CLARIFY","title":"কল"}]""",
                            clarify = """{"question":"কাকে কল করবে?","options":[{"label":"মাকে"}]}"""
                        ),
                        success(
                            """[{"type":"CREATE_TASK","title":"বাজার","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("কাল কল করতে হবে", QuickAddEntry.TODAY))
            viewModel.awaitResult()
            assertTrue(viewModel.submit("কাল বাজার করা", QuickAddEntry.TODAY))
            viewModel.awaitResult()
            val secondBody = transport.calls[1].third ?: ""
            assertFalse(secondBody.contains("কাকে কল করবে?"))
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `dismiss and next submit discard undo`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val transport = FakeTransport(ArrayDeque())
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("মাকে কল", QuickAddEntry.TODAY))
            viewModel.awaitResult()
            viewModel.dismiss()
            assertEquals(QuickAddPhase.IDLE, viewModel.state.value.phase)
            assertFalse(viewModel.state.value.hasUndo)
            // The work itself stays; only the recovery handle goes.
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
            viewModel.onUndoTap()
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)

            assertTrue(viewModel.submit("বাবাকে কল", QuickAddEntry.TODAY))
            viewModel.awaitResult()
            assertTrue(viewModel.state.value.hasUndo)
            assertTrue(viewModel.submit("বোনকে কল", QuickAddEntry.TODAY))
            viewModel.awaitResult()
            // One Undo only — for the latest card.
            viewModel.onUndoTap()
            viewModel.awaitResult()
            val titles = taskRepository.getAllTasksOnce(uid).map { it.title }
            assertEquals(setOf("মাকে কল", "বাবাকে কল"), titles.toSet())
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `guest complex offers keep and sign in, keep creates`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            context.getSharedPreferences("nudgy_auth_prefs", Context.MODE_PRIVATE)
                .edit().putString(
                    "active_user_id", AuthManager.GUEST_USER_ID
                ).apply()
            // Fresh repository reads the guest fallback uid.
            taskRepository = TaskRepository(context, db)
            val transport = FakeTransport(ArrayDeque())
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("কাল মাকে কল", QuickAddEntry.TODAY))
            val state = viewModel.awaitResult()
            assertEquals(0, transport.calls.size)
            assertTrue(state.pills[0].context is PillContext.KeepAsTask)
            assertTrue(state.pills[1].context is PillContext.SignIn)
            viewModel.onPillTap(state.pills[0])
            val kept = viewModel.awaitResult()
            assertTrue(kept.hasUndo)
            val tasks = taskRepository.getAllTasksOnce(AuthManager.GUEST_USER_ID)
            assertEquals(1, tasks.size)
            assertEquals("কাল মাকে কল", tasks.single().title)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `sign out resets state and late outcome never lands`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val auth = FakeGroupAuth()
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport, groupAuth = auth)
            // Sign in (live uid follows), then a gated complex turn.
            auth.userState.value = NudgyUser(
                uid = "signed-in-user", displayName = "T",
                email = "t@example.com", isGuest = false
            )
            testScheduler.advanceUntilIdle()
            transport.gate = kotlinx.coroutines.CompletableDeferred()
            transport.entered = kotlinx.coroutines.CompletableDeferred()
            assertTrue(viewModel.submit("কাল মাকে কল", QuickAddEntry.TODAY))
            assertEquals(QuickAddPhase.THINKING, viewModel.state.value.phase)
            transport.entered?.await()
            // Sign out mid-turn: state resets at once…
            auth.userState.value = null
            testScheduler.advanceUntilIdle()
            val reset = viewModel.state.value
            assertEquals(QuickAddPhase.IDLE, reset.phase)
            assertFalse(reset.hasUndo)
            assertTrue(reset.pills.isEmpty())
            // …and the late outcome is dropped, not published.
            transport.gate?.complete(Unit)
            Thread.sleep(500)
            testScheduler.advanceUntilIdle()
            assertEquals(QuickAddPhase.IDLE, viewModel.state.value.phase)
            assertFalse(viewModel.state.value.hasUndo)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `live uid is used for simple create after sign in`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val auth = FakeGroupAuth()
            val transport = FakeTransport(ArrayDeque())
            val viewModel = newViewModel(transport, groupAuth = auth)
            auth.userState.value = NudgyUser(
                uid = "signed-in-user", displayName = "T",
                email = "t@example.com", isGuest = false
            )
            testScheduler.advanceUntilIdle()
            assertTrue(viewModel.submit("মাকে কল", QuickAddEntry.TODAY))
            viewModel.awaitResult()
            assertEquals(
                1,
                taskRepository.getAllTasksOnce("signed-in-user").size
            )
            assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `blank submit is refused and flag snapshot updates`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val transport = FakeTransport(ArrayDeque())
            val viewModel = newViewModel(transport)
            assertFalse(viewModel.submit("   ", QuickAddEntry.TODAY))
            assertEquals(QuickAddPhase.IDLE, viewModel.state.value.phase)
            assertTrue(viewModel.hintEngineV2.value)
            engineV2 = false
            viewModel.refreshFlag()
            assertFalse(viewModel.hintEngineV2.value)
            assertNotNull(viewModel.state.value)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `sign out after signed in construction creates as guest`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            // CodeRabbit PR #271 (major): the ViewModel is built
            // while account A is signed in; after sign-out the next
            // capture must belong to the guest, never back to A.
            val auth = FakeGroupAuth()
            val transport = FakeTransport(ArrayDeque())
            val viewModel = newViewModel(transport, groupAuth = auth)
            auth.userState.value = NudgyUser(
                uid = uid, displayName = "A",
                email = "a@example.com", isGuest = false
            )
            testScheduler.advanceUntilIdle()
            // Sign-out clears the active-user preference, then the
            // auth flow emits null.
            context.getSharedPreferences("nudgy_auth_prefs", Context.MODE_PRIVATE)
                .edit().putString(
                    "active_user_id", AuthManager.GUEST_USER_ID
                ).apply()
            auth.userState.value = null
            testScheduler.advanceUntilIdle()
            assertTrue(viewModel.submit("মাকে কল", QuickAddEntry.TODAY))
            viewModel.awaitResult()
            assertEquals(
                1,
                taskRepository.getAllTasksOnce(AuthManager.GUEST_USER_ID).size
            )
            assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `clarify follow up failure keeps original capture as task`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val capDone =
                """{"used":5,"freeLimit":5,"rewardedGranted":0,"remaining":0,"rewardedAvailable":false}"""
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        success(
                            """[{"type":"CLARIFY","title":"কল"}]""",
                            clarify = """{"question":"কাকে কল করবে?","options":[{"label":"মাকে"}]}"""
                        ),
                        ProxyHttpResponse(
                            429, """{"error":"cap_exceeded","cap":$capDone}"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("কাল কল করতে হবে", QuickAddEntry.TODAY))
            val clarifyState = viewModel.awaitResult()
            viewModel.onPillTap(clarifyState.pills.single())
            val capped = viewModel.awaitResult()
            val keep = capped.pills.first {
                it.context is PillContext.KeepAsTask
            }
            // The capture, not the answer label "মাকে".
            assertEquals(
                "কাল কল করতে হবে",
                (keep.context as PillContext.KeepAsTask).text
            )
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `refinement preserves external rename and refreshes card row`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val transport = FakeTransport(ArrayDeque())
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("মাকে কল", QuickAddEntry.TASKS))
            val created = viewModel.awaitResult()
            assertEquals("মাকে কল", created.turnItems.single().title)
            assertNull(created.turnItems.single().startMillis)
            viewModel.setLastCreatedDue(millis(tomorrow, 9))
            val dated = viewModel.state.first {
                it.createdTask?.dueDateEpochMillis == millis(tomorrow, 9)
            }
            // A date-only due shows no false clock time on the
            // row, but the date itself survives as its note.
            assertNull(dated.turnItems.single().startMillis)
            assertNotNull(dated.turnItems.single().note)
            assertNotNull(dated.createdTask)
            // Renamed elsewhere, then a priority chip tap: only the
            // priority field applies, the new title survives, and
            // Undo still refuses (expected state was not adopted).
            val row = taskRepository.getAllTasksOnce(uid).single()
            taskRepository.updateTask(row.copy(title = "মাকে ফোন"))
            viewModel.setLastCreatedPriority(Priority.HIGH)
            viewModel.state.first {
                it.createdTask?.priority == Priority.HIGH
            }
            assertEquals(
                "মাকে ফোন",
                taskRepository.getAllTasksOnce(uid).single().title
            )
            viewModel.onUndoTap()
            val refused = viewModel.awaitResult()
            assertTrue(refused.hasUndo)
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `rewarded claim success updates cap on card`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            adsEnabled = true
            val capDone =
                """{"used":5,"freeLimit":5,"rewardedGranted":0,"remaining":0,"rewardedAvailable":true}"""
            val capAfter =
                """{"used":5,"freeLimit":5,"rewardedGranted":1,"remaining":1,"rewardedAvailable":false}"""
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(
                            429, """{"error":"cap_exceeded","cap":$capDone}"""
                        ),
                        ProxyHttpResponse(200, """{"cap":$capAfter}""")
                    )
                )
            )
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("কাল মাকে কল", QuickAddEntry.TODAY))
            val capped = viewModel.awaitResult()
            assertEquals(0, capped.capRemaining)
            val rewarded = capped.pills.first {
                it.context is PillContext.Rewarded
            }
            viewModel.onPillTap(rewarded)
            assertTrue(viewModel.state.value.rewardedRequested)
            viewModel.onRewardedEarned()
            val claimed = viewModel.state.first { it.capRemaining == 1 }
            assertTrue(claimed.replyText.contains("যোগ হয়েছে"))
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `retained card cap survives temporary holder clear`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            // U8/CodeRabbit PR #274: a flag off/on cycle clears
            // the shared holder; the retained engine card must
            // show the number again when a snapshot returns,
            // not stay blank until the next turn.
            val holder = ServerCapHolder()
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport, capHolder = holder)
            assertTrue(viewModel.submit("কাল মাকে কল", QuickAddEntry.TODAY))
            val result = viewModel.awaitResult()
            assertEquals(4, result.capRemaining)
            holder.clear()
            viewModel.state.first { it.capRemaining == null }
            holder.update(
                ProxyCap(
                    used = 3, freeLimit = 5, rewardedGranted = 0,
                    remaining = 2, rewardedAvailable = true
                )
            )
            val restored = viewModel.state.first { it.capRemaining == 2 }
            assertEquals(QuickAddPhase.RESULT, restored.phase)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `lost claim answer reconciles through cap snapshot`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            adsEnabled = true
            val capDone =
                """{"used":5,"freeLimit":5,"rewardedGranted":0,"remaining":0,"rewardedAvailable":true}"""
            val capAfter =
                """{"used":5,"freeLimit":5,"rewardedGranted":1,"remaining":1,"rewardedAvailable":false}"""
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(
                            429, """{"error":"cap_exceeded","cap":$capDone}"""
                        ),
                        // The /v1/cap reconciliation read.
                        ProxyHttpResponse(200, """{"cap":$capAfter}""")
                    )
                )
            )
            // Claim call (index 1) loses its answer on the wire.
            transport.throwOnCall = 1
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("কাল মাকে কল", QuickAddEntry.TODAY))
            val capped = viewModel.awaitResult()
            viewModel.onPillTap(
                capped.pills.first { it.context is PillContext.Rewarded }
            )
            viewModel.onRewardedEarned()
            val claimed = viewModel.state.first { it.capRemaining == 1 }
            assertTrue(claimed.replyText.contains("যোগ হয়েছে"))
            assertEquals(3, transport.calls.size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `late claim does not finish a newer turn`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            adsEnabled = true
            val capDone =
                """{"used":5,"freeLimit":5,"rewardedGranted":0,"remaining":0,"rewardedAvailable":true}"""
            val capAfter =
                """{"used":5,"freeLimit":5,"rewardedGranted":1,"remaining":1,"rewardedAvailable":false}"""
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(
                            429, """{"error":"cap_exceeded","cap":$capDone}"""
                        ),
                        ProxyHttpResponse(200, """{"cap":$capAfter}""")
                    )
                )
            )
            transport.gate = kotlinx.coroutines.CompletableDeferred()
            transport.gateOnCall = 1
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("কাল মাকে কল", QuickAddEntry.TODAY))
            val capped = viewModel.awaitResult()
            viewModel.onPillTap(
                capped.pills.first { it.context is PillContext.Rewarded }
            )
            viewModel.onRewardedEarned()
            // A newer simple turn completes while the claim waits.
            assertTrue(viewModel.submit("বাজার করা", QuickAddEntry.TODAY))
            val simple = viewModel.awaitResult()
            assertTrue(simple.replyText.contains("যোগ করেছি"))
            transport.gate?.complete(Unit)
            val after = viewModel.state.first { it.capRemaining == 1 }
            // Cap truth landed; the newer card was not overwritten.
            assertTrue(after.replyText.contains("যোগ করেছি"))
            assertEquals(QuickAddPhase.RESULT, after.phase)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `watchRewardedAd shows only with ads on and claims on reward`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
                val capDone =
                    """{"used":5,"freeLimit":5,"rewardedGranted":0,"remaining":0,"rewardedAvailable":true}"""
                val capAfter =
                    """{"used":5,"freeLimit":5,"rewardedGranted":1,"remaining":1,"rewardedAvailable":false}"""
                val activity = org.robolectric.Robolectric
                    .buildActivity(Activity::class.java).get()

                // Ads OFF (today's state): a stale rewarded request
                // shows nothing and is cleared, never a dead pill.
                adsEnabled = false
                val offRewarded = FakeRewarded()
                val offViewModel = newViewModel(
                    FakeTransport(ArrayDeque()),
                    rewarded = offRewarded
                )
                // A live request first, so the cleared assertion
                // below proves watchRewardedAd clears it even
                // when the ads gate refuses the show.
                offViewModel.onPillTap(
                    PillOption(
                        ChatPill("rewarded", "+1"),
                        PillContext.Rewarded
                    )
                )
                assertTrue(offViewModel.state.value.rewardedRequested)
                offViewModel.watchRewardedAd(activity)
                assertEquals(0, offRewarded.showCalls)
                assertFalse(offViewModel.state.value.rewardedRequested)

                // Ads on: the pill request shows through the
                // gateway; only the reward callback claims.
                adsEnabled = true
                val transport = FakeTransport(
                    ArrayDeque(
                        listOf(
                            ProxyHttpResponse(
                                429,
                                """{"error":"cap_exceeded","cap":$capDone}"""
                            ),
                            ProxyHttpResponse(
                                200, """{"cap":$capAfter}"""
                            )
                        )
                    )
                )
                val rewarded = FakeRewarded()
                val viewModel = newViewModel(transport, rewarded = rewarded)
                assertTrue(
                    viewModel.submit("কাল মাকে কল", QuickAddEntry.TODAY)
                )
                val capped = viewModel.awaitResult()
                viewModel.onPillTap(
                    capped.pills.first {
                        it.context is PillContext.Rewarded
                    }
                )
                assertTrue(viewModel.state.value.rewardedRequested)
                viewModel.watchRewardedAd(activity)
                assertEquals(1, rewarded.showCalls)
                assertFalse(viewModel.state.value.rewardedRequested)
                // No claim before the reward is earned — drain
                // queued work first so an early-scheduled claim
                // cannot hide behind the test dispatcher.
                testScheduler.runCurrent()
                assertEquals(1, transport.calls.size)
                rewarded.reward!!.invoke()
                val claimed = viewModel.state.first {
                    it.capRemaining == 1
                }
                assertTrue(claimed.replyText.contains("যোগ হয়েছে"))
            } finally {
                resetMainAfterDrain()
            }
        }

    @Test
    fun `refreshFlag flips hint only, retained result mode stays`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
                // Flag-off Saved result retained…
                engineV2 = false
                val viewModel = newViewModel(FakeTransport(ArrayDeque()))
                assertTrue(viewModel.submit("বাজার", QuickAddEntry.TASKS))
                val saved = viewModel.awaitResult()
                assertFalse(saved.engineV2)
                assertNotNull(saved.createdTask)
                // …then the flag turns on before the user returns:
                // the hint flips, the retained card stays the
                // flag-off Saved card (CodeRabbit PR #272).
                engineV2 = true
                viewModel.refreshFlag()
                assertTrue(viewModel.hintEngineV2.value)
                assertFalse(viewModel.state.value.engineV2)
                assertEquals(
                    saved.createdTask?.id,
                    viewModel.state.value.createdTask?.id
                )
            } finally {
                resetMainAfterDrain()
            }
        }

    @Test
    fun `clarify pill after flag off sends no proxy turn`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        success(
                            """[{"type":"CLARIFY","title":"কল"}]""",
                            clarify = """{"question":"কাকে কল করবে?","options":[{"label":"মাকে"}]}"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport)
            assertTrue(viewModel.submit("কাল কল করতে হবে", QuickAddEntry.TODAY))
            val clarifyState = viewModel.awaitResult()
            val pill = clarifyState.pills.first {
                it.context is PillContext.ClarifyAnswer
            }
            // Rollback lands while the clarify card is up: the
            // follow-up must not reach the proxy (CodeRabbit
            // PR #272); the line returns to the field instead.
            engineV2 = false
            viewModel.onPillTap(pill)
            testScheduler.runCurrent()
            assertEquals(1, transport.calls.size)
            val state = viewModel.state.value
            assertEquals(QuickAddPhase.RESULT, state.phase)
            assertTrue(state.replyText.contains("Chat-এ বলো"))
            assertEquals("কাল কল করতে হবে", state.returnText)
            assertFalse(viewModel.hintEngineV2.value)
            assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
        } finally {
            resetMainAfterDrain()
        }
    }
}
