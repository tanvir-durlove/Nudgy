package com.nextgentool.nudgy.ui.viewmodel

import android.app.Activity
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextgentool.nudgy.ads.ChatCapState
import com.nextgentool.nudgy.ads.ChatTurnCap
import com.nextgentool.nudgy.ads.RewardedAdGateway
import com.nextgentool.nudgy.ai.BrainDumpSession
import com.nextgentool.nudgy.ai.BrainDumpSplitter
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ai.ChatDraft
import com.nextgentool.nudgy.ai.ChatEngine
import com.nextgentool.nudgy.ai.ChatEngineOutcome
import com.nextgentool.nudgy.ai.ChatTurnState
import com.nextgentool.nudgy.ai.LlmConnectivity
import com.nextgentool.nudgy.ai.PillContext
import com.nextgentool.nudgy.ai.PillOption
import com.nextgentool.nudgy.ai.ProxyCap
import com.nextgentool.nudgy.ai.ProxyCapResult
import com.nextgentool.nudgy.ai.ProxyChatClient
import com.nextgentool.nudgy.ai.ProxyErrorKind
import com.nextgentool.nudgy.ai.ServerCapHolder
import com.nextgentool.nudgy.ai.TurnItem
import com.nextgentool.nudgy.ai.TurnItemKind
import com.nextgentool.nudgy.ai.UndoAction
import com.nextgentool.nudgy.ai.ClientIntentPreFilter
import com.nextgentool.nudgy.ai.ChatGuardrails
import com.nextgentool.nudgy.ai.DayPlanCommand
import com.nextgentool.nudgy.ai.DayPlanCommandParser
import com.nextgentool.nudgy.ai.DraftKind
import com.nextgentool.nudgy.ai.LlmConfigProvider
import com.nextgentool.nudgy.ai.LlmFallbackHandler
import com.nextgentool.nudgy.ai.LlmFallbackResult
import com.nextgentool.nudgy.ai.PreFilterResult
import com.nextgentool.nudgy.ai.PrefilterCommand
import com.nextgentool.nudgy.ai.ReplySoundPlayer
import com.nextgentool.nudgy.ai.SplitCommand
import com.nextgentool.nudgy.ai.SplitCommandParser
import com.nextgentool.nudgy.ai.SplitParent
import com.nextgentool.nudgy.ai.VoiceInput
import com.nextgentool.nudgy.ai.VoiceInputError
import com.nextgentool.nudgy.auth.AuthManager
import com.nextgentool.nudgy.auth.GroupAuth
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.ChatRepository
import com.nextgentool.nudgy.data.repository.GroupRepository
import com.nextgentool.nudgy.data.repository.MemoryRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences
import com.nextgentool.nudgy.domain.endOfDayMillis
import com.nextgentool.nudgy.domain.startOfDayMillis
import com.nextgentool.nudgy.domain.todayDateString
import com.nextgentool.nudgy.domain.usecase.DayPlanner
import com.nextgentool.nudgy.domain.usecase.PlanDayUseCase
import com.nextgentool.nudgy.ui.screens.ChatActionType
import com.nextgentool.nudgy.ui.components.NudgyToast
import com.nextgentool.nudgy.ui.screens.ChatMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/**
 * Sprint 3-0 — the Chat destination owns its state here; the screen
 * only renders it (same pattern as CalendarViewModel).
 *
 * Send pipeline (§8, S3-0 half):
 * 1. Guardrails FIRST ([ChatGuardrails.check]) — before the user's
 *    message is stored, before the prefilter, before anything is
 *    created. A refused message creates nothing and stores nothing
 *    (not even the user's own message — it must never reach the
 *    cloud), and costs no turn.
 * 2. Prefilter ([ClientIntentPreFilter.tryHandle]) — the single local
 *    instance, owned by this ViewModel (survives rotation). Its
 *    pending-clarification state is in-memory (@Volatile): a process
 *    death loses it, the question stays in history, and the user can
 *    retype — documented in the spec, accepted.
 * 3. Unhandled → the LLM fallback ([LlmFallbackHandler], S3-3): the
 *    cap chain (local cap → server counter → Gemini, central gate
 *    OFF by default) and the structured-output contract. A validated
 *    single task/event becomes a pending draft on the preview card —
 *    the same draft-then-confirm flow as the prefilter (only
 *    [confirmDraft] writes to the DB). Anything else is a plain-text
 *    reply. Offline / no-LLM-available / Gemini failure → the local
 *    fallback answer, and the local turn is refunded on failure.
 *    The thinking bubble shows the phase ("Thinking…" / "ভাবছি…")
 *    while the LLM call runs.
 *
 * Out of scope here, deliberately: the voice brain dump (continuous
 * listening) is S3-4 — [startVoice] is the v1 single utterance only.
 *
 * Sprint 3-4 — the voice brain dump (feature 19, Q3 = (a), Q9 = (a)):
 * the mic is a TOGGLE that opens a continuous listening session. The
 * recognizer stops after every utterance, so the session RESTARTS it
 * until the user taps Stop (or silence gives up after
 * [BrainDumpSession.MAX_SILENT_RESTARTS] restarts). Utterances
 * accumulate in the [BrainDumpSession] transcript; on Stop the
 * transcript is split by [BrainDumpSplitter] (sentence/line boundaries
 * + time-token conjunctions) and each piece goes through the prefilter
 * on its own. Pieces the local path cannot parse go to the LLM
 * fallback — only while it is available (Q1 = (a): BYOK or the central
 * gate open; central is OFF by default, so usually that means the
 * piece lands in the clarifying question instead). The result is ONE
 * combined preview card: all split drafts listed, one Confirm-all,
 * per-item remove before confirming. Discard creates nothing. Zero
 * drafts → the chat asks a clarifying question, creates nothing
 * silently. NOTHING is written to the DB before Confirm — only
 * [confirmBrainDump] writes, through [ClientIntentPreFilter.confirmDraft]
 * per draft, exactly like [confirmDraft]. Offline: local split + local
 * parse, no cap consumed. Real speech recognition is device-only; the
 * session state machine and the split/preview logic are tested here
 * with a fake [VoiceInput], the recognizer itself is not.
 *
 * Sprint 3-4 — the rewarded entry (spec §10.14): [chatCapState] is the
 * live [ChatTurnCap] snapshot (Remote Config limits via
 * [LlmConfigProvider]); the Chat route feeds it to the screen, so the
 * "+1 answer" offer appears when the 5 free turns are spent.
 * [watchRewardedAd] shows the preloaded ad through the
 * [RewardedAdGateway] and grants the +1 turn ONLY inside the reward
 * callback. Step 2-3 wired the ads init (MainActivity calls
 * NudgyAds.initialize and feeds the Remote Config rewarded unit id),
 * so a rewarded ad is preloaded in the real app — the offer, the
 * grant path and the retry path work end to end.
 *
 * Sprint 3-2 (Q2 = (a)) — draft-then-confirm: the prefilter never
 * saves directly. A creation returns [PreFilterResult.PendingDraft]
 * and the draft waits in [_pendingDraft] until the user confirms,
 * edits, or discards it on the preview card. Only [confirmDraft]
 * writes to the DB, through [ClientIntentPreFilter.confirmDraft].
 * The draft lives in this ViewModel, so it survives rotation; a
 * process death loses it (the preview question stays in history as
 * plain text and the user can retype — the same accepted loss as
 * pendingClarification in the prefilter). Sending a NEW message
 * abandons the pending draft: a stale draft must never be
 * confirmable after the user moved on.
 *
 * Sprint 3-5 (feature 20) — break a big task into subtasks. A split
 * command ("break this down" / "এই টাস্কটা ভেঙে দাও", optionally with
 * a title) is detected LOCALLY by [SplitCommandParser] before the
 * prefilter runs — the prefilter has no split branch, and the target
 * task must be resolved before the LLM is called (the split needs a
 * parent to attach to). Target resolution is local too: an exact
 * title match among the user's top-level tasks (one match → split;
 * none → "couldn't find"; several → list them and ask); a bare
 * "break this down" with no title asks which task — never a guess.
 * The split itself runs through [LlmFallbackHandler.handleSplit]
 * (the S3-3 cap chain + central gate, unchanged): a validated
 * `split_task` becomes a SUBTASK_SPLIT draft on the SAME preview
 * card as any other draft — only [confirmDraft] writes, through
 * [ClientIntentPreFilter.confirmDraft] → createSubtask per title.
 * A subtask can never be split (one level only): the title match
 * excludes subtasks, [startSplit] refuses a subtask id, and
 * confirmDraft re-checks — three backstops. LLM unavailable →
 * the handler's plain message + the manual path (detail sheet →
 * "Add subtask"), no turn spent. The detail sheet's "Break down"
 * button calls [startSplit] with the open task's id and navigates
 * here; the split starts at once, no typing needed.
 *
 * Sprint 3-6 (features 21 + 22) — plan the day, locally. A
 * day-plan command ("plan my day" / "দিনটা সাজাও", or "what should
 * I do first" / "দিনটা সাজিয়ে দাও") is detected LOCALLY by
 * [DayPlanCommandParser] before the prefilter runs — the
 * prefilter's old "Plan my day" summary (branch 8) is deleted in
 * S3-6: the phrase now really plans the day. Auto-schedule
 * proposes one focus slot per unplaced task (existing
 * findSuggestedFocusSlot + checkConflict; all-day events never
 * block; already-placed tasks are busy intervals, never moved)
 * as FOCUS_EVENT drafts on one combined preview card — only
 * [confirmPlan] writes, through [ClientIntentPreFilter.confirmDraft]
 * → blockFocusTime per draft. Priority answers with a NUMBERED
 * reply (overdue → due time → HIGH → conflict last, the scoring
 * visible on every line) + an Apply button: [applyPriorityOrder]
 * stamps the order through the Plan pick path (sequential
 * plannedStart via [PlanDayUseCase.assignPriorityStartTimes] +
 * updateTask, the same stamping PlanViewModel.startMyDay does) —
 * My Day sorts by plannedStart, so its order follows the reply.
 * Apply is not a creation, so it does not go through confirmDraft;
 * List/Board due-first sort is untouched (S1 locked).
 *
 * Sprint 3-7 (feature 23, Q6 = (a)) — Bengali voice + Bengali
 * natural language. The input bar carries an explicit EN/বাংলা
 * toggle ([voiceLanguage], [toggleVoiceLanguage]) — the user picks,
 * the app never auto-detects; the toggle's code ("en-US" / "bn-BD")
 * is what [startVoice] hears in, and it decides the reply language
 * for voice-driven flows. The bank grew three intents (SPLIT_TASK /
 * PLAN_DAY / PRIORITY_SORT, 241 entries, 6516 total) so the local
 * matcher parses the Bengali commands offline; the prefilter
 * returns them as [PreFilterResult.Command] and this ViewModel
 * routes each to its existing handler — a command phrasing the
 * parsers cannot read asks which task, never a guess. A command
 * piece inside a brain dump counts as skipped, never a task. The
 * priority Apply receipt answers in the command's language
 * ([_pendingPriorityIsBengali] rides with the pending order).
 *
 * Sound (§4.4): every assistant reply plays the short notification
 * sound ([ReplySoundPlayer]). [speak] is NEVER called from the chat
 * path — [isSpeaking] is a constant false, so the mascot never shows
 * its TALKING mood in chat. TTS stays dormant.
 */
/**
 * Sprint 3-7 (Q6 = (a)) — the explicit EN/বাংলা voice toggle. The
 * user picks the language; the app never auto-detects. [code] is the
 * SpeechRecognizer locale ("en-US" / "bn-BD"); [label] is what the
 * toggle chip in the input bar shows.
 */
