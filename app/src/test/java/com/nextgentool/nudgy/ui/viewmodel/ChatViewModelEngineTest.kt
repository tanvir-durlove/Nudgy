package com.nextgentool.nudgy.ui.viewmodel

import android.app.Activity
import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.ads.RewardedAdGateway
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
        override fun checkLanguageSupported(
            languageCode: String,
            onResult: (Boolean?) -> Unit
        ) = onResult(true)

        override fun startListening(
            languageCode: String,
            onResult: (String) -> Unit,
            onError: (VoiceInputError) -> Unit
        ) {
            isListening.value = true
        }

        override fun stopListening() {
            isListening.value = false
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
        rewarded: FakeRewarded = FakeRewarded()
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
            FakeVoiceInput(),
            object : ReplySoundPlayer {
                override fun playReplySound() = Unit
            },
            LlmFallbackHandler(
                geminiClient = GeminiClient(context),
                context = context,
                configProvider = configProvider,
                serverCounter = LlmServerCounter { _, _, _, _ ->
                    LlmUsageCounter.CounterResult.ALLOWED
                },
                connectivity = LlmConnectivity { true }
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
            LlmConnectivity { true }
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
}
