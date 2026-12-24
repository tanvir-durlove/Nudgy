package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.lifecycle.ViewModelStore
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.ads.ChatCapState
import com.nextgentool.nudgy.ai.ChatDraft
import com.nextgentool.nudgy.ai.ChatPill
import com.nextgentool.nudgy.ai.ChatTurnState
import com.nextgentool.nudgy.ai.PillContext
import com.nextgentool.nudgy.ai.PillOption
import com.nextgentool.nudgy.ai.ProxyCap
import com.nextgentool.nudgy.ai.TurnItem
import com.nextgentool.nudgy.ai.TurnItemKind
import com.nextgentool.nudgy.ai.UndoAction
import com.nextgentool.nudgy.ai.ClientIntentPreFilter
import com.nextgentool.nudgy.ai.DraftKind
import com.nextgentool.nudgy.ai.GeminiClient
import com.nextgentool.nudgy.ai.LlmConfig
import com.nextgentool.nudgy.ai.LlmConfigProvider
import com.nextgentool.nudgy.ai.LlmConnectivity
import com.nextgentool.nudgy.ai.LlmFallbackHandler
import com.nextgentool.nudgy.ai.LlmServerCounter
import com.nextgentool.nudgy.ai.LlmUsageCounter
import com.nextgentool.nudgy.ai.ReplySoundPlayer
import com.nextgentool.nudgy.ai.VoiceAssistantManager
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.ChatRepository
import com.nextgentool.nudgy.data.repository.MemoryRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.domain.usecase.PlanDayUseCase
import com.nextgentool.nudgy.ui.viewmodel.ChatViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Sprint 3-0 — ChatScreen render + send smoke test.
 *
 * Renders the REAL ChatScreen (not the old ChatShell placeholder) on a
 * MANUALLY-constructed ChatViewModel (real in-memory Room + real
 * prefilter, no Hilt — same pattern as TasksScreenSmokeTest) and
 * drives one full send: type → send → assistant reply appears. It
 * does NOT test Hilt injection itself — that is covered by the
 * MainActivityEntryPointTest guard + the device test.
 *
 * The reply sound is a counting fake (same 4-line fake as
 * ChatViewModelTest, duplicated — test sources share no fakes file);
 * voice input is never started here, so the real
 * VoiceAssistantManager is construction-only.
 *
 * Sprint 3-3 — the LLM-fallback path renders end to end here: an
 * Unhandled message shows the local fallback answer, and with a BYOK
 * key a structured reply shows the preview card and Save creates
 * the task. The Gemini transport is a recording fake (no network);
 * the cap starts empty and the gate is closed by default.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChatScreenSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeReplySoundPlayer : ReplySoundPlayer {
        var playCount = 0
        override fun playReplySound() {
            playCount++
        }
    }

    // Sprint 3-3 — records which Gemini transport ran and answers
    // with a canned structured response (or null = the call failed).
    private class RecordingGeminiClient(context: Context) : GeminiClient(context) {
        var restCalls = 0
        var aiLogicCalls = 0
        var restResponse: String? = null
        var aiLogicResponse: String? = null

        override suspend fun generateViaRest(
            userMessage: String,
            recentHistory: List<Pair<String, Boolean>>,
            sanitizedModel: String,
            apiKey: String,
            systemInstruction: String,
            maxOutputTokens: Int
        ): String? {
            restCalls++
            return restResponse
        }

        override suspend fun generateViaAiLogic(
            userMessage: String,
            recentHistory: List<Pair<String, Boolean>>,
            modelId: String,
            systemInstruction: String,
            maxOutputTokens: Int
        ): String? {
            aiLogicCalls++
            return aiLogicResponse
        }
    }

    private lateinit var db: NudgyDatabase
    private val viewModelStore = ViewModelStore()
    private lateinit var context: Context
    private lateinit var viewModel: ChatViewModel
    private lateinit var taskRepository: TaskRepository
    private lateinit var calendarRepository: CalendarRepository
    private lateinit var recordingGemini: RecordingGeminiClient

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("nudgy_auth_prefs", Context.MODE_PRIVATE)
            .edit().putString("active_user_id", "test-user-1").apply()
        context.getSharedPreferences("nudgy_ads", Context.MODE_PRIVATE).edit().clear().apply()
        context.getSharedPreferences("nudgy_settings", Context.MODE_PRIVATE).edit().clear().apply()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        taskRepository = TaskRepository(context, db)
        calendarRepository = CalendarRepository(context, db)
        val memoryRepository = MemoryRepository(context, db)
        val preFilter = ClientIntentPreFilter(
            taskRepository, calendarRepository, memoryRepository, context.assets
        )
        recordingGemini = RecordingGeminiClient(context)
        viewModel = ChatViewModel(
            ChatRepository(context, db),
            preFilter,
            taskRepository,
            calendarRepository,
            VoiceAssistantManager(context),
            FakeReplySoundPlayer(),
            LlmFallbackHandler(
                geminiClient = recordingGemini,
                context = context,
                configProvider = LlmConfigProvider {
                    LlmConfig(
                        centralEnabled = false,
                        freeTurnsPerDay = 5L,
                        maxRewardedTurnsPerDay = 3L,
                        modelVersion = "gemini-3.5-flash-lite"
                    )
                },
                serverCounter = LlmServerCounter { _, _, _, _ -> LlmUsageCounter.CounterResult.ALLOWED },
                connectivity = LlmConnectivity { true }
            ),
            memoryRepository,
            context,
            LlmConfigProvider {
                LlmConfig(
                    centralEnabled = false,
                    freeTurnsPerDay = 5L,
                    maxRewardedTurnsPerDay = 3L,
                    modelVersion = "gemini-3.5-flash-lite"
                )
            },
            com.nextgentool.nudgy.ads.NudgyAdsRewardedGateway(context),
            PlanDayUseCase()
        ).also { viewModelStore.put("chat", it) }
    }

    @After
    fun tearDown() {
        // PR #86 rule: cancel the ViewModel scopes before the database
        // closes, so no viewModelScope coroutine can run Room work
        // against the closed DB and poison the next test's TestScope.
        viewModelStore.clear()
        // S4-1 round 7 — drain in-flight Room IO before closing the DB.
        // clear() cancels the ViewModels' scopes, but a Room call already
        // running on a real IO thread (a ViewModel init sync, or a
        // never-ending Room Flow collection re-querying after a write)
        // does not notice the cancellation until it returns; closing the
        // DB first makes that call throw IllegalStateException, which the
        // global coroutines-test ExceptionCollector buffers and replays
        // into the next test's runTest enter() as UncaughtExceptionsBeforeTest
        // (the compose rule wraps every test method in runTest, so the
        // victim is the next compose test — BoardDragTest). 500ms is ample
        // for in-memory Room calls.
        Thread.sleep(500)
        db.close()
        context.getSharedPreferences("nudgy_ads", Context.MODE_PRIVATE).edit().clear().apply()
        context.getSharedPreferences("nudgy_settings", Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun setChatContent() {
        composeRule.setContent {
            val messages by viewModel.messages.collectAsState()
            val isThinking by viewModel.isThinking.collectAsState()
            val isListening by viewModel.isListening.collectAsState()
            val isSpeaking by viewModel.isSpeaking.collectAsState()
            val thinkingText by viewModel.thinkingText.collectAsState()
            // Sprint 3-2 — the preview card renders from the ViewModel's
            // pending draft; without these the Confirm/Discard buttons
            // would be dead in the test.
            val pendingDraft by viewModel.pendingDraft.collectAsState()
            val pendingDraftMessageId by viewModel.pendingDraftMessageId.collectAsState()
            // Sprint 3-6 — the day-plan card and the priority Apply
            // card render from the ViewModel's pending plan / order.
            val pendingPlanDrafts by viewModel.pendingPlanDrafts.collectAsState()
            val pendingPlanMessageId by viewModel.pendingPlanMessageId.collectAsState()
            val pendingPriorityMessageId by viewModel.pendingPriorityMessageId.collectAsState()
            // Sprint 3-7 — the voice-language toggle wires exactly as
            // the NavHost does: the mic starts with the toggle's code.
            val voiceLanguage by viewModel.voiceLanguage.collectAsState()
            // Sprint 5 fix round 4 — ChatViewModel.user is a StateFlow
            // now, so the screen follows a sign-in flip (same as the
            // NavHost).
            val chatUser by viewModel.user.collectAsState()
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = isListening,
                isSpeaking = isSpeaking,
                isThinking = isThinking,
                thinkingText = thinkingText,
                onSendMessage = { viewModel.sendMessage(it) },
                onStartVoice = { viewModel.startVoice(viewModel.voiceLanguage.value.code) },
                onStopVoice = { viewModel.stopVoice() },
                voiceLanguage = voiceLanguage,
                onToggleVoiceLanguage = { viewModel.toggleVoiceLanguage() },
                onBlockFocusTime = { start, end, title, messageId ->
                    viewModel.onBlockFocusTime(start, end, title, messageId)
                },
                pendingDraft = pendingDraft,
                pendingDraftMessageId = pendingDraftMessageId,
                onConfirmDraft = { viewModel.confirmDraft() },
                onDiscardDraft = { viewModel.discardDraft() },
                onDraftEdited = { viewModel.editDraft(it) },
                // Sprint 3-5 — per-item remove on the split preview card.
                onRemoveSplitSubtask = { viewModel.removeSplitSubtask(it) },
                pendingPlanDrafts = pendingPlanDrafts,
                pendingPlanMessageId = pendingPlanMessageId,
                onConfirmPlan = { viewModel.confirmPlan() },
                onDiscardPlan = { viewModel.discardPlan() },
                onRemovePlanDraft = { viewModel.removePlanDraft(it) },
                pendingPriorityMessageId = pendingPriorityMessageId,
                onApplyPriorityOrder = { viewModel.applyPriorityOrder() },
                onDismissPriorityOrder = { viewModel.dismissPriorityOrder() }
            )
        }
    }

    @Test
    fun `ChatScreen renders input and welcome message`() {
        setChatContent()
        // The input bar sits outside the LazyColumn, so it is always
        // displayed; the welcome message is the newest item at the
        // bottom of the reversed list, so it is displayed too once
        // seeded. The hero is NOT asserted here: it lives at the far
        // end of the reversed list and LazyColumn only composes
        // near-viewport items, so its presence is timing/layout
        // dependent (round 1 failed it on visibility, round 2 on
        // existence — both flakes of the same cause, not the product).
        composeRule.onNodeWithText("Tell Nudgy what to do…").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Voice input").assertExists()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Hi! What can I help you get done today?")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Hi! What can I help you get done today?").assertIsDisplayed()
    }

    @Test
    fun `sending a creation shows the preview card and confirm creates the task`() {
        setChatContent()
        // The welcome message is seeded asynchronously — wait for it
        // before typing, so the send is not racing the seed.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Hi! What can I help you get done today?")
                .fetchSemanticsNodes().isNotEmpty()
        }
        // The input is the screen's only editable field — target it by
        // its SetTextAction, not by the placeholder text (the
        // placeholder is a separate, non-editable Text node).
        composeRule.onNode(hasSetTextAction()).performTextInput("call tasnim at 5pm")
        composeRule.onNodeWithContentDescription("Send").performClick()
        // Sprint 3-2 — the reply is a preview card, and NOTHING is in
        // the DB yet: the task exists only after Confirm.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("draft_preview_card")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("draft_preview_card").assertIsDisplayed()
        runBlocking {
            assertTrue(taskRepository.getAllTasksOnce("test-user-1").isEmpty())
        }
        composeRule.onNodeWithTag("draft_confirm_button").performClick()
        // The receipt arrives with the TASK_PREVIEW card. "View Task"
        // exists ONLY on the post-save receipt — the preview card has
        // Save / Edit / Discard instead, so this waitUntil only
        // passes when Save actually saved. (The receipt text
        // "remind you about" cannot be used: the preview question
        // contains the same words, so onNode would throw on
        // duplicates — the race the old test's comment warned about.)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("View Task")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("View Task").assertIsDisplayed()
        runBlocking {
            val tasks = taskRepository.getAllTasksOnce("test-user-1")
            assertEquals(1, tasks.size)
            assertTrue(tasks.single().title.contains("tasnim", ignoreCase = true))
        }
    }

    // Sprint 3-7 — the EN/বাংলা toggle chip: it renders EN by
    // default, tapping it flips the chip to বাংলা and the ViewModel
    // state follows (the mic then starts with bn-BD — the
    // startVoice-code path is pinned in ChatViewModelTest with the
    // fake recognizer; the real SpeechRecognizer cannot run here).
    @Test
    fun `voice toggle chip flips EN to Bengali`() {
        setChatContent()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Hi! What can I help you get done today?")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("EN").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Voice language: EN. Tap to switch language.").performClick()
        composeRule.onNodeWithText("বাংলা").assertIsDisplayed()
        assertEquals(
            com.nextgentool.nudgy.ui.viewmodel.ChatVoiceLanguage.BENGALI,
            viewModel.voiceLanguage.value
        )
        composeRule.onNodeWithContentDescription("Voice language: বাংলা. Tap to switch language.").performClick()
        composeRule.onNodeWithText("EN").assertIsDisplayed()
        assertEquals(
            com.nextgentool.nudgy.ui.viewmodel.ChatVoiceLanguage.ENGLISH,
            viewModel.voiceLanguage.value
        )
    }

    // Sprint 3-7 — Bengali typed command end to end: type → send →
    // Bengali preview card → Confirm → the task is in the DB.
    @Test
    fun `bengali typed command shows the preview card and confirm creates the task`() {
        setChatContent()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Hi! What can I help you get done today?")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasSetTextAction()).performTextInput("কাল সকাল ৯টায় বাজার করতে হবে")
        composeRule.onNodeWithContentDescription("Send").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("draft_preview_card")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("draft_preview_card").assertIsDisplayed()
        runBlocking {
            assertTrue(taskRepository.getAllTasksOnce("test-user-1").isEmpty())
        }
        composeRule.onNodeWithTag("draft_confirm_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("View Task")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("View Task").assertIsDisplayed()
        runBlocking {
            val tasks = taskRepository.getAllTasksOnce("test-user-1")
            assertEquals(1, tasks.size)
            assertTrue(tasks.single().title.contains("বাজার"))
        }
    }

    @Test
    fun `discarding the preview card creates nothing`() {
        setChatContent()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Hi! What can I help you get done today?")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasSetTextAction()).performTextInput("call tasnim at 5pm")
        composeRule.onNodeWithContentDescription("Send").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("draft_preview_card")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("draft_discard_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("discarded", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        runBlocking {
            assertTrue(taskRepository.getAllTasksOnce("test-user-1").isEmpty())
        }
    }

    // Sprint 3-3 — the LLM-fallback path end to end: an Unhandled
    // message with no BYOK key and the gate closed shows the local
    // fallback answer (no LLM call, no turn spent).
    @Test
    fun `unhandled message shows the local fallback answer`() {
        setChatContent()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Hi! What can I help you get done today?")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasSetTextAction()).performTextInput("what is the meaning of life?")
        composeRule.onNodeWithContentDescription("Send").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("didn't quite catch", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("didn't quite catch", substring = true).assertIsDisplayed()
    }

    // Sprint 3-3 — with a BYOK key, the same Unhandled message gets a
    // structured reply: the preview card renders, and Save creates
    // the validated task (the full draft → preview → confirm flow,
    // rendered on the real screen).
    @Test
    fun `BYOK structured reply shows the preview card and confirm creates the task`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("nudgy_settings", Context.MODE_PRIVATE)
            .edit().putString("custom_gemini_api_key", "test-byok-key").apply()
        recordingGemini.restResponse =
            """{"action": "create_tasks", "tasks": [{"title": "Buy milk", "due": "2026-11-22T09:00:00", "priority": "HIGH"}], "events": [], "subtasks": [], "reply": "Got it, I'll add it."}"""
        setChatContent()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Hi! What can I help you get done today?")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasSetTextAction()).performTextInput("what is the meaning of life?")
        composeRule.onNodeWithContentDescription("Send").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("draft_preview_card")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("draft_preview_card").assertIsDisplayed()
        runBlocking {
            assertTrue(taskRepository.getAllTasksOnce("test-user-1").isEmpty())
        }
        composeRule.onNodeWithTag("draft_confirm_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("View Task")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("View Task").assertIsDisplayed()
        runBlocking {
            val tasks = taskRepository.getAllTasksOnce("test-user-1")
            assertEquals(1, tasks.size)
            assertTrue(tasks.single().title.contains("milk", ignoreCase = true))
        }
    }

    @Test
    fun `restyled chat renders message bubbles and input from a plain list`() {
        // Sprint 3-1 — restyle render check: the screen renders from a
        // plain message list (no ViewModel, no seed race), with the
        // shared input bar. The hero is NOT asserted here: it sits at
        // the far end of the reversed list and LazyColumn only
        // composes near-viewport items (the S3-0 flake). Mascot
        // absence is a static check (zero NudgyMascot references in
        // ChatScreen.kt) — the mascot carries no semantics node to
        // assert on.
        val messages = listOf(
            ChatMessage(id = "u1", senderIsUser = true, text = "Water the plants at 6pm"),
            ChatMessage(id = "a1", senderIsUser = false, text = "Done — I will remind you about the plants.")
        )
        composeRule.setContent {
            // Sprint 5 fix round 4 — ChatViewModel.user is a StateFlow now.
            val chatUser by viewModel.user.collectAsState()
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                thinkingText = "Nudgy is thinking...",
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {},
                onBlockFocusTime = { _, _, _, _ -> }
            )
        }
        // Unique texts on purpose: "Plan my day" would also match the
        // quick-prompt pill of the same words, and onNode throws on
        // more than one match (that was the round-2 failure).
        composeRule.onNodeWithText("Water the plants at 6pm").assertExists()
        composeRule.onNodeWithText("Done — I will remind you about the plants.").assertExists()
        // Sprint 7 — WHO labels: the typed user bubble says "YOU",
        // the assistant bubble "NUDGY". Batch 6 B8: the Tip bubble
        // carries the NUDGY label too, so two nodes match.
        composeRule.onNodeWithText("YOU").assertExists()
        composeRule.onAllNodesWithText("NUDGY").assertCountEquals(2)
        composeRule.onNodeWithText("Tell Nudgy what to do…").assertExists()
        composeRule.onNodeWithContentDescription("Voice input").assertExists()
    }

    // Sprint 7 — the Chat restyle, thread half (prototype
    // scr-chat): backbar + intro + the voice WHO label + chatbar
    // + footer. Plain-list render (no ViewModel, no seed race).
    // The backbar, intro, chatbar and footer sit outside the
    // LazyColumn, so they are always displayed. The thread is
    // kept to two short messages on purpose: the fixed Sprint 7
    // header + footer shrank the LazyColumn viewport, so a third
    // message (run 45811113194) was never composed and its WHO
    // label could not be found. The typed "YOU" label is covered
    // by the restyled test above; the confirm card gets its own
    // test below.
    @Test
    fun `sprint 7 chat restyle shows backbar intro voice who label chatbar and footer`() {
        val messages = listOf(
            ChatMessage(id = "u1", senderIsUser = true, text = "Call Tasnim at 5pm", isVoice = true),
            ChatMessage(id = "a1", senderIsUser = false, text = "Here is what I would save — check it first.")
        )
        var backClicks = 0
        composeRule.setContent {
            // Sprint 5 fix round 4 — ChatViewModel.user is a StateFlow now.
            val chatUser by viewModel.user.collectAsState()
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                thinkingText = "Nudgy is thinking...",
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {},
                onBlockFocusTime = { _, _, _, _ -> },
                onNavigateBack = { backClicks++ }
            )
        }
        // Backbar (fixed header) + its Back action.
        composeRule.onNodeWithTag("chat_backbar").assertIsDisplayed()
        composeRule.onNodeWithText("Chat").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backClicks)
        // Intro (prototype-verbatim, fixed header).
        composeRule.onNodeWithText("Say or type what you need — in English or বাংলা. Chat works offline on this device; AI help is used only for hard requests, and nothing is saved until you confirm it.").assertIsDisplayed()
        // WHO labels: the voice message says "YOU · VOICE", the
        // assistant one "NUDGY" (Batch 6 B8: the Tip bubble's label
        // is the second NUDGY node).
        composeRule.onNodeWithText("YOU · VOICE").assertExists()
        composeRule.onAllNodesWithText("NUDGY").assertCountEquals(2)
        // Chatbar (fixed footer): the prototype placeholder, the mic
        // and the send button.
        composeRule.onNodeWithText("Tell Nudgy what to do…").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Voice input").assertExists()
        composeRule.onNodeWithContentDescription("Send").assertExists()
        // Footer note (prototype-verbatim).
        composeRule.onNodeWithText("The assistant never saves directly — every task appears as a confirmation card first.").assertIsDisplayed()
    }

    // Sprint 7 — the Chat restyle, confirm-card half (prototype
    // scr-chat): the draft card's Save/Edit/Discard row with the
    // existing testTags kept. One assistant message only, so the
    // test stays focused on the card.
    @Test
    fun `sprint 7 chat restyle confirm card shows save edit discard row`() {
        val now = System.currentTimeMillis()
        val draft = ChatDraft(
            kind = DraftKind.TASK,
            title = "Call Tasnim",
            startEpochMillis = now + 5 * 60 * 60 * 1000L
        )
        val messages = listOf(
            ChatMessage(
                id = "draft-msg-1",
                senderIsUser = false,
                text = "Here is what I would save — check it first.",
                actionType = ChatActionType.DRAFT_PREVIEW
            )
        )
        var confirmClicks = 0
        composeRule.setContent {
            // Sprint 5 fix round 4 — ChatViewModel.user is a StateFlow now.
            val chatUser by viewModel.user.collectAsState()
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                thinkingText = "Nudgy is thinking...",
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {},
                onBlockFocusTime = { _, _, _, _ -> },
                pendingDraft = draft,
                pendingDraftMessageId = "draft-msg-1",
                onConfirmDraft = { confirmClicks++ },
                onDiscardDraft = {}
            )
        }
        composeRule.onNodeWithTag("draft_preview_card").assertExists()
        composeRule.onNodeWithTag("draft_confirm_button").assertExists()
        composeRule.onNodeWithTag("draft_edit_button").assertExists()
        composeRule.onNodeWithTag("draft_discard_button").assertExists()
        composeRule.onNodeWithText("Save").assertExists()
        composeRule.onNodeWithText("Edit").assertExists()
        composeRule.onNodeWithText("Discard").assertExists()
        // Design fix 17 (H2) — the TASK meta follows the prototype
        // (relative-day prefix, middle dots, no "Due:" prefix; this
        // draft carries no reminder, so no reminder segment).
        composeRule.onNodeWithText(expectedTaskMeta(draft.startEpochMillis, "Medium", null)).assertExists()
        composeRule.onNodeWithText("Due:", substring = true).assertDoesNotExist()
        composeRule.onNodeWithTag("draft_confirm_button").performClick()
        assertEquals(1, confirmClicks)
    }

    // Sprint 3-4 — the brain-dump combined preview card renders from
    // a plain list (no recognizer: Robolectric cannot drive one):
    // three drafts in ONE card, Confirm-all + Discard, and per-item
    // remove. Removing a row drops it; Confirm-all fires once.
    @Test
    fun `brain dump combined card lists drafts and remove drops one`() {
        val now = System.currentTimeMillis()
        val drafts = listOf(
            ChatDraft(kind = DraftKind.TASK, title = "Buy milk", startEpochMillis = now + 2 * 60 * 60 * 1000L),
            ChatDraft(kind = DraftKind.TASK, title = "Call Tasnim", startEpochMillis = now + 5 * 60 * 60 * 1000L),
            ChatDraft(kind = DraftKind.SCHEDULE, title = "Doctor appointment", startEpochMillis = now + 24 * 60 * 60 * 1000L, endEpochMillis = now + 24 * 60 * 60 * 1000L + 45 * 60 * 1000L)
        )
        val messages = listOf(
            ChatMessage(id = "u1", senderIsUser = true, text = "buy milk. call tasnim at 5pm. doctor appointment tomorrow at 6am"),
            ChatMessage(id = "dump-msg-1", senderIsUser = false, text = "Here's what I heard — 3 tasks:", actionType = ChatActionType.DRAFT_PREVIEW)
        )
        var confirmClicks = 0
        var discardClicks = 0
        composeRule.setContent {
            var remaining by remember { mutableStateOf(drafts) }
            // Sprint 5 fix round 4 — ChatViewModel.user is a StateFlow now.
            val chatUser by viewModel.user.collectAsState()
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                thinkingText = "Nudgy is thinking...",
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {},
                onBlockFocusTime = { _, _, _, _ -> },
                pendingBrainDumpDrafts = remaining,
                pendingBrainDumpMessageId = "dump-msg-1",
                onConfirmBrainDump = { confirmClicks++ },
                onDiscardBrainDump = { discardClicks++ },
                onRemoveBrainDumpDraft = { index ->
                    remaining = remaining.toMutableList().also { it.removeAt(index) }
                }
            )
        }
        // Sprint 7 — assertExists, not assertIsDisplayed, for the
        // whole card block: the fixed Sprint 7 header (backbar +
        // intro) and footer shrank the LazyColumn viewport, so the
        // card sits below the fold on the test window (on a phone
        // the list pins to the bottom and the card is visible).
        // The test's real assertions are the row removal and the
        // confirm/discard counts below.
        composeRule.onNodeWithTag("brain_dump_preview_card").assertExists()
        composeRule.onNodeWithText("Brain dump — 3 tasks").assertExists()
        composeRule.onNodeWithText("Buy milk").assertExists()
        composeRule.onNodeWithText("Call Tasnim").assertExists()
        composeRule.onNodeWithText("Doctor appointment").assertExists()
        composeRule.onNodeWithTag("brain_dump_confirm_button").assertExists()
        composeRule.onNodeWithTag("brain_dump_discard_button").assertExists()
        // Removing the middle row drops it and renumbers the card.
        // Design fix 17 (H3) — performSemanticsAction, NOT
        // performClick, for this button: the Tip bubble made the
        // thread taller, so the card sits above the fold in
        // Robolectric's small viewport, and performClick is
        // coordinate-based — its click lands outside the viewport
        // and silently does nothing (run 1200 proved it: the row
        // survived a 10s waitUntil after a performClick). The
        // semantics OnClick action invokes the button's clickable
        // directly, no coordinates involved — the PrivacyPolicy
        // web-link test's proven pattern for exactly this case
        // (PR run 45622471005). performScrollTo is NOT the fix:
        // it hangs the test worker on this harness.
        composeRule.onNodeWithTag("brain_dump_remove_1")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithText("Call Tasnim").assertDoesNotExist()
        composeRule.onNodeWithText("Brain dump — 2 tasks").assertExists()
        composeRule.onNodeWithText("Buy milk").assertExists()
        composeRule.onNodeWithText("Doctor appointment").assertExists()
        composeRule.onNodeWithTag("brain_dump_confirm_button").performClick()
        assertEquals(1, confirmClicks)
        assertEquals(0, discardClicks)
    }

    // Sprint 3-4 — the rewarded entry: a capped cap state renders the
    // "+1 answer" offer, and tapping it calls the watch callback (the
    // ad itself never plays in Robolectric — the gateway is the seam).
    @Test
    fun `capped cap state shows the rewarded offer and watch fires`() {
        val messages = listOf(
            ChatMessage(id = "a1", senderIsUser = false, text = "You've used your 5 free AI answers for today.")
        )
        var watchClicks = 0
        var retryClicks = 0
        composeRule.setContent {
            // Sprint 5 fix round 4 — ChatViewModel.user is a StateFlow now.
            val chatUser by viewModel.user.collectAsState()
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                thinkingText = "Nudgy is thinking...",
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {},
                onBlockFocusTime = { _, _, _, _ -> },
                chatCapState = ChatCapState(
                    freeTurnsUsed = 5,
                    freeTurnsPerDay = 5L,
                    bonusTurns = 0,
                    rewardedTurnsGrantedToday = 0,
                    maxRewardedTurnsPerDay = 3L
                ),
                adsEnabled = true,
                rewardedAdReady = true,
                onWatchRewardedAd = { watchClicks++ },
                onRetryRewardedAd = { retryClicks++ }
            )
        }
        composeRule.onNodeWithText("Watch ad for +1 answer").assertIsDisplayed()
        composeRule.onNodeWithTag("rewarded_watch_button").performClick()
        assertEquals(1, watchClicks)
        assertEquals(0, retryClicks)
    }

    // ---- Sprint 3-5 — subtask split (feature 20) ----

    private val splitJson =
        """{"action": "split_task", "subtasks": [{"title": "Buy flour"}, {"title": "Mix the dough"}, {"title": "Bake for 30 minutes"}], "tasks": [], "events": [], "reply": "Here is how I'd break it down."}"""

    private fun seedParentTask(title: String) = runBlocking {
        taskRepository.createTask(
            userId = "test-user-1",
            title = title,
            dueEpochMillis = System.currentTimeMillis() + 86_400_000L
        )
    }

    @Test
    fun `split flow renders the subtask preview card and confirm creates the subtasks`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("nudgy_settings", Context.MODE_PRIVATE)
            .edit().putString("custom_gemini_api_key", "test-byok-key").apply()
        recordingGemini.restResponse = splitJson
        val parent = seedParentTask("Plan Diwali party")
        setChatContent()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Hi! What can I help you get done today?")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasSetTextAction()).performTextInput("break down Plan Diwali party")
        composeRule.onNodeWithContentDescription("Send").performClick()
        // The split preview card lists the subtasks (no Edit button:
        // a split has no time to edit and no title to change here).
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("draft_preview_card")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("draft_preview_card").assertIsDisplayed()
        // Design fix 17 (H3) — assertExists, not assertIsDisplayed,
        // for the subtask rows: the Tip bubble made the thread ~100dp
        // taller, so the card's top rows sit above the fold in
        // Robolectric's small viewport (on a phone the list pins to
        // the bottom and the rows are visible). Existence is what
        // this test proves; display is the Phase 3 device test's job.
        composeRule.onNodeWithText("Buy flour").assertExists()
        composeRule.onNodeWithText("Mix the dough").assertExists()
        composeRule.onNodeWithText("Bake for 30 minutes").assertExists()
        composeRule.onNodeWithTag("draft_edit_button").assertDoesNotExist()
        runBlocking {
            assertTrue(taskRepository.observeSubtasks(parent.id).first().isEmpty())
        }
        composeRule.onNodeWithTag("draft_confirm_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("draft_preview_card")
                .fetchSemanticsNodes().isEmpty()
        }
        // The receipt arrives only after Save actually saved: its
        // "into 3 subtasks:" (with the colon) appears nowhere on the
        // preview card — the preview text is the model's own reply, and
        // the card lists bare titles. This is the S3-2 pattern (wait
        // for a receipt-only UI marker, then read the DB): polling the
        // DB directly from waitUntil never observed the write land.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("into 3 subtasks:", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        runBlocking {
            val subtasks = taskRepository.observeSubtasks(parent.id).first()
            assertEquals(3, subtasks.size)
            assertEquals(
                listOf("Buy flour", "Mix the dough", "Bake for 30 minutes"),
                subtasks.map { it.title }
            )
            assertEquals(0 to 3, taskRepository.subtaskProgress(parent.id))
        }
    }

    @Test
    fun `split with no LLM available shows the manual path message`() {
        // No BYOK key, central gate closed (the default): the split
        // names the manual path instead of a generic fallback.
        val parent = seedParentTask("Plan Diwali party")
        setChatContent()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Hi! What can I help you get done today?")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasSetTextAction()).performTextInput("break down Plan Diwali party")
        composeRule.onNodeWithContentDescription("Send").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("detail sheet", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("detail sheet", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("draft_preview_card").assertDoesNotExist()
        runBlocking {
            assertTrue(taskRepository.observeSubtasks(parent.id).first().isEmpty())
        }
    }

    // ---- Sprint 3-6 — auto-schedule (feature 21) + priority (feature 22) ----

    private fun at(dayOffset: Int, hour: Int): Long =
        java.util.Calendar.getInstance().apply {
            add(java.util.Calendar.DAY_OF_MONTH, dayOffset)
            set(java.util.Calendar.HOUR_OF_DAY, hour)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun seedDayTask(title: String, dueEpochMillis: Long) = runBlocking {
        taskRepository.createTask(
            userId = "test-user-1",
            title = title,
            dueEpochMillis = dueEpochMillis
        )
    }

    private fun waitForWelcome() {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Hi! What can I help you get done today?")
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun sendChat(text: String) {
        composeRule.onNode(hasSetTextAction()).performTextInput(text)
        composeRule.onNodeWithContentDescription("Send").performClick()
    }

    @Test
    fun `auto-schedule flow renders the day-plan card and confirm creates focus blocks`() {
        // Needs a future window today for TWO 45-minute blocks: the
        // slots start from now (not from the due times), so two
        // blocks fit only while roundUp(now+10min) + 105min is before
        // midnight — that fails from ~21:50, when the second block
        // runs past midnight and is dropped. < 21 is the tight guard
        // that holds the window: now < 21:00 puts the first slot at
        // most at 21:30 and the second block ends by 23:45.
        org.junit.Assume.assumeTrue(
            java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) < 21
        )
        // Relative seeds (not fixed 09:00/15:00 hours): both tasks
        // are always upcoming and never overdue, in a fixed order.
        // The guard above keeps them inside today too: now+3h is
        // still today while HOUR < 21 (20:59+3h = 23:59).
        val now = System.currentTimeMillis()
        seedDayTask("Morning report", now + 3_600_000)
        seedDayTask("Afternoon review", now + 10_800_000)
        setChatContent()
        waitForWelcome()
        sendChat("plan my day")
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("day_plan_preview_card")
                .fetchSemanticsNodes().isNotEmpty()
        }
        // Sprint 7 — assertExists, not assertIsDisplayed: the fixed
        // Sprint 7 header (backbar + intro) and footer shrank the
        // LazyColumn viewport, so the card sits below the fold on
        // the test window (the waitUntil above already proves it
        // renders; on a phone the list pins to the bottom and the
        // card is visible). Same for the rows inside it below.
        composeRule.onNodeWithTag("day_plan_preview_card").assertExists()
        composeRule.onNodeWithText("Morning report").assertExists()
        composeRule.onNodeWithText("Afternoon review").assertExists()
        runBlocking {
            assertTrue(
                calendarRepository.observeEventsForDay("test-user-1", System.currentTimeMillis())
                    .first().isEmpty()
            )
        }
        composeRule.onNodeWithTag("day_plan_confirm_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("day_plan_preview_card")
                .fetchSemanticsNodes().isEmpty()
        }
        // The receipt arrives only after Save actually saved.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("scheduled 2 focus blocks", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        runBlocking {
            val events = calendarRepository.observeEventsForDay("test-user-1", System.currentTimeMillis())
                .first().filter { it.eventType == "FOCUS_TIME" }
            assertEquals(2, events.size)
            assertEquals(setOf("Morning report", "Afternoon review"), events.map { it.title }.toSet())
        }
    }

    @Test
    fun `priority flow renders the Apply card and Apply stamps My Day order`() {
        val overdue = seedDayTask("Overdue report", at(-1, 18))
        val morning = seedDayTask("Morning email", at(0, 9))
        val urgent = seedDayTask("Urgent fix", at(0, 15))
        setChatContent()
        waitForWelcome()
        sendChat("what should I do first?")
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("priority_apply_card")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("priority_apply_card").assertIsDisplayed()
        // Design fix 17 (H3) — assertExists, not assertIsDisplayed,
        // for the titles: the Tip bubble made the thread ~100dp
        // taller, so the reply message sits above the fold in
        // Robolectric's small viewport (the card below it is still
        // displayed — see the assertion above). Same rationale as
        // the brain-dump card's assertExists in this file.
        // The titles live inside the numbered reply's single message
        // text node, so the match must be a substring — an exact
        // match can never find them.
        composeRule.onNodeWithText("Overdue report", substring = true).assertExists()
        composeRule.onNodeWithText("Morning email", substring = true).assertExists()
        composeRule.onNodeWithText("Urgent fix", substring = true).assertExists()
        composeRule.onNodeWithTag("priority_apply_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("priority_apply_card")
                .fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("your My Day now follows this order", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        runBlocking {
            val stamped = taskRepository.getAllTasksOnce("test-user-1")
                .filter { it.id in listOf(overdue.id, morning.id, urgent.id) }
                .sortedBy { it.plannedStartEpochMillis }
            assertTrue(stamped.all { it.plannedDate != null && it.plannedStartEpochMillis != null })
            assertEquals(listOf(overdue.id, morning.id, urgent.id), stamped.map { it.id })
        }
    }

    // ------------------------------------------------------- Design fix 17 (H2/H3)

    // The expected TASK draft meta, built from the prototype's rule
    // with plain SimpleDateFormat/Calendar (not the production
    // helpers, so the test checks the composition, not itself):
    // "{Today, |Tomorrow, }EEE, MMM d · h:mm a · Priority: {High|
    // Medium} [· Reminder {lead} before | · Reminder at due time]".
    private fun expectedTaskMeta(startMillis: Long, priority: String, reminderMillis: Long?): String {
        val dayFmt = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
        val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        val now = Calendar.getInstance()
        val day = Calendar.getInstance().apply { timeInMillis = startMillis }
        val sameDay = now.get(Calendar.YEAR) == day.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == day.get(Calendar.DAY_OF_YEAR)
        val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
        val isTomorrow = tomorrow.get(Calendar.YEAR) == day.get(Calendar.YEAR) &&
            tomorrow.get(Calendar.DAY_OF_YEAR) == day.get(Calendar.DAY_OF_YEAR)
        val prefix = when {
            sameDay -> "Today, "
            isTomorrow -> "Tomorrow, "
            else -> ""
        }
        val meta = StringBuilder("$prefix${dayFmt.format(startMillis)} · ${timeFmt.format(startMillis)} · Priority: $priority")
        if (reminderMillis != null) {
            val leadMinutes = ((startMillis - reminderMillis) / 60_000L).toInt()
            meta.append(
                if (leadMinutes == 0) " · Reminder at due time"
                else if (leadMinutes % 60 == 0) " · Reminder ${leadMinutes / 60}h before"
                else " · Reminder ${leadMinutes}m before"
            )
        }
        return meta.toString()
    }

    private fun millisAt(dayOffset: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, dayOffset)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    // Plain-list draft-card render (same pattern as the confirm-card
    // test above): one DRAFT_PREVIEW message, the pending draft
    // attached to it — no ViewModel send, no seed race.
    private fun renderDraftCard(draft: ChatDraft) {
        val messages = listOf(
            ChatMessage(
                id = "draft-msg-1",
                senderIsUser = false,
                text = "Here is what I would save — check it first.",
                actionType = ChatActionType.DRAFT_PREVIEW
            )
        )
        composeRule.setContent {
            val chatUser by viewModel.user.collectAsState()
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                thinkingText = "Nudgy is thinking...",
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {},
                onBlockFocusTime = { _, _, _, _ -> },
                pendingDraft = draft,
                pendingDraftMessageId = "draft-msg-1",
                onConfirmDraft = {},
                onDiscardDraft = {}
            )
        }
    }

    // Design fix 17 (H2) — TASK draft meta follows the prototype:
    // "Tomorrow, Tue, Nov 17 · 5:00 PM · Priority: High · Reminder
    // 2h before" — no "Due:" prefix, middle-dot separators, the
    // relative-day prefix, and the reminder lead.
    @Test
    fun `task draft meta shows tomorrow prefix and reminder lead`() {
        val start = millisAt(1, 17)
        val draft = ChatDraft(
            kind = DraftKind.TASK,
            title = "Call Tasnim",
            startEpochMillis = start,
            priority = Priority.HIGH,
            reminderEpochMillis = start - 2 * 60 * 60 * 1000L
        )
        renderDraftCard(draft)
        composeRule.onNodeWithTag("draft_preview_card").assertExists()
        composeRule.onNodeWithText(expectedTaskMeta(start, "High", draft.reminderEpochMillis)).assertExists()
        composeRule.onNodeWithText("Due:", substring = true).assertDoesNotExist()
    }

    // Design fix 17 (H2) — a reminder at the due time says so
    // instead of showing a zero lead.
    @Test
    fun `task draft meta shows reminder at due time when reminderAtDue`() {
        val start = millisAt(1, 17)
        val draft = ChatDraft(
            kind = DraftKind.TASK,
            title = "Call Tasnim",
            startEpochMillis = start,
            priority = Priority.HIGH,
            reminderAtDue = true,
            reminderEpochMillis = start
        )
        renderDraftCard(draft)
        composeRule.onNodeWithText(expectedTaskMeta(start, "High", start)).assertExists()
    }

    // Design fix 17 (H2) — a draft due today carries the "Today, "
    // prefix.
    @Test
    fun `task draft meta shows today prefix for a draft due today`() {
        val start = millisAt(0, 20)
        val draft = ChatDraft(
            kind = DraftKind.TASK,
            title = "Call Tasnim",
            startEpochMillis = start,
            reminderEpochMillis = start - 2 * 60 * 60 * 1000L
        )
        renderDraftCard(draft)
        composeRule.onNodeWithText(expectedTaskMeta(start, "Medium", draft.reminderEpochMillis)).assertExists()
    }

    // Design fix 17 (H2) — a draft due on any other day carries no
    // relative prefix, just the date.
    @Test
    fun `task draft meta has no relative prefix for other days`() {
        val start = millisAt(3, 10)
        val draft = ChatDraft(
            kind = DraftKind.TASK,
            title = "Buy groceries",
            startEpochMillis = start,
            reminderEpochMillis = start - 2 * 60 * 60 * 1000L
        )
        renderDraftCard(draft)
        composeRule.onNodeWithText(expectedTaskMeta(start, "Medium", draft.reminderEpochMillis)).assertExists()
    }

    // Design fix 17 (H3) — the prototype's closing Tip bubble sits at
    // the bottom of the thread; the 6 quick-prompt pills stay (the
    // Tip adds, it does not replace them). Plain-list render with no
    // messages, so the whole short thread (spacer + tip + hero) is
    // composed — with messages the hero sits below the fold.
    // Chat fix (2026-12-03) — the Tip is a one-time hint: it shows
    // on the first open, never again once seen, and never while a
    // confirmation card is pending (the card must stay the last
    // thing the user sees).
    @Test
    fun `tip bubble shows at the bottom and quick prompt pills stay`() {
        composeRule.setContent {
            val chatUser by viewModel.user.collectAsState()
            ChatScreen(
                user = chatUser,
                messages = emptyList(),
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                thinkingText = "Nudgy is thinking...",
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {},
                onBlockFocusTime = { _, _, _, _ -> },
                onNavigateBack = {}
            )
        }
        composeRule.onNodeWithTag("chat_tip_bubble").assertExists()
        composeRule.onNodeWithText("Tip: hold the mic and speak Bengali — \"কাল সকালে বাজার করতে হবে\" works too. Simple requests are handled on-device, offline.").assertExists()
        composeRule.onNodeWithText("Plan my day").assertExists()
        composeRule.onNodeWithText("Show today's tasks").assertExists()
        composeRule.onNodeWithText("Find free time").assertExists()
        composeRule.onNodeWithText("Block 45m focus").assertExists()
        composeRule.onNodeWithText("What do you remember?").assertExists()
        composeRule.onNodeWithText("আজকের সব কাজ দেখাও").assertExists()
    }

    @Test
    fun `tip bubble hides once seen`() {
        composeRule.setContent {
            val chatUser by viewModel.user.collectAsState()
            ChatScreen(
                user = chatUser,
                messages = emptyList(),
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                thinkingText = "Nudgy is thinking...",
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {},
                onBlockFocusTime = { _, _, _, _ -> },
                onNavigateBack = {},
                hasSeenChatTip = true
            )
        }
        composeRule.onNodeWithTag("chat_tip_bubble").assertDoesNotExist()
        // The quick-prompt pills stay — the Tip's absence removes
        // nothing else.
        composeRule.onNodeWithText("Plan my day").assertExists()
    }

    @Test
    fun `tip bubble hides while a draft card is pending`() {
        val draft = ChatDraft(
            kind = DraftKind.TASK,
            title = "Call Tasnim",
            startEpochMillis = millisAt(0, 17),
            priority = Priority.HIGH,
            reminderEpochMillis = millisAt(0, 17)
        )
        renderDraftCard(draft)
        composeRule.onNodeWithTag("draft_preview_card").assertExists()
        composeRule.onNodeWithTag("chat_tip_bubble").assertDoesNotExist()
    }

    // Chat fix (2026-12-03) — per-item Edit on the combined preview
    // card: the row's Edit opens the draft-edit dialog; Save routes
    // the edited title back with the row index, and only that row
    // changes. The typed-split card reads "Split", not "Brain dump".
    @Test
    fun `combined card per item edit updates only that row`() {
        val now = System.currentTimeMillis()
        val drafts = listOf(
            ChatDraft(kind = DraftKind.TASK, title = "Call Tasnim", startEpochMillis = now + 2 * 60 * 60 * 1000L),
            ChatDraft(kind = DraftKind.TASK, title = "Call Mom", startEpochMillis = now + 2 * 60 * 60 * 1000L),
            ChatDraft(kind = DraftKind.TASK, title = "Call Rahul", startEpochMillis = now + 2 * 60 * 60 * 1000L)
        )
        val messages = listOf(
            ChatMessage(id = "u1", senderIsUser = true, text = "Call Tasnim, Call Mom, Call Rahul"),
            ChatMessage(id = "split-msg-1", senderIsUser = false, text = "I split that into 3 tasks:", actionType = ChatActionType.DRAFT_PREVIEW)
        )
        composeRule.setContent {
            var remaining by remember { mutableStateOf(drafts) }
            val chatUser by viewModel.user.collectAsState()
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                thinkingText = "Nudgy is thinking...",
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {},
                onBlockFocusTime = { _, _, _, _ -> },
                pendingBrainDumpDrafts = remaining,
                pendingBrainDumpMessageId = "split-msg-1",
                onConfirmBrainDump = {},
                onDiscardBrainDump = {},
                onRemoveBrainDumpDraft = { index ->
                    remaining = remaining.toMutableList().also { it.removeAt(index) }
                },
                onBrainDumpDraftEdited = { index, updated ->
                    remaining = remaining.toMutableList().also { it[index] = updated }
                },
                brainDumpCardIsTypedSplit = true
            )
        }
        composeRule.onNodeWithTag("brain_dump_preview_card").assertExists()
        composeRule.onNodeWithText("Split — 3 tasks").assertExists()
        composeRule.onNodeWithTag("brain_dump_edit_1").assertExists()
        // The card sits below the fold in Robolectric's small
        // viewport: semantics action, not performClick (same reason
        // as the remove test above).
        composeRule.onNodeWithTag("brain_dump_edit_1")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithTag("draft_edit_title").assertExists()
        composeRule.onNodeWithTag("draft_edit_title").performTextClearance()
        composeRule.onNodeWithTag("draft_edit_title").performTextInput("Call Mom about the launch")
        composeRule.onNodeWithText("Save").performClick()
        composeRule.onNodeWithText("Call Mom about the launch").assertExists()
        composeRule.onNodeWithText("Call Tasnim").assertExists()
        composeRule.onNodeWithText("Call Rahul").assertExists()
        composeRule.onNodeWithText("Split — 3 tasks").assertExists()
    }

    // Chat UX PR-2 (U3) — a welcome row seeded before the change
    // still carries quickSuggestions in Room; its row must not
    // render (hero prompts are the one row). A later message's
    // contextual suggestions still render.
    @Test
    fun `welcome suggestion row hidden, later suggestions stay`() {
        val messages = listOf(
            ChatMessage(
                id = "welcome_msg_test-user-1",
                senderIsUser = false,
                text = "Hi! What can I help you get done today?",
                quickSuggestions = listOf("WelcomeOnlySuggestion")
            ),
            ChatMessage(
                id = "a2",
                senderIsUser = false,
                text = "Done.",
                quickSuggestions = listOf("LaterSuggestion")
            )
        )
        composeRule.setContent {
            val chatUser by viewModel.user.collectAsState()
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {}
            )
        }
        composeRule.onNodeWithText("WelcomeOnlySuggestion")
            .assertDoesNotExist()
        composeRule.onNodeWithText("LaterSuggestion").assertExists()
    }

    // Batch 3 PR-3 — engine card: turn-item rows, pill and Undo render on
    // the attached message; server cap indicator shows remaining.
    @Test
    fun `engine pill undo card and server cap render`() {
        val messages = listOf(
            ChatMessage(id = "a1", senderIsUser = false, text = "Done.")
        )
        var pillTaps = 0
        var undoTaps = 0
        composeRule.setContent {
            val chatUser by viewModel.user.collectAsState()
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {},
                chatTurnState = ChatTurnState.AwaitingPill(
                    messageId = "a1",
                    options = listOf(
                        PillOption(
                            ChatPill("keep", "Keep as task"),
                            PillContext.KeepAsTask("x")
                        )
                    ),
                    turnItems = listOf(
                        TurnItem(
                            TurnItemKind.TASK, "t1", "Call mom", null
                        )
                    ),
                    undo = UndoAction(createdTaskIds = listOf("t1"))
                ),
                serverCapState = ProxyCap(1, 5, 0, 4, true),
                chatEngineV2 = true,
                onChatPillTap = { _, _ -> pillTaps++ },
                onChatUndoTap = { undoTaps++ }
            )
        }
        composeRule.onNodeWithTag("chat_engine_card").assertExists()
        composeRule.onNodeWithText("Call mom").assertExists()
        composeRule.onNodeWithText("Keep as task").performClick()
        assertEquals(1, pillTaps)
        composeRule.onNodeWithTag("chat_engine_undo_button").performClick()
        assertEquals(1, undoTaps)
        composeRule.onNodeWithTag("chat_engine_cap_remaining").assertExists()
        // Engine v2 copy: immediate save + Undo, never the legacy
        // confirmation-card wording.
        val context = androidx.test.core.app.ApplicationProvider
            .getApplicationContext<android.content.Context>()
        composeRule.onNodeWithText(
            context.getString(com.nextgentool.nudgy.R.string.chat_intro_v2)
        ).assertExists()
        composeRule.onNodeWithText(
            context.getString(com.nextgentool.nudgy.R.string.chat_footer_note_v2)
        ).assertExists()
        composeRule.onNodeWithText(
            context.getString(com.nextgentool.nudgy.R.string.chat_footer_note)
        ).assertDoesNotExist()
    }

    // Chat UX PR-3 (U6/U7) — past turns re-open their stored rows:
    // three-dot beside the bubble and long-press on it toggle the
    // row list under that message, one open at a time, rows only.
    // (Two messages only: with a live card too, the oldest bubble
    // falls out of the Robolectric viewport and never composes —
    // the live-turn exclusion is the next test.)
    @Test
    fun `past turn history toggles one at a time`() {
        val messages = listOf(
            ChatMessage(
                id = "a1", senderIsUser = false, text = "First done.",
                turnItems = listOf(
                    TurnItem(TurnItemKind.TASK, "t1", "Call mom", null)
                )
            ),
            ChatMessage(
                id = "a2", senderIsUser = false, text = "Second done.",
                turnItems = listOf(
                    TurnItem(TurnItemKind.TASK, "t2", "Buy milk", null)
                )
            )
        )
        var rowTaps = listOf<String?>()
        composeRule.setContent {
            val chatUser by viewModel.user.collectAsState()
            // The ViewModel's one-open session state, hoisted here.
            var expanded by remember { mutableStateOf<String?>(null) }
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {},
                hasSeenChatTip = true,
                chatEngineV2 = true,
                onTurnItemClick = { rowTaps = rowTaps + it.id },
                expandedHistoryMessageId = expanded,
                onToggleHistoryMessage = { id ->
                    expanded = if (expanded == id) null else id
                }
            )
        }
        // Past rows hidden until toggled; no pill/Undo anywhere.
        composeRule.onNodeWithTag("chat_history_toggle_a1").assertExists()
        composeRule.onNodeWithTag("chat_history_toggle_a2").assertExists()
        composeRule.onNodeWithTag("chat_history_card")
            .assertDoesNotExist()
        composeRule.onNodeWithText("Call mom").assertDoesNotExist()
        composeRule.onNodeWithTag("chat_engine_undo_button")
            .assertDoesNotExist()

        // Three-dot opens a1's rows.
        composeRule.onNodeWithTag("chat_history_toggle_a1")
            .performClick()
        composeRule.onNodeWithTag("chat_history_card").assertExists()
        composeRule.onNodeWithText("Call mom").assertExists()

        // Opening a2 closes a1 (one at a time, U6).
        composeRule.onNodeWithTag("chat_history_toggle_a2")
            .performClick()
        composeRule.onNodeWithText("Buy milk").assertExists()
        composeRule.onNodeWithText("Call mom").assertDoesNotExist()
        composeRule.onAllNodesWithTag("chat_history_card")
            .assertCountEquals(1)

        // Long-press on the open bubble closes it; long-press on
        // a1 re-opens a1.
        composeRule.onNodeWithTag("chat_history_bubble_a2")
            .performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.onNodeWithTag("chat_history_card")
            .assertDoesNotExist()
        composeRule.onNodeWithTag("chat_history_bubble_a1")
            .performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.onNodeWithText("Call mom").assertExists()

        // A history row tap opens the task (edit/delete live
        // there), through the same callback as a live row.
        composeRule.onNodeWithText("Call mom").performClick()
        assertEquals(listOf("t1"), rowTaps)
    }

    // Chat UX PR-3 (U6/U7) — the live turn's card stays open with
    // pill+Undo and carries no history toggle; opening the past
    // turn beside it adds rows only (still exactly one Undo/pill).
    @Test
    fun `live card stays open, past turn adds rows only`() {
        val messages = listOf(
            ChatMessage(
                id = "a1", senderIsUser = false, text = "First done.",
                turnItems = listOf(
                    TurnItem(TurnItemKind.TASK, "t1", "Call mom", null)
                )
            ),
            ChatMessage(
                id = "a2", senderIsUser = false, text = "Live done.",
                turnItems = listOf(
                    TurnItem(TurnItemKind.TASK, "t2", "Live task", null)
                )
            )
        )
        composeRule.setContent {
            val chatUser by viewModel.user.collectAsState()
            var expanded by remember { mutableStateOf<String?>(null) }
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {},
                hasSeenChatTip = true,
                chatTurnState = ChatTurnState.AwaitingPill(
                    messageId = "a2",
                    options = listOf(
                        PillOption(
                            ChatPill("keep", "Keep as task"),
                            PillContext.KeepAsTask("x")
                        )
                    ),
                    turnItems = listOf(
                        TurnItem(
                            TurnItemKind.TASK, "t2", "Live task", null
                        )
                    ),
                    undo = UndoAction(createdTaskIds = listOf("t2"))
                ),
                chatEngineV2 = true,
                expandedHistoryMessageId = expanded,
                onToggleHistoryMessage = { id ->
                    expanded = if (expanded == id) null else id
                }
            )
        }
        composeRule.onNodeWithTag("chat_engine_card").assertExists()
        composeRule.onNodeWithText("Live task").assertExists()
        composeRule.onNodeWithTag("chat_history_toggle_a1").assertExists()
        composeRule.onNodeWithTag("chat_history_toggle_a2")
            .assertDoesNotExist()
        composeRule.onNodeWithText("Call mom").assertDoesNotExist()

        // Semantics OnClick, not performClick: the past bubble
        // sits above the fold in Robolectric's small viewport
        // and a coordinate click lands outside it silently (the
        // brain-dump remove lesson above; performScrollTo hangs
        // this harness).
        composeRule.onNodeWithTag("chat_history_toggle_a1")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithTag("chat_history_card").assertExists()
        composeRule.onNodeWithText("Call mom").assertExists()
        // History is rows only: the live pill+Undo stay single.
        composeRule.onAllNodesWithTag("chat_engine_undo_button")
            .assertCountEquals(1)
        composeRule.onAllNodesWithTag("chat_engine_pill")
            .assertCountEquals(1)
    }

    // Chat UX PR-3 (U7) — flag off: no history menu at all, even
    // on a message that somehow carries stored rows (the rollback
    // path is untouched).
    @Test
    fun `flag off shows no history toggle`() {
        val messages = listOf(
            ChatMessage(
                id = "a1", senderIsUser = false, text = "Done.",
                turnItems = listOf(
                    TurnItem(TurnItemKind.TASK, "t1", "Call mom", null)
                )
            )
        )
        composeRule.setContent {
            val chatUser by viewModel.user.collectAsState()
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = false,
                isSpeaking = false,
                isThinking = false,
                onSendMessage = {},
                onStartVoice = {},
                onStopVoice = {},
                chatEngineV2 = false,
                expandedHistoryMessageId = "a1"
            )
        }
        composeRule.onNodeWithTag("chat_history_toggle_a1")
            .assertDoesNotExist()
        composeRule.onNodeWithTag("chat_history_card")
            .assertDoesNotExist()
        composeRule.onNodeWithText("Call mom").assertDoesNotExist()
    }
}
