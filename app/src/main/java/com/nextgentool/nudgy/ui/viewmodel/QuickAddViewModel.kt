package com.nextgentool.nudgy.ui.viewmodel

import android.app.Activity
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ads.RewardedAdGateway
import com.nextgentool.nudgy.ai.ChatEngine
import com.nextgentool.nudgy.ai.ChatEngineMode
import com.nextgentool.nudgy.ai.ChatGuardrails
import com.nextgentool.nudgy.ai.ChatPill
import com.nextgentool.nudgy.ai.LlmConfigProvider
import com.nextgentool.nudgy.ai.PillContext
import com.nextgentool.nudgy.ai.PillOption
import com.nextgentool.nudgy.ai.ProxyCapResult
import com.nextgentool.nudgy.ai.ProxyErrorKind
import com.nextgentool.nudgy.ai.QuickAddHint
import com.nextgentool.nudgy.ai.QuickAddHintDetector
import com.nextgentool.nudgy.ai.ServerCapHolder
import com.nextgentool.nudgy.ai.TurnItem
import com.nextgentool.nudgy.ai.TurnItemKind
import com.nextgentool.nudgy.ai.UndoAction
import com.nextgentool.nudgy.auth.AuthManager
import com.nextgentool.nudgy.auth.GroupAuth
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/** Which Quick Add entry submitted (spec §5: the date meaning differs). */
enum class QuickAddEntry { TODAY, TASKS }

enum class QuickAddPhase { IDLE, THINKING, RESULT }

/**
 * Batch 4 PR-1 — the one Quick Add result state (spec §6.2). PR-2
 * renders it as the single inline card under the field; this PR
 * owns only the state machine, no UI.
 *
 * [createdTask] is the simple/flag-off refinement row (Q6: date +
 * priority chips stay for simple creates). [returnText] is the
 * non-create text handed back to the field (§4.2) — the screen
 * consumes it once via [QuickAddViewModel.consumeReturnText].
 * [capRemaining] is set only after an engine turn (§6.2); a simple
 * turn never mentions cap. [openChatRequested]/[rewardedRequested]
 * are one-shot requests the screen acts on (navigation / ad) and
 * clears — the ViewModel owns no navigation and no ad.
 */
data class QuickAddUiState(
    val phase: QuickAddPhase = QuickAddPhase.IDLE,
    /** The submitted text while [phase] is THINKING ("বুঝছি…" card). */
    val thinkingText: String? = null,
    val replyText: String = "",
    val turnItems: List<TurnItem> = emptyList(),
    val pills: List<PillOption> = emptyList(),
    val hasUndo: Boolean = false,
    val capRemaining: Int? = null,
    val createdTask: TaskEntity? = null,
    val returnText: String? = null,
    val timePickTaskId: String? = null,
    val openChatRequested: Boolean = false,
    val rewardedRequested: Boolean = false,
    /**
     * The mode this result was produced in — the renderer keys
     * off it. The live hint flag is separate
     * ([QuickAddViewModel.hintEngineV2]).
     */
    val engineV2: Boolean = false
) {
    val isThinking: Boolean get() = phase == QuickAddPhase.THINKING
}

/**
 * Batch 4 PR-1 — Quick Add on the same engine (spec §3 router).
 *
 * One Activity-scoped state shared by Today and Tasks (spec §7):
 * switching screens loses neither a running turn nor its card.
 * The engine is the DI singleton Chat also uses — never a second
 * engine.
 *
 * Submit order is fixed (§3): guardrail first, flag-independent
 * (Q1 — a crisis line is never a task title and never reaches the
 * network); flag off = today's path exactly (title → due today /
 * no date → Saved card state, detector and engine untouched);
 * flag on = hint detector: simple creates locally (Today due
 * today + free-slot planned start, Tasks no date, Undo included),
 * non-create gets the "say it in Chat" note with the text returned
 * to the field, complex goes to the engine in create-only mode.
 *
 * Thinking blocks submit (Q9: no double cap); typing the next line
 * is the screen's business. The card lives until the next submit,
 * dismiss, or sign-out; a new submit discards the previous Undo
 * (attachment files included) and notes ignored suggestions (B4).
 * Clarify keeps exactly the last exchange as history (§6.3).
 */
