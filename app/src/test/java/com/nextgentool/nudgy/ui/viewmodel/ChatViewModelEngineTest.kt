package com.nextgentool.nudgy.ui.viewmodel

import android.app.Activity
import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.ads.RewardedAdGateway
import com.nextgentool.nudgy.ai.ChatEngine
import com.nextgentool.nudgy.ai.ChatTurnState
import com.nextgentool.nudgy.ai.ClientIntentPreFilter
import com.nextgentool.nudgy.ai.GeminiClient
import com.nextgentool.nudgy.ai.IdTokenProvider
import com.nextgentool.nudgy.ai.LlmConfig
import com.nextgentool.nudgy.ai.LlmConfigProvider
import com.nextgentool.nudgy.ai.LlmConnectivity
import com.nextgentool.nudgy.ai.LlmFallbackHandler
import com.nextgentool.nudgy.ai.LlmServerCounter
import com.nextgentool.nudgy.ai.LlmUsageCounter
import com.nextgentool.nudgy.ai.PillContext
import com.nextgentool.nudgy.ai.ProxyChatClient
import com.nextgentool.nudgy.ai.ProxyHttpResponse
import com.nextgentool.nudgy.ai.ProxyTransport
import com.nextgentool.nudgy.ai.ReplySoundPlayer
import com.nextgentool.nudgy.ai.ServerCapHolder
import com.nextgentool.nudgy.ai.TurnItemKind
import com.nextgentool.nudgy.ui.components.NudgyToast
import com.nextgentool.nudgy.ai.VoiceInput
import com.nextgentool.nudgy.ai.VoiceInputError
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.ChatRepository
import com.nextgentool.nudgy.data.repository.MemoryRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.usecase.PlanDayUseCase
import com.nextgentool.nudgy.settings.SettingsPreferences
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Batch 3 PR-3 — ViewModel wiring: flag off = old path with ZERO
 * proxy calls (D14 rollback pin), flag on = engine router with the
 * one turn state machine, guardrail still first.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChatViewModelEngineTest {

    private class FakeVoiceInput : VoiceInput {
        override val isListening = MutableStateFlow(false)
        private var onResult: ((String) -> Unit)? = null
        /** When true, language checks are held for the test to release. */
        var holdLanguageChecks = false
        val heldChecks = mutableListOf<Pair<String, (Boolean?) -> Unit>>()
        val startedLanguages = mutableListOf<String>()
        override fun checkLanguageSupported(
            languageCode: String,
            onResult: (Boolean?) -> Unit
        ) {
            if (holdLanguageChecks) {
                heldChecks += languageCode to onResult
            } else {
                onResult(true)
            }
        }

        override fun startListening(
            languageCode: String,
            onResult: (String) -> Unit,
            onError: (VoiceInputError) -> Unit
        ) {
            this.onResult = onResult
            startedLanguages += languageCode
            isListening.value = true
        }

        override fun stopListening() {
            isListening.value = false
        }

        fun deliver(text: String) {
            isListening.value = false
            onResult?.invoke(text)
        }
    }

    private class FakeRewarded : RewardedAdGateway {
        override val isReady = MutableStateFlow(true)
        override val loadError = MutableStateFlow<String?>(null)
        var reward: (() -> Unit)? = null
        override fun show(activity: Activity, onRewardEarned: () -> Unit): Boolean {
            reward = onRewardEarned
            return true
        }

        override fun retryLoad() = Unit
    }

    private class FakeTransport(
        private val outcomes: ArrayDeque<ProxyHttpResponse>
    ) : ProxyTransport {
        val calls = mutableListOf<String>()
        var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        var gateOnCall: Int = -1
        var gateOnUrlContains: String? = null
        var entered: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        var throwOnCall: Int = -1
        override suspend fun execute(
            method: String,
            url: String,
            bearerToken: String,
            jsonBody: String?
        ): ProxyHttpResponse {
            val index = calls.size
            calls.add("$method $url")
            // Consume this call's outcome BEFORE gating, so a gated
            // call cannot steal a later call's response.
            val outcome = outcomes.removeFirst()
            if (index == throwOnCall) {
                throw java.io.IOException("lost answer")
            }
            val urlGate = gateOnUrlContains
            if (index == gateOnCall ||
                (urlGate != null && url.contains(urlGate))
            ) {
                entered?.complete(Unit)
                gate?.await()
            }
            return outcome
        }
    }

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private val viewModelStore = ViewModelStore()
    private lateinit var taskRepository: TaskRepository
    private var engineV2 = false
    private var adsEnabled = false
    private var online = true
    private var fakeVoice = FakeVoiceInput()

    private val uid = "vm-engine-user"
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
        engineV2 = false
        adsEnabled = false
        online = true
        fakeVoice = FakeVoiceInput()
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

    private fun newViewModel(
        transport: FakeTransport,
        groupAuth: com.nextgentool.nudgy.auth.GroupAuth? = null,
        rewarded: FakeRewarded = FakeRewarded(),
        replySound: ReplySoundPlayer = object : ReplySoundPlayer {
            override fun playReplySound() = Unit
        },
        injectedEngine: ChatEngine? = null,
        capHolder: ServerCapHolder = ServerCapHolder()
    ): ChatViewModel {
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
        val calendarRepository = CalendarRepository(context, db)
        val memoryRepository = MemoryRepository(context, db)
        return ChatViewModel(
            ChatRepository(context, db),
            ClientIntentPreFilter(
                taskRepository, calendarRepository, memoryRepository, context.assets
            ),
            taskRepository,
            calendarRepository,
            fakeVoice,
            replySound,
            LlmFallbackHandler(
                geminiClient = GeminiClient(context),
                context = context,
                configProvider = configProvider,
                serverCounter = LlmServerCounter { _, _, _, _ ->
                    LlmUsageCounter.CounterResult.ALLOWED
                },
                connectivity = LlmConnectivity { online }
            ),
            memoryRepository,
            context,
            configProvider,
            rewarded,
            PlanDayUseCase(),
            groupAuth,
            SettingsPreferences.from(context),
            ProxyChatClient(
                tokenProvider = object : IdTokenProvider {
                    override suspend fun idToken(forceRefresh: Boolean) = "token"
                },
                transport = transport,
                baseUrl = "https://proxy.example",
                rateLimitRetryDelayMs = 0L,
                sleeper = { }
            ),
            null,
            LlmConnectivity { online },
            injectedEngine,
            capHolder
        ).also { viewModelStore.put("chat", it) }
    }

    private fun success(actions: String) = ProxyHttpResponse(
        200,
        """{"promptVersion":"v3","language":"bn","reply":"ঠিক আছে।",""" +
            """"actions":$actions,"clarify":null,"suggestions":[],"cap":$capJson}"""
    )

    @Test
    fun `flag off runs the old draft path with zero proxy calls`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = false
            val transport = FakeTransport(ArrayDeque())
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.sendMessage("Remind me to call mom tomorrow at 5 PM")
            val messages = viewModel.messages.first { list ->
                list.any { !it.senderIsUser && it.text.contains("call mom", true) }
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(messages.isNotEmpty())
            assertEquals(0, transport.calls.size)
            assertEquals(ChatTurnState.Idle, viewModel.chatTurnState.value)
            // Chat UX PR-3 (U7): flag-off writes no turnItems —
            // neither on the message model nor in the raw column.
            assertTrue(messages.all { it.turnItems.isEmpty() })
            assertTrue(
                db.chatDao().getMessagesFlow(uid).first()
                    .all { it.turnItemsRaw.isEmpty() }
            )
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `flag on creates through the engine and undo removes it`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val tomorrow = LocalDate.now().plusDays(1)
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        // init cap fetch
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.sendMessage("কাল সকাল ৯টায় মাকে কল")
            // Thinking is set synchronously at send start.
            assertEquals(ChatTurnState.Thinking, viewModel.chatTurnState.value)
            val state = viewModel.chatTurnState.first {
                it is ChatTurnState.AwaitingPill || it is ChatTurnState.Undoable
            }
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
            assertEquals(4, viewModel.serverCapState.value?.remaining)
            assertTrue(state is ChatTurnState.AwaitingPill)
            viewModel.onChatUndoTap()
            viewModel.messages.first { list ->
                list.any { it.text.contains("ফেরত") }
            }
            assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
        } finally {
            resetMainAfterDrain()
        }
    }

    // Chat UX PR-3 (U5–U7) — the engine turn's rows are stored
    // WITH the assistant message (so the turn survives as
    // history), the expanded-history state opens one message at
    // a time, and tapping a row whose task was deleted says so
    // honestly instead of navigating or crashing.
    @Test
    fun `engine turn stores rows, history toggles, deleted task toasts`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
                engineV2 = true
                val tomorrow = LocalDate.now().plusDays(1)
                val transport = FakeTransport(
                    ArrayDeque(
                        listOf(
                            ProxyHttpResponse(
                                200, """{"cap":$capJson}"""
                            ),
                            success(
                                """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                            )
                        )
                    )
                )
                val viewModel = newViewModel(transport)
                viewModel.messages.first { it.isNotEmpty() }
                viewModel.sendMessage("কাল সকাল ৯টায় মাকে কল")
                viewModel.chatTurnState.first {
                    it is ChatTurnState.AwaitingPill ||
                        it is ChatTurnState.Undoable
                }
                val task = taskRepository.getAllTasksOnce(uid).single()
                // The stored assistant message carries the row.
                val assistant = viewModel.messages.first { list ->
                    list.any { !it.senderIsUser && it.turnItems.isNotEmpty() }
                }.last { !it.senderIsUser }
                assertEquals(1, assistant.turnItems.size)
                val item = assistant.turnItems.single()
                assertEquals(TurnItemKind.TASK, item.kind)
                assertEquals(task.id, item.id)
                assertEquals("মাকে কল", item.title)
                assertTrue(item.startMillis != null)
                assertTrue(
                    db.chatDao().getMessagesFlow(uid).first()
                        .any { it.turnItemsRaw.startsWith("[") }
                )

                // One expanded at a time; re-tap closes (U6).
                assertNull(viewModel.expandedHistoryMessageId.value)
                viewModel.toggleHistoryMessage(assistant.id)
                assertEquals(
                    assistant.id,
                    viewModel.expandedHistoryMessageId.value
                )
                viewModel.toggleHistoryMessage("some-other-message")
                assertEquals(
                    "some-other-message",
                    viewModel.expandedHistoryMessageId.value
                )
                viewModel.toggleHistoryMessage("some-other-message")
                assertNull(viewModel.expandedHistoryMessageId.value)

                // Deleted task: honest toast, no navigation (U7).
                NudgyToast.dismiss()
                taskRepository.deleteTask(uid, task.id)
                viewModel.onTurnItemClick(item)
                val toast = NudgyToast.current.first { it != null }
                assertEquals(
                    context.getString(
                        com.nextgentool.nudgy.R.string
                            .chat_history_task_gone
                    ),
                    toast?.text
                )
                assertNull(viewModel.openTaskRequest.value)
                NudgyToast.dismiss()
            } finally {
                resetMainAfterDrain()
            }
        }

    // Chat UX PR-3 (CodeRabbit PR #276) — a turn accepted flag-on
    // that lands after a rollback flip finishes (task created,
    // reply posted) but writes NO stored rows: flag-off is a
    // write boundary, not only a menu boundary.
    @Test
    fun `flag flip mid-turn writes no stored rows`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val tomorrow = LocalDate.now().plusDays(1)
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            // The busy-guard test's gate pattern: the proxy turn
            // (call 1, after the init cap fetch) cannot complete
            // until the gate opens.
            transport.gate = gate
            transport.gateOnCall = 1
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.sendMessage("কাল সকাল ৯টায় মাকে কল")
            // Rollback lands while the accepted turn is in flight;
            // only then does the proxy answer arrive.
            engineV2 = false
            gate.complete(Unit)
            // Wait for the turn to finish, whatever state it
            // lands in — a state predicate here would hang the
            // test instead of failing it if the outcome differed.
            viewModel.isThinking.first { !it }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            // The accepted turn still finished…
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
            // …but stored no history rows anywhere.
            val messages = viewModel.messages.first { list ->
                list.any { !it.senderIsUser && it.text == "ঠিক আছে।" }
            }
            assertTrue(messages.all { it.turnItems.isEmpty() })
            assertTrue(
                db.chatDao().getMessagesFlow(uid).first()
                    .all { it.turnItemsRaw.isEmpty() }
            )
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `quick add spend updates chat cap through shared holder and flip clears`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
                engineV2 = true
                val tomorrow = LocalDate.now().plusDays(1)
                val cap5 =
                    """{"used":0,"freeLimit":5,"rewardedGranted":0,"remaining":5,"rewardedAvailable":true}"""
                val cap1 =
                    """{"used":4,"freeLimit":5,"rewardedGranted":0,"remaining":1,"rewardedAvailable":true}"""
                val cap2 =
                    """{"used":3,"freeLimit":5,"rewardedGranted":0,"remaining":2,"rewardedAvailable":true}"""
                // Chat transport: init fetch, flip fetch, the
                // Chat-entry backstop fetch, then a failed fetch
                // after the final account flip.
                val chatTransport = FakeTransport(
                    ArrayDeque(
                        listOf(
                            ProxyHttpResponse(200, """{"cap":$cap5}"""),
                            ProxyHttpResponse(200, """{"cap":$cap5}"""),
                            ProxyHttpResponse(200, """{"cap":$cap1}"""),
                            ProxyHttpResponse(500, """{"error":"boom"}""")
                        )
                    )
                )
                val authFlow =
                    MutableStateFlow<com.nextgentool.nudgy.auth.NudgyUser?>(
                        com.nextgentool.nudgy.auth.NudgyUser(
                            uid, "A", "a@example.com"
                        )
                    )
                val fakeAuth = object : com.nextgentool.nudgy.auth.GroupAuth {
                    override val userState = authFlow
                    override fun signIn(
                        activity: Activity,
                        scope: kotlinx.coroutines.CoroutineScope,
                        onSuccess: () -> Unit,
                        onError: (String) -> Unit
                    ) = Unit
                    override fun attemptSilentSignIn(
                        scope: kotlinx.coroutines.CoroutineScope
                    ) = Unit
                }
                val holder = ServerCapHolder()
                val chatViewModel = newViewModel(
                    chatTransport, groupAuth = fakeAuth, capHolder = holder
                )
                // Quick Add on its own engine/transport, the SAME
                // holder — the production singleton wiring.
                val quickTransport = FakeTransport(
                    ArrayDeque(
                        listOf(
                            ProxyHttpResponse(
                                200,
                                """{"promptVersion":"v4","language":"bn","reply":"ঠিক আছে।",""" +
                                    """"actions":[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}],""" +
                                    """"clarify":null,"suggestions":[],"cap":$cap2}"""
                            )
                        )
                    )
                )
                val configProvider = LlmConfigProvider {
                    LlmConfig(
                        centralEnabled = false,
                        freeTurnsPerDay = 5L,
                        maxRewardedTurnsPerDay = 3L,
                        modelVersion = "gemini-3.5-flash-lite",
                        adsEnabled = false,
                        chatEngineV2 = true
                    )
                }
                val settings = SettingsPreferences.from(context)
                settings.setLanguage(SettingsPreferences.LANGUAGE_BENGALI)
                val quickAddViewModel = QuickAddViewModel(
                    context = context,
                    taskRepository = taskRepository,
                    chatEngine = ChatEngine(
                        context = context,
                        taskRepository = taskRepository,
                        calendarRepository = CalendarRepository(context, db),
                        proxyClient = ProxyChatClient(
                            tokenProvider = object : IdTokenProvider {
                                override suspend fun idToken(
                                    forceRefresh: Boolean
                                ) = "token"
                            },
                            transport = quickTransport,
                            baseUrl = "https://proxy.example",
                            rateLimitRetryDelayMs = 0L,
                            sleeper = { }
                        ),
                        connectivity = LlmConnectivity { online }
                    ),
                    llmConfigProvider = configProvider,
                    groupAuth = fakeAuth,
                    settingsPreferences = settings,
                    rewardedAdGateway = null,
                    capHolder = holder
                ).also { viewModelStore.put("quickadd", it) }

                chatViewModel.serverCapState.first { it?.remaining == 5 }
                // Spend in Quick Add: Chat's number moves at once
                // (the U8 bug showed Chat stuck at the old 5).
                assertTrue(
                    quickAddViewModel.submit(
                        "কাল মাকে কল", QuickAddEntry.TODAY
                    )
                )
                val quickState = quickAddViewModel.state.first {
                    it.phase == QuickAddPhase.RESULT
                }
                assertEquals(2, quickState.capRemaining)
                assertEquals(2, holder.cap.value?.remaining)
                assertEquals(
                    2, chatViewModel.serverCapState.value?.remaining
                )
                // Chat-entry backstop: a fresh server fetch
                // reconciles both surfaces to the server truth.
                chatViewModel.refreshCapState()
                chatViewModel.serverCapState.first { it?.remaining == 1 }
                quickAddViewModel.state.first { it.capRemaining == 1 }
                // Account flip clears the shared snapshot; the new
                // account's failed fetch leaves it empty, not stale.
                authFlow.value = com.nextgentool.nudgy.auth.NudgyUser(
                    "other-user", "B", "b@example.com"
                )
                testScheduler.advanceUntilIdle()
                assertNull(holder.cap.value)
                assertNull(chatViewModel.serverCapState.value)
                assertNull(quickAddViewModel.state.value.capRemaining)
            } finally {
                resetMainAfterDrain()
            }
        }

    @Test
    fun `flag on clarify pill answers as a second proxy turn`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val tomorrow = LocalDate.now().plusDays(1)
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        ProxyHttpResponse(
                            200,
                            """{"promptVersion":"v3","language":"bn","reply":"কাকে?",""" +
                                """"actions":[{"type":"CLARIFY","title":"কল"}],""" +
                                """"clarify":{"question":"কাকে কল করবে?",""" +
                                """"options":[{"label":"মাকে"},{"label":"বাবাকে"}]},""" +
                                """"suggestions":[],"cap":$capJson}"""
                        ),
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.sendMessage("কল করতে হবে")
            val state = viewModel.chatTurnState.first {
                it is ChatTurnState.AwaitingPill
            } as ChatTurnState.AwaitingPill
            val pill = state.options.first {
                it.context is PillContext.ClarifyAnswer
            }
            viewModel.onChatPillTap(pill)
            viewModel.chatTurnState.first {
                it is ChatTurnState.AwaitingPill || it is ChatTurnState.Undoable
            }
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
            // cap fetch + first turn + clarify answer turn
            assertEquals(3, transport.calls.size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `guardrail runs before the engine and never reaches proxy`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val transport = FakeTransport(
                ArrayDeque(listOf(ProxyHttpResponse(200, """{"cap":$capJson}""")))
            )
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            // A refused category (self-harm wording stays local).
            viewModel.sendMessage("মরতে চাই")
            viewModel.messages.first { list -> list.size >= 3 }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            // Only the init cap fetch; the crisis message never left.
            assertEquals(1, transport.calls.size)
            assertEquals(ChatTurnState.Idle, viewModel.chatTurnState.value)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `flag off send clears previous v2 pills and undo`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val tomorrow = LocalDate.now().plusDays(1)
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        ProxyHttpResponse(
                            200,
                            """{"promptVersion":"v3","language":"bn","reply":"ঠিক আছে।",""" +
                                """"actions":[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow"}],""" +
                                """"clarify":null,"suggestions":[{"kind":"TIME","label":"বিকেল ৫টা?"}],"cap":$capJson}"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.sendMessage("কাল মাকে কল")
            viewModel.chatTurnState.first { it is ChatTurnState.AwaitingPill }
            // Flag flips off: the next send must not keep the old card.
            engineV2 = false
            viewModel.sendMessage("Remind me to call mom tomorrow at 5 PM")
            assertEquals(ChatTurnState.Idle, viewModel.chatTurnState.value)
            viewModel.messages.first { list ->
                list.any { !it.senderIsUser && it.text.contains("call mom", true) }
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(ChatTurnState.Idle, viewModel.chatTurnState.value)
            // Cap fetch + one proxy turn; flag-off send made no call.
            assertEquals(2, transport.calls.size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `time pill edit merges into originating undo`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val tomorrow = LocalDate.now().plusDays(1)
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        ProxyHttpResponse(
                            200,
                            """{"promptVersion":"v3","language":"bn","reply":"ঠিক আছে।",""" +
                                """"actions":[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow"}],""" +
                                """"clarify":null,"suggestions":[{"kind":"TIME","label":"বিকেল ৫টা?"}],"cap":$capJson}"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.sendMessage("কাল মাকে কল")
            val state = viewModel.chatTurnState.first {
                it is ChatTurnState.AwaitingPill
            } as ChatTurnState.AwaitingPill
            val pick = state.options.first { it.context is PillContext.PickTime }
            viewModel.onChatPillTap(pick)
            assertTrue(viewModel.timePickTaskId.value != null)
            viewModel.onEngineTimePicked(17, 0)
            val afterPick = viewModel.chatTurnState.first {
                it is ChatTurnState.Undoable || it is ChatTurnState.AwaitingPill
            }
            val undo = when (afterPick) {
                is ChatTurnState.Undoable -> afterPick.undo
                is ChatTurnState.AwaitingPill -> afterPick.undo
                else -> null
            }
            // Whole-turn Undo still knows the created task.
            assertEquals(1, undo!!.createdTaskIds.size)
            viewModel.onChatUndoTap()
            viewModel.messages.first { list ->
                list.any { it.text.contains("ফেরত") }
            }
            assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `busy guard blocks second send and pill during turn`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val tomorrow = LocalDate.now().plusDays(1)
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            transport.gate = gate
            transport.gateOnCall = 1
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.sendMessage("কাল মাকে কল")
            assertTrue(viewModel.isThinking.value)
            // Second send + a local pill tap are both refused mid-turn.
            viewModel.sendMessage("আরেকটা কাজ")
            viewModel.onChatPillTap(
                com.nextgentool.nudgy.ai.PillOption(
                    com.nextgentool.nudgy.ai.ChatPill("keep", "রাখো"),
                    PillContext.KeepAsTask("ঢোকানো কাজ")
                )
            )
            gate.complete(Unit)
            viewModel.chatTurnState.first {
                it is ChatTurnState.AwaitingPill || it is ChatTurnState.Undoable
            }
            val tasks = taskRepository.getAllTasksOnce(uid)
            assertEquals(1, tasks.size)
            assertEquals("মাকে কল", tasks.single().title)
            assertEquals(2, transport.calls.size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `stale cap fetch does not overwrite turn snapshot`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val tomorrow = LocalDate.now().plusDays(1)
            val staleCap =
                """{"used":4,"freeLimit":5,"rewardedGranted":0,"remaining":1,"rewardedAvailable":true}"""
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$staleCap}"""),
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            transport.gate = gate
            transport.gateOnCall = 0
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.sendMessage("কাল মাকে কল")
            viewModel.chatTurnState.first {
                it is ChatTurnState.AwaitingPill || it is ChatTurnState.Undoable
            }
            assertEquals(4, viewModel.serverCapState.value?.remaining)
            gate.complete(Unit)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(300)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(4, viewModel.serverCapState.value?.remaining)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `account flip drops late engine outcome`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val tomorrow = LocalDate.now().plusDays(1)
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        ),
                        ProxyHttpResponse(200, """{"cap":$capJson}""")
                    )
                )
            )
            transport.gate = gate
            transport.gateOnUrlContains = "/v1/chat"
            transport.entered = entered
            val authFlow = MutableStateFlow<com.nextgentool.nudgy.auth.NudgyUser?>(
                com.nextgentool.nudgy.auth.NudgyUser(uid, "A", "a@example.com")
            )
            val fakeAuth = object : com.nextgentool.nudgy.auth.GroupAuth {
                override val userState = authFlow
                override fun signIn(
                    activity: Activity,
                    scope: kotlinx.coroutines.CoroutineScope,
                    onSuccess: () -> Unit,
                    onError: (String) -> Unit
                ) = Unit
                override fun attemptSilentSignIn(
                    scope: kotlinx.coroutines.CoroutineScope
                ) = Unit
            }
            val viewModel = newViewModel(transport, groupAuth = fakeAuth)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.sendMessage("কাল মাকে কল")
            entered.await()
            authFlow.value =
                com.nextgentool.nudgy.auth.NudgyUser("other-user", "B", "b@example.com")
            testScheduler.advanceUntilIdle()
            gate.complete(Unit)
            Thread.sleep(500)
            testScheduler.advanceUntilIdle()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            // B sees neither A's reply nor A's Undo state.
            assertEquals(ChatTurnState.Idle, viewModel.chatTurnState.value)
            assertTrue(
                viewModel.messages.value.none { it.text.contains("ঠিক আছে") }
            )
            assertEquals(0, taskRepository.getAllTasksOnce("other-user").size)
            // A's own history has the user message but no late reply.
            val aMessages = ChatRepository(context, db)
                .observeMessages(uid).first()
            assertTrue(aMessages.any { it.senderIsUser })
            assertTrue(aMessages.none { it.text.contains("ঠিক আছে") })
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `rewarded network loss reconciles grant from cap`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            adsEnabled = true
            val capBefore =
                """{"used":5,"freeLimit":5,"rewardedGranted":0,"remaining":0,"rewardedAvailable":true}"""
            val capAfter =
                """{"used":5,"freeLimit":5,"rewardedGranted":1,"remaining":1,"rewardedAvailable":true}"""
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$capBefore}"""),
                        ProxyHttpResponse(200, """{"cap":$capAfter}"""),
                        ProxyHttpResponse(200, """{"cap":$capAfter}""")
                    )
                )
            )
            transport.throwOnCall = 1
            val rewarded = FakeRewarded()
            val viewModel = newViewModel(transport, rewarded = rewarded)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.serverCapState.first { it?.rewardedGranted == 0 }
            val activity = org.robolectric.Robolectric
                .buildActivity(Activity::class.java).get()
            viewModel.watchRewardedAd(activity)
            rewarded.reward!!.invoke()
            val messages = viewModel.messages.first { list ->
                list.any {
                    it.text.contains("যোগ") || it.text.contains("added")
                }
            }
            assertTrue(messages.none { it.text.contains("যায়নি") })
            assertEquals(1, viewModel.serverCapState.value?.rewardedGranted)
        } finally {
            resetMainAfterDrain()
        }
    }

    // --------------------------------------------------------------
    // Batch 3 PR-4 — voice / brain-dump / plan / priority on the
    // ONE router; flag off keeps the old dump card exactly.
    // --------------------------------------------------------------

    @Test
    fun `flag on voice transcript goes through router not dump card`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val tomorrow = LocalDate.now().plusDays(1)
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.startVoice("bn-BD")
            fakeVoice.deliver("কাল সকাল ৯টায় মাকে কল")
            viewModel.stopVoice()
            viewModel.chatTurnState.first {
                it is ChatTurnState.AwaitingPill || it is ChatTurnState.Undoable
            }
            // Auto-created (no Confirm card), voice bubble kept.
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
            assertTrue(viewModel.pendingBrainDumpDrafts.value.isEmpty())
            // The Room flow can lag the turn state — wait for the
            // voice bubble itself instead of reading a stale list.
            val withVoice = viewModel.messages.first { list ->
                list.any { it.senderIsUser && it.isVoice }
            }
            assertTrue(withVoice.last { it.senderIsUser }.isVoice)
            // cap fetch + one proxy turn for the whole transcript.
            assertEquals(2, transport.calls.size)
            viewModel.onChatUndoTap()
            viewModel.messages.first { list ->
                list.any { it.text.contains("ফেরত") }
            }
            assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `flag off voice keeps old brain dump card with zero proxy calls`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = false
            val transport = FakeTransport(ArrayDeque())
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.startVoice()
            fakeVoice.deliver("buy milk")
            fakeVoice.deliver("call tasnim at 5pm")
            viewModel.stopVoice()
            viewModel.messages.first { list ->
                list.any { !it.senderIsUser && it.text.contains("heard", true) }
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            // Old behaviour pinned: preview card, nothing created yet.
            assertEquals(2, viewModel.pendingBrainDumpDrafts.value.size)
            assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
            assertEquals(0, transport.calls.size)
            assertEquals(ChatTurnState.Idle, viewModel.chatTurnState.value)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `guest voice stops at sign in pill and never calls proxy`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            context.getSharedPreferences("nudgy_auth_prefs", Context.MODE_PRIVATE)
                .edit().putString("active_user_id", "guest_user_local").apply()
            val transport = FakeTransport(ArrayDeque())
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.startVoice("bn-BD")
            fakeVoice.deliver("কাল মাকে কল করতে হবে")
            viewModel.stopVoice()
            val state = viewModel.chatTurnState.first {
                it is ChatTurnState.AwaitingPill
            } as ChatTurnState.AwaitingPill
            assertTrue(
                state.options.any { it.context is PillContext.SignIn }
            )
            assertEquals(0, transport.calls.size)
            assertEquals(
                0, taskRepository.getAllTasksOnce("guest_user_local").size
            )
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `offline voice offers keep as task without proxy chat call`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            online = false
            val transport = FakeTransport(
                ArrayDeque(listOf(ProxyHttpResponse(200, """{"cap":$capJson}""")))
            )
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.startVoice("bn-BD")
            fakeVoice.deliver("বাজারে যেতে হবে")
            viewModel.stopVoice()
            val state = viewModel.chatTurnState.first {
                it is ChatTurnState.AwaitingPill
            } as ChatTurnState.AwaitingPill
            val keep = state.options.first {
                it.context is PillContext.KeepAsTask
            }
            // Only the init cap fetch; the voice turn never left.
            assertTrue(transport.calls.none { it.contains("/v1/chat") })
            viewModel.onChatPillTap(keep)
            // Wait for the receipt message, not the pre-tap pill state.
            viewModel.messages.first { list ->
                list.any {
                    it.text.contains("রেখেছি") || it.text.contains("rekhechi") ||
                        it.text.contains("Kept")
                }
            }
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `brain dump ten or fewer auto creates with one undo for all`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val tomorrow = LocalDate.now().plusDays(1)
            val actions = (1..3).joinToString(",") { i ->
                """{"type":"CREATE_TASK","title":"কাজ $i","date":"$tomorrow","time":"0$i:00"}"""
            }
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        success("[$actions]")
                    )
                )
            )
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.startVoice("bn-BD")
            fakeVoice.deliver("কাজ এক")
            fakeVoice.deliver("কাজ দুই")
            fakeVoice.deliver("কাজ তিন")
            viewModel.stopVoice()
            viewModel.chatTurnState.first {
                it is ChatTurnState.AwaitingPill || it is ChatTurnState.Undoable
            }
            assertEquals(3, taskRepository.getAllTasksOnce(uid).size)
            assertTrue(viewModel.pendingBrainDumpDrafts.value.isEmpty())
            // ONE Undo reverses the whole dump (D11).
            viewModel.onChatUndoTap()
            viewModel.messages.first { list ->
                list.any { it.text.contains("ফেরত") }
            }
            assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `brain dump over ten keeps first ten and says so`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val tomorrow = LocalDate.now().plusDays(1)
            val actions = (1..10).joinToString(",") { i ->
                val hour = i.toString().padStart(2, '0')
                """{"type":"CREATE_TASK","title":"Task $i","date":"$tomorrow","time":"$hour:00"}"""
            }
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        ProxyHttpResponse(
                            200,
                            """{"promptVersion":"v3","language":"en","reply":"Done.",""" +
                                """"actions":[$actions],"clarify":null,""" +
                                """"suggestions":[],"cap":$capJson}"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            // 12 spoken items; the proxy contract returns the first 10.
            viewModel.startVoice()
            for (i in 1..12) fakeVoice.deliver("task number $i")
            viewModel.stopVoice()
            viewModel.chatTurnState.first {
                it is ChatTurnState.AwaitingPill || it is ChatTurnState.Undoable
            }
            assertEquals(10, taskRepository.getAllTasksOnce(uid).size)
            assertTrue(viewModel.pendingBrainDumpDrafts.value.isEmpty())
            // B6: no confirm card — first 10 + the app says so itself.
            // (Wait on the flow: it can lag the turn state.)
            viewModel.messages.first { list ->
                list.any {
                    it.text.contains("first 10") ||
                        it.text.contains("Prothom 10ta")
                }
            }
            viewModel.onChatUndoTap()
            viewModel.messages.first { list ->
                list.any {
                    it.text.contains("Undone") || it.text.contains("ফেরত") ||
                        it.text.contains("Ferot")
                }
            }
            assertEquals(0, taskRepository.getAllTasksOnce(uid).size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `voice plan my day applies through state machine with undo`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val transport = FakeTransport(
                ArrayDeque(listOf(ProxyHttpResponse(200, """{"cap":$capJson}""")))
            )
            taskRepository.createTask(
                uid, "রিপোর্ট", dueEpochMillis = TaskRepository.NO_DUE_DATE
            )
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            // Exact command by voice: local, no proxy turn.
            viewModel.startVoice("bn-BD")
            fakeVoice.deliver("দিন সাজাও")
            viewModel.stopVoice()
            val messages = viewModel.messages.first { list ->
                list.size >= 3
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(transport.calls.none { it.contains("/v1/chat") })
            if (viewModel.pendingPlanDrafts.value.isEmpty()) {
                // After ~22:50 no 45-min block ends tonight: honest
                // no-slot reply, state back to Idle (existing
                // late-night pattern from the plan tests).
                assertEquals(ChatTurnState.Idle, viewModel.chatTurnState.value)
                assertTrue(messages.last().text.isNotBlank())
            } else {
                val state = viewModel.chatTurnState.value
                assertTrue(state is ChatTurnState.AwaitingPill)
                assertEquals(
                    viewModel.pendingPlanMessageId.value,
                    (state as ChatTurnState.AwaitingPill).messageId
                )
                viewModel.confirmPlan()
                val undoable = viewModel.chatTurnState.first {
                    it is ChatTurnState.Undoable
                } as ChatTurnState.Undoable
                assertTrue(undoable.undo.createdEventIds.isNotEmpty())
                val calendarRepository = CalendarRepository(context, db)
                assertEquals(
                    1,
                    calendarRepository
                        .observeEventsForDay(uid, System.currentTimeMillis())
                        .first().size
                )
                viewModel.onChatUndoTap()
                viewModel.messages.first { list ->
                    list.any { it.text.contains("ফেরত") }
                }
                assertEquals(
                    0,
                    calendarRepository
                        .observeEventsForDay(uid, System.currentTimeMillis())
                        .first().size
                )
            }
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `discarding plan card clears the turn state`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val transport = FakeTransport(
                ArrayDeque(listOf(ProxyHttpResponse(200, """{"cap":$capJson}""")))
            )
            taskRepository.createTask(
                uid, "রিপোর্ট", dueEpochMillis = TaskRepository.NO_DUE_DATE
            )
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.sendMessage("দিন সাজাও")
            viewModel.messages.first { it.size >= 3 }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (viewModel.pendingPlanDrafts.value.isNotEmpty()) {
                assertTrue(
                    viewModel.chatTurnState.value is ChatTurnState.AwaitingPill
                )
                viewModel.discardPlan()
                assertTrue(viewModel.pendingPlanDrafts.value.isEmpty())
                assertEquals(ChatTurnState.Idle, viewModel.chatTurnState.value)
            } else {
                // Late night: no card was proposed, nothing to discard.
                assertEquals(ChatTurnState.Idle, viewModel.chatTurnState.value)
            }
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `priority order goes to proxy as set priority with undo`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val today = System.currentTimeMillis()
            val first = taskRepository.createTask(uid, "রিপোর্ট", dueEpochMillis = today)
            val second = taskRepository.createTask(uid, "ইমেইল", dueEpochMillis = today)
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        success(
                            """[{"type":"SET_PRIORITY","title":"রিপোর্ট","priority":"HIGH","targetTaskId":"${first.id}"},""" +
                                """{"type":"SET_PRIORITY","title":"ইমেইল","priority":"LOW","targetTaskId":"${second.id}"}]"""
                        )
                    )
                )
            )
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            // Not an exact command: the old local priority flow must
            // not run on the engine path — the proxy orders it.
            viewModel.sendMessage("কোনটা আগে করব সাজিয়ে দাও")
            viewModel.chatTurnState.first {
                it is ChatTurnState.AwaitingPill || it is ChatTurnState.Undoable
            }
            assertTrue(viewModel.pendingPriorityOrder.value == null)
            val tasks = taskRepository.getAllTasksOnce(uid)
                .associateBy { it.title }
            assertEquals(
                com.nextgentool.nudgy.data.model.Priority.HIGH,
                tasks.getValue("রিপোর্ট").priority
            )
            assertEquals(
                com.nextgentool.nudgy.data.model.Priority.LOW,
                tasks.getValue("ইমেইল").priority
            )
            viewModel.onChatUndoTap()
            viewModel.messages.first { list ->
                list.any { it.text.contains("ফেরত") }
            }
            val restored = taskRepository.getAllTasksOnce(uid)
                .associateBy { it.title }
            assertEquals(
                com.nextgentool.nudgy.data.model.Priority.MEDIUM,
                restored.getValue("রিপোর্ট").priority
            )
            assertEquals(
                com.nextgentool.nudgy.data.model.Priority.MEDIUM,
                restored.getValue("ইমেইল").priority
            )
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `stale voice start callback cannot consume newer start`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            fakeVoice.holdLanguageChecks = true
            val transport = FakeTransport(
                ArrayDeque(listOf(ProxyHttpResponse(200, """{"cap":$capJson}""")))
            )
            val viewModel = newViewModel(transport)
            viewModel.messages.first { it.isNotEmpty() }
            // Bengali start, Stop before its check answers, then an
            // English start re-arms the pending flag.
            viewModel.startVoice("bn-BD")
            viewModel.stopVoice()
            viewModel.startVoice("en-US")
            assertEquals(2, fakeVoice.heldChecks.size)
            // The stale Bengali answer lands first: it must not open
            // a session or consume the English start.
            fakeVoice.heldChecks[0].second(true)
            assertTrue(!viewModel.isBrainDumpActive.value)
            assertTrue(fakeVoice.startedLanguages.isEmpty())
            // Only the English request opens, in English.
            fakeVoice.heldChecks[1].second(true)
            assertTrue(viewModel.isBrainDumpActive.value)
            assertEquals(listOf("en-US"), fakeVoice.startedLanguages)
            viewModel.stopVoice()
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `queued voice refusal does not publish undo after account flip`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            engineV2 = true
            val tomorrow = LocalDate.now().plusDays(1)
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
            // Two init cap fetches (auth collector + init), the
            // gated chat turn, then B's cap fetch after the flip.
            val transport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        ),
                        ProxyHttpResponse(200, """{"cap":$capJson}""")
                    )
                )
            )
            transport.gate = gate
            transport.gateOnUrlContains = "/v1/chat"
            transport.entered = entered
            val authFlow = MutableStateFlow<com.nextgentool.nudgy.auth.NudgyUser?>(
                com.nextgentool.nudgy.auth.NudgyUser(uid, "A", "a@example.com")
            )
            val fakeAuth = object : com.nextgentool.nudgy.auth.GroupAuth {
                override val userState = authFlow
                override fun signIn(
                    activity: Activity,
                    scope: kotlinx.coroutines.CoroutineScope,
                    onSuccess: () -> Unit,
                    onError: (String) -> Unit
                ) = Unit
                override fun attemptSilentSignIn(
                    scope: kotlinx.coroutines.CoroutineScope
                ) = Unit
            }
            // The reply sound fires inside postAssistantMessage,
            // after the row is saved and before it returns. Flipping
            // the account on the refusal's sound (the second reply)
            // lands the flip exactly while the refusal publish is
            // in flight — the window the finding describes.
            var replySounds = 0
            val flippingSound = object : ReplySoundPlayer {
                override fun playReplySound() {
                    replySounds++
                    if (replySounds == 2) {
                        authFlow.value = com.nextgentool.nudgy.auth.NudgyUser(
                            "other-user", "B", "b@example.com"
                        )
                        testScheduler.advanceUntilIdle()
                    }
                }
            }
            val viewModel = newViewModel(
                transport, groupAuth = fakeAuth, replySound = flippingSound
            )
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.sendMessage("কাল মাকে কল")
            entered.await()
            // Voice refusal finishes while the typed turn runs: queued.
            viewModel.startVoice("en-US")
            fakeVoice.deliver("how to steal")
            viewModel.stopVoice()
            gate.complete(Unit)
            repeat(50) {
                testScheduler.advanceUntilIdle()
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (authFlow.value?.uid == "other-user" &&
                    viewModel.chatTurnState.value == ChatTurnState.Idle
                ) return@repeat
                Thread.sleep(100)
            }
            testScheduler.advanceUntilIdle()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            // The flip really happened during the refusal publish…
            assertEquals(2, replySounds)
            assertEquals("other-user", authFlow.value?.uid)
            // …and A's preserved Undo never published into B's state.
            assertEquals(ChatTurnState.Idle, viewModel.chatTurnState.value)
            assertTrue(
                viewModel.messages.value.none {
                    it.text.contains("can't help")
                }
            )
            // The typed turn's work stays under A.
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
            assertEquals(0, taskRepository.getAllTasksOnce("other-user").size)
        } finally {
            resetMainAfterDrain()
        }
    }

    @Test
    fun `injected shared engine is the one chat runs`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            // Batch 4 PR-1: production injects the DI singleton
            // engine (shared with Quick Add). The ViewModel's own
            // proxy seam points at an empty transport — if the lazy
            // construction ran instead of the injected engine, the
            // turn could not succeed.
            engineV2 = true
            val tomorrow = LocalDate.now().plusDays(1)
            val unusedTransport = FakeTransport(ArrayDeque())
            val engineTransport = FakeTransport(
                ArrayDeque(
                    listOf(
                        ProxyHttpResponse(200, """{"cap":$capJson}"""),
                        success(
                            """[{"type":"CREATE_TASK","title":"মাকে কল","date":"$tomorrow","time":"09:00"}]"""
                        )
                    )
                )
            )
            val sharedEngine = ChatEngine(
                context = context,
                taskRepository = taskRepository,
                calendarRepository = CalendarRepository(context, db),
                proxyClient = ProxyChatClient(
                    tokenProvider = object : IdTokenProvider {
                        override suspend fun idToken(
                            forceRefresh: Boolean
                        ) = "token"
                    },
                    transport = engineTransport,
                    baseUrl = "https://proxy.example",
                    rateLimitRetryDelayMs = 0L,
                    sleeper = { }
                ),
                connectivity = LlmConnectivity { online }
            )
            val viewModel = newViewModel(
                unusedTransport, injectedEngine = sharedEngine
            )
            viewModel.messages.first { it.isNotEmpty() }
            viewModel.sendMessage("কাল সকাল ৯টায় মাকে কল")
            viewModel.chatTurnState.first {
                it is ChatTurnState.AwaitingPill ||
                    it is ChatTurnState.Undoable
            }
            assertEquals(1, taskRepository.getAllTasksOnce(uid).size)
            assertEquals(2, engineTransport.calls.size)
            assertEquals(0, unusedTransport.calls.size)
        } finally {
            resetMainAfterDrain()
        }
    }
}