enum class ChatVoiceLanguage(val code: String, val label: String) {
    ENGLISH("en-US", "EN"),
    BENGALI("bn-BD", "বাংলা")
}

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val chatRepository: ChatRepository,
    private val preFilter: ClientIntentPreFilter,
    private val taskRepository: TaskRepository,
    private val calendarRepository: CalendarRepository,
    // Sprint 3-4 — the voice seam: the ViewModel depends on
    // [VoiceInput], not the concrete manager, so the brain-dump
    // restart loop is testable with a fake recognizer.
    private val voiceInput: VoiceInput,
    private val replySoundPlayer: ReplySoundPlayer,
    // Sprint 3-3 — the LLM fallback (cap chain + central gate +
    // structured output). Constructor-injected; tests pass a handler
    // built on fakes.
    private val llmFallbackHandler: LlmFallbackHandler,
    // Sprint 3-3 — user memories for the Gemini system prompt (v1
    // passed them too). Read once per LLM call; a read failure means
    // no memories, never a failed send.
    private val memoryRepository: MemoryRepository,
    // Sprint 3-4 — the rewarded entry: the cap snapshot needs the
    // application context (ChatTurnCap's SharedPreferences) and the
    // live Remote Config limits; the ad itself goes through the
    // [RewardedAdGateway] seam (fake in tests, NudgyAds in prod).
    @ApplicationContext private val context: Context,
    private val llmConfigProvider: LlmConfigProvider,
    private val rewardedAdGateway: RewardedAdGateway,
    // Sprint 3-6 — Apply stamps the priority order through the
    // Plan pick path ([PlanDayUseCase.assignPriorityStartTimes]);
    // Hilt provides it (it has an @Inject constructor), tests pass
    // a plain instance.
    private val planDayUseCase: PlanDayUseCase,
    // Sprint 5 fix round 4 — the live-user seam (device test on
    // ci-803: tab ViewModels froze the uid captured at construction).
    // Nullable with a default on purpose (TodayViewModel precedent):
    // Hilt always injects the real seam in production (AuthModule
    // provides it); call sites that don't pass one keep the previous
    // frozen-uid behaviour.
    private val groupAuth: GroupAuth? = null,
    // Chat fix (2026-12-03) — the Chat Tip bubble is a one-time
    // onboarding hint: the persisted flag lives in the @Singleton
    // SettingsPreferences (SettingsModule provides it). Nullable
    // with a default on purpose (the groupAuth precedent): Hilt
    // always injects the real store in production; call sites that
    // don't pass one keep the old always-show Tip behaviour.
    private val settingsPreferences: SettingsPreferences? = null,
    // Batch 3 PR-3 — chat engine v2 seams. Nullable with defaults
    // (the groupAuth precedent): Hilt injects the real proxy client /
    // group repository / connectivity in production; older call sites
    // (flag off) never touch them.
    private val proxyChatClient: ProxyChatClient? = null,
    private val groupRepository: GroupRepository? = null,
    private val llmConnectivity: LlmConnectivity? = null,
    // Batch 4 PR-1 — the shared engine (TaskModule @Singleton):
    // Chat and Quick Add run the SAME instance. Nullable with a
    // default (the groupAuth precedent): Hilt always injects the
    // singleton in production; test call sites that build their
    // own proxy/group/connectivity seams keep the lazy
    // construction below, unchanged.
    private val injectedChatEngine: ChatEngine? = null,
    // Chat UX PR-1 (U8) — the shared server-cap holder: Hilt
    // injects the @Singleton Quick Add also reads/writes, so a
    // turn spent on either surface updates both numbers. The
    // default keeps manual test constructions working with a
    // private holder.
    private val capHolder: ServerCapHolder = ServerCapHolder()
) : ViewModel() {

    /**
     * Sprint 5 fix round 4 — the LIVE user (GroupsViewModel pattern,
     * PR #98). The fallback is the TaskRepository-derived user (blank
     * display name); the auth flow overrides it the moment it emits a
     * signed-in user. The equality guard cannot skip a real Google
     * sign-in: the fallback has a blank email while a real sign-in
     * always carries a non-blank one.
     */
    private val fallbackUser: NudgyUser = run {
        val uid = taskRepository.currentUserId()
        NudgyUser(
            uid = uid,
            displayName = "",
            email = "",
            isGuest = uid == AuthManager.GUEST_USER_ID
        )
    }
    private val userFlow = MutableStateFlow(fallbackUser)

    /** Live uid — read at call time so a sign-in flip is followed. */
    private val currentUserId: String get() = userFlow.value.uid

    /** The screen's `user` param. ChatScreen does not render it today;
     *  the value is kept honest anyway: the fallback carries no
     *  display name, and a signed-in user carries their real Google
     *  name — no name is ever invented here. It is a StateFlow now
     *  (Sprint 5 fix round 4) so the screen follows a sign-in flip
     *  instead of the uid frozen at construction. */
    val user: StateFlow<NudgyUser> = userFlow.asStateFlow()

    val messages: StateFlow<List<ChatMessage>> =
        userFlow.flatMapLatest { user ->
            chatRepository.observeMessages(user.uid)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    /** §4.4 — constant false in S3-0. The chat never speaks, so the
     *  mascot never shows TALKING. (The voice manager's isSpeaking is
     *  deliberately NOT exposed: it would only ever become true if
     *  speak() were called, and nothing on the chat path may call it.) */
    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    /** Thinking phase text for the screen's thinking bubble. S3-0 keeps
     *  the single default; S3-3 sets phases ("ভাবছি…", …) per step. */
    private val _thinkingText = MutableStateFlow("Nudgy is thinking...")
    val thinkingText: StateFlow<String> = _thinkingText.asStateFlow()

    val isListening: StateFlow<Boolean> = voiceInput.isListening

    /**
     * Sprint 3-7 (Q6 = (a)) — the explicit EN/বাংলা voice toggle.
     * The user picks the language; the app never auto-detects. The
     * toggle lives in the ViewModel (not the bar) so it survives
     * rotation and is shared by the sheet and the full chat (same
     * ViewModel), and so [startVoice] always hears in the picked
     * language.
     *
     * A10 — the choice now persists ([SettingsPreferences.KEY_VOICE_LANGUAGE]):
     * a stored choice wins; with nothing stored the app language
     * decides the default (Bengali UI -> Bengali voice), so a
     * Bengali-first user is not asked to flip the toggle on every
     * launch; with no preferences at all the default is English, as
     * before. The toggle still only flips in memory mid-session —
     * a running dump session keeps its language until the next one.
     */
    private val _voiceLanguage = MutableStateFlow(resolveInitialVoiceLanguage())
    val voiceLanguage: StateFlow<ChatVoiceLanguage> = _voiceLanguage.asStateFlow()

    private fun resolveInitialVoiceLanguage(): ChatVoiceLanguage {
        val prefs = settingsPreferences ?: return ChatVoiceLanguage.ENGLISH
        return when (prefs.voiceLanguageCode.value) {
            ChatVoiceLanguage.BENGALI.code -> ChatVoiceLanguage.BENGALI
            ChatVoiceLanguage.ENGLISH.code -> ChatVoiceLanguage.ENGLISH
            else -> if (prefs.language.value == SettingsPreferences.LANGUAGE_BENGALI) {
                ChatVoiceLanguage.BENGALI
            } else {
                ChatVoiceLanguage.ENGLISH
            }
        }
    }

    /** Flips the voice toggle EN <-> বাংলা, and persists the choice. */
    fun toggleVoiceLanguage() {
        _voiceLanguage.value = when (_voiceLanguage.value) {
            ChatVoiceLanguage.ENGLISH -> ChatVoiceLanguage.BENGALI
            ChatVoiceLanguage.BENGALI -> ChatVoiceLanguage.ENGLISH
        }
        settingsPreferences?.setVoiceLanguage(_voiceLanguage.value.code)
    }

    /**
     * A10 — true while a voice start is waiting on the language
     * availability check ([VoiceInput.checkLanguageSupported]). The
     * check is async in production (ordered broadcast) but
     * synchronous through the test fake; either way the session only
     * starts in the check's callback, once, and only while the start
     * is still wanted — a Stop tap in between ([stopVoice]) clears
     * the flag, so a late answer cannot open a session the user
     * already cancelled.
     *
     * The Boolean alone cannot tell two starts apart: Stop (or an
     * account reset) followed by a fresh start re-arms it, and the
     * OLD check's late answer would consume the new start and open
     * in the old language. [voiceStartRequestId] is the identity —
     * every accepted start captures a fresh id, Stop/reset bump it,
     * and a callback whose id no longer matches returns untouched.
     */
    private var voiceStartPending = false
    private var voiceStartRequestId = 0

    /** Sprint 3-4 — true while a brain-dump session is open. The mic
     *  button shows Stop while this is true even between utterances
     *  (the recognizer's [isListening] flickers false while the
     *  session restarts it). */
    private val _isBrainDumpActive = MutableStateFlow(false)
    val isBrainDumpActive: StateFlow<Boolean> = _isBrainDumpActive.asStateFlow()

    /** Sprint 3-4 — the transcript heard so far in the open session
     *  (the listening banner shows it, so the user sees what was
     *  heard). Empty outside a session. */
    private val _brainDumpTranscript = MutableStateFlow("")
    val brainDumpTranscript: StateFlow<String> = _brainDumpTranscript.asStateFlow()

    /** Sprint 3-4 — the pending brain-dump drafts (Q9 = (a)): one
     *  combined preview card, Confirm-all saves every item,
     *  per-item remove drops one. Mutually exclusive with
     *  [_pendingDraft]: a new message clears both. */
    private val _pendingBrainDumpDrafts = MutableStateFlow<List<ChatDraft>>(emptyList())
    val pendingBrainDumpDrafts: StateFlow<List<ChatDraft>> = _pendingBrainDumpDrafts.asStateFlow()

    /** The id of the assistant message the combined preview card is
     *  attached to (same pattern as [_pendingDraftMessageId]). */
    private val _pendingBrainDumpMessageId = MutableStateFlow<String?>(null)
    val pendingBrainDumpMessageId: StateFlow<String?> = _pendingBrainDumpMessageId.asStateFlow()

    /** Chat fix (2026-12-03) — whether the pending combined card
     *  came from a typed multi-item split (true) or a voice brain
     *  dump (false): the card header reads "Split" for the former,
     *  "Brain dump" for the latter. Set whenever the drafts are
     *  set; unread while the list is empty. */
    private val _pendingBrainDumpIsTypedSplit = MutableStateFlow(false)
    val pendingBrainDumpIsTypedSplit: StateFlow<Boolean> = _pendingBrainDumpIsTypedSplit.asStateFlow()

    /** Chat fix (2026-12-03) — the Chat Tip bubble is a one-time
     *  onboarding hint: true once the Tip has been shown on the
     *  Chat screen (the screen reports back through
     *  [markChatTipShown] when the visit ends). Without a
     *  SettingsPreferences the flag stays false, so the Tip shows
     *  as before. */
    val hasSeenChatTip: StateFlow<Boolean> =
        settingsPreferences?.hasSeenChatTip ?: MutableStateFlow(false)

    /** Marks the Chat Tip as shown (persisted): the screen calls
     *  this when a visit that displayed the Tip ends, so the next
     *  visit never renders it again. A no-op without a
     *  SettingsPreferences. */
    fun markChatTipShown() {
        settingsPreferences?.setHasSeenChatTip(true)
    }

    /** Sprint 3-6 — the pending day-plan drafts (feature 21, Q4 =
     *  (a)): one FOCUS_EVENT draft per proposed slot, one combined
     *  preview card, one Confirm-all (the brain-dump Q9 pattern).
     *  Mutually exclusive with [_pendingDraft] and
     *  [_pendingBrainDumpDrafts]: a new message clears all three. */
    private val _pendingPlanDrafts = MutableStateFlow<List<ChatDraft>>(emptyList())
    val pendingPlanDrafts: StateFlow<List<ChatDraft>> = _pendingPlanDrafts.asStateFlow()

    /** The id of the assistant message the day-plan preview card is
     *  attached to (same pattern as [_pendingBrainDumpMessageId]). */
    private val _pendingPlanMessageId = MutableStateFlow<String?>(null)
    val pendingPlanMessageId: StateFlow<String?> = _pendingPlanMessageId.asStateFlow()

    /** Sprint 3-6 — the pending priority order (feature 22, Q5 =
     *  (a)): task ids in priority order, waiting for the Apply
     *  button on the DAILY_PLAN reply. Null = no order pending. */
    private val _pendingPriorityOrder = MutableStateFlow<List<String>?>(null)
    val pendingPriorityOrder: StateFlow<List<String>?> = _pendingPriorityOrder.asStateFlow()

    /** Sprint 3-7 — whether the pending priority order came from a
     *  Bengali command, so [applyPriorityOrder]'s receipt answers
     *  in Bengali. Set with the order, cleared with it. */
    private val _pendingPriorityIsBengali = MutableStateFlow(false)

    /** The id of the assistant message the priority Apply card is
     *  attached to. */
    private val _pendingPriorityMessageId = MutableStateFlow<String?>(null)
    val pendingPriorityMessageId: StateFlow<String?> = _pendingPriorityMessageId.asStateFlow()

    /** Sprint 3-4 — the live cap snapshot for the rewarded entry
     *  (spec §10.14). Null until the first [refreshCapState]; the
     *  screen hides the offer while null. Refreshed after every send
     *  (an LLM turn may have been spent) and after a rewarded grant. */
    private val _chatCapState = MutableStateFlow<ChatCapState?>(null)
    val chatCapState: StateFlow<ChatCapState?> = _chatCapState.asStateFlow()

    /** Sprint 3-4 — the rewarded ad state, delegated to the gateway
     *  (NudgyAds in prod). The screen enables the "+1 answer" button
     *  while [rewardedAdReady], and offers a retry while
     *  [rewardedLoadError] is set. */
    val rewardedAdReady: StateFlow<Boolean> = rewardedAdGateway.isReady
    val rewardedLoadError: StateFlow<String?> = rewardedAdGateway.loadError

    /** Ads placement (D1) — the rewarded offer renders only while
     *  ads_enabled is on; refreshed with the cap snapshot. */
    private val _adsEnabled = MutableStateFlow(false)
    val adsEnabled: StateFlow<Boolean> = _adsEnabled.asStateFlow()

    // Batch 3 PR-3 — the ONE turn state machine (spec §2) for the
    // engine-v2 path. Idle on the old path.
    private val _chatTurnState = MutableStateFlow<ChatTurnState>(ChatTurnState.Idle)
    val chatTurnState: StateFlow<ChatTurnState> = _chatTurnState.asStateFlow()

    // Batch 3 PR-3 — server cap snapshot (ProxyCap straight from the
    // proxy, §4.1). Null until the first fetch/response; the local
    // ChatCapState above is only for the flag-off path. Chat UX
    // PR-1 (U8): the snapshot lives in the shared [capHolder] —
    // Quick Add writes the same flow, so this number can never go
    // stale behind a Quick Add turn again.
    val serverCapState: StateFlow<ProxyCap?> = capHolder.cap

    private val _chatEngineV2 = MutableStateFlow(false)
    val chatEngineV2: StateFlow<Boolean> = _chatEngineV2.asStateFlow()

    /** TIME pill (B5): task awaiting the screen's time picker. */
    private val _timePickTaskId = MutableStateFlow<String?>(null)
    val timePickTaskId: StateFlow<String?> = _timePickTaskId.asStateFlow()

    /** CREATE_SUBTASK pill (B9): parent task the NavHost should open. */
    private val _openTaskRequest = MutableStateFlow<TaskEntity?>(null)
    val openTaskRequest: StateFlow<TaskEntity?> = _openTaskRequest.asStateFlow()

    /**
     * Chat UX PR-3 (U6) — which past assistant message's stored
     * turn rows are expanded, if any. Session state only (never
     * persisted): it survives leaving and re-entering Chat in the
     * same session, exactly one history card is open at a time,
     * and an account flip clears it with the rest of the pending
     * chat state. The live turn's card is separate — it is always
     * open while its turn state lives.
     */
    private val _expandedHistoryMessageId =
        MutableStateFlow<String?>(null)
    val expandedHistoryMessageId: StateFlow<String?> =
        _expandedHistoryMessageId.asStateFlow()

    /** Three-dot / long-press on a past turn: open it, or close
     *  it if it is the one already open (U6). */
    fun toggleHistoryMessage(messageId: String) {
        _expandedHistoryMessageId.value =
            if (_expandedHistoryMessageId.value == messageId) {
                null
            } else {
                messageId
            }
    }

    /** Last engine-path user text — pill/Undo replies mirror its language. */
    private var lastEngineMessage: String = ""

    /**
     * Account generation: bumped on every account flip. Engine
     * operations capture it (with the uid) at start; a completion
     * whose generation no longer matches is dropped instead of
     * posting the previous account's reply/Undo into the new
     * account's chat. Resetting visible state alone cannot stop a
     * suspended turn from repopulating it.
     */
    private var accountGeneration: Int = 0

    /**
     * Cap fetch generation: bumped on account flip and flag-off,
     * so a cap fetch started before either drops its result. The
     * holder's own generation covers the cross-surface case (a
     * Quick Add turn landing while this fetch is in flight).
     */
    private var capSnapshotGeneration: Int = 0

    /** Uid the welcome seed was last requested for (U4 guard). */
    private var welcomeSeedRequestedFor: String? = null

    /** Generation owning [_isThinking]; a stale finally must not clear a newer busy. */
    private var busyGeneration: Int? = null

    private fun applyServerCap(cap: ProxyCap) {
        capHolder.update(cap)
    }

    private fun beginBusy(generation: Int): Boolean {
        if (_isThinking.value) return false
        _isThinking.value = true
        busyGeneration = generation
        return true
    }

    private fun endBusy(generation: Int) {
        if (busyGeneration == generation) {
            busyGeneration = null
            _isThinking.value = false
            flushQueuedVoice(generation)
        }
    }

    /**
     * Batch 3 PR-4 — one voice transcript waiting for the busy guard
     * (engine path only; the flag-off dump keeps its old concurrent
     * behaviour). A second finished dump replaces the first — the
     * newest words win, like a re-send. Cleared on account flip.
     */
    private var queuedVoiceTranscript: String? = null
    private var queuedVoiceGeneration: Int = -1

    /**
     * Batch 3 PR-4: a voice transcript that finished while a turn
     * was running was queued, never dropped — send it now that the
     * busy guard is free (same account only).
     */
    private fun flushQueuedVoice(generation: Int) {
        val queued = queuedVoiceTranscript ?: return
        if (queuedVoiceGeneration == generation &&
            generation == accountGeneration && !_isThinking.value
        ) {
            queuedVoiceTranscript = null
            // The turn that just finished may have published an
            // Undo the user never got to see: carry it into the
            // queued voice turn (merged), instead of the new send
            // silently discarding the recovery handle. The engine
            // route chosen when the transcript finished is kept
            // even if the flag flipped while it waited.
            val preserveUndo = currentUndo()
            viewModelScope.launch {
                sendInternal(
                    queued, isVoice = true,
                    preserveUndo = preserveUndo, forceEngineV2 = true
                )
            }
        }
    }

    private fun currentUndo(): UndoAction? = when (val state = _chatTurnState.value) {
        is ChatTurnState.Undoable -> state.undo
        is ChatTurnState.AwaitingPill -> state.undo
        else -> null
    }

    /**
     * Discarding an Undo permanently deletes the attachment files a
     * reversible delete was holding for it.
     */
    private fun discardCurrentUndo() {
        val undo = currentUndo() ?: return
        if (undo.restoreAttachments.isEmpty()) return
        viewModelScope.launch { chatEngine.discardUndo(undo) }
    }

    private val chatEngine: ChatEngine by lazy {
        injectedChatEngine ?: ChatEngine(
            context = context,
            taskRepository = taskRepository,
            calendarRepository = calendarRepository,
            groupRepository = groupRepository,
            proxyClient = proxyChatClient,
            connectivity = llmConnectivity,
            // §4.3 hook: production engine (TaskModule) wires this
            // to the interstitial trigger; this fallback exists
            // only when no engine is injected (tests), so no ad.
            onTurnCompleted = { }
        )
    }

    private fun engineV2Snapshot(): Boolean =
        runCatching { llmConfigProvider.current().chatEngineV2 }
            .getOrDefault(false)

    private fun appLanguage(): String =
        settingsPreferences?.language?.value ?: AppLocale.storedCode(context)

    /** The brain-dump session state machine (pure, no Android). One
     *  instance per ViewModel; [BrainDumpSession.start] resets it. */
    private val brainDumpSession = BrainDumpSession()

    /** The language the open dump session listens in ("en-US" today;
     *  the S3-7 toggle passes "bn-BD"). Decides the dump's reply
     *  language. Cleared when the session ends. */
    private var brainDumpLanguageCode: String = "en-US"

    /** S3-2 — the pending draft (Q2 = (a)). Set when the prefilter
     *  returns [PreFilterResult.PendingDraft]; cleared on Confirm,
     *  Discard, Edit-replace, or a new outgoing message. */
    private val _pendingDraft = MutableStateFlow<ChatDraft?>(null)
    val pendingDraft: StateFlow<ChatDraft?> = _pendingDraft.asStateFlow()

    /** The id of the assistant message the preview card is attached
     *  to. The card renders only on that message while a draft is
     *  pending; older preview messages stay as plain text. */
    private val _pendingDraftMessageId = MutableStateFlow<String?>(null)
    val pendingDraftMessageId: StateFlow<String?> = _pendingDraftMessageId.asStateFlow()

    init {
        // Sprint 5 fix round 4 — follow the LIVE user (same bug as
        // TodayViewModel on ci-803). On a flip, the new user's
        // welcome message is seeded (no-op when history exists) and
        // the messages flow re-subscribes via flatMapLatest.
        groupAuth?.let { auth ->
            viewModelScope.launch {
                auth.userState.collect { authUser ->
                    val newUser =
                        if (authUser == null || authUser.isGuest) fallbackUser else authUser
                    if (newUser == userFlow.value) return@collect
                    // A12 — the previous user's unfinished Q&A must not
                    // survive into the new user: clear the prefilter's
                    // pending clarification and every pending draft /
                    // plan / priority state BEFORE the new user takes
                    // over, so the new user's first message can never
                    // answer the old user's question. Chat history is
                    // NOT touched — it is per-user Room and flips via
                    // flatMapLatest on its own.
                    resetPendingChatState()
                    userFlow.value = newUser
                    // Engine path: the new user's server cap (a guest
                    // flip fetches nothing).
                    refreshCapState()
                    seedWelcomeMessage(newUser.uid)
                }
            }
        }
        // Seed the welcome message once (no-op when history exists).
        seedWelcomeMessage(currentUserId)
        // Sprint 3-4 — the rewarded entry starts from a fresh snapshot.
        refreshCapState()
    }

    /**
     * Chat UX PR-1 (U4) — the ONE welcome-seed path. Init and the
     * auth collector used to call the repository separately; both
     * seeing an empty history raced two greeting rows into Room.
     * Now both funnel here, a uid is seeded at most once per
     * consecutive stay on that account, and the repository's
     * deterministic id + IGNORE insert is the backstop.
     * displayName is "" until the Sprint 6 auth flow knows the
     * user's name — ChatRepository greets neutrally ("Hi! …") with
     * no name, never a hardcoded one.
     */
    private fun seedWelcomeMessage(uid: String) {
        if (welcomeSeedRequestedFor == uid) return
        welcomeSeedRequestedFor = uid
        viewModelScope.launch {
            val seeded = runCatching {
                chatRepository.checkAndSeedWelcomeMessage(uid, "")
            }.isSuccess
            // A failed seed may retry on the next flip back.
            if (!seeded && welcomeSeedRequestedFor == uid) {
                welcomeSeedRequestedFor = null
            }
        }
    }

    /** A12 — clears every piece of unfinished Q&A state when the uid
     *  changes (sign-out, sign-in, account delete → guest flip, in
     *  either direction). The prefilter's pending clarification is the
     *  dangerous one — a typed "হ্যাঁ" / "5 PM" would otherwise answer
     *  the previous user's question — and the pending draft / plan /
     *  priority states are the same Activity-scoped in-memory state.
     *  Chat history is deliberately NOT cleared: it lives in per-user
     *  Room and the old user gets it back on return. Mirrors the
     *  clearing [sendMessage] does for a new message. Runs on the
     *  userFlow collector (same viewModelScope as sendMessage), before
     *  [userFlow] takes the new value, so no message of the new user
     *  can be processed against the old pending state. */
    private fun resetPendingChatState() {
        preFilter.clearPendingClarification()
        _pendingDraft.value = null
        _pendingDraftMessageId.value = null
        _pendingBrainDumpDrafts.value = emptyList()
        _pendingBrainDumpMessageId.value = null
        _pendingBrainDumpIsTypedSplit.value = false
        _pendingPlanDrafts.value = emptyList()
        _pendingPlanMessageId.value = null
        _pendingPriorityOrder.value = null
        _pendingPriorityIsBengali.value = false
        _pendingPriorityMessageId.value = null
        // Batch 3 PR-3: pills/Undo and the previous user's server cap
        // must not survive an account flip either. The generation
        // bump also invalidates every in-flight engine operation, so
        // a late completion cannot repopulate this cleared state.
        discardCurrentUndo()
        queuedVoiceTranscript = null
        // An active recording belongs to the previous account: end
        // it and drop whatever was heard, so its transcript can
        // never land in the new account's chat (or reach the proxy
        // under the new account).
        voiceStartPending = false
        voiceStartRequestId++
        if (_isBrainDumpActive.value) {
            voiceInput.stopListening()
            brainDumpSession.stop()
            _isBrainDumpActive.value = false
            _brainDumpTranscript.value = ""
            brainDumpLanguageCode = "en-US"
        }
        accountGeneration++
        capSnapshotGeneration++
        busyGeneration = null
        _isThinking.value = false
        _chatTurnState.value = ChatTurnState.Idle
        // U8: the shared snapshot clears on flip — Quick Add's
        // number is the same flow, so it clears there too.
        capHolder.clear()
        _timePickTaskId.value = null
        _openTaskRequest.value = null
        // PR-3: the expanded history card belongs to the previous
        // account's messages — it must not point into the new one.
        _expandedHistoryMessageId.value = null
    }

    /** Sprint 3-4 — re-reads the cap counters (Remote Config limits).
     *  Cheap (SharedPreferences); called after every send and after a
     *  rewarded grant, so the offer never shows stale counts.
     *  Chat UX PR-1 (U8): also the Chat-entry backstop — the NavHost
     *  calls this when the Chat destination enters, so a cap spent
     *  on any other path reconciles on arrival (guest: no fetch). */
    fun refreshCapState() = refreshCapState(fetchServerCap = true)

    /**
     * Batch 3 PR-3 — flag on: the server snapshot is the only cap
     * truth (§4.1); the local ChatTurnCap is never read or written on
     * this path, and no fetch happens for a guest. Flag off: the
     * local snapshot exactly as before, zero proxy calls.
     * [fetchServerCap] is false after a send — the turn's own cap
     * snapshot already updated the state.
     */
    private fun refreshCapState(fetchServerCap: Boolean) {
        val config = runCatching { llmConfigProvider.current() }.getOrNull() ?: return
        _adsEnabled.value = config.adsEnabled
        _chatEngineV2.value = config.chatEngineV2
        if (config.chatEngineV2) {
            _chatCapState.value = null
            val guest = userFlow.value.isGuest ||
                currentUserId == AuthManager.GUEST_USER_ID
            if (fetchServerCap && !guest && proxyChatClient != null) {
                val accountGen = accountGeneration
                val capGen = capSnapshotGeneration
                val holderGen = capHolder.currentGeneration()
                viewModelScope.launch {
                    val fetched = chatEngine.fetchServerCap() ?: return@launch
                    // Drop a fetch that finishes after an account
                    // flip / flag-off (local generations) or after
                    // a newer snapshot landed on either surface
                    // (the holder generation, U8).
                    if (accountGen == accountGeneration &&
                        capGen == capSnapshotGeneration
                    ) {
                        capHolder.updateIfCurrent(holderGen, fetched)
                    }
                }
            }
        } else {
            // Flag off: no stale server cap, and any in-flight fetch
            // is invalidated.
            capSnapshotGeneration++
            capHolder.clear()
            _chatCapState.value = ChatTurnCap.snapshot(
                context, config.freeTurnsPerDay, config.maxRewardedTurnsPerDay
            )
        }
    }

    /**
     * The one send entry point (screen send button, quick-prompt pills,
     * suggestion chips, voice results — all funnel here).
     *
     * C1 backstop: blank input and a send while a reply is pending are
     * ignored — the screen disables its send button the same way, this
     * is the guard underneath it. A second prompt must never start a
     * second handleUserChat run (duplicate tasks / double-spent turns).
     */
    fun sendMessage(text: String) = sendInternal(text, isVoice = false)

    /**
     * Batch 3 PR-4 — voice transcripts enter through this same send
     * pipeline (guardrail → exact → guest → offline → proxy on the
     * engine path), carrying [isVoice] so the bubble reads
     * "YOU · VOICE". No separate pending card on the engine path.
     */
    private fun sendInternal(
        text: String,
        isVoice: Boolean,
        preserveUndo: UndoAction? = null,
        forceEngineV2: Boolean? = null
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _isThinking.value) return
        // Batch 3 PR-3: the flag is snapshotted once, at send start —
        // a mid-turn Remote Config flip applies from the next message.
        // Account + uid are captured with it: the whole turn is bound
        // to this account even if it flips mid-flight. A queued voice
        // transcript keeps the route it was accepted under
        // ([forceEngineV2]) instead of re-reading the flag.
        val engineV2 = forceEngineV2 ?: engineV2Snapshot()
        val generation = accountGeneration
        val uid = currentUserId
        val isGuest = userFlow.value.isGuest ||
            uid == AuthManager.GUEST_USER_ID
        // B4: suggestion pills the user just walked past count as
        // ignored — also when the flag just flipped off, so the old
        // pills/Undo never survive into a flag-off send.
        (_chatTurnState.value as? ChatTurnState.AwaitingPill)?.options
            ?.mapNotNull { it.pill.suggestionKind }?.distinct()
            ?.forEach { chatEngine.noteSuggestionIgnored(it) }
        if (preserveUndo == null) discardCurrentUndo()
        lastEngineMessage = trimmed
        _timePickTaskId.value = null
        _chatTurnState.value = if (engineV2) {
            ChatTurnState.Thinking
        } else {
            ChatTurnState.Idle
        }
        // Busy sets synchronously: a second send in the same frame
        // cannot slip past the guard before the launch runs.
        _isThinking.value = true
        busyGeneration = generation
        // S3-2: a new message abandons any pending draft.
        _pendingDraft.value = null
        _pendingDraftMessageId.value = null
        // S3-4: ... and any pending brain-dump card.
        _pendingBrainDumpDrafts.value = emptyList()
        _pendingBrainDumpMessageId.value = null
        _pendingBrainDumpIsTypedSplit.value = false
        // S3-6: ... and any pending day-plan card / priority order.
        _pendingPlanDrafts.value = emptyList()
        _pendingPlanMessageId.value = null
        _pendingPriorityOrder.value = null
        _pendingPriorityMessageId.value = null
        _pendingPriorityIsBengali.value = false
        viewModelScope.launch {
            try {
                when (val guard = ChatGuardrails.check(trimmed)) {
                    is ChatGuardrails.GuardResult.Refused -> {
                        // A4 — self-harm is the one exception to
                        // no-store: the message is a cry for help, not
                        // an instruction, so it is stored FIRST
                        // (Room-only, never the cloud) and the crisis
                        // reply follows it. Every other refusal stores
                        // nothing — the user's message stays out of
                        // history, as before.
                        if (guard.selfHarm) {
                            addMessage(
                                senderIsUser = true, text = trimmed,
                                isVoice = isVoice, uid = uid
                            )
                        }
                        if (generation == accountGeneration) {
                            val refusalId =
                                postAssistantMessage(guard.replyText, uid = uid)
                            // Re-check AFTER the post: the account can
                            // flip while the refusal reply is being
                            // saved, and the preserved Undo belongs
                            // to the previous account — it must not
                            // publish into the new account's state.
                            if (engineV2 && generation == accountGeneration) {
                                _chatTurnState.value = preserveUndo?.let {
                                    ChatTurnState.Undoable(refusalId, it)
                                } ?: ChatTurnState.Idle
                            } else if (generation != accountGeneration) {
                                chatEngine.discardUndo(preserveUndo)
                            }
                        }
                    }
                    ChatGuardrails.GuardResult.Allowed -> {
                        // The history BEFORE this message: the LLM must
                        // not see its own prompt twice (once as history,
                        // once as the current message). Read BEFORE the
                        // add — the Room flow updates asynchronously, so
                        // reading after would race.
                        // A4 — a stored self-harm message is never fed
                        // to the LLM: filter it out before taking the
                        // window, so the window stays full.
                        val historyBefore = messages.value
                            .filter { !(it.senderIsUser && ChatGuardrails.isSelfHarm(it.text)) }
                            .takeLast(6)
                            .map { it.text to it.senderIsUser }
                        addMessage(
                            senderIsUser = true, text = trimmed,
                            isVoice = isVoice, uid = uid
                        )
                        if (engineV2) {
                            // Batch 3 PR-3 router: exact → guest →
                            // offline → proxy, inside the engine. The
                            // split/day-plan/prefilter path below is
                            // the flag-off rollback, untouched.
                            handleEngineMessage(
                                trimmed, historyBefore, uid, generation,
                                isGuest, preserveUndo
                            )
                        } else {
                        // Sprint 3-5 — a split command is detected
                        // locally and never reaches the prefilter (it
                        // has no split branch): the target task is
                        // resolved first, then the LLM splits it. A
                        // pending clarification wins over the split
                        // check — the user's words may be its answer.
                        val splitCommand =
                            if (preFilter.hasPendingClarification()) null
                            else SplitCommandParser.parse(trimmed)
                        if (splitCommand != null) {
                            handleSplitCommand(splitCommand, trimmed, historyBefore)
                        } else {
                            // Sprint 3-6 — a day-plan command is detected
                            // locally and never reaches the prefilter (its
                            // old "Plan my day" summary, branch 8, is
                            // deleted in S3-6 — the phrase now really
                            // plans the day). A pending clarification
                            // wins over the day-plan check, like the
                            // split check above.
                            val dayPlanCommand =
                                if (preFilter.hasPendingClarification()) null
                                else DayPlanCommandParser.parse(trimmed)
                            when (dayPlanCommand) {
                                DayPlanCommand.AUTO_SCHEDULE ->
                                    handleAutoScheduleCommand(trimmed)
                                DayPlanCommand.PRIORITY ->
                                    handlePriorityCommand(trimmed)
                                null -> handlePrefilterMessage(trimmed, historyBefore)
                            }
                        }
                        }
                    }
                }
            } catch (e: Exception) {
                // §4.7 — the chat never dies on a send: a failed send
                // still answers, instead of leaving a spinner forever.
                // A stale-account completion posts nothing at all.
                if (generation == accountGeneration) {
                    val errorId = runCatching {
                        postAssistantMessage(
                            "Something went wrong — please try again.", uid = uid
                        )
                    }.getOrNull()
                    // Same re-check as the refusal branch: the
                    // account may have flipped while the error
                    // reply was being saved.
                    if (engineV2 && generation == accountGeneration) {
                        _chatTurnState.value =
                            if (preserveUndo != null && errorId != null) {
                                ChatTurnState.Undoable(errorId, preserveUndo)
                            } else {
                                ChatTurnState.Idle
                            }
                    } else if (generation != accountGeneration) {
                        chatEngine.discardUndo(preserveUndo)
                    }
                }
            } finally {
                endBusy(generation)
                if (generation == accountGeneration) {
                    // Back to the default phase text: the LLM phase
                    // ("Thinking…" / "ভাবছি…") applies to that send only.
                    _thinkingText.value = "Nudgy is thinking..."
                    // S3-4 — an LLM turn may have been spent: the cap
                    // snapshot (and the rewarded offer) must not go stale.
                    // Engine path: the response cap already landed; no
                    // extra fetch (and flag-off makes zero proxy calls).
                    refreshCapState(fetchServerCap = false)
                }
            }
        }
    }


    // ------------------------------------------------------------------
    // Batch 3 PR-3 — engine-v2 turn handling. The engine executes;
    // this ViewModel posts the reply and folds the outcome into the
    // ONE turn state. QuickChatSheet sends through the same path and
    // renders the same engine card (pills/Undo/plan) since PR-4.
    // ------------------------------------------------------------------

    private suspend fun handleEngineMessage(
        trimmed: String,
        historyBefore: List<Pair<String, Boolean>>,
        uid: String,
        generation: Int,
        isGuest: Boolean,
        preserveUndo: UndoAction? = null
    ) {
        val adsEnabled = runCatching { llmConfigProvider.current().adsEnabled }
            .getOrDefault(false)
        val outcome = chatEngine.handle(
            uid = uid,
            isGuest = isGuest,
            message = trimmed,
            historyBefore = historyBefore,
            appLanguage = appLanguage(),
            adsEnabled = adsEnabled
        )
        if (generation != accountGeneration) {
            // Account flipped mid-turn: the work belongs to the old
            // account; its reply/Undo/cap never land in the new one.
            chatEngine.discardUndo(outcome.undo)
            return
        }
        outcome.cap?.let { applyServerCap(it) }
        val planOnly = outcome.planRequested && outcome.undo == null &&
            outcome.turnItems.isEmpty() && outcome.pills.isEmpty()
        if (planOnly) {
            // Exact PLAN_DAY and proxy PLAN_DAY both land in the
            // existing day-plan flow (apply card = the apply pill).
            val planReplyId = handleAutoScheduleCommand(trimmed, uid)
            if (generation != accountGeneration) {
                _pendingPlanDrafts.value = emptyList()
                _pendingPlanMessageId.value = null
                return
            }
            val planMessageId = _pendingPlanMessageId.value
            _chatTurnState.value = when {
                planMessageId != null -> ChatTurnState.AwaitingPill(
                    planMessageId, emptyList(), undo = preserveUndo
                )
                preserveUndo != null -> ChatTurnState.Undoable(
                    // No plan card was proposed; keep the preserved
                    // Undo on the plan reply message.
                    planReplyId, preserveUndo
                )
                else -> ChatTurnState.Idle
            }
            return
        }
        postEngineOutcome(outcome, uid, generation, preserveUndo)
        if (outcome.planRequested && generation == accountGeneration) {
            handleAutoScheduleCommand(trimmed, uid)
            if (generation != accountGeneration) {
                _pendingPlanDrafts.value = emptyList()
                _pendingPlanMessageId.value = null
            }
        }
    }

    /**
     * Posts an engine outcome and sets the turn state from it.
     * [preserveUndo] is the originating turn's Undo when this outcome
     * is a suggestion-pill/time-pick follow-up: the two merge, so one
     * Undo still reverses the whole turn plus the pill edit.
     */
    private suspend fun postEngineOutcome(
        outcome: ChatEngineOutcome,
        uid: String,
        generation: Int,
        preserveUndo: UndoAction? = null
    ) {
        if (generation != accountGeneration) {
            chatEngine.discardUndo(outcome.undo)
            return
        }
        val mergedUndo = preserveUndo?.mergedWith(outcome.undo) ?: outcome.undo
        // Chat UX PR-3 (U5): the rows are stored WITH the message,
        // so this turn stays re-openable after the live card is
        // gone. The flag is re-checked at WRITE time, not only at
        // send start: a turn accepted flag-on (or a queued voice
        // transcript) that lands after a rollback flip still
        // finishes and keeps its Undo, but writes no turnItems —
        // flag-off means no durable history write (U7; CodeRabbit
        // PR #276). Same gate as the plan receipt below.
        val messageId = postAssistantMessage(
            outcome.replyText, uid = uid,
            turnItems = if (engineV2Snapshot()) {
                outcome.turnItems
            } else {
                emptyList()
            }
        )
        if (generation != accountGeneration) {
            chatEngine.discardUndo(mergedUndo)
            return
        }
        _chatTurnState.value = when {
            outcome.pills.isNotEmpty() || outcome.turnItems.isNotEmpty() ->
                ChatTurnState.AwaitingPill(
                    messageId = messageId,
                    options = outcome.pills,
                    turnItems = outcome.turnItems,
                    undo = mergedUndo
                )
            mergedUndo != null ->
                ChatTurnState.Undoable(messageId, mergedUndo, outcome.turnItems)
            else -> ChatTurnState.Idle
        }
    }

    /**
     * A pill tap on ChatScreen. Clarify answers go back as a new
     * message (a real proxy turn, §2.3 A); sign-in/rewarded/open-task/
     * time-picker are screen-owned; the rest execute locally in the
     * engine with no cap cost, under the shared busy guard so a new
     * turn cannot start (and be overwritten) mid-pill.
     */
    fun onChatPillTap(option: PillOption, activity: Activity? = null) {
        when (val pillContext = option.context) {
            is PillContext.ClarifyAnswer -> {
                if (_isThinking.value) return
                discardCurrentUndo()
                _chatTurnState.value = ChatTurnState.Idle
                sendMessage(pillContext.label)
            }
            PillContext.SignIn -> {
                activity?.let { groupAuth?.signIn(it, viewModelScope) }
            }
            PillContext.Rewarded -> {
                if (_isThinking.value) return
                activity?.let { watchRewardedAd(it) }
            }
            is PillContext.OpenTask -> {
                val generation = accountGeneration
                viewModelScope.launch {
                    val task = runCatching {
                        taskRepository.getTaskById(pillContext.taskId)
                    }.getOrNull()
                    if (generation == accountGeneration) {
                        _openTaskRequest.value = task
                    }
                }
            }
            is PillContext.PickTime -> {
                if (_isThinking.value) return
                _timePickTaskId.value = pillContext.taskId
            }
            else -> {
                val generation = accountGeneration
                val uid = currentUserId
                if (!beginBusy(generation)) return
                val priorState = _chatTurnState.value
                val preserveUndo = currentUndo()
                _chatTurnState.value = ChatTurnState.Thinking
                viewModelScope.launch {
                    try {
                        val outcome = chatEngine.executePill(
                            uid = uid,
                            context = pillContext,
                            appLanguage = appLanguage(),
                            messageForLanguage = lastEngineMessage
                        )
                        if (outcome != null) {
                            postEngineOutcome(
                                outcome, uid, generation, preserveUndo
                            )
                        } else if (generation == accountGeneration) {
                            _chatTurnState.value = priorState
                        }
                    } catch (e: Exception) {
                        if (generation == accountGeneration) {
                            // The pill failed; the originating turn's
                            // pills/Undo are still valid — restore them.
                            _chatTurnState.value = priorState
                            runCatching {
                                postAssistantMessage(
                                    "Something went wrong — please try again.",
                                    uid = uid
                                )
                            }
                        }
                    } finally {
                        endBusy(generation)
                    }
                }
            }
        }
    }

    /** TIME pill picker result (B5): deterministic local edit. */
    fun onEngineTimePicked(hour: Int, minute: Int) {
        val taskId = _timePickTaskId.value ?: return
        val generation = accountGeneration
        val uid = currentUserId
        if (!beginBusy(generation)) return
        _timePickTaskId.value = null
        val priorState = _chatTurnState.value
        val preserveUndo = currentUndo()
        _chatTurnState.value = ChatTurnState.Thinking
        viewModelScope.launch {
            try {
                val outcome = chatEngine.applyPickedTime(
                    uid = uid,
                    taskId = taskId,
                    hour = hour,
                    minute = minute,
                    appLanguage = appLanguage(),
                    messageForLanguage = lastEngineMessage
                )
                postEngineOutcome(outcome, uid, generation, preserveUndo)
            } catch (e: Exception) {
                if (generation == accountGeneration) {
                    _chatTurnState.value = priorState
                }
            } finally {
                endBusy(generation)
            }
        }
    }

    fun onEngineTimePickDismissed() {
        _timePickTaskId.value = null
    }

    fun clearOpenTaskRequest() {
        _openTaskRequest.value = null
    }

    /**
     * Chat UX PR-2 — a result-card row tap: open the live task
     * through the same [openTaskRequest] path the CREATE_SUBTASK
     * pill uses (the NavHost navigates to Tasks and opens its
     * detail sheet, where edit/delete live). The row is a
     * snapshot; the task is re-read here, and only this account's
     * personal task opens.
     *
     * Chat UX PR-3 (U7): a row whose task has since been deleted
     * (the common past-turn case) now says so honestly — a toast,
     * no crash, no fake detail — instead of silently doing
     * nothing. Same for a row that no longer belongs to this
     * account: from here it is equally gone.
     */
    fun onTurnItemClick(item: TurnItem) {
        if (!item.openable) return
        val taskId = item.id ?: return
        val generation = accountGeneration
        val uid = currentUserId
        viewModelScope.launch {
            val task = runCatching {
                taskRepository.getTaskById(taskId)
            }.getOrNull()?.takeIf {
                it.userId == uid && it.groupId == null
            }
            if (generation != accountGeneration) return@launch
            if (task != null) {
                _openTaskRequest.value = task
            } else {
                NudgyToast.show(
                    AppLocale.wrap(context, appLanguage())
                        .getString(R.string.chat_history_task_gone)
                )
            }
        }
    }

    /** Undo tap: reverses the whole turn, locally, no cap (§2.1). */
    fun onChatUndoTap() {
        if (_isThinking.value) return
        val undo = currentUndo() ?: return
        val generation = accountGeneration
        val uid = currentUserId
        if (!beginBusy(generation)) return
        // Cleared synchronously: a double tap cannot undo twice.
        _chatTurnState.value = ChatTurnState.Idle
        viewModelScope.launch {
            try {
                val result = runCatching { chatEngine.undoDetailed(uid, undo) }
                    .getOrNull()
                if (generation != accountGeneration) {
                    chatEngine.discardUndo(result?.remaining ?: undo)
                    return@launch
                }
                val lang = chatEngine.detectLanguage(
                    lastEngineMessage, appLanguage()
                )
                val messageId = postAssistantMessage(
                    chatEngine.text(
                        lang,
                        if (result?.success == true) {
                            R.string.chat_engine_undone
                        } else {
                            R.string.chat_engine_undo_failed
                        }
                    ),
                    uid = uid
                )
                if (generation != accountGeneration) {
                    chatEngine.discardUndo(result?.remaining ?: undo)
                    return@launch
                }
                // Pieces that could not reverse stay undoable on the
                // receipt — the recovery handle is never dropped
                // before knowing what succeeded.
                val remaining = result?.remaining
                    ?: if (result == null) undo else null
                _chatTurnState.value = if (remaining != null) {
                    ChatTurnState.Undoable(messageId, remaining)
                } else {
                    ChatTurnState.Idle
                }
            } finally {
                endBusy(generation)
            }
        }
    }

    /**
     * The prefilter half of a send (extracted from [sendMessage] for
     * the Sprint 3-5 split branch — behaviour unchanged): the local
     * parse first; a creation waits as a pending draft, a handled
     * command answers at once, Unhandled goes to the LLM fallback.
     */
    private suspend fun handlePrefilterMessage(
        trimmed: String,
        historyBefore: List<Pair<String, Boolean>>
    ) {
        val today = startOfDayMillis(System.currentTimeMillis())
        val todayTasks = runCatching {
            taskRepository.getAllTasksOnce(currentUserId)
                .filter { it.dueDateEpochMillis in today..endOfDayMillis(today) }
        }.getOrDefault(emptyList())
        val events = runCatching {
            calendarRepository.observeEventsForDay(currentUserId, today).first()
        }.getOrDefault(emptyList())
        val result = runCatching {
            preFilter.tryHandle(currentUserId, trimmed, todayTasks, events)
        }.getOrNull()
        when (result) {
            // S3-2: a creation parsed but NOT saved — the draft waits
            // for Confirm / Edit / Discard. Chat fix (2026-12-03):
            // a multi-piece message splits into the combined card
            // instead ([tryPostTypedSplit]); a single piece, or a
            // split that yields no draft, keeps this single-draft
            // path — a creation is never lost.
            is PreFilterResult.PendingDraft -> {
                if (!tryPostTypedSplit(trimmed, todayTasks, events, historyBefore)) {
                    postSingleDraft(result)
                }
            }
            is PreFilterResult.Handled -> {
                // Chat fix (2026-12-03): a bare-hour / no-time
                // clarification on a multi-piece message splits the
                // same way — the pieces with a time become drafts,
                // the bare-hour pieces land in the unresolved note
                // (tryPostTypedSplit restores the clarification when
                // the split yields no draft).
                val splitPosted = preFilter.hasPendingClarification() &&
                    BrainDumpSplitter.split(trimmed).size > 1 &&
                    tryPostTypedSplit(
                        trimmed, todayTasks, events, historyBefore,
                        restoreClarification = true
                    )
                if (!splitPosted) postHandled(result)
            }
            // Unhandled (small talk, questions, anything the local
            // rules cannot parse) → the LLM fallback (S3-3): cap chain
            // → Gemini → validated draft or plain-text reply.
            is PreFilterResult.Unhandled ->
                handleLlmFallback(trimmed, historyBefore)
            // Sprint 3-7 — a recognised Sprint 3 command: route it to
            // the same handler the typed-message parsers reach. A
            // split the parsers cannot read (a bank-only phrasing)
            // asks which task — never a guess, never a creation.
            is PreFilterResult.Command -> when (result.command) {
                PrefilterCommand.SPLIT_TASK -> {
                    val split = SplitCommandParser.parse(result.prompt)
                        ?: SplitCommand(null)
                    handleSplitCommand(split, result.prompt, historyBefore)
                }
                PrefilterCommand.PLAN_DAY ->
                    handleAutoScheduleCommand(result.prompt)
                PrefilterCommand.PRIORITY_SORT ->
                    handlePriorityCommand(result.prompt)
            }
            // The prefilter itself failed: the old behaviour — a local
            // fallback answer, no LLM call, no turn spent.
            null -> postAssistantMessage(
                llmFallbackHandler.localFallbackReply(trimmed)
            )
        }
    }

    /** S3-2 — posts the single pending draft's preview card. */
    private suspend fun postSingleDraft(result: PreFilterResult.PendingDraft) {
        _pendingDraft.value = result.draft
        val messageId = postAssistantMessage(
            text = result.previewText,
            actionType = ChatActionType.DRAFT_PREVIEW,
            quickSuggestions = result.quickSuggestions
        )
        _pendingDraftMessageId.value = messageId
    }

    /** Posts a Handled result as a plain assistant message. */
    private suspend fun postHandled(result: PreFilterResult.Handled) {
        postAssistantMessage(
            text = result.responseText,
            actionType = result.actionType,
            task = result.createdTask,
            event = result.createdEvent,
            focusStartMillis = result.focusStartMillis,
            focusEndMillis = result.focusEndMillis,
            focusDurationMinutes = result.focusDurationMinutes,
            quickSuggestions = result.quickSuggestions
        )
    }

    /** What one piece-loop run produced. */
    private data class PieceLoopOutcome(
        val drafts: List<ChatDraft>,
        val unresolved: List<String>,
        val unparsed: Int,
        val skipped: Int
    )

    /**
     * The per-piece parse loop, shared by the voice brain dump
     * ([processBrainDump]) and the typed multi-item split
     * ([tryPostTypedSplit]) — one implementation, so both paths
     * agree on what a piece becomes:
     * - PendingDraft → collected into the combined preview.
     * - Handled → not a creation (a query, a proposal, or a
     *   non-creation command such as "clear completed tasks" — which
     *   the prefilter executes at once, as in a typed message; the
     *   Confirm gate covers CREATIONS, not commands). Counted as
     *   skipped, not a draft.
     * - a stored pending clarification (bare hour, schedule with no
     *   time) → the piece is recorded as unresolved with the
     *   prefilter's own question text, and the clarification is
     *   cleared so the NEXT piece is not eaten as its answer.
     * - Unhandled → the LLM fallback while it is available; a Draft
     *   is collected, a Reply is unparsed, and a Capped result stops
     *   further LLM attempts for this run (the day's turns are
     *   spent — the rest stay unparsed instead of burning turns).
     * Nothing is written to the DB here — only the confirm paths
     * write.
     */
    private suspend fun collectPieces(
        pieces: List<String>,
        todayTasks: List<TaskEntity>,
        events: List<CalendarEventEntity>,
        historyBefore: List<Pair<String, Boolean>>
    ): PieceLoopOutcome {
        val drafts = mutableListOf<ChatDraft>()
        val unresolved = mutableListOf<String>()
        var unparsed = 0
        var skipped = 0
        var llmCapped = false
        for (piece in pieces) {
            val result = runCatching {
                preFilter.tryHandle(currentUserId, piece, todayTasks, events)
            }.getOrNull()
            when (result) {
                is PreFilterResult.PendingDraft -> drafts += result.draft
                // Sprint 3-7 — a command piece ("দিনটা সাজাও" spoken
                // mid-dump): it is not a task, and executing a
                // day-plan mid-dump would surprise the user — count
                // it as skipped, like any other non-creation Handled
                // piece.
                is PreFilterResult.Command -> skipped++
                is PreFilterResult.Handled -> {
                    if (preFilter.hasPendingClarification()) {
                        unresolved += result.responseText
                        preFilter.clearPendingClarification()
                    } else {
                        skipped++
                    }
                }
                is PreFilterResult.Unhandled -> {
                    if (llmCapped) {
                        unparsed++
                    } else {
                        when (val llm = runLlmFallback(piece, historyBefore)) {
                            is LlmFallbackResult.Draft -> drafts += llm.draft
                            is LlmFallbackResult.Capped -> {
                                llmCapped = true
                                unparsed++
                            }
                            is LlmFallbackResult.Reply -> unparsed++
                        }
                    }
                }
                null -> unparsed++
            }
        }
        return PieceLoopOutcome(drafts, unresolved, unparsed, skipped)
    }

    /**
     * Chat fix (2026-12-03) — the typed multi-item split: a typed
     * message that splits into several pieces runs the piece loop
     * and posts ONE combined preview card (the brain-dump card,
     * headed "Split"). Returns true when a card was posted (the
     * caller posts nothing more); false when the caller should keep
     * the single-message behaviour — a single piece, or a split
     * that yields no draft. With [restoreClarification] the stored
     * clarification is restored when the split yields no draft (the
     * loop clears it per piece); without it there is nothing to
     * restore. Never writes to the DB — only the confirm paths do.
     */
    private suspend fun tryPostTypedSplit(
        trimmed: String,
        todayTasks: List<TaskEntity>,
        events: List<CalendarEventEntity>,
        historyBefore: List<Pair<String, Boolean>>,
        restoreClarification: Boolean = false
    ): Boolean {
        val pieces = BrainDumpSplitter.split(trimmed)
        if (pieces.size < 2) return false
        val outcome = collectPieces(pieces, todayTasks, events, historyBefore)
        if (outcome.drafts.isEmpty()) {
            if (restoreClarification) {
                // The loop cleared the stored clarification per
                // piece; re-running the whole message restores it.
                runCatching { preFilter.tryHandle(currentUserId, trimmed, todayTasks, events) }
            }
            return false
        }
        _pendingDraft.value = null
        _pendingDraftMessageId.value = null
        _pendingBrainDumpDrafts.value = outcome.drafts
        _pendingBrainDumpIsTypedSplit.value = true
        val isBengali = trimmed.any { it in '\u0980'..'\u09FF' }
        val previewText = buildBrainDumpPreviewText(
            outcome.drafts, outcome.unresolved, outcome.unparsed, outcome.skipped,
            isBengali, isTypedSplit = true
        )
        val messageId = postAssistantMessage(
            text = previewText,
            actionType = ChatActionType.DRAFT_PREVIEW
        )
        _pendingBrainDumpMessageId.value = messageId
        return true
    }

    /**
     * Sprint 3-5 — title lookup for a split command. An exact
     * contains-match wins; a Bengali command usually names the task
     * with its definite suffix ("পার্টির আয়োজনটা" — the arrangement)
     * while the stored title has none ("পার্টির আয়োজন"), so a miss
     * retries with a trailing টা/টি stripped. A stored title that
     * keeps its suffix still matches on the exact pass first.
     */
    private fun matchSplitTitle(tasks: List<TaskEntity>, title: String): List<TaskEntity> {
        val exact = tasks.filter { it.title.contains(title, ignoreCase = true) }
        if (exact.isNotEmpty()) return exact
        val stripped = title.removeSuffix("টা").removeSuffix("টি")
        if (stripped == title) return emptyList()
        return tasks.filter { it.title.contains(stripped, ignoreCase = true) }
    }

    /**
     * Sprint 3-5 — a typed split command. The target is resolved
     * LOCALLY (no LLM call, no turn) before anything is split:
     * - a named title: exactly one top-level match → split it; none →
     *   "couldn't find"; several → list them and ask which one.
     * - no title ("break this down"): ask which task — never guess.
     * - a title that only matches subtasks → the one-level refusal
     *   (a subtask has no subtasks of its own).
     * Nothing is created here — [runSplitFor] only ever produces a
     * preview draft, and only Confirm saves it.
     */
    private suspend fun handleSplitCommand(
        split: SplitCommand,
        prompt: String,
        historyBefore: List<Pair<String, Boolean>>
    ) {
        val isBengali = prompt.any { it in '\u0980'..'\u09FF' }
        val title = split.targetTitle
        if (title == null) {
            postAssistantMessage(
                if (isBengali) "কোন টাস্কটা ভেঙে দেব? টাইটেলসহ বলো — যেমন \"পার্টির আয়োজনটা ভেঙে দাও\"।"
                else "Which task should I break down? Say it with the title — e.g. \"break down Plan party\"."
            )
            return
        }
        val allTasks = runCatching { taskRepository.getAllTasksOnce(currentUserId) }
            .getOrDefault(emptyList())
        val titled = matchSplitTitle(allTasks, title)
        val topLevel = titled.filter {
            it.parentTaskId == null && !it.isCompleted
        }
        when {
            topLevel.size == 1 -> runSplitFor(topLevel.single(), prompt, historyBefore)
            topLevel.size > 1 -> {
                val listed = topLevel.take(5).joinToString("\n") { "• ${it.title}" }
                postAssistantMessage(
                    if (isBengali) {
                        "\"${title}\" নামে ${topLevel.size}টা টাস্ক পেয়েছি:\n$listed\nকোনটা ভেঙে দেব?"
                    } else {
                        "I found ${topLevel.size} tasks matching \"$title\":\n$listed\nWhich one should I break down?"
                    }
                )
            }
            else -> {
                val subtaskMatch = titled.any { it.parentTaskId != null }
                postAssistantMessage(
                    when {
                        subtaskMatch -> if (isBengali) {
                            "\"${title}\" নিজেই একটা subtask — subtask-কে আর ভাগ করা যায় না।"
                        } else {
                            "\"$title\" is already a subtask — subtasks can't be split further."
                        }
                        else -> if (isBengali) {
                            "\"${title}\" নামে কোনো টাস্ক পেলাম না — টাইটেলটা ঠিক করে আবার বলো।"
                        } else {
                            "I couldn't find a task called \"$title\" — check the title and try again."
                        }
                    }
                )
            }
        }
    }

    /**
     * Sprint 3-5 — the LLM split for a KNOWN parent (from a typed
     * command or the detail sheet). The thinking phase shows while the
     * cap chain / Gemini call runs; a validated split becomes the SAME
     * pending draft any other creation produces (preview card →
     * Confirm / Discard / per-item remove); a reply or a capped
     * answer is posted as a plain assistant message. The DB is never
     * touched here — only [confirmDraft] writes.
     */
    private suspend fun runSplitFor(
        parent: TaskEntity,
        prompt: String,
        historyBefore: List<Pair<String, Boolean>>
    ) {
        val isBengali = prompt.any { it in '\u0980'..'\u09FF' }
            || parent.title.any { it in '\u0980'..'\u09FF' }
        _thinkingText.value = if (isBengali) "ভাবছি…" else "Thinking…"
        val memories = runCatching {
            memoryRepository.getMemories(currentUserId).map { it.content }
        }.getOrDefault(emptyList())
        when (val llm = llmFallbackHandler.handleSplit(
            userId = currentUserId,
            parent = SplitParent(parent.id, parent.title, parent.dueDateEpochMillis),
            prompt = prompt,
            recentHistory = historyBefore,
            userMemories = memories
        )) {
            is LlmFallbackResult.Reply -> postAssistantMessage(llm.text)
            is LlmFallbackResult.Capped -> postAssistantMessage(llm.text)
            is LlmFallbackResult.Draft -> {
                _pendingDraft.value = llm.draft
                val messageId = postAssistantMessage(
                    text = llm.previewText,
                    actionType = ChatActionType.DRAFT_PREVIEW
                )
                _pendingDraftMessageId.value = messageId
            }
        }
    }

    /**
     * Sprint 3-5 — the detail sheet's "Break down" button. The split
     * starts at once for the open task (no typing needed) and the
     * caller navigates here, where the preview card appears. A second
     * tap while a split is running is a no-op (same C1 backstop as a
     * send while thinking). A missing task or a subtask id answers
     * with a plain message — no LLM call, no turn.
     */
    fun startSplit(taskId: String) {
        if (_isThinking.value) return
        viewModelScope.launch {
            _isThinking.value = true
            try {
                val parent = runCatching { taskRepository.getTaskById(taskId) }.getOrNull()
                when {
                    parent == null -> postAssistantMessage(
                        // Sprint 3-7 — no parent title to read the
                        // language from, so the voice toggle (the
                        // user's explicit chat-language choice) decides.
                        if (_voiceLanguage.value == ChatVoiceLanguage.BENGALI) {
                            "ওই টাস্কটা আর পেলাম না।"
                        } else {
                            "I couldn't find that task anymore."
                        }
                    )
                    parent.parentTaskId != null -> postAssistantMessage(
                        if (parent.title.any { it in '\u0980'..'\u09FF' }) {
                            "এটা নিজেই একটা subtask — subtask-কে আর ভাগ করা যায় না।"
                        } else {
                            "That's already a subtask — subtasks can't be split further."
                        }
                    )
                    else -> {
                        val historyBefore = messages.value.takeLast(6)
                            .map { it.text to it.senderIsUser }
                        runSplitFor(parent, "Break down \"${parent.title}\"", historyBefore)
                    }
                }
            } catch (e: Exception) {
                runCatching { postAssistantMessage("Something went wrong — please try again.") }
            } finally {
                _isThinking.value = false
                _thinkingText.value = "Nudgy is thinking..."
                refreshCapState()
                flushQueuedVoice(accountGeneration)
            }
        }
    }

    /**
     * Sprint 3-5 — per-item remove on the split preview card: drops
     * one subtask before Confirm (the brain-dump card's Q9 pattern,
     * on the single pending draft). Removing the last item clears the
     * card and posts the same note as Discard — nothing was created.
     * A remove with no split draft pending is a no-op.
     */
    fun removeSplitSubtask(index: Int) {
        val draft = _pendingDraft.value ?: return
        if (draft.kind != DraftKind.SUBTASK_SPLIT) return
        if (index !in draft.subtaskTitles.indices) return
        val remaining = draft.subtaskTitles.toMutableList().also { it.removeAt(index) }
        if (remaining.isEmpty()) {
            _pendingDraft.value = null
            _pendingDraftMessageId.value = null
            viewModelScope.launch {
                postAssistantMessage(
                    if (draft.isBengali) "ঠিক আছে, কিছু তৈরি করিনি — ড্রাফটটা বাতিল করেছি।"
                    else "No problem — I discarded the draft, nothing was created."
                )
            }
        } else {
            _pendingDraft.value = draft.copy(subtaskTitles = remaining)
        }
    }

    /**
     * Sprint 3-3 — the Unhandled branch: the LLM fallback. The thinking
     * bubble shows the phase while the cap chain / Gemini call runs.
     * A validated draft becomes the SAME pending draft the prefilter
     * produces (preview card → Confirm / Edit / Discard); a reply or a
     * capped answer is posted as a plain assistant message. The DB is
     * never touched here — only [confirmDraft] writes.
     */
    private suspend fun handleLlmFallback(
        prompt: String,
        historyBefore: List<Pair<String, Boolean>>
    ) {
        when (val llm = runLlmFallback(prompt, historyBefore)) {
            is LlmFallbackResult.Reply -> postAssistantMessage(llm.text)
            is LlmFallbackResult.Capped -> postAssistantMessage(llm.text)
            is LlmFallbackResult.Draft -> {
                _pendingDraft.value = llm.draft
                val messageId = postAssistantMessage(
                    text = llm.previewText,
                    actionType = ChatActionType.DRAFT_PREVIEW
                )
                _pendingDraftMessageId.value = messageId
            }
        }
    }

    /**
     * Sprint 3-4 — the LLM fallback WITHOUT posting: the brain dump
     * runs it per unparsed piece and collects the Drafts into ONE
     * combined card instead of posting one message per piece. The
     * thinking phase text is set here (S3-3 behaviour, shared).
     */
    private suspend fun runLlmFallback(
        prompt: String,
        historyBefore: List<Pair<String, Boolean>>
    ): LlmFallbackResult {
        val isBengali = prompt.any { it in '\u0980'..'\u09FF' }
        _thinkingText.value = if (isBengali) "ভাবছি…" else "Thinking…"
        val memories = runCatching {
            memoryRepository.getMemories(currentUserId).map { it.content }
        }.getOrDefault(emptyList())
        return llmFallbackHandler.handleUnhandled(currentUserId, prompt, historyBefore, memories)
    }

    /** Focus proposal "Block Time" button (ChatScreen action card 2).
     *  Writes the focus event, then marks the proposal message done so
     *  the card flips to "Scheduled". Unchanged by S3-2: the proposal
     *  card IS the preview (it shows the slot) and this button IS the
     *  confirm — no second confirmation is needed for it. */
    fun onBlockFocusTime(startMillis: Long, endMillis: Long, title: String, messageId: String) {
        viewModelScope.launch {
            runCatching { calendarRepository.blockFocusTime(currentUserId, startMillis, endMillis, title) }
            runCatching { chatRepository.markFocusActionCompleted(messageId) }
        }
    }

    /**
     * S3-2 — Confirm on the preview card: the ONLY path that saves a
     * draft. The draft is cleared FIRST (synchronously, so a double
     * tap can never save twice), then the prefilter writes and the
     * receipt message (with the created task/event card) is posted.
     * A confirm with no pending draft is a no-op.
     */
    fun confirmDraft() {
        val draft = _pendingDraft.value ?: return
        _pendingDraft.value = null
        _pendingDraftMessageId.value = null
        viewModelScope.launch {
            try {
                val result = runCatching { preFilter.confirmDraft(currentUserId, draft) }.getOrNull()
                if (result is PreFilterResult.Handled) {
                    postAssistantMessage(
                        text = result.responseText,
                        actionType = result.actionType,
                        task = result.createdTask,
                        event = result.createdEvent,
                        focusStartMillis = result.focusStartMillis,
                        focusEndMillis = result.focusEndMillis,
                        focusDurationMinutes = result.focusDurationMinutes,
                        quickSuggestions = result.quickSuggestions
                    )
                } else {
                    postAssistantMessage("Something went wrong — please try again.")
                }
            } catch (e: Exception) {
                runCatching { postAssistantMessage("Something went wrong — please try again.") }
            }
        }
    }

    /**
     * S3-2 — Discard on the preview card: nothing is created, and a
     * short note says so. A discard with no pending draft is a no-op.
     */
    fun discardDraft() {
        val draft = _pendingDraft.value ?: return
        _pendingDraft.value = null
        _pendingDraftMessageId.value = null
        viewModelScope.launch {
            postAssistantMessage(
                if (draft.isBengali) "ঠিক আছে, কিছু তৈরি করিনি — ড্রাফটটা বাতিল করেছি।"
                else "No problem — I discarded the draft, nothing was created."
            )
        }
    }

    /**
     * S3-2 — the preview card's Edit saves changes back into the
     * pending draft (title / time). Nothing is written to the DB; the
     * card re-renders with the edited values and Confirm saves those.
     */
    fun editDraft(updated: ChatDraft) {
        if (_pendingDraft.value == null) return
        _pendingDraft.value = updated
    }

    /**
     * Sprint 3-4 — the mic is a TOGGLE that opens a brain-dump
     * session (feature 19): the user talks continuously, the
     * recognizer stops after every utterance, and the session
     * RESTARTS it until the user taps Stop ([stopVoice]) or silence
     * gives up. [languageCode] is the listening language ("en-US"
     * today; the S3-7 toggle passes "bn-BD"). A second tap while a
     * session is open is a no-op — the mic button calls [stopVoice]
     * to end it.
     *
     * A10 — before the session starts, the recognizer is asked
     * whether it supports [languageCode] ([VoiceInput.checkLanguageSupported]).
     * Supported (or unknown — the check never answered) starts in
     * the requested language; unsupported starts in en-US instead
     * (the mic never dies on a missing language pack) and posts a
     * one-line note saying so, in the requested language. The check
     * is async in production, so the session opens in its callback;
     * [voiceStartPending] guards the window (a Stop tap cancels it).
     */
    fun startVoice(languageCode: String = "en-US") {
        if (_isBrainDumpActive.value || voiceStartPending) return
        voiceStartPending = true
        val requestId = ++voiceStartRequestId
        voiceInput.checkLanguageSupported(languageCode) { supported ->
            // A Stop/reset/newer start since this check began makes
            // this answer stale — it must not consume the newer
            // start's pending flag or open in the old language.
            if (requestId != voiceStartRequestId || !voiceStartPending) {
                return@checkLanguageSupported
            }
            voiceStartPending = false
            if (_isBrainDumpActive.value) return@checkLanguageSupported
            val effectiveCode =
                if (supported == false) ChatVoiceLanguage.ENGLISH.code else languageCode
            if (supported == false) {
                viewModelScope.launch {
                    postAssistantMessage(voiceLanguageFallbackNote(languageCode))
                }
            }
            brainDumpSession.start()
            brainDumpLanguageCode = effectiveCode
            _isBrainDumpActive.value = true
            _brainDumpTranscript.value = ""
            listenOnce(effectiveCode)
        }
    }

    /**
     * A10 — the one-line note when the phone has no voice data for
     * the requested language and the session falls back to English.
     * In the requested language, so a Bengali user reads it in
     * Bengali. The generic "কিছু শুনতে পাইনি" wording is untouched
     * (a separate banked item) — this note is only about the
     * missing language pack.
     */
    private fun voiceLanguageFallbackNote(requestedCode: String): String =
        if (requestedCode == ChatVoiceLanguage.BENGALI.code) {
            "এই ফোনে বাংলা ভয়েস ডেটা নেই — ইংরেজিতে শুনছি।"
        } else {
            "This phone has no Bengali voice data — listening in English."
        }

    /** One recognizer start inside the open dump session. The
     *  callbacks below restart it after every utterance (the loop)
     *  or end the session on error. */
    private fun listenOnce(languageCode: String) {
        voiceInput.startListening(
            languageCode = languageCode,
            onResult = ::onBrainDumpUtterance,
            onError = ::onBrainDumpError
        )
    }

    /** One utterance heard: append it, show it live, and restart the
     *  recognizer while the session is still open. A late callback
     *  after the session ended is dropped by the session itself. */
    private fun onBrainDumpUtterance(text: String) {
        if (!_isBrainDumpActive.value) return
        brainDumpSession.onUtterance(text)
        _brainDumpTranscript.value = brainDumpSession.transcript
        if (_isBrainDumpActive.value) listenOnce(brainDumpLanguageCode)
    }

    /** A recognizer error inside the dump session. Silence (NO_MATCH)
     *  restarts listening up to the session's allowance; anything
     *  else ends the session — whatever was heard so far is still
     *  processed, and an empty transcript posts the error as the
     *  reply instead of a silent nothing. */
    private fun onBrainDumpError(error: VoiceInputError) {
        if (!_isBrainDumpActive.value) return
        when (error) {
            VoiceInputError.NO_MATCH -> {
                if (brainDumpSession.noteSilentRestart()) {
                    listenOnce(brainDumpLanguageCode)
                } else {
                    finishBrainDump()
                }
            }
            VoiceInputError.NETWORK, VoiceInputError.OTHER -> finishBrainDump(error)
        }
    }

    /**
     * Ends the dump session (the mic's Stop tap) and processes the
     * transcript. Outside a session this only stops a stray
     * recognizer (defensive; the mic always starts a session now).
     */
    fun stopVoice() {
        // A10 — a Stop tap also cancels a voice start still waiting
        // on the language check, so its late answer cannot open a
        // session after the user already stopped. Bumping the
        // request id invalidates that check even if a new start
        // re-arms the pending flag before the old answer lands.
        voiceStartPending = false
        voiceStartRequestId++
        if (!_isBrainDumpActive.value) {
            voiceInput.stopListening()
            return
        }
        finishBrainDump()
    }

    /** Stops the recognizer, closes the session, and — when anything
     *  was heard — splits and previews the transcript. An empty
     *  transcript posts a short note instead ([error] decides its
     *  wording: the recognizer's failure, or simply nothing heard). */
    private fun finishBrainDump(error: VoiceInputError? = null) {
        if (!_isBrainDumpActive.value) return
        voiceInput.stopListening()
        val transcript = brainDumpSession.stop()
        val isBengali = brainDumpLanguageCode == "bn-BD" ||
            transcript.any { it in '\u0980'..'\u09FF' }
        _isBrainDumpActive.value = false
        _brainDumpTranscript.value = ""
        brainDumpLanguageCode = "en-US"
        if (transcript.isBlank()) {
            viewModelScope.launch {
                postAssistantMessage(
                    when (error) {
                        VoiceInputError.NETWORK ->
                            if (isBengali) "ভয়েস শুনতে সমস্যা হয়েছে — নেটওয়ার্কটা দেখে আবার চেষ্টা করো।"
                            else "I had trouble hearing you — check the network and try again."
                        else ->
                            if (isBengali) "কিছু শুনতে পাইনি — আবার বলো।"
                            else "I didn't catch anything — try again."
                    }
                )
            }
            return
        }
        // Batch 3 PR-4: the flag is snapshotted when the transcript
        // is ready to send (the voice turn's send moment). Flag on —
        // the transcript goes through the ONE router exactly like a
        // typed message (exact command, guest, offline, proxy;
        // brain-dump ≤10 auto-creates with one Undo, >10 is cut to
        // the first 10 with a note — spec §2.5/B6, no pending card).
        // Flag off — the old split-and-preview dump, untouched.
        if (engineV2Snapshot()) {
            if (_isThinking.value) {
                queuedVoiceTranscript = transcript
                queuedVoiceGeneration = accountGeneration
            } else {
                sendInternal(transcript, isVoice = true)
            }
        } else {
            viewModelScope.launch { processBrainDump(transcript, isBengali) }
        }
    }

    /**
     * Sprint 3-4 — the dump pipeline (Q3 = (a), Q9 = (a)). The
     * transcript is stored as the user's message first (so the dump
     * stays in history), then split, then each piece goes through
     * the prefilter on its own:
     * - PendingDraft → collected into the combined preview.
     * - Handled → not a creation (a query, a proposal, or a
     *   non-creation command such as "clear completed tasks" — which
     *   the prefilter executes at once, as in a typed message; the
     *   Confirm gate covers CREATIONS, not commands). Counted as
     *   skipped, not a draft.
     * - a stored pending clarification (bare hour, schedule with no
     *   time) → the piece is recorded as unresolved with the
     *   prefilter's own question text, and the clarification is
     *   cleared so the NEXT piece is not eaten as its answer.
     * - Unhandled → the LLM fallback while it is available; a Draft
     *   is collected, a Reply is unparsed, and a Capped result stops
     *   further LLM attempts for this dump (the day's turns are
     *   spent — the rest stay unparsed instead of burning turns).
     *
     * Outcome: drafts → ONE combined preview card (DRAFT_PREVIEW);
     * zero drafts → ONE clarifying question (the first unresolved
     * question when there is one, else a rephrase ask). Nothing is
     * written to the DB here — only [confirmBrainDump] writes.
     */
    private suspend fun processBrainDump(transcript: String, isBengali: Boolean) {
        _isThinking.value = true
        try {
            // Guardrails FIRST, like a typed send: a refused dump
            // creates nothing — and, except for a self-harm message
            // (A4), stores nothing either.
            val guard = ChatGuardrails.check(transcript)
            if (guard is ChatGuardrails.GuardResult.Refused) {
                // A4 — same self-harm exception as a typed send:
                // store the transcript first (isVoice = true, so the
                // bubble still reads "YOU · VOICE"), then the reply.
                if (guard.selfHarm) {
                    addMessage(senderIsUser = true, text = transcript, isVoice = true)
                }
                postAssistantMessage(guard.replyText)
                return
            }
            // A4 — a stored self-harm message is never fed to the
            // LLM (see sendMessage).
            val historyBefore = messages.value
                .filter { !(it.senderIsUser && ChatGuardrails.isSelfHarm(it.text)) }
                .takeLast(6)
                .map { it.text to it.senderIsUser }
            // Chat isVoice — the transcript IS the voice message: it
            // carries the flag so its bubble reads "YOU · VOICE".
            // The typed path (sendMessage) passes nothing and keeps
            // the default false ("YOU").
            addMessage(senderIsUser = true, text = transcript, isVoice = true)

            val pieces = BrainDumpSplitter.split(transcript)
            if (pieces.isEmpty()) {
                postAssistantMessage(
                    if (isBengali) "কিছু শুনতে পাইনি — আবার বলো।"
                    else "I didn't catch anything — try again."
                )
                return
            }
            val today = startOfDayMillis(System.currentTimeMillis())
            val todayTasks = runCatching {
                taskRepository.getAllTasksOnce(currentUserId)
                    .filter { it.dueDateEpochMillis in today..endOfDayMillis(today) }
            }.getOrDefault(emptyList())
            val events = runCatching {
                calendarRepository.observeEventsForDay(currentUserId, today).first()
            }.getOrDefault(emptyList())

            val outcome = collectPieces(pieces, todayTasks, events, historyBefore)
            val drafts = outcome.drafts
            val unresolved = outcome.unresolved
            val unparsed = outcome.unparsed
            val skipped = outcome.skipped

            if (drafts.isEmpty()) {
                // Zero drafts: ask ONE clarifying question, create
                // nothing silently (§6 feature 19).
                postAssistantMessage(
                    when {
                        unresolved.isNotEmpty() -> unresolved.first()
                        unparsed > 0 ->
                            if (isBengali) "এগুলো আলাদা আলাদা টাস্কে ভাগ করতে পারিনি — প্রতিটা কাজ আলাদা করে, সময় থাকলে সময়সহ বলো।"
                            else "I couldn't split that into tasks — try saying each task on its own, with a time if it has one."
                        else ->
                            if (isBengali) "এগুলো টাস্ক মনে হলো না — একটা কাজ বানাতে বলো।"
                            else "That didn't sound like tasks — try asking me to create a task."
                    }
                )
                return
            }

            // One combined preview card (Q9 = (a)): the drafts, the
            // count, and what could not be placed — Confirm-all saves
            // exactly the listed drafts.
            _pendingDraft.value = null
            _pendingDraftMessageId.value = null
            _pendingBrainDumpDrafts.value = drafts
            _pendingBrainDumpIsTypedSplit.value = false
            val previewText = buildBrainDumpPreviewText(drafts, unresolved, unparsed, skipped, isBengali)
            val messageId = postAssistantMessage(
                text = previewText,
                actionType = ChatActionType.DRAFT_PREVIEW
            )
            _pendingBrainDumpMessageId.value = messageId
        } catch (e: Exception) {
            runCatching { postAssistantMessage("Something went wrong — please try again.") }
        } finally {
            _isThinking.value = false
            _thinkingText.value = "Nudgy is thinking..."
            refreshCapState()
            // A voice transcript queued during this dump (flag
            // flipped on mid-dump) still gets its turn.
            flushQueuedVoice(accountGeneration)
        }
    }

    /** The combined preview's message text: the draft list (title +
     *  time), then one line per thing that could not be placed. The
     *  card itself renders the drafts with remove buttons; the text
     *  is the record in history. [isTypedSplit] switches the header
     *  to the split wording ("I split that into N tasks", the
     *  prototype's line) instead of the heard wording. */
    private fun buildBrainDumpPreviewText(
        drafts: List<ChatDraft>,
        unresolved: List<String>,
        unparsed: Int,
        skipped: Int,
        isBengali: Boolean,
        isTypedSplit: Boolean = false
    ): String {
        val dateFormat = java.text.SimpleDateFormat("EEE, MMM d • h:mm a", java.util.Locale.getDefault())
        val lines = StringBuilder()
        if (isBengali) {
            if (isTypedSplit) lines.append("এটাকে ${drafts.size}টা আলাদা টাস্কে ভাগ করেছি:\n")
            else lines.append("শুনেছি — ${drafts.size}টা কাজ পেয়েছি:\n")
        } else {
            if (isTypedSplit) lines.append("I split that into ${drafts.size} ${if (drafts.size == 1) "task" else "tasks"}:\n")
            else lines.append("Here's what I heard — ${drafts.size} ${if (drafts.size == 1) "task" else "tasks"}:\n")
        }
        drafts.forEachIndexed { index, draft ->
            lines.append("${index + 1}. ${draft.title} — ${dateFormat.format(java.util.Date(draft.startEpochMillis))}\n")
        }
        if (unresolved.isNotEmpty()) {
            lines.append(
                if (isBengali) "• ${unresolved.size}টা এখনো ঝুলে আছে — সময়টা নিশ্চিত করলে বানাবো।\n"
                else "• ${unresolved.size} ${if (unresolved.size == 1) "item" else "items"} still need${if (unresolved.size == 1) "s" else ""} a time — tell me and I'll add ${if (unresolved.size == 1) "it" else "them"}.\n"
            )
        }
        if (unparsed > 0) {
            lines.append(
                if (isBengali) "• ${unparsed}টা বুঝতে পারিনি — আলাদা করে বললে বানাবো।\n"
                else "• Couldn't place $unparsed ${if (unparsed == 1) "item" else "items"} — say ${if (unparsed == 1) "it" else "them"} again on ${if (unparsed == 1) "its" else "their"} own.\n"
            )
        }
        if (skipped > 0) {
            lines.append(
                if (isBengali) "• ${skipped}টা টাস্ক নয় — বাদ দিয়েছি।\n"
                else "• Skipped $skipped ${if (skipped == 1) "item" else "items"} that ${if (skipped == 1) "wasn't" else "weren't"} a task.\n"
            )
        }
        lines.append(
            if (isBengali) "সব ঠিক থাকলে Confirm করো — না হলে যেটা ভুল সেটা সরিয়ে দাও।"
            else "Confirm all if this looks right — or remove any item first."
        )
        return lines.toString().trimEnd()
    }

    /**
     * Sprint 3-4 — Confirm-all on the combined preview card: the ONLY
     * path that saves brain-dump drafts. The list is cleared FIRST
     * (synchronously, so a double tap can never save twice), then
     * each draft is confirmed in order through
     * [ClientIntentPreFilter.confirmDraft]. ONE summary receipt is
     * posted (a receipt per draft would spam the chat). A confirm
     * with no pending dump is a no-op.
     */
    fun confirmBrainDump() {
        val drafts = _pendingBrainDumpDrafts.value
        if (drafts.isEmpty()) return
        _pendingBrainDumpDrafts.value = emptyList()
        _pendingBrainDumpMessageId.value = null
        viewModelScope.launch {
            var created = 0
            var failed = 0
            val createdTitles = mutableListOf<String>()
            for (draft in drafts) {
                val result = runCatching { preFilter.confirmDraft(currentUserId, draft) }.getOrNull()
                if (result is PreFilterResult.Handled) {
                    created++
                    createdTitles += draft.title
                } else {
                    failed++
                }
            }
            val isBengali = drafts.first().isBengali
            val summary = StringBuilder()
            if (created > 0) {
                // Neutral wording on purpose: a dump can mix tasks and
                // events, so neither "tasks" nor "events" is right.
                summary.append(
                    if (isBengali) "হয়ে গেছে — ${created}টা তৈরি করেছি:\n"
                    else "Done — created $created:\n"
                )
                createdTitles.forEach { summary.append("• $it\n") }
            }
            if (failed > 0) {
                summary.append(
                    if (isBengali) "${failed}টা তৈরি হয়নি — আবার চেষ্টা করো।"
                    else "$failed couldn't be saved — please try again."
                )
            }
            postAssistantMessage(summary.toString().trimEnd())
            refreshCapState()
        }
    }

    /**
     * Sprint 3-4 — Discard on the combined preview card: nothing is
     * created. A discard with no pending dump is a no-op.
     */
    fun discardBrainDump() {
        val drafts = _pendingBrainDumpDrafts.value
        if (drafts.isEmpty()) return
        _pendingBrainDumpDrafts.value = emptyList()
        _pendingBrainDumpMessageId.value = null
        viewModelScope.launch {
            postAssistantMessage(
                if (drafts.first().isBengali) "ঠিক আছে, কিছু তৈরি করিনি — ড্রাফটগুলো বাতিল করেছি।"
                else "No problem — I discarded the drafts, nothing was created."
            )
        }
    }

    /**
     * Chat fix (2026-12-03) — per-item Edit on the combined preview
     * card: replaces one draft before Confirm (title / time).
     * Nothing is written to the DB; the card re-renders with the
     * edited values and Save-all saves those. An edit with no
     * pending dump, or an out-of-range index, is a no-op.
     */
    fun editBrainDumpDraft(index: Int, updated: ChatDraft) {
        val drafts = _pendingBrainDumpDrafts.value
        if (index !in drafts.indices) return
        _pendingBrainDumpDrafts.value = drafts.toMutableList().also { it[index] = updated }
    }

    /**
     * Sprint 3-4 — per-item remove on the combined preview card
     * (Q9 = (a)): drops one draft before Confirm. Removing the last
     * item clears the card and posts the same note as Discard —
     * nothing was created.
     */
    fun removeBrainDumpDraft(index: Int) {
        val drafts = _pendingBrainDumpDrafts.value
        if (index !in drafts.indices) return
        val remaining = drafts.toMutableList().also { it.removeAt(index) }
        _pendingBrainDumpDrafts.value = remaining
        if (remaining.isEmpty()) {
            _pendingBrainDumpMessageId.value = null
            viewModelScope.launch {
                postAssistantMessage(
                    if (drafts.first().isBengali) "ঠিক আছে, কিছু তৈরি করিনি — ড্রাফটগুলো বাতিল করেছি।"
                    else "No problem — I discarded the drafts, nothing was created."
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // Sprint 3-6 — auto-schedule (feature 21, Q4 = (a)) + priority
    // sort (feature 22, Q5 = (a)). Both are LOCAL and deterministic
    // (no LLM, no cap): they share the day-planning computation in
    // [DayPlanner] over today's unplaced work.
    //
    // Auto-schedule: one-shot "plan my day" → a FOCUS_EVENT draft
    // per proposed slot (the existing focus path) → one combined
    // preview card → Confirm-all saves each draft through
    // [ClientIntentPreFilter.confirmDraft] (→ blockFocusTime), never
    // a direct DB write. Already-placed tasks never move: they are
    // busy intervals for the slot search, never re-proposed.
    // All-day events never block (findSuggestedFocusSlot filters
    // them, S2-1b) — and neither does this code: only timed events
    // and placed tasks enter the busy timeline.
    //
    // Priority: one-shot "what should I do first" → a NUMBERED
    // reply in priority order + an Apply button. Apply stamps the
    // order through the Plan pick path
    // ([PlanDayUseCase.assignPriorityStartTimes] + updateTask, the
    // same stamping [PlanViewModel.startMyDay] does) — My Day sorts
    // by plannedStart, so the My-Day order follows the reply. This
    // is NOT a creation, so it does not go through confirmDraft;
    // List/Board due-first sort is untouched (S1 locked).
    // ------------------------------------------------------------------

    /**
     * Sprint 3-6 — the auto-schedule command. Nothing is written
     * here — the proposals wait as pending drafts until Confirm-all.
     */
    /** Returns the id of the assistant message it posted. */
    private suspend fun handleAutoScheduleCommand(
        prompt: String,
        uid: String = currentUserId
    ): String {
        val isBengali = prompt.any { it in '\u0980'..'\u09FF' }
        val now = System.currentTimeMillis()
        val todayStart = startOfDayMillis(now)
        val todayEnd = endOfDayMillis(now)
        val allTasks = runCatching { taskRepository.getAllTasksOnce(uid) }
            .getOrDefault(emptyList())
        val unplaced = DayPlanner.unplacedTasks(allTasks, todayStart, todayEnd)
        if (unplaced.isEmpty()) {
            return postAssistantMessage(
                if (isBengali) "আজ সাজানোর মতো কোনো কাজ নেই — সব কাজেরই সময় ঠিক করা আছে, নয়তো আজকের কোনো কাজ নেই।"
                else "Nothing to schedule — every task already has its time, or there's nothing due today.",
                uid = uid
            )
        }
        // Busy timeline for the slot search: already-placed tasks
        // (their planned start + estimate, 30 min default). Timed
        // calendar events are read by findSuggestedFocusSlot itself;
        // all-day events are labels, never blocks (S2-1b).
        val busy = allTasks
            .filter { !it.isCompleted && it.plannedStartEpochMillis != null &&
                it.plannedStartEpochMillis in todayStart until todayEnd }
            .map { task ->
                val start = task.plannedStartEpochMillis!!
                start to (start + (task.estimatedMinutes ?: 30) * 60 * 1000L)
            }.toMutableList()
        val drafts = mutableListOf<ChatDraft>()
        val unscheduled = mutableListOf<Pair<TaskEntity, String?>>()
        for (task in DayPlanner.scheduleOrder(unplaced)) {
            val slot = runCatching {
                calendarRepository.findSuggestedFocusSlot(uid, now, busy)
            }.getOrNull()
            if (slot == null || slot.endEpochMillis > todayEnd) {
                // No free slot today (the fallback can land past
                // midnight when the day is full — that is not a
                // usable today-slot).
                unscheduled += task to null
                continue
            }
            val conflict = runCatching {
                calendarRepository.checkConflict(uid, slot.startEpochMillis, slot.endEpochMillis)
            }.getOrNull()
            if (conflict?.hasConflict == true) {
                // The suggestion came from the same busy timeline,
                // so a conflict here means the calendar moved under
                // us — try the conflict's own alternative slot when
                // it is free of the busy intervals too.
                val alt = conflict.suggestedAlternativeSlot
                val altFree = alt != null && alt.endEpochMillis <= todayEnd &&
                    busy.none { it.first < alt.endEpochMillis && it.second > alt.startEpochMillis } &&
                    runCatching {
                        calendarRepository.checkConflict(uid, alt.startEpochMillis, alt.endEpochMillis)
                    }.getOrNull()?.hasConflict == false
                if (altFree && alt != null) {
                    drafts += focusDraft(task, alt.startEpochMillis, alt.endEpochMillis, alt.durationMinutes, isBengali)
                    busy += alt.startEpochMillis to alt.endEpochMillis
                } else {
                    unscheduled += task to conflict.conflictingEvent?.title
                }
            } else {
                drafts += focusDraft(task, slot.startEpochMillis, slot.endEpochMillis, slot.durationMinutes, isBengali)
                busy += slot.startEpochMillis to slot.endEpochMillis
            }
        }
        if (drafts.isEmpty()) {
            return postAssistantMessage(
                if (isBengali) "আজ আর ফাঁকা সময় নেই — ক্যালেন্ডার ভরা। কোনো কাজের জন্য স্লট খুঁজে পাইনি।"
                else "No free slot today — your calendar is full. I couldn't find a slot for any of the tasks.",
                uid = uid
            )
        }
        _pendingDraft.value = null
        _pendingDraftMessageId.value = null
        _pendingBrainDumpDrafts.value = emptyList()
        _pendingBrainDumpMessageId.value = null
        _pendingPlanDrafts.value = drafts
        val messageId = postAssistantMessage(
            text = buildDayPlanPreviewText(drafts, unscheduled, isBengali),
            actionType = ChatActionType.DRAFT_PREVIEW,
            quickSuggestions = listOf("Show today's tasks", "Show schedule"),
            uid = uid
        )
        _pendingPlanMessageId.value = messageId
        return messageId
    }

    private fun focusDraft(
        task: TaskEntity,
        startMillis: Long,
        endMillis: Long,
        durationMinutes: Int,
        isBengali: Boolean
    ): ChatDraft = ChatDraft(
        kind = DraftKind.FOCUS_EVENT,
        title = task.title,
        startEpochMillis = startMillis,
        endEpochMillis = endMillis,
        isBengali = isBengali,
        focusDurationMinutes = durationMinutes
    )

    /** The day-plan preview's message text: the proposed slots, then
     *  one line per task that could not be placed. The card itself
     *  renders the drafts with remove buttons; the text is the
     *  record in history. */
    private fun buildDayPlanPreviewText(
        drafts: List<ChatDraft>,
        unscheduled: List<Pair<TaskEntity, String?>>,
        isBengali: Boolean
    ): String {
        val timeFormat = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
        val lines = StringBuilder()
        if (isBengali) {
            lines.append("দিনের প্ল্যান — ${drafts.size}টা ফোকাস ব্লক:\n")
        } else {
            lines.append("Here's your day plan — ${drafts.size} ${if (drafts.size == 1) "focus block" else "focus blocks"}:\n")
        }
        drafts.forEachIndexed { index, draft ->
            val end = draft.endEpochMillis ?: (draft.startEpochMillis + draft.focusDurationMinutes * 60 * 1000L)
            lines.append(
                "${index + 1}. ${draft.title} — " +
                    "${timeFormat.format(java.util.Date(draft.startEpochMillis))} – " +
                    "${timeFormat.format(java.util.Date(end))}\n"
            )
        }
        for ((task, conflictingTitle) in unscheduled) {
            lines.append(
                if (isBengali) {
                    if (conflictingTitle != null) "• \"${task.title}\" বসাতে পারিনি — ওই সময়ে \"$conflictingTitle\" আছে।\n"
                    else "• \"${task.title}\"-এর জন্য আজ ফাঁকা সময় নেই।\n"
                } else {
                    if (conflictingTitle != null) "• Couldn't place \"${task.title}\" — it clashes with '$conflictingTitle'.\n"
                    else "• No free slot today for \"${task.title}\".\n"
                }
            )
        }
        lines.append(
            if (isBengali) "সব ঠিক থাকলে Confirm করো — না হলে যেটা লাগবে না সেটা সরিয়ে দাও।"
            else "Confirm all if this looks right — or remove any block first."
        )
        return lines.toString().trimEnd()
    }

    /**
     * Sprint 3-6 — Confirm-all on the day-plan preview card: the
     * ONLY path that saves plan drafts. The list is cleared FIRST
     * (synchronously, so a double tap can never save twice), then
     * each draft is confirmed in order through
     * [ClientIntentPreFilter.confirmDraft] (→ blockFocusTime). ONE
     * summary receipt is posted. A confirm with no pending plan is
     * a no-op.
     */
    fun confirmPlan() {
        val drafts = _pendingPlanDrafts.value
        if (drafts.isEmpty() || _isThinking.value) return
        val generation = accountGeneration
        val uid = currentUserId
        if (!beginBusy(generation)) return
        val preserveUndo = currentUndo()
        _pendingPlanDrafts.value = emptyList()
        _pendingPlanMessageId.value = null
        viewModelScope.launch {
          try {
            var created = 0
            var failed = 0
            val createdLines = mutableListOf<String>()
            val createdItems = mutableListOf<TurnItem>()
            // Batch 3 PR-3 plan undo (§2.5): the created focus-event
            // ids are captured so the receipt can offer Undo.
            val createdEventIds = mutableListOf<String>()
            val createdEvents = mutableListOf<CalendarEventEntity>()
            val timeFormat = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
            for (draft in drafts) {
                val result = runCatching { preFilter.confirmDraft(uid, draft) }.getOrNull()
                if (result is PreFilterResult.Handled) {
                    created++
                    result.createdEvent?.let {
                        createdEventIds += it.id
                        createdEvents += it
                    }
                    val end = draft.endEpochMillis
                        ?: (draft.startEpochMillis + draft.focusDurationMinutes * 60 * 1000L)
                    createdLines += "${draft.title} (${timeFormat.format(java.util.Date(draft.startEpochMillis))} – ${timeFormat.format(java.util.Date(end))})"
                    // Chat UX PR-2: the receipt card rows are
                    // structured like every other turn's; the
                    // range rides as the row's muted note.
                    createdItems += TurnItem(
                        kind = TurnItemKind.EVENT,
                        id = result.createdEvent?.id,
                        title = draft.title,
                        startMillis = draft.startEpochMillis,
                        note = "${timeFormat.format(java.util.Date(draft.startEpochMillis))} – ${timeFormat.format(java.util.Date(end))}"
                    )
                } else {
                    failed++
                }
            }
            val isBengali = drafts.first().isBengali
            val summary = StringBuilder()
            if (created > 0) {
                summary.append(
                    if (isBengali) "হয়ে গেছে — ${created}টা ফোকাস ব্লক বসিয়েছি:\n"
                    else "Done — scheduled $created ${if (created == 1) "focus block" else "focus blocks"}:\n"
                )
                createdLines.forEach { summary.append("• $it\n") }
            }
            if (failed > 0) {
                summary.append(
                    if (isBengali) "${failed}টা বসানো যায়নি — আবার চেষ্টা করো।"
                    else "$failed couldn't be scheduled — please try again."
                )
            }
            if (generation != accountGeneration) return@launch
            // Chat UX PR-3 (U5): the receipt stores its event rows
            // too — but only flag-on, matching the Undoable gate
            // below; a flag-off confirm writes no turnItems.
            val receiptId = postAssistantMessage(
                summary.toString().trimEnd(), uid = uid,
                turnItems = if (engineV2Snapshot()) {
                    createdItems.toList()
                } else {
                    emptyList()
                }
            )
            if (generation != accountGeneration) return@launch
            val planUndo = if (createdEventIds.isNotEmpty()) {
                UndoAction(
                    createdEventIds = createdEventIds.toList(),
                    expectedCreatedEvents = createdEvents.toList()
                )
            } else {
                null
            }
            val mergedUndo = preserveUndo?.mergedWith(planUndo) ?: planUndo
            if (engineV2Snapshot() && mergedUndo != null) {
                _chatTurnState.value = ChatTurnState.Undoable(
                    messageId = receiptId,
                    undo = mergedUndo,
                    turnItems = createdItems.toList()
                )
            }
          } finally {
            endBusy(generation)
          }
        }
    }

    /**
     * Batch 3 PR-4 — the plan card lives inside the ONE turn state
     * (AwaitingPill on the plan message, PR-3): when the card goes
     * away without applying, the state must not keep pointing at a
     * dead card. Flag-off the state is already Idle, so this is a
     * no-op there.
     */
    private fun clearPlanTurnState(planMessageId: String?) {
        val state = _chatTurnState.value
        if (state is ChatTurnState.AwaitingPill &&
            state.messageId == planMessageId && state.options.isEmpty()
        ) {
            // A preserved Undo from the originating turn (proxy
            // PLAN_DAY after creations) stays undoable on the same
            // message instead of being dropped with the card.
            _chatTurnState.value = state.undo?.let {
                ChatTurnState.Undoable(state.messageId, it, state.turnItems)
            } ?: ChatTurnState.Idle
        }
    }

    /**
     * Sprint 3-6 — Discard on the day-plan preview card: nothing
     * is created. A discard with no pending plan is a no-op.
     */
    fun discardPlan() {
        val drafts = _pendingPlanDrafts.value
        if (drafts.isEmpty()) return
        val planMessageId = _pendingPlanMessageId.value
        _pendingPlanDrafts.value = emptyList()
        _pendingPlanMessageId.value = null
        clearPlanTurnState(planMessageId)
        viewModelScope.launch {
            postAssistantMessage(
                if (drafts.first().isBengali) "ঠিক আছে, কিছু বসাইনি — প্ল্যানটা বাতিল করেছি।"
                else "No problem — I didn't schedule anything, the plan is discarded."
            )
        }
    }

    /**
     * Sprint 3-6 — per-item remove on the day-plan preview card:
     * drops one block before Confirm. Removing the last item clears
     * the card and posts the same note as Discard — nothing was
     * created.
     */
    fun removePlanDraft(index: Int) {
        val drafts = _pendingPlanDrafts.value
        if (index !in drafts.indices) return
        val remaining = drafts.toMutableList().also { it.removeAt(index) }
        _pendingPlanDrafts.value = remaining
        if (remaining.isEmpty()) {
            val planMessageId = _pendingPlanMessageId.value
            _pendingPlanMessageId.value = null
            clearPlanTurnState(planMessageId)
            viewModelScope.launch {
                postAssistantMessage(
                    if (drafts.first().isBengali) "ঠিক আছে, কিছু বসাইনি — প্ল্যানটা বাতিল করেছি।"
                    else "No problem — I didn't schedule anything, the plan is discarded."
                )
            }
        }
    }

    /**
     * Sprint 3-6 — the priority command. Nothing is written here —
     * the order waits as pending state until Apply. A conflict is
     * checked per task only for a real due time today that is still
     * ahead (an overdue task's window is in the past; a timeless
     * task has no window) — the check is what demotes a task below
     * a free one in [DayPlanner.priorityOrder].
     */
    private suspend fun handlePriorityCommand(prompt: String) {
        val isBengali = prompt.any { it in '\u0980'..'\u09FF' }
        val now = System.currentTimeMillis()
        val todayStart = startOfDayMillis(now)
        val todayEnd = endOfDayMillis(now)
        val allTasks = runCatching { taskRepository.getAllTasksOnce(currentUserId) }
            .getOrDefault(emptyList())
        val unplaced = DayPlanner.unplacedTasks(allTasks, todayStart, todayEnd)
        if (unplaced.isEmpty()) {
            postAssistantMessage(
                if (isBengali) "আজ সাজানোর মতো কোনো কাজ নেই — সব কাজেরই সময় ঠিক করা আছে, নয়তো আজকের কোনো কাজ নেই।"
                else "Nothing to order — every task already has its time, or there's nothing due today."
            )
            return
        }
        val conflicts = mutableMapOf<String, String?>()
        for (task in unplaced) {
            val due = task.dueDateEpochMillis
            if (DayPlanner.hasRealTime(task) && due in now until todayEnd) {
                val duration = (task.estimatedMinutes ?: 30) * 60 * 1000L
                val conflict = runCatching {
                    calendarRepository.checkConflict(currentUserId, due, due + duration)
                }.getOrNull()
                if (conflict?.hasConflict == true) {
                    conflicts[task.id] = conflict.conflictingEvent?.title
                }
            }
        }
        val ordered = DayPlanner.priorityOrder(unplaced, now) { conflicts.containsKey(it.id) }
        _pendingPriorityOrder.value = ordered.map { it.id }
        // Sprint 3-7 — the Apply receipt answers in the command's
        // language; the flag rides with the order.
        _pendingPriorityIsBengali.value = isBengali
        val messageId = postAssistantMessage(
            text = buildPriorityReplyText(ordered, conflicts, now, isBengali),
            actionType = ChatActionType.DAILY_PLAN,
            quickSuggestions = listOf("Plan my day", "Show today's tasks")
        )
        _pendingPriorityMessageId.value = messageId
    }

    /** The priority reply's text: the numbered order, with the
     *  scoring visible on every line (overdue / due time / HIGH /
     *  conflict) so the user can see WHY this is the order. */
    private fun buildPriorityReplyText(
        ordered: List<TaskEntity>,
        conflicts: Map<String, String?>,
        now: Long,
        isBengali: Boolean
    ): String {
        val timeFormat = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
        val lines = StringBuilder()
        lines.append(
            if (isBengali) "আজ এভাবে করলে ভালো হবে:\n"
            else "Here's the order I'd tackle today:\n"
        )
        ordered.forEachIndexed { index, task ->
            val reason = buildString {
                if (DayPlanner.isOverdue(task, now)) {
                    append(
                        if (isBengali) "সময় পেরিয়ে গেছে — ${timeFormat.format(java.util.Date(task.dueDateEpochMillis))} ছিল"
                        else "overdue — due ${timeFormat.format(java.util.Date(task.dueDateEpochMillis))}"
                    )
                } else if (DayPlanner.hasRealTime(task)) {
                    append(
                        if (isBengali) timeFormat.format(java.util.Date(task.dueDateEpochMillis))
                        else "due ${timeFormat.format(java.util.Date(task.dueDateEpochMillis))}"
                    )
                } else {
                    append(if (isBengali) "যেকোনো সময়" else "anytime")
                }
                if (task.priority == com.nextgentool.nudgy.data.model.Priority.HIGH) {
                    append(if (isBengali) " · বেশি জরুরি" else " · HIGH priority")
                }
                val conflictingTitle = conflicts[task.id]
                if (conflictingTitle != null) {
                    append(
                        if (isBengali) " · ওই সময়ে \"$conflictingTitle\"ও আছে"
                        else " · '$conflictingTitle' is at the same time"
                    )
                }
            }
            lines.append("${index + 1}. ${task.title} — $reason\n")
        }
        lines.append(
            if (isBengali) "Apply করলে My Day এই ক্রমে সাজবে।"
            else "Tap Apply to make this your My Day order."
        )
        return lines.toString().trimEnd()
    }

    /**
     * Sprint 3-6 — Apply on the priority reply: stamps the pending
     * order through the Plan pick path — plannedDate = today +
     * sequential plannedStart in priority order (via
     * [PlanDayUseCase.assignPriorityStartTimes], the same stamping
     * [PlanViewModel.startMyDay] does). My Day sorts by
     * plannedStart, so the My-Day order follows the reply. Due,
     * status and boardOrder are untouched; already-placed tasks
     * keep their stamps. An Apply with no pending order is a no-op.
     */
    fun applyPriorityOrder() {
        val orderIds = _pendingPriorityOrder.value ?: return
        val isBengali = _pendingPriorityIsBengali.value
        _pendingPriorityOrder.value = null
        _pendingPriorityIsBengali.value = false
        _pendingPriorityMessageId.value = null
        viewModelScope.launch {
            val allTasks = runCatching { taskRepository.getAllTasksOnce(currentUserId) }
                .getOrDefault(emptyList())
            val byId = allTasks.associateBy { it.id }
            val ordered = orderIds.mapNotNull { byId[it] }
                .filter { !it.isCompleted && it.parentTaskId == null }
            if (ordered.isEmpty()) {
                postAssistantMessage(
                    if (isBengali) "লাগানোর মতো কিছু নেই — টাস্কগুলো আর নেই।"
                    else "Nothing to apply — those tasks are gone."
                )
                return@launch
            }
            val now = System.currentTimeMillis()
            val starts = planDayUseCase.assignPriorityStartTimes(
                priorityOrdered = ordered,
                startOfToday = startOfDayMillis(now),
                now = now
            )
            val todayString = todayDateString()
            for (task in ordered) {
                runCatching {
                    taskRepository.updateTask(
                        task.copy(
                            plannedDate = todayString,
                            plannedStartEpochMillis = starts[task.id]
                        )
                    )
                }
            }
            val lines = StringBuilder(
                if (isBengali) "হয়ে গেছে — My Day এখন এই ক্রমে সাজবে:\n"
                else "Done — your My Day now follows this order:\n"
            )
            ordered.forEachIndexed { index, task -> lines.append("${index + 1}. ${task.title}\n") }
            postAssistantMessage(lines.toString().trimEnd())
        }
    }

    /** Sprint 3-6 — dismiss the priority Apply card without
     *  applying. The reply stays in history as plain text. */
    fun dismissPriorityOrder() {
        if (_pendingPriorityOrder.value == null) return
        _pendingPriorityOrder.value = null
        _pendingPriorityIsBengali.value = false
        _pendingPriorityMessageId.value = null
    }

    /**
     * Sprint 3-4 — the rewarded entry: shows the preloaded rewarded
     * ad. The +1 turn is granted ONLY inside the reward callback
     * (a closed or skipped ad grants nothing); the cap snapshot is
     * refreshed right after, so the offer disappears at once. The
     * [activity] is used for this call only and never stored. A
     * false return (no ad ready) triggers a reload inside the
     * gateway — the button state follows the gateway flows.
     */
    fun watchRewardedAd(activity: Activity) {
        // D1 gate: no rewarded show while ads_enabled is off, even
        // if a stale offer somehow renders.
        val config = runCatching { llmConfigProvider.current() }.getOrNull() ?: return
        if (!config.adsEnabled) return
        rewardedAdGateway.show(activity) {
            val config = runCatching { llmConfigProvider.current() }.getOrNull() ?: return@show
            if (config.chatEngineV2) {
                // §4.3: the grant is the server claim, never a local
                // grant. A lost answer reconciles through /v1/cap.
                val generation = accountGeneration
                val uid = currentUserId
                val grantedBefore = capHolder.cap.value?.rewardedGranted
                viewModelScope.launch {
                    val lang = chatEngine.detectLanguage(
                        lastEngineMessage, appLanguage()
                    )
                    when (val result = chatEngine.claimRewarded()) {
                        is ProxyCapResult.Success -> {
                            if (generation != accountGeneration) return@launch
                            applyServerCap(result.cap)
                            postAssistantMessage(
                                chatEngine.text(lang, R.string.chat_engine_claim_done),
                                uid = uid
                            )
                        }
                        is ProxyCapResult.Failure -> {
                            if (generation != accountGeneration) return@launch
                            result.cap?.let { applyServerCap(it) }
                            val res = when (result.kind) {
                                ProxyErrorKind.REWARDED_LIMIT ->
                                    R.string.chat_engine_claim_limit
                                ProxyErrorKind.REWARDED_TOO_SOON ->
                                    R.string.chat_engine_claim_too_soon
                                ProxyErrorKind.NETWORK -> {
                                    // The server may have committed the
                                    // grant and lost the answer: the
                                    // reconciled snapshot decides, and
                                    // an unprovable result is reported
                                    // as unknown, not as failure.
                                    val reconciled = chatEngine.fetchServerCap()
                                    if (generation != accountGeneration) {
                                        return@launch
                                    }
                                    reconciled?.let { applyServerCap(it) }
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
                            postAssistantMessage(
                                chatEngine.text(lang, res), uid = uid
                            )
                        }
                        null -> {
                            if (generation != accountGeneration) return@launch
                            postAssistantMessage(
                                chatEngine.text(
                                    lang, R.string.chat_engine_claim_failed
                                ),
                                uid = uid
                            )
                        }
                    }
                }
            } else {
                ChatTurnCap.grantRewardedTurn(
                    context, config.freeTurnsPerDay, config.maxRewardedTurnsPerDay
                )
                refreshCapState()
            }
        }
    }

    /** Sprint 3-4 — the rewarded entry's retry: reloads the rewarded
     *  ad with the last requested unit id (see
     *  [NudgyAds.reloadRewarded]). */
    fun retryRewardedAd() {
        val config = runCatching { llmConfigProvider.current() }.getOrNull() ?: return
        if (!config.adsEnabled) return
        rewardedAdGateway.retryLoad()
    }

    private suspend fun addMessage(
        senderIsUser: Boolean,
        text: String,
        isVoice: Boolean = false,
        uid: String = currentUserId
    ) {
        chatRepository.addMessage(
            uid,
            ChatMessage(
                id = UUID.randomUUID().toString(),
                senderIsUser = senderIsUser,
                text = text,
                isVoice = isVoice
            )
        )
    }

    /** Stores the assistant reply and plays the reply sound (§4.4).
     *  Returns the message id so the caller can attach live state to
     *  it (S3-2: the preview card attaches to the draft message). */
    private suspend fun postAssistantMessage(
        text: String,
        actionType: ChatActionType = ChatActionType.NONE,
        task: TaskEntity? = null,
        event: CalendarEventEntity? = null,
        focusStartMillis: Long? = null,
        focusEndMillis: Long? = null,
        focusDurationMinutes: Int = 45,
        quickSuggestions: List<String> = emptyList(),
        uid: String = currentUserId,
        // Chat UX PR-3 (U5): stored result rows for the history
        // toggle. Only the engine outcome and the flag-on plan
        // receipt pass them; every other caller (the whole
        // flag-off path included) stores none.
        turnItems: List<TurnItem> = emptyList()
    ): String {
        val messageId = UUID.randomUUID().toString()
        chatRepository.addMessage(
            uid,
            ChatMessage(
                id = messageId,
                senderIsUser = false,
                text = text,
                actionType = actionType,
                associatedTask = task,
                associatedEvent = event,
                focusStartMillis = focusStartMillis,
                focusEndMillis = focusEndMillis,
                focusDurationMinutes = focusDurationMinutes,
                quickSuggestions = quickSuggestions,
                turnItems = turnItems
            )
        )
        replySoundPlayer.playReplySound()
        return messageId
    }
}