@HiltViewModel
class QuickAddViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val taskRepository: TaskRepository,
    private val chatEngine: ChatEngine,
    private val llmConfigProvider: LlmConfigProvider,
    // Live-user seam (ChatViewModel precedent): nullable with a
    // default; Hilt injects the real one in production.
    private val groupAuth: GroupAuth? = null,
    private val settingsPreferences: SettingsPreferences? = null,
    // Batch 4 PR-2: the rewarded seam (ChatViewModel precedent) —
    // nullable with a default; Hilt injects the real gateway.
    private val rewardedAdGateway: RewardedAdGateway? = null,
    // Chat UX PR-1 (U8) — the shared server-cap holder: Hilt
    // injects the @Singleton Chat also reads/writes, so a turn
    // spent here updates Chat's number at once (and the reverse).
    // The default keeps manual test constructions working with a
    // private holder.
    private val capHolder: ServerCapHolder = ServerCapHolder()
) : ViewModel() {

    /**
     * The no-auth identity, resolved LIVE from the active-user
     * preference at call time — never frozen at construction.
     * CodeRabbit PR #271 (major): a ViewModel built while account
     * A was signed in must not restore A after sign-out; the
     * preference is cleared then, so this resolves to the guest.
     */
    private fun liveFallbackUser(): NudgyUser {
        val uid = taskRepository.currentUserId()
        return NudgyUser(
            uid = uid,
            displayName = "",
            email = "",
            isGuest = uid == AuthManager.GUEST_USER_ID
        )
    }

    private val userFlow = MutableStateFlow(liveFallbackUser())

    /** Live uid — read at call time so a sign-in flip is followed. */
    private val currentUserId: String get() = userFlow.value.uid

    private val _state = MutableStateFlow(QuickAddUiState())
    val state: StateFlow<QuickAddUiState> = _state.asStateFlow()

    /**
     * The live flag for the hint line only (Q4). Kept apart from
     * [QuickAddUiState.engineV2], which records the mode the
     * retained result was produced in: refreshing the hint must
     * never re-render a flag-off Saved card as an engine card
     * (or the reverse) when the flag flips under a retained
     * result (CodeRabbit PR #272).
     */
    private val _hintEngineV2 = MutableStateFlow(false)
    val hintEngineV2: StateFlow<Boolean> = _hintEngineV2.asStateFlow()

    /** The current card's Undo; [QuickAddUiState.hasUndo] mirrors it. */
    private var currentUndo: UndoAction? = null

    /** Last clarify exchange (user text, question) — §6.3 history. */
    private var clarifyExchange: Pair<String, String>? = null

    /** Last submitted text — pill/Undo replies mirror its language. */
    private var lastMessage: String = ""

    /**
     * The original captured line of the current card. A clarify
     * follow-up turn sends only the answer label, but keep-as-task
     * must keep the capture, never the label (CodeRabbit PR #271).
     */
    private var originalCapture: String = ""

    /**
     * Turn counter: bumped by every submit/pill/Undo turn. A
     * rewarded claim that finishes after a newer turn started may
     * update the cap count, never the newer turn's phase or reply.
     */
    private var turnCounter: Int = 0

    /**
     * Account generation (ChatViewModel pattern): bumped on every
     * account flip; a completion whose generation no longer matches
     * is dropped instead of publishing the previous account's card.
     */
    private var accountGeneration: Int = 0

    /**
     * U8: whether the retained card is one that mentions cap
     * (an engine result carrying a server snapshot). Tracked
     * apart from the count itself so a temporary holder clear
     * (flag off/on) hides the number without losing eligibility
     * — the next snapshot restores it (CodeRabbit PR #274).
     * Simple/local cards never set it and stay silent about cap.
     */
    private var cardMentionsCap: Boolean = false

    init {
        refreshFlag()
        // U8: a retained card that already mentions cap follows
        // the shared snapshot live — a Chat turn (or claim) spent
        // while this card sits on Today/Tasks updates its number.
        viewModelScope.launch {
            capHolder.cap.collect { cap ->
                val current = _state.value
                if (cardMentionsCap &&
                    current.phase == QuickAddPhase.RESULT &&
                    current.capRemaining != cap?.remaining
                ) {
                    _state.value = current.copy(
                        capRemaining = cap?.remaining
                    )
                }
            }
        }
        groupAuth?.let { auth ->
            viewModelScope.launch {
                auth.userState.collect { authUser ->
                    val newUser =
                        if (authUser == null || authUser.isGuest) {
                            liveFallbackUser()
                        } else {
                            authUser
                        }
                    if (newUser == userFlow.value) return@collect
                    resetForAccountFlip()
                    userFlow.value = newUser
                }
            }
        }
    }

    /** Re-reads the flag for the hint switch; submit re-reads anyway. */
    fun refreshFlag() {
        _hintEngineV2.value = engineV2Snapshot()
    }

    private fun engineV2Snapshot(): Boolean =
        runCatching { llmConfigProvider.current().chatEngineV2 }
            .getOrDefault(false)

    private fun appLanguage(): String =
        settingsPreferences?.language?.value ?: AppLocale.storedCode(context)

    private fun resetForAccountFlip() {
        discardCurrentUndo()
        clarifyExchange = null
        cardMentionsCap = false
        accountGeneration++
        // U8: the previous account's cap snapshot clears with
        // the flip (Chat reads the same flow).
        capHolder.clear()
        _state.value = QuickAddUiState(engineV2 = _hintEngineV2.value)
    }

    /**
     * U8: the cap number a retained card keeps across a local
     * follow-up (pill/Undo/time-pick/clarify rollback) — read
     * from the shared holder, never the card's own stale copy.
     * A card that never mentioned cap stays silent; a cleared
     * holder (flip/flag-off) drops the number instead of
     * resurrecting the prior one, while [cardMentionsCap]
     * keeps the card eligible for the next snapshot.
     */
    private fun retainedCapRemaining(prior: Int?): Int? =
        if (prior == null && !cardMentionsCap) {
            null
        } else {
            capHolder.cap.value?.remaining
        }

    /** B4: suggestion pills walked past count as ignored. */
    private fun noteIgnoredSuggestions() {
        _state.value.pills.mapNotNull { it.pill.suggestionKind }
            .distinct()
            .forEach { chatEngine.noteSuggestionIgnored(it) }
    }

    private fun discardCurrentUndo() {
        val undo = currentUndo ?: return
        currentUndo = null
        if (undo.restoreAttachments.isNotEmpty()) {
            viewModelScope.launch { chatEngine.discardUndo(undo) }
        }
    }

    /**
     * One submit. Returns true when accepted (the screen clears the
     * field); false for blank text or while a turn is thinking
     * (Q9 — the typed next line stays in the field).
     */
    fun submit(text: String, entry: QuickAddEntry): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _state.value.isThinking) return false
        val config = runCatching { llmConfigProvider.current() }.getOrNull()
        val engineV2 = config?.chatEngineV2 ?: false
        _hintEngineV2.value = engineV2
        val generation = accountGeneration
        val uid = currentUserId
        val isGuest = userFlow.value.isGuest ||
            uid == AuthManager.GUEST_USER_ID

        // A new submit discards the previous card's Undo and any
        // pending clarify (§6.2/§6.3), whatever happens next.
        noteIgnoredSuggestions()
        discardCurrentUndo()
        clarifyExchange = null
        cardMentionsCap = false
        lastMessage = trimmed
        originalCapture = trimmed
        turnCounter++

        // §3 step 1: guardrail first, flag-independent (Q1). No
        // task, no network; the text is not handed back to the
        // field — the card carries the answer (crisis helplines
        // included), it does not echo the line back as a title.
        val guard = ChatGuardrails.check(trimmed)
        if (guard is ChatGuardrails.GuardResult.Refused) {
            _state.value = QuickAddUiState(
                phase = QuickAddPhase.RESULT,
                replyText = guard.replyText,
                engineV2 = engineV2
            )
            return true
        }

        if (!engineV2) {
            // §3 step 2: flag off = today's path exactly. Detector
            // and engine are not touched (zero-call pin in tests).
            _state.value = QuickAddUiState(
                phase = QuickAddPhase.THINKING,
                thinkingText = trimmed,
                engineV2 = false
            )
            viewModelScope.launch {
                createLocally(trimmed, entry, flagOn = false, uid, generation)
            }
            return true
        }

        return when (QuickAddHintDetector.classify(trimmed)) {
            QuickAddHint.SIMPLE -> {
                _state.value = QuickAddUiState(
                    phase = QuickAddPhase.THINKING,
                    thinkingText = trimmed,
                    engineV2 = true
                )
                viewModelScope.launch {
                    createLocally(trimmed, entry, flagOn = true, uid, generation)
                }
                true
            }
            QuickAddHint.NON_CREATE -> {
                // §4.2: no task, no engine, no cap. The note, the
                // Chat pill, and the text back to the field.
                val lang = chatEngine.detectLanguage(trimmed, appLanguage())
                _state.value = QuickAddUiState(
                    phase = QuickAddPhase.RESULT,
                    replyText = chatEngine.text(
                        lang, R.string.chat_engine_say_in_chat
                    ),
                    pills = listOf(
                        PillOption(
                            ChatPill(
                                "open-chat",
                                chatEngine.text(
                                    lang, R.string.chat_engine_open_chat_pill
                                )
                            ),
                            PillContext.OpenChat
                        )
                    ),
                    returnText = trimmed,
                    engineV2 = true
                )
                true
            }
            QuickAddHint.COMPLEX -> {
                _state.value = QuickAddUiState(
                    phase = QuickAddPhase.THINKING,
                    thinkingText = trimmed,
                    engineV2 = true
                )
                viewModelScope.launch {
                    runEngineTurn(
                        message = trimmed,
                        history = emptyList(),
                        keepText = trimmed,
                        uid = uid,
                        isGuest = isGuest,
                        generation = generation,
                        adsEnabled = config?.adsEnabled ?: false
                    )
                }
                true
            }
        }
    }

    /**
     * Simple local create (§5). Title verbatim (trim only). Today:
     * due today 00:00, plus — flag on only — a planned start in
     * today's next free slot (engine rule; no slot = no planned
     * start, creation never blocked). Tasks: no date, no slot.
     * Undo rides the flag-on card; flag off keeps today's Saved
     * card state with no Undo (rollback is a real rollback).
     */
    private suspend fun createLocally(
        title: String,
        entry: QuickAddEntry,
        flagOn: Boolean,
        uid: String,
        generation: Int
    ) {
        try {
            val slot = if (flagOn && entry == QuickAddEntry.TODAY) {
                runCatching { chatEngine.nextSlotToday(uid) }.getOrNull()
            } else {
                null
            }
            val due = if (entry == QuickAddEntry.TODAY) {
                startOfTodayMillis()
            } else {
                TaskRepository.NO_DUE_DATE
            }
            val created = taskRepository.createTask(
                userId = uid, title = title, dueEpochMillis = due
            )
            val placed = if (slot != null) {
                val withSlot = created.copy(
                    plannedStartEpochMillis = slot,
                    plannedDate = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                        .format(Date(slot))
                )
                // Placement is optional (§5): if it fails, the
                // capture still succeeded unplaced — reporting
                // failure here would strand the inserted row with
                // no card and no Undo (CodeRabbit PR #271).
                val placedOk = runCatching {
                    taskRepository.updateTask(withSlot)
                }.isSuccess
                if (placedOk) {
                    taskRepository.getTaskById(created.id) ?: withSlot
                } else {
                    created
                }
            } else {
                created
            }
            if (generation != accountGeneration) return
            if (flagOn) {
                val undo = UndoAction(
                    createdTaskIds = listOf(placed.id),
                    expectedCreatedTasks = listOf(placed)
                )
                currentUndo = undo
                val lang = chatEngine.detectLanguage(title, appLanguage())
                _state.value = QuickAddUiState(
                    phase = QuickAddPhase.RESULT,
                    replyText = chatEngine.text(
                        lang, R.string.quick_add_added
                    ),
                    turnItems = listOf(simpleTurnItem(placed)),
                    hasUndo = true,
                    createdTask = placed,
                    engineV2 = true
                )
            } else {
                _state.value = QuickAddUiState(
                    phase = QuickAddPhase.RESULT,
                    createdTask = placed,
                    engineV2 = false
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (generation != accountGeneration) return
            // Capture is never lost: the text goes back to the field.
            val lang = chatEngine.detectLanguage(title, appLanguage())
            _state.value = QuickAddUiState(
                phase = QuickAddPhase.RESULT,
                replyText = chatEngine.text(
                    lang, R.string.chat_engine_action_failed, title
                ),
                returnText = title,
                engineV2 = flagOn
            )
        }
    }

    /**
     * Chat UX PR-2 — the simple create's snapshot row. The start
     * is the placed slot when there is one; a date-only due (the
     * Today entry stamps midnight) shows no clock time rather
     * than a false 12:00 AM, but the date itself is preserved as
     * the row's muted note (the old card line showed it —
     * CodeRabbit PR #275). No date at all shows neither.
     */
    private fun simpleTurnItem(task: TaskEntity): TurnItem = TurnItem(
        kind = TurnItemKind.TASK,
        id = task.id,
        title = task.title,
        startMillis = task.plannedStartEpochMillis,
        note = if (
            task.plannedStartEpochMillis == null &&
            task.dueDateEpochMillis != TaskRepository.NO_DUE_DATE
        ) {
            SimpleDateFormat("EEE, MMM d", Locale.getDefault())
                .format(Date(task.dueDateEpochMillis))
        } else {
            null
        }
    )

    /** One create-only engine turn (§6.1), clarify history included. */
    private suspend fun runEngineTurn(
        message: String,
        history: List<Pair<String, Boolean>>,
        keepText: String,
        uid: String,
        isGuest: Boolean,
        generation: Int,
        adsEnabled: Boolean
    ) {
        try {
            val outcome = chatEngine.handle(
                uid = uid,
                isGuest = isGuest,
                message = message,
                historyBefore = history,
                appLanguage = appLanguage(),
                adsEnabled = adsEnabled,
                mode = ChatEngineMode.QUICK_ADD
            )
            if (generation != accountGeneration) {
                chatEngine.discardUndo(outcome.undo)
                return
            }
            currentUndo = outcome.undo
            // U8: the turn's server snapshot lands in the shared
            // holder — Chat's number moves with it.
            cardMentionsCap = outcome.cap != null
            outcome.cap?.let { capHolder.update(it) }
            clarifyExchange =
                if (outcome.pills.any { it.context is PillContext.ClarifyAnswer }) {
                    message to outcome.replyText
                } else {
                    null
                }
            // Engine failure pills carry the sent message; on a
            // clarify follow-up that is only the answer label.
            // Keep-as-task keeps the original capture instead.
            val pills = outcome.pills.map { option ->
                if (option.context is PillContext.KeepAsTask) {
                    option.copy(context = PillContext.KeepAsTask(keepText))
                } else {
                    option
                }
            }
            _state.value = QuickAddUiState(
                phase = QuickAddPhase.RESULT,
                replyText = outcome.replyText,
                turnItems = outcome.turnItems,
                pills = pills.take(3),
                hasUndo = outcome.undo != null,
                capRemaining = outcome.cap?.remaining,
                engineV2 = true
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (generation != accountGeneration) return
            // The engine answers its own failures; this is the last
            // net — still with a keep-as-task pill (§6.4).
            val lang = chatEngine.detectLanguage(keepText, appLanguage())
            _state.value = QuickAddUiState(
                phase = QuickAddPhase.RESULT,
                replyText = chatEngine.text(
                    lang, R.string.chat_engine_model_failed
                ),
                pills = listOf(
                    PillOption(
                        ChatPill(
                            "keep-as-task",
                            chatEngine.text(
                                lang, R.string.chat_engine_keep_as_task_pill
                            )
                        ),
                        PillContext.KeepAsTask(keepText)
                    )
                ),
                engineV2 = true
            )
        }
    }

    /**
     * A pill tap on the result card. Clarify answers are a new
     * engine turn carrying the last exchange (§6.3, second cap —
     * the card's cap count shows it); keep/duplicate/conflict/
     * reschedule execute locally in the engine and merge into the
     * one Undo; sign-in/rewarded/open-chat/time-picker are screen
     * requests held in state for PR-2.
     */
    fun onPillTap(option: PillOption, activity: Activity? = null) {
        when (val pillContext = option.context) {
            is PillContext.ClarifyAnswer -> {
                if (_state.value.isThinking) return
                val config = runCatching { llmConfigProvider.current() }
                    .getOrNull()
                if (config?.chatEngineV2 != true) {
                    // Rollback gate (CodeRabbit PR #272): a clarify
                    // card issued while the flag was on must not
                    // start a proxy turn after it turned off. The
                    // capture is not lost — the note points at
                    // Chat, and the line returns to the field.
                    _hintEngineV2.value = false
                    discardCurrentUndo()
                    clarifyExchange = null
                    val lang = chatEngine.detectLanguage(
                        originalCapture, appLanguage()
                    )
                    _state.value = QuickAddUiState(
                        phase = QuickAddPhase.RESULT,
                        replyText = chatEngine.text(
                            lang, R.string.chat_engine_say_in_chat
                        ),
                        pills = listOf(
                            PillOption(
                                ChatPill(
                                    "open-chat",
                                    chatEngine.text(
                                        lang,
                                        R.string.chat_engine_open_chat_pill
                                    )
                                ),
                                PillContext.OpenChat
                            )
                        ),
                        capRemaining = retainedCapRemaining(
                            _state.value.capRemaining
                        ),
                        returnText = originalCapture
                            .takeIf { it.isNotBlank() },
                        engineV2 = true
                    )
                    return
                }
                val exchange = clarifyExchange
                val history = exchange?.let {
                    listOf(it.first to true, it.second to false)
                } ?: emptyList()
                discardCurrentUndo()
                clarifyExchange = null
                lastMessage = pillContext.label
                turnCounter++
                val uid = currentUserId
                val isGuest = userFlow.value.isGuest ||
                    uid == AuthManager.GUEST_USER_ID
                val generation = accountGeneration
                _state.value = QuickAddUiState(
                    phase = QuickAddPhase.THINKING,
                    thinkingText = pillContext.label,
                    engineV2 = true
                )
                viewModelScope.launch {
                    runEngineTurn(
                        message = pillContext.label,
                        history = history,
                        keepText = originalCapture,
                        uid = uid,
                        isGuest = isGuest,
                        generation = generation,
                        adsEnabled = config?.adsEnabled ?: false
                    )
                }
            }
            PillContext.SignIn -> {
                activity?.let { groupAuth?.signIn(it, viewModelScope) }
            }
            PillContext.Rewarded -> {
                if (_state.value.isThinking) return
                _state.value = _state.value.copy(rewardedRequested = true)
            }
            PillContext.OpenChat -> {
                _state.value = _state.value.copy(openChatRequested = true)
            }
            is PillContext.PickTime -> {
                if (_state.value.isThinking) return
                _state.value = _state.value.copy(
                    timePickTaskId = pillContext.taskId
                )
            }
            else -> {
                if (_state.value.isThinking) return
                turnCounter++
                val priorState = _state.value
                val preserveUndo = currentUndo
                val generation = accountGeneration
                val uid = currentUserId
                _state.value = priorState.copy(
                    phase = QuickAddPhase.THINKING,
                    thinkingText = lastMessage,
                    pills = emptyList()
                )
                viewModelScope.launch {
                    try {
                        val outcome = chatEngine.executePill(
                            uid = uid,
                            context = pillContext,
                            appLanguage = appLanguage(),
                            messageForLanguage = lastMessage,
                            mode = ChatEngineMode.QUICK_ADD
                        )
                        if (generation != accountGeneration) {
                            chatEngine.discardUndo(outcome?.undo)
                            return@launch
                        }
                        if (outcome == null) {
                            _state.value = priorState
                            return@launch
                        }
                        val mergedUndo =
                            preserveUndo?.mergedWith(outcome.undo)
                                ?: outcome.undo
                        currentUndo = mergedUndo
                        clarifyExchange = null
                        if (outcome.cap != null) cardMentionsCap = true
                        outcome.cap?.let { capHolder.update(it) }
                        _state.value = QuickAddUiState(
                            phase = QuickAddPhase.RESULT,
                            replyText = outcome.replyText,
                            turnItems = outcome.turnItems,
                            pills = outcome.pills.take(3),
                            hasUndo = mergedUndo != null,
                            capRemaining = outcome.cap?.remaining
                                ?: retainedCapRemaining(
                                    priorState.capRemaining
                                ),
                            engineV2 = true
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (generation == accountGeneration) {
                            _state.value = priorState
                        }
                    }
                }
            }
        }
    }

    /** TIME pill picker result: deterministic local edit, merged Undo. */
    fun onTimePicked(hour: Int, minute: Int) {
        val taskId = _state.value.timePickTaskId ?: return
        if (_state.value.isThinking) return
        turnCounter++
        val priorState = _state.value
        val preserveUndo = currentUndo
        val generation = accountGeneration
        val uid = currentUserId
        _state.value = priorState.copy(
            phase = QuickAddPhase.THINKING,
            thinkingText = lastMessage,
            timePickTaskId = null,
            pills = emptyList()
        )
        viewModelScope.launch {
            try {
                val outcome = chatEngine.applyPickedTime(
                    uid = uid,
                    taskId = taskId,
                    hour = hour,
                    minute = minute,
                    appLanguage = appLanguage(),
                    messageForLanguage = lastMessage
                )
                if (generation != accountGeneration) {
                    chatEngine.discardUndo(outcome.undo)
                    return@launch
                }
                val mergedUndo =
                    preserveUndo?.mergedWith(outcome.undo) ?: outcome.undo
                currentUndo = mergedUndo
                _state.value = QuickAddUiState(
                    phase = QuickAddPhase.RESULT,
                    replyText = outcome.replyText,
                    turnItems = outcome.turnItems,
                    pills = outcome.pills.take(3),
                    hasUndo = mergedUndo != null,
                    capRemaining = retainedCapRemaining(
                        priorState.capRemaining
                    ),
                    engineV2 = true
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == accountGeneration) {
                    _state.value = priorState
                }
            }
        }
    }

    fun onTimePickDismissed() {
        _state.value = _state.value.copy(timePickTaskId = null)
    }

    /**
     * Undo tap: reverses the card's whole turn locally, no cap.
     * Pieces a later edit made unreversible stay undoable on the
     * card with the honest failure note (§5 expected-state rule).
     */
    fun onUndoTap() {
        if (_state.value.isThinking) return
        val undo = currentUndo ?: return
        turnCounter++
        val priorState = _state.value
        val generation = accountGeneration
        val uid = currentUserId
        // Cleared synchronously: a double tap cannot undo twice.
        currentUndo = null
        _state.value = priorState.copy(
            phase = QuickAddPhase.THINKING,
            thinkingText = lastMessage,
            pills = emptyList(),
            hasUndo = false
        )
        viewModelScope.launch {
            val result = runCatching { chatEngine.undoDetailed(uid, undo) }
                .getOrNull()
            if (generation != accountGeneration) {
                chatEngine.discardUndo(result?.remaining ?: undo)
                return@launch
            }
            val lang = chatEngine.detectLanguage(lastMessage, appLanguage())
            val remaining = result?.remaining
                ?: if (result == null) undo else null
            currentUndo = remaining
            clarifyExchange = null
            _state.value = if (result?.success == true) {
                QuickAddUiState(
                    phase = QuickAddPhase.RESULT,
                    replyText = chatEngine.text(
                        lang, R.string.chat_engine_undone
                    ),
                    capRemaining = retainedCapRemaining(
                        priorState.capRemaining
                    ),
                    engineV2 = priorState.engineV2
                )
            } else {
                QuickAddUiState(
                    phase = QuickAddPhase.RESULT,
                    replyText = chatEngine.text(
                        lang, R.string.chat_engine_undo_failed
                    ),
                    turnItems = priorState.turnItems,
                    hasUndo = remaining != null,
                    capRemaining = retainedCapRemaining(
                        priorState.capRemaining
                    ),
                    engineV2 = priorState.engineV2
                )
            }
        }
    }

    /**
     * Dismiss (×): the card goes, its Undo is discarded (files
     * included) and ignored suggestions are noted (B4). A running
     * turn cannot be dismissed — there is no cancel (Q9).
     */
    fun dismiss() {
        if (_state.value.isThinking) return
        noteIgnoredSuggestions()
        discardCurrentUndo()
        clarifyExchange = null
        cardMentionsCap = false
        _state.value = QuickAddUiState(engineV2 = _hintEngineV2.value)
    }

    /** The non-create text for the field, consumed exactly once. */
    fun consumeReturnText(): String? {
        val text = _state.value.returnText ?: return null
        _state.value = _state.value.copy(returnText = null)
        return text
    }

    fun clearOpenChatRequest() {
        _state.value = _state.value.copy(openChatRequested = false)
    }

    fun clearRewardedRequest() {
        _state.value = _state.value.copy(rewardedRequested = false)
    }

    /**
     * Batch 4 PR-2 — the rewarded pill's show (Chat's pattern,
     * spec §6.4): the request is cleared first so a no-ad-ready
     * show never leaves a dead pill, ads OFF shows nothing even
     * if a stale pill somehow renders (Chat's D1 gate — no new
     * ad placement, the OFF state is untouched), and the +1 turn
     * is granted only inside the reward callback, through
     * [onRewardedEarned]'s server claim. The [activity] is used
     * for this call only and never stored.
     */
    fun watchRewardedAd(activity: Activity) {
        clearRewardedRequest()
        val config = runCatching { llmConfigProvider.current() }
            .getOrNull() ?: return
        if (!config.adsEnabled || !config.chatEngineV2) return
        if (_state.value.isThinking) return
        rewardedAdGateway?.show(activity) { onRewardedEarned() }
    }

    /**
     * The rewarded ad was watched (PR-2 shows it): claim the +1
     * turn through the engine and put the fresh cap count on the
     * card. The claim itself is the proxy's word, never local.
     */
    fun onRewardedEarned() {
        _state.value = _state.value.copy(rewardedRequested = false)
        if (_state.value.isThinking) return
        val generation = accountGeneration
        val claimTurn = turnCounter
        // U8: reconciliation reads the shared snapshot — a grant
        // claimed from Chat counts here too.
        val grantedBefore = capHolder.cap.value?.rewardedGranted
        viewModelScope.launch {
            val result = runCatching { chatEngine.claimRewarded() }
                .getOrNull()
            if (generation != accountGeneration) return@launch
            val lang = chatEngine.detectLanguage(lastMessage, appLanguage())
            // Resolve the claim to (reply, cap) first. A NETWORK
            // failure does not prove the grant failed — the server
            // may have committed it and lost the answer — so it
            // reconciles through the cap snapshot, exactly like
            // Chat, and reports unknown when unprovable. The claim
            // itself is never retried.
            var replyRes = R.string.chat_engine_claim_failed
            var capRemaining = _state.value.capRemaining
            when (result) {
                is ProxyCapResult.Success -> {
                    capHolder.update(result.cap)
                    replyRes = R.string.chat_engine_claim_done
                    capRemaining = result.cap.remaining
                }
                is ProxyCapResult.Failure -> {
                    result.cap?.let {
                        capHolder.update(it)
                        capRemaining = it.remaining
                    }
                    replyRes = when (result.kind) {
                        ProxyErrorKind.REWARDED_LIMIT ->
                            R.string.chat_engine_claim_limit
                        ProxyErrorKind.REWARDED_TOO_SOON ->
                            R.string.chat_engine_claim_too_soon
                        ProxyErrorKind.NETWORK -> {
                            val reconciled =
                                runCatching { chatEngine.fetchServerCap() }
                                    .getOrNull()
                            if (generation != accountGeneration) {
                                return@launch
                            }
                            reconciled?.let {
                                capHolder.update(it)
                                capRemaining = it.remaining
                            }
                            if (grantedBefore != null &&
                                reconciled != null &&
                                reconciled.rewardedGranted > grantedBefore
                            ) {
                                R.string.chat_engine_claim_done
                            } else {
                                R.string.chat_engine_claim_unknown
                            }
                        }
                        else -> R.string.chat_engine_claim_failed
                    }
                }
                null -> Unit
            }
            if (generation != accountGeneration) return@launch
            if (capRemaining != null) cardMentionsCap = true
            // A newer turn started while the claim ran: the cap
            // count is still truth, but the claim must not finish
            // that turn or overwrite its card (CodeRabbit PR #271).
            _state.value = if (claimTurn == turnCounter &&
                !_state.value.isThinking
            ) {
                _state.value.copy(
                    phase = QuickAddPhase.RESULT,
                    replyText = chatEngine.text(lang, replyRes),
                    capRemaining = capRemaining
                )
            } else {
                _state.value.copy(capRemaining = capRemaining)
            }
        }
    }

    /**
     * Simple refinement row (Q6): due/priority for the just-created
     * task, inline. Only the tapped field is applied, against the
     * CURRENT row — never the retained creation snapshot, which
     * would restore a title edited elsewhere (CodeRabbit PR #271,
     * major). Refinements serialize on [refineMutex] so two rapid
     * taps keep both fields. The Undo's expected state follows the
     * refinement only when the row still matched it before the
     * tap; an external edit keeps Undo refusing honestly.
     */
    private val refineMutex = Mutex()

    fun setLastCreatedDue(dueEpochMillis: Long) {
        val taskId = _state.value.createdTask?.id ?: return
        refineCreatedTask(taskId) { it.copy(dueDateEpochMillis = dueEpochMillis) }
    }

    fun setLastCreatedPriority(priority: Priority) {
        val taskId = _state.value.createdTask?.id ?: return
        refineCreatedTask(taskId) { it.copy(priority = priority) }
    }

    private fun refineCreatedTask(
        taskId: String,
        transform: (TaskEntity) -> TaskEntity
    ) {
        if (_state.value.isThinking) return
        val generation = accountGeneration
        viewModelScope.launch {
            refineMutex.withLock {
                val current = runCatching {
                    taskRepository.getTaskById(taskId)
                }.getOrNull() ?: return@withLock
                val expectedBefore = currentUndo?.expectedCreatedTasks
                    ?.firstOrNull { it.id == taskId }
                val matchedExpected = expectedBefore == null ||
                    sameVisibleState(current, expectedBefore)
                val intended = transform(current)
                runCatching {
                    taskRepository.updateTask(intended)
                }
                val fresh = runCatching {
                    taskRepository.getTaskById(taskId)
                }.getOrNull() ?: return@withLock
                if (generation != accountGeneration) return@withLock
                if (_state.value.createdTask?.id != fresh.id) {
                    return@withLock
                }
                // Adopt the reread row as Undo's expected state
                // only when it is the version this refinement
                // committed (CodeRabbit PR #272, major): an
                // independent edit landing between the write and
                // the reread must not be adopted, or Undo would
                // delete an edited task. The repository resolves
                // the reminder time from the due date, so that
                // one derived field may differ from [intended].
                val committedOurs = sameVisibleState(
                    fresh.copy(
                        reminderEpochMillis = intended.reminderEpochMillis
                    ),
                    intended
                )
                if (matchedExpected && committedOurs) {
                    currentUndo = currentUndo?.let { undo ->
                        undo.copy(
                            expectedCreatedTasks =
                                undo.expectedCreatedTasks.map {
                                    if (it.id == fresh.id) fresh else it
                                }
                        )
                    }
                }
                _state.value = _state.value.copy(
                    createdTask = fresh,
                    // The flag-on card line follows the saved row;
                    // flag off keeps today's Saved card (no lines).
                    turnItems = if (_state.value.engineV2) {
                        listOf(simpleTurnItem(fresh))
                    } else {
                        _state.value.turnItems
                    }
                )
            }
        }
    }

    /** User-visible equality, mirroring the engine's Undo check. */
    private fun sameVisibleState(a: TaskEntity, b: TaskEntity): Boolean =
        a.userId == b.userId && a.title == b.title &&
            a.description == b.description &&
            a.dueDateEpochMillis == b.dueDateEpochMillis &&
            a.priority == b.priority && a.category == b.category &&
            a.status == b.status && a.isCompleted == b.isCompleted &&
            a.reminderSet == b.reminderSet &&
            a.reminderEpochMillis == b.reminderEpochMillis &&
            a.recurrenceRule == b.recurrenceRule &&
            a.parentTaskId == b.parentTaskId && a.groupId == b.groupId &&
            a.templateId == b.templateId &&
            a.estimatedMinutes == b.estimatedMinutes &&
            a.plannedStartEpochMillis == b.plannedStartEpochMillis &&
            a.plannedDate == b.plannedDate && a.isSample == b.isSample
}
