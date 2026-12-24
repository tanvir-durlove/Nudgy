package com.nextgentool.nudgy.ui.screens

import android.app.Activity
import androidx.annotation.StringRes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ai.ChatDraft
import com.nextgentool.nudgy.ai.ChatTurnState
import com.nextgentool.nudgy.ai.PillOption
import com.nextgentool.nudgy.ai.ProxyCap
import com.nextgentool.nudgy.ai.TurnItem
import com.nextgentool.nudgy.data.repository.ChatRepository
import com.nextgentool.nudgy.ai.DraftKind
import com.nextgentool.nudgy.domain.dayLabel
import com.nextgentool.nudgy.domain.formatReminderLead
import com.nextgentool.nudgy.domain.relativeDayLabel
import com.nextgentool.nudgy.domain.timeLabel
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences
import com.nextgentool.nudgy.ui.components.NudgyChip
import com.nextgentool.nudgy.ui.components.NudgyDatePickerDialog
import com.nextgentool.nudgy.ui.components.NudgyDialog
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonSize
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.components.NudgyTimePickerDialog
import com.nextgentool.nudgy.ui.components.localDateParts
import java.time.Instant
import java.time.ZoneId
import java.util.Calendar
import com.nextgentool.nudgy.ads.ChatCapState
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.ui.components.ChatEngineCard
import com.nextgentool.nudgy.ui.components.TurnHistoryToggle
import com.nextgentool.nudgy.ui.components.ChatInputBar
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyTealDark
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.theme.NudgyDoneChipBorder
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyInk
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyWhoOnTeal
import com.nextgentool.nudgy.ui.viewmodel.ChatVoiceLanguage
import com.nextgentool.nudgy.ui.components.NudgyBackBar
import com.nextgentool.nudgy.ui.components.NudgyIcons
import java.text.SimpleDateFormat
import java.util.Locale

enum class ChatActionType {
    NONE,
    TASK_PREVIEW,
    EVENT_CREATED,
    FOCUS_TIME_PROPOSAL,
    DAILY_PLAN,
    /** S3-2 — the message carries a pending draft (preview question);
     *  the card renders only while the ViewModel still holds it. */
    DRAFT_PREVIEW
}

data class ChatMessage(
    val id: String,
    val senderIsUser: Boolean,
    val text: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val actionType: ChatActionType = ChatActionType.NONE,
    val associatedTask: TaskEntity? = null,
    val associatedEvent: CalendarEventEntity? = null,
    val focusStartMillis: Long? = null,
    val focusEndMillis: Long? = null,
    val focusDurationMinutes: Int = 45,
    val focusActionCompleted: Boolean = false,
    val quickSuggestions: List<String> = emptyList(),
    // Sprint 7 — the WHO label on the user's bubble: voice messages
    // show "YOU · VOICE", typed ones "YOU". Display-only, defaulted
    // false: the typed sendMessage path passes nothing, so typed
    // bubbles show "YOU"; the voice path (brain-dump session) stamps
    // it — ChatViewModel.processBrainDump passes isVoice = true, and
    // Room v14 persists the flag.
    val isVoice: Boolean = false,
    // Chat UX PR-3 (U5–U7) — the turn's stored result rows,
    // decoded from chat_messages.turnItemsRaw. Only engine-path
    // assistant messages carry them (flag-off writes none); a
    // past message with rows offers the three-dot / long-press
    // history toggle. Defaulted empty: every other construction
    // site is unchanged.
    val turnItems: List<TurnItem> = emptyList()
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    user: NudgyUser,
    messages: List<ChatMessage>,
    isListening: Boolean,
    isSpeaking: Boolean,
    isThinking: Boolean,
    // Thinking indicator: phase text for the thinking bubble, set by
    // ChatViewModel ("ভাবছি…" / "শিডিউল করছি…" / "টাস্ক তৈরি করছি…",
    // or the English equivalents).
    // i18n follow-up PR-2 — the default is a resource now (the
    // ViewModel still passes its own phase text per step).
    thinkingText: String? = null,
    onSendMessage: (String) -> Unit,
    onStartVoice: () -> Unit,
    onStopVoice: () -> Unit,
    // Sprint 3-7 (Q6 = (a)) — the explicit EN/বাংলা voice toggle,
    // passed through to the shared input bar. Defaulted: the toggle
    // simply shows EN and flips to বাংলা when tapped.
    voiceLanguage: ChatVoiceLanguage = ChatVoiceLanguage.ENGLISH,
    onToggleVoiceLanguage: () -> Unit = {},
    onTaskClick: (TaskEntity) -> Unit = {},
    onBlockFocusTime: (Long, Long, String, String) -> Unit = { _, _, _, _ -> },
    // Sprint 3-2 — draft-then-confirm (Q2 = (a)): the pending draft and
    // the id of the message its preview card is attached to, plus the
    // card's actions. All defaulted: the card simply never renders
    // without a pending draft.
    pendingDraft: ChatDraft? = null,
    pendingDraftMessageId: String? = null,
    onConfirmDraft: () -> Unit = {},
    onDiscardDraft: () -> Unit = {},
    onDraftEdited: (ChatDraft) -> Unit = {},
    // Sprint 3-5 — subtask split (feature 20): the split preview card
    // lists the subtasks with a per-item remove (the brain-dump card's
    // Q9 pattern, on the single pending draft). No Edit: a split has
    // no time to edit and the parent title is not editable here.
    onRemoveSplitSubtask: (Int) -> Unit = {},
    // Sprint 3-4 — brain dump (feature 19, Q9 = (a)): the combined
    // preview card — all split drafts in one card, one Save-all,
    // per-item remove. All defaulted: the card never renders without
    // pending drafts. isBrainDumpActive keeps the mic on Stop between
    // utterances (the recognizer's isListening flickers false while
    // the session restarts it); brainDumpTranscript is the "heard so
    // far" line in the listening banner.
    isBrainDumpActive: Boolean = false,
    brainDumpTranscript: String = "",
    pendingBrainDumpDrafts: List<ChatDraft> = emptyList(),
    pendingBrainDumpMessageId: String? = null,
    onConfirmBrainDump: () -> Unit = {},
    onDiscardBrainDump: () -> Unit = {},
    onRemoveBrainDumpDraft: (Int) -> Unit = {},
    // Chat fix (2026-12-03) — per-item Edit on the combined preview
    // card: the row's Edit opens the same draft-edit dialog as the
    // single card; Save routes back here with the row index.
    onBrainDumpDraftEdited: (Int, ChatDraft) -> Unit = { _, _ -> },
    // Chat fix (2026-12-03) — typed split vs voice dump: the
    // combined card header reads "Split" for a typed multi-item
    // split, "Brain dump" for a voice dump. Defaulted: the voice
    // wording, as before.
    brainDumpCardIsTypedSplit: Boolean = false,
    // Sprint 3-6 — auto-schedule (feature 21, Q4 = (a)): the day-plan
    // combined preview card — one FOCUS_EVENT draft per proposed
    // slot, one Save-all, per-item remove. Same pattern as the
    // brain-dump card; renders only on its own message while the
    // ViewModel still holds the drafts.
    pendingPlanDrafts: List<ChatDraft> = emptyList(),
    pendingPlanMessageId: String? = null,
    onConfirmPlan: () -> Unit = {},
    onDiscardPlan: () -> Unit = {},
    onRemovePlanDraft: (Int) -> Unit = {},
    // Sprint 3-6 — priority sort (feature 22, Q5 = (a)): the Apply
    // card on the DAILY_PLAN reply. Renders only on the message the
    // pending order is attached to; Apply stamps the order into My
    // Day, "Not now" dismisses it without applying.
    pendingPriorityMessageId: String? = null,
    onApplyPriorityOrder: () -> Unit = {},
    onDismissPriorityOrder: () -> Unit = {},
    // Ads: rewarded entry — non-null only when the free daily chat cap is
    // hit. The button grants +1 AI turn only after a completed ad view.
    chatCapState: ChatCapState? = null,
    // Ads placement (D1): the rewarded offer hides while
    // ads_enabled is off (the production default until launch).
    adsEnabled: Boolean = false,
    rewardedAdReady: Boolean = false,
    rewardedLoadError: String? = null,
    onWatchRewardedAd: () -> Unit = {},
    onRetryRewardedAd: () -> Unit = {},
    // Sprint 7 — backbar (prototype scr-chat): Chat is a bottom-nav
    // destination, so Back goes to the Today tab, not popBackStack.
    // Defaulted: the smoke tests render without a NavController.
    onNavigateBack: () -> Unit = {},
    // Chat fix (2026-12-03) — the Tip bubble is a one-time
    // onboarding hint. hasSeenChatTip is the ViewModel's persisted
    // flag; onChatTipShown reports back when a visit that displayed
    // the Tip ends. Defaulted: without a ViewModel the Tip shows,
    // as before.
    hasSeenChatTip: Boolean = false,
    onChatTipShown: () -> Unit = {},
    // Batch 3 PR-3 — engine-v2 turn state: pill/Undo card on the
    // latest assistant message, server cap indicator, TIME-pill
    // picker. All defaulted: the old path renders exactly as before.
    chatTurnState: ChatTurnState = ChatTurnState.Idle,
    serverCapState: ProxyCap? = null,
    chatEngineV2: Boolean = false,
    onChatPillTap: (PillOption, Activity?) -> Unit = { _, _ -> },
    onChatUndoTap: () -> Unit = {},
    // Chat UX PR-2 — result-card row tap opens the live task
    // (ViewModel re-reads it into openTaskRequest).
    onTurnItemClick: (TurnItem) -> Unit = {},
    // Chat UX PR-3 (U6) — the one expanded past-turn history card
    // (session state in the ViewModel) and its toggle. Defaulted:
    // without them no history card is expanded, but the toggle
    // still renders wherever stored rows exist flag-on.
    expandedHistoryMessageId: String? = null,
    onToggleHistoryMessage: (String) -> Unit = {},
    timePickTaskId: String? = null,
    onEngineTimePicked: (Int, Int) -> Unit = { _, _ -> },
    onEngineTimePickDismissed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val timeFormat = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    val draftDateFormat = remember { SimpleDateFormat("EEE, MMM d", Locale.getDefault()) }
    // Batch 6 C4: middle-dot separator, matching the task meta.
    val draftDateTimeFormat = remember { SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault()) }

    // S3-2 — draft edit dialog state. The dialog edits a COPY of the
    // pending draft; only its Save button pushes back through
    // onDraftEdited. Cancel / dismiss leaves the draft untouched.
    var editingDraft by remember { mutableStateOf<ChatDraft?>(null) }
    // Chat fix (2026-12-03) — which combined-card row is being
    // edited (null = the single pending draft). Save routes to
    // onBrainDumpDraftEdited with this index when set.
    var editingBrainDumpIndex by remember { mutableStateOf<Int?>(null) }
    var editTitle by remember { mutableStateOf("") }
    var editStartMillis by remember { mutableLongStateOf(0L) }
    var showEditDatePicker by remember { mutableStateOf(false) }
    var showEditTimePicker by remember { mutableStateOf(false) }
    // Sprint 3-1 — approved design tokens (brand_colors.xml, single
    // source of truth). The v1 palette (coral-dark primary, peach /
    // lavender / butter tints) and the mascot are gone from this
    // screen: teal is the primary, cream the only tint, coral only a
    // small status dot (never text — see brand_colors.xml).
    val teal = colorResource(R.color.nudgy_teal)
    val ink = colorResource(R.color.nudgy_ink)
    val muted = colorResource(R.color.nudgy_muted)
    // Design Fix Batch 6 (B1): the prototype caps bubbles at 82% of
    // the CONTENT box (screen minus the 18dp padding both sides),
    // not 82% of the screen — bubbles were ~30dp too wide and the
    // opposite gutter ~34dp instead of ~68px. Wrap-content below
    // the cap.
    val maxBubbleWidth = ((LocalConfiguration.current.screenWidthDp - 36) * 0.82f).dp
    // i18n follow-up PR-2 — resolved here (composable scope) so the
    // default above can stay a plain null.
    val thinkingTextValue = thinkingText ?: stringResource(R.string.chat_thinking)

    // i18n follow-up PR-2 — the chips are resources now. The Bengali
    // chip stays Bengali in both locales (D-9); "Show today's tasks"
    // renders as "আজকের কাজগুলো দেখাও" in bn so the two chips never
    // collide into one identical label.
    val quickPrompts = listOf(
        stringResource(R.string.today_plan_my_day),
        stringResource(R.string.chat_chip_show_tasks),
        stringResource(R.string.chat_chip_free_time),
        stringResource(R.string.chat_chip_block_focus),
        stringResource(R.string.chat_chip_remember),
        stringResource(R.string.chat_chip_show_tasks_bn)
    )

    // Bottom-anchored list: reverseLayout lays items out from the
    // bottom, so the newest message sits directly above the input bar
    // and short content sits at the bottom too — no void below the
    // last message, with the keyboard open or closed. Pinning to the
    // bottom is scrollToItem(0): offset 0 in a reversed list, which
    // does NOT depend on viewport size — unlike the old
    // scroll-to-lastIndex, whose bottom-pinned offset changed while
    // the IME was still resizing, so the scroll ended stale and the
    // keyboard gap remained (PR #48). Instant, not animated: an
    // animation target computed mid-resize goes stale the same way.
    // WindowInsets.isImeVisible is snapshot-state-backed, so reading
    // it here re-runs this effect when the keyboard opens or closes.
    val isImeVisible = WindowInsets.isImeVisible
    LaunchedEffect(messages.size, isThinking, isListening, isImeVisible) {
        listState.scrollToItem(0)
    }

    // Chat fix (2026-12-03) — the Tip is a one-time hint AND it must
    // never sit under a pending confirmation card: a pending card is
    // the newest thing the user must see, and the Tip below it reads
    // as the last message (the reported bug). The flag flips when a
    // visit that displayed the Tip ENDS (DisposableEffect), not on
    // first render — so the Tip stays visible for the whole first
    // visit instead of flashing away. With the Tip gone, the
    // scrollToItem(0) above pins the viewport to the newest message
    // (the pending card), which is what the user must act on.
    val hasPendingCard = pendingDraft != null || pendingBrainDumpDrafts.isNotEmpty() ||
        pendingPlanDrafts.isNotEmpty() || pendingPriorityMessageId != null ||
        chatTurnState is ChatTurnState.AwaitingPill ||
        chatTurnState is ChatTurnState.Undoable
    val showChatTip = !hasSeenChatTip && !hasPendingCard
    var chatTipWasShown by remember { mutableStateOf(false) }
    LaunchedEffect(showChatTip) {
        if (showChatTip) chatTipWasShown = true
    }
    val chatTipWasShownState = rememberUpdatedState(chatTipWasShown)
    DisposableEffect(Unit) {
        onDispose { if (chatTipWasShownState.value) onChatTipShown() }
    }

    // isSpeaking is intentionally unused: the chat never speaks
    // (§4.4 — the reply is a short notification sound, never TTS), so
    // there is no TALKING mood and no mascot anywhere on this screen.
    // The parameter stays so the call sites (NavHost, smoke tests)
    // keep compiling unchanged.

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colorResource(R.color.nudgy_background))
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = NudgyTokens.screenPadding),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Sprint 7 — backbar (prototype scr-chat). Batch 8a:
            // shared NudgyBackBar; tag/callback unchanged.
            NudgyBackBar(
                title = stringResource(R.string.nav_chat),
                onBack = onNavigateBack,
                testTag = "chat_backbar"
            )
            // Sprint 7 — intro (prototype-verbatim). Fixed under the
            // backbar like the Templates intro, so it is always
            // visible; the quick-prompt pills stay in the thread's
            // hero item below. Batch 6 A4: margin 0 2 14, 13sp
            // lh19.5. Fixed (not scrolling with the thread) is the
            // approved deviation D9 — with reverseLayout an in-list
            // intro lands at the far end.
            Text(
                text = stringResource(
                    if (chatEngineV2) R.string.chat_intro_v2
                    else R.string.chat_intro
                ),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp, lineHeight = 19.5.sp
                ),
                color = muted,
                modifier = Modifier.padding(start = 2.dp, end = 2.dp, bottom = 14.dp)
            )
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                // Batch 6 A6: prototype rhythm — bubble margin-bottom
                // 10, confirm-card 12 (card-bearing items add +2 at
                // their visual bottom below).
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Batch 6 A6: 0-height anchor item — the 10dp item
                // gap alone is the space below the last item (was
                // 12 + 16 = 28).
                item(key = "trailing_spacer") {
                    Spacer(modifier = Modifier.height(0.dp))
                }

                // Design fix 17 (H3) — the prototype's closing Tip
                // bubble (scr-chat): a static hint at the bottom of
                // the thread, above the input bar. Batch 6 B8/D3:
                // the prototype Tip DOES carry the "NUDGY" who label
                // (P:772) — the old no-label claim was wrong.
                // Chat fix (2026-12-03): one-time only (the
                // persisted flag) and never while a confirmation
                // card is pending — the item renders only when
                // showChatTip is true, so a pending card is never
                // pushed above the fold by the Tip.
                if (showChatTip) {
                    item(key = "tip_bubble") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Start,
                            verticalAlignment = Alignment.Top
                        ) {
                            ChatBubble(
                                senderIsUser = false,
                                whoLabel = "NUDGY",
                                text = stringResource(R.string.chat_tip),
                                maxBubbleWidth = maxBubbleWidth,
                                modifier = Modifier.testTag("chat_tip_bubble")
                            )
                        }
                    }
                }

                if (isThinking) {
                    item(key = "thinking_indicator") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Batch 6 B9: aligned to the ai bubble —
                            // tail corner 6 bottomStart, padding
                            // 11x14, NUDGY who label (phase strings
                            // themselves stay banked, untouched).
                            Surface(
                                shape = RoundedCornerShape(18.dp).copy(bottomStart = androidx.compose.foundation.shape.CornerSize(6.dp)),
                                color = Color.White,
                                border = androidx.compose.foundation.BorderStroke(1.dp, NudgyCardBorder)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
                                ) {
                                    Text(
                                        text = "NUDGY",
                                        style = chatWhoLabelStyle(),
                                        color = muted
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                    // Thinking dots: three dots fading in
                                    // sequence, Gemini-style, next to the
                                    // phase text (ভাবছি… / শিডিউল করছি… /
                                    // টাস্ক তৈরি করছি…).
                                    val infiniteTransition = rememberInfiniteTransition(label = "thinking_dots")
                                    repeat(3) { index ->
                                        val dotAlpha by infiniteTransition.animateFloat(
                                            initialValue = 0.25f,
                                            targetValue = 1f,
                                            animationSpec = infiniteRepeatable(
                                                animation = tween(durationMillis = 600, delayMillis = index * 200),
                                                repeatMode = RepeatMode.Reverse
                                            ),
                                            label = "thinking_dot_$index"
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .alpha(dotAlpha)
                                                .background(teal, CircleShape)
                                        )
                                        if (index < 2) Spacer(modifier = Modifier.width(4.dp))
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = thinkingTextValue,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = 13.sp,
                                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                                        ),
                                        color = muted
                                    )
                                    }
                                }
                            }
                        }
                    }
                }

                // Chat Message Stream
                items(messages.reversed(), key = { it.id }) { message ->
                    if (message.senderIsUser) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            // Sprint 7 — WHO label (prototype
                            // scr-chat): "YOU · VOICE" on voice
                            // messages, "YOU" on typed ones.
                            ChatBubble(
                                senderIsUser = true,
                                whoLabel = if (message.isVoice) {
                                    stringResource(R.string.chat_sender_you_voice)
                                } else {
                                    stringResource(R.string.chat_sender_you)
                                },
                                text = message.text,
                                maxBubbleWidth = maxBubbleWidth
                            )
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Start,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    // Chat UX PR-3 (U6/U7) — a past
                                    // turn with stored rows (flag-on
                                    // only; flag-off never wrote any
                                    // and shows no menu) gets the
                                    // three-dot toggle beside its
                                    // bubble and the same toggle on
                                    // long-press. The LIVE turn is
                                    // excluded: its card is already
                                    // open below with pill+Undo, and
                                    // those never come back on a
                                    // past turn — history is rows +
                                    // task-open only.
                                    val liveTurnMessageId = when (
                                        val turnState = chatTurnState
                                    ) {
                                        is ChatTurnState.AwaitingPill ->
                                            turnState.messageId
                                        is ChatTurnState.Undoable ->
                                            turnState.messageId
                                        else -> null
                                    }
                                    val hasHistory = chatEngineV2 &&
                                        message.turnItems.isNotEmpty() &&
                                        message.id != liveTurnMessageId
                                    val historyExpanded = hasHistory &&
                                        expandedHistoryMessageId ==
                                        message.id
                                    val historyLabel = stringResource(
                                        if (historyExpanded) {
                                            R.string.chat_history_hide
                                        } else {
                                            R.string.chat_history_show
                                        }
                                    )
                                    Row(
                                        verticalAlignment =
                                            Alignment.Top
                                    ) {
                                        // Sprint 7 — WHO label
                                        // (prototype scr-chat).
                                        ChatBubble(
                                            senderIsUser = false,
                                            whoLabel = "NUDGY",
                                            text = message.text,
                                            maxBubbleWidth =
                                                maxBubbleWidth,
                                            modifier = if (hasHistory) {
                                                Modifier
                                                    .testTag(
                                                        "chat_history_bubble_" +
                                                            message.id
                                                    )
                                                    .semantics {
                                                        onLongClick(
                                                            historyLabel
                                                        ) {
                                                            onToggleHistoryMessage(
                                                                message.id
                                                            )
                                                            true
                                                        }
                                                    }
                                                    .pointerInput(
                                                        message.id
                                                    ) {
                                                        detectTapGestures(
                                                            onLongPress = {
                                                                onToggleHistoryMessage(
                                                                    message.id
                                                                )
                                                            }
                                                        )
                                                    }
                                            } else {
                                                Modifier
                                            }
                                        )
                                        if (hasHistory) {
                                            TurnHistoryToggle(
                                                expanded =
                                                    historyExpanded,
                                                onToggle = {
                                                    onToggleHistoryMessage(
                                                        message.id
                                                    )
                                                },
                                                modifier = Modifier
                                                    .testTag(
                                                        "chat_history_toggle_" +
                                                            message.id
                                                    )
                                            )
                                        }
                                    }
                                    if (historyExpanded) {
                                        Spacer(
                                            modifier =
                                                Modifier.height(10.dp)
                                        )
                                        ChatEngineCard(
                                            turnItems =
                                                message.turnItems,
                                            pills = emptyList(),
                                            hasUndo = false,
                                            isThinking = false,
                                            onPillTap = { _, _ -> },
                                            onUndoTap = {},
                                            onTurnItemClick =
                                                onTurnItemClick,
                                            cardTestTag =
                                                "chat_history_card"
                                        )
                                    }

                                    // Action Card 1: Task Preview
                                    if (message.actionType == ChatActionType.TASK_PREVIEW && message.associatedTask != null) {
                                        val task = message.associatedTask
                                        Spacer(modifier = Modifier.height(10.dp))
                                        ChatReceiptCard(
                                            icon = NudgyIcons.CheckCircle,
                                            title = task.title,
                                            meta = stringResource(
                                                R.string.chat_task_preview_meta,
                                                priorityLabel(task.priority),
                                                timeFormat.format(task.dueDateEpochMillis)
                                            )
                                        ) {
                                            NudgyPillButton(
                                                text = stringResource(R.string.chat_view_task),
                                                onClick = { onTaskClick(task) },
                                                modifier = Modifier.padding(start = 8.dp),
                                                size = NudgyPillButtonSize.Small
                                            )
                                        }
                                    }

                                    // Action Card 1b: Event Preview Card
                                    if (message.actionType == ChatActionType.EVENT_CREATED && message.associatedEvent != null) {
                                        val event = message.associatedEvent
                                        Spacer(modifier = Modifier.height(10.dp))
                                        ChatReceiptCard(
                                            icon = NudgyIcons.Clock,
                                            title = event.title,
                                            // Batch 6 C4: middle-dot
                                            // separator to match task meta.
                                            meta = "${timeFormat.format(event.startEpochMillis)} – ${timeFormat.format(event.endEpochMillis)} · ${event.locationOrLink ?: "Google Meet"}"
                                        ) {
                                            ChatScheduledPill()
                                        }
                                    }

                                    // S3-2 — Action Card 1c: Draft Preview.
                                    // The pre-save approval (Q2 = (a)): this
                                    // card renders ONLY on the message the
                                    // pending draft is attached to, and only
                                    // while the ViewModel still holds the
                                    // draft. Save confirms and saves, Edit changes
                                    // the draft, Discard drops it — nothing
                                    // is in the DB yet. The TASK_PREVIEW /
                                    // EVENT_CREATED cards above stay as the
                                    // POST-save receipt.
                                    if (message.actionType == ChatActionType.DRAFT_PREVIEW &&
                                        message.id == pendingDraftMessageId && pendingDraft != null
                                    ) {
                                        val draft = pendingDraft
                                        Spacer(modifier = Modifier.height(10.dp))
                                        // Batch 6 C2/D10: title alone
                                        // (15/700), leading icon dropped —
                                        // combined cards never had one.
                                        ChatConfirmCardShell(
                                            title = draft.title,
                                            modifier = Modifier.testTag("draft_preview_card")
                                        ) {
                                                // Sprint 3-5 — the split preview: the parent
                                                // title is the header above; the card lists
                                                // the subtasks with a per-item remove, then
                                                // Save / Discard. No time line (a split
                                                // has no time) and no Edit button.
                                                if (draft.kind == DraftKind.SUBTASK_SPLIT) {
                                                    Text(
                                                        // i18n follow-up PR-2 — one resource,
                                                        // resolved in the DRAFT's language
                                                        // (draftLanguageString), not the app locale.
                                                        text = draftLanguageString(
                                                            R.string.chat_split_header,
                                                            draft.isBengali,
                                                            draft.subtaskTitles.size
                                                        ),
                                                        style = chatCardMetaStyle(),
                                                        color = muted
                                                    )
                                                    draft.subtaskTitles.forEachIndexed { index, sub ->
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = NudgyIcons.CheckCircle,
                                                                contentDescription = null,
                                                                tint = teal,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                            Spacer(modifier = Modifier.width(6.dp))
                                                            Text(
                                                                text = sub,
                                                                style = MaterialTheme.typography.bodyMedium,
                                                                color = ink,
                                                                modifier = Modifier.weight(1f)
                                                            )
                                                            IconButton(
                                                                onClick = { onRemoveSplitSubtask(index) },
                                                                modifier = Modifier.testTag("split_subtask_remove_$index").size(40.dp)
                                                            ) {
                                                                Icon(
                                                                    imageVector = NudgyIcons.Close,
                                                                    contentDescription = stringResource(R.string.common_remove_item, sub),
                                                                    tint = muted,
                                                                    modifier = Modifier.size(18.dp)
                                                                )
                                                            }
                                                        }
                                                    }
                                                    Spacer(modifier = Modifier.height(12.dp))
                                                    FlowRow(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                                    ) {
                                                        NudgyPillButton(
                                                            text = stringResource(R.string.common_save),
                                                            onClick = onConfirmDraft,
                                                            size = NudgyPillButtonSize.Small,
                                                            testTag = "draft_confirm_button"
                                                        )
                                                        NudgyPillButton(
                                                            text = stringResource(R.string.chat_discard),
                                                            onClick = onDiscardDraft,
                                                            variant = NudgyPillButtonVariant.Ghost,
                                                            size = NudgyPillButtonSize.Small,
                                                            testTag = "draft_discard_button"
                                                        )
                                                    }
                                                } else {
                                                // i18n follow-up PR-2 — the TASK meta is built
                                                // from resources, so its pieces resolve here
                                                // (composable scope): buildString's lambda
                                                // cannot call stringResource. The separators
                                                // (" · ") stay in code; the words are keys.
                                                val draftMetaDay = relativeDayLabelResource(draft.startEpochMillis)
                                                val draftMetaPriority = stringResource(
                                                    R.string.chat_draft_meta_priority,
                                                    priorityLabel(draft.priority)
                                                )
                                                val draftMetaLead = draft.reminderEpochMillis
                                                    ?.let { draft.startEpochMillis - it }
                                                    ?.takeIf { it >= 0 }
                                                    ?.let { formatReminderLeadResource(it) }
                                                Text(
                                                    text = when (draft.kind) {
                                                        // Design fix 17 (H2) — prototype
                                                        // scr-chat meta: "{Today, |Tomorrow, }
                                                        // EEE, MMM d · h:mm a · Priority: High
                                                        // [· Reminder 2h before]". No "Due:"
                                                        // prefix, middle-dot separators, and
                                                        // the reminder lead when the draft
                                                        // carries one (lead 0 = at due time;
                                                        // null = no segment, never a made-up
                                                        // number).
                                                        DraftKind.TASK -> buildString {
                                                            append(draftMetaDay)
                                                            append(" · ")
                                                            append(timeLabel(draft.startEpochMillis))
                                                            append(" · ")
                                                            append(draftMetaPriority)
                                                            if (draftMetaLead != null) {
                                                                append(" · ")
                                                                append(draftMetaLead)
                                                            }
                                                        }
                                                        // Batch 9 C4: lead-time form
                                                        // (prototype "Reminder 2h
                                                        // before"), mirroring the TASK
                                                        // meta minus priority; the old
                                                        // "Reminder: <date>" string is
                                                        // only the no-lead fallback.
                                                        DraftKind.REMINDER -> if (draftMetaLead != null) {
                                                            buildString {
                                                                append(draftMetaDay)
                                                                append(" · ")
                                                                append(timeLabel(draft.startEpochMillis))
                                                                append(" · ")
                                                                append(draftMetaLead)
                                                            }
                                                        } else {
                                                            stringResource(
                                                                R.string.chat_draft_meta_reminder,
                                                                draftDateTimeFormat.format(draft.startEpochMillis)
                                                            )
                                                        }
                                                        DraftKind.SCHEDULE -> "${draftDateTimeFormat.format(draft.startEpochMillis)} – ${timeFormat.format(draft.endEpochMillis ?: draft.startEpochMillis)} · ${draft.scheduleLocation ?: "Google Meet"}"
                                                        DraftKind.FOCUS_EVENT -> "${draftDateTimeFormat.format(draft.startEpochMillis)} – ${timeFormat.format(draft.endEpochMillis ?: draft.startEpochMillis)} · " + pluralStringResource(
                                                            R.plurals.duration_minutes,
                                                            draft.focusDurationMinutes,
                                                            draft.focusDurationMinutes
                                                        )
                                                        // Unreachable: a split renders in the
                                                        // branch above, never this subtitle.
                                                        DraftKind.SUBTASK_SPLIT -> ""
                                                    },
                                                    style = chatCardMetaStyle(),
                                                    color = muted
                                                )
                                                if (draft.conflictingTitle != null) {
                                                    Spacer(modifier = Modifier.height(4.dp))
                                                    Text(
                                                        text = draftLanguageString(
                                                            R.string.chat_conflict_warning,
                                                            draft.isBengali,
                                                            draft.conflictingTitle ?: ""
                                                        ),
                                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                                                        color = NudgyTealDark
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(12.dp))
                                                // i18n follow-up PR-2 — FlowRow, not Row:
                                                // the Bengali labels do not fit one line
                                                // on a 360dp screen (runs 1335–1337);
                                                // FlowRow wraps Discard to a second
                                                // line instead of clipping it, so the
                                                // buttons stay reachable on any font
                                                // or screen width. Batch 6 C6/C7:
                                                // btn-sm pills (min-38, pad 7x14,
                                                // 14/500) via the chrome extension.
                                                FlowRow(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    NudgyPillButton(
                                                        text = stringResource(R.string.common_save),
                                                        onClick = onConfirmDraft,
                                                        size = NudgyPillButtonSize.Small,
                                                        testTag = "draft_confirm_button"
                                                    )
                                                    NudgyPillButton(
                                                        text = stringResource(R.string.common_edit),
                                                        onClick = {
                                                            editingDraft = draft
                                                            editTitle = draft.title
                                                            editStartMillis = draft.startEpochMillis
                                                        },
                                                        variant = NudgyPillButtonVariant.Soft,
                                                        size = NudgyPillButtonSize.Small,
                                                        testTag = "draft_edit_button"
                                                    )
                                                    NudgyPillButton(
                                                        text = stringResource(R.string.chat_discard),
                                                        onClick = onDiscardDraft,
                                                        variant = NudgyPillButtonVariant.Ghost,
                                                        size = NudgyPillButtonSize.Small,
                                                        testTag = "draft_discard_button"
                                                    )
                                                }
                                                }
                                        }
                                    }

                                    // S3-4 — Action Card 1d: Brain Dump
                                    // combined preview (Q9 = (a)). One card
                                    // for ALL split drafts: each row shows
                                    // title + time with its own remove
                                    // button; Save-all saves every
                                    // remaining draft, Discard drops them
                                    // all. Renders only on the message the
                                    // dump is attached to, and only while
                                    // the ViewModel still holds the drafts.
                                    if (message.actionType == ChatActionType.DRAFT_PREVIEW &&
                                        message.id == pendingBrainDumpMessageId && pendingBrainDumpDrafts.isNotEmpty()
                                    ) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        ChatConfirmCardShell(
                                            title = stringResource(
                                                if (brainDumpCardIsTypedSplit) R.string.chat_split_title else R.string.chat_brain_dump_title
                                            ) + " — " + pluralStringResource(
                                                R.plurals.chat_task_count,
                                                pendingBrainDumpDrafts.size,
                                                pendingBrainDumpDrafts.size
                                            ),
                                            modifier = Modifier.testTag("brain_dump_preview_card")
                                        ) {
                                                pendingBrainDumpDrafts.forEachIndexed { index, item ->
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = if (item.kind == DraftKind.SCHEDULE || item.kind == DraftKind.FOCUS_EVENT) NudgyIcons.Clock else NudgyIcons.CheckCircle,
                                                            contentDescription = null,
                                                            tint = teal,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = item.title,
                                                                style = MaterialTheme.typography.bodyMedium,
                                                                color = ink
                                                            )
                                                            Text(
                                                                text = draftDateTimeFormat.format(item.startEpochMillis),
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = muted
                                                            )
                                                        }
                                                        // Chat fix (2026-12-03) — per-item
                                                        // Edit: opens the same draft-edit
                                                        // dialog as the single card
                                                        // (title + date + time); Save routes
                                                        // back with this row's index.
                                                        // Batch 6 C8/C9: small soft pill.
                                                        NudgyPillButton(
                                                            text = stringResource(R.string.common_edit),
                                                            onClick = {
                                                                editingBrainDumpIndex = index
                                                                editingDraft = item
                                                                editTitle = item.title
                                                                editStartMillis = item.startEpochMillis
                                                            },
                                                            variant = NudgyPillButtonVariant.Soft,
                                                            size = NudgyPillButtonSize.Small,
                                                            testTag = "brain_dump_edit_$index"
                                                        )
                                                        IconButton(
                                                            onClick = { onRemoveBrainDumpDraft(index) },
                                                            modifier = Modifier.testTag("brain_dump_remove_$index").size(40.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = NudgyIcons.Close,
                                                                contentDescription = stringResource(R.string.common_remove_item, item.title),
                                                                tint = muted,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(12.dp))
                                                FlowRow(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    NudgyPillButton(
                                                        text = stringResource(R.string.chat_save_all),
                                                        onClick = onConfirmBrainDump,
                                                        size = NudgyPillButtonSize.Small,
                                                        testTag = "brain_dump_confirm_button"
                                                    )
                                                    NudgyPillButton(
                                                        text = stringResource(R.string.chat_discard),
                                                        onClick = onDiscardBrainDump,
                                                        variant = NudgyPillButtonVariant.Ghost,
                                                        size = NudgyPillButtonSize.Small,
                                                        testTag = "brain_dump_discard_button"
                                                    )
                                                }
                                        }
                                    }

                                    // S3-6 — Action Card 1e: Day Plan
                                    // combined preview (feature 21, Q4 =
                                    // (a)). One card for ALL proposed
                                    // focus blocks: each row shows task
                                    // + slot range with its own remove
                                    // button; Save-all schedules every
                                    // remaining block, Discard drops them
                                    // all. Same pattern as the brain-dump
                                    // card (1d); renders only on the
                                    // message the plan is attached to,
                                    // and only while the ViewModel still
                                    // holds the drafts.
                                    if (message.actionType == ChatActionType.DRAFT_PREVIEW &&
                                        message.id == pendingPlanMessageId && pendingPlanDrafts.isNotEmpty()
                                    ) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        ChatConfirmCardShell(
                                            title = stringResource(R.string.chat_day_plan_title) + " — " + pluralStringResource(
                                                R.plurals.chat_focus_block_count,
                                                pendingPlanDrafts.size,
                                                pendingPlanDrafts.size
                                            ),
                                            modifier = Modifier.testTag("day_plan_preview_card")
                                        ) {
                                                pendingPlanDrafts.forEachIndexed { index, item ->
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = NudgyIcons.Clock,
                                                            contentDescription = null,
                                                            tint = teal,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = item.title,
                                                                style = MaterialTheme.typography.bodyMedium,
                                                                color = ink
                                                            )
                                                            val planEnd = item.endEpochMillis
                                                                ?: (item.startEpochMillis + item.focusDurationMinutes * 60 * 1000L)
                                                            Text(
                                                                text = "${timeFormat.format(item.startEpochMillis)} – ${timeFormat.format(planEnd)}",
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = muted
                                                            )
                                                        }
                                                        IconButton(
                                                            onClick = { onRemovePlanDraft(index) },
                                                            modifier = Modifier.testTag("day_plan_remove_$index").size(40.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = NudgyIcons.Close,
                                                                contentDescription = stringResource(R.string.common_remove_item, item.title),
                                                                tint = muted,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(12.dp))
                                                FlowRow(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    NudgyPillButton(
                                                        text = stringResource(R.string.chat_save_all),
                                                        onClick = onConfirmPlan,
                                                        size = NudgyPillButtonSize.Small,
                                                        testTag = "day_plan_confirm_button"
                                                    )
                                                    NudgyPillButton(
                                                        text = stringResource(R.string.chat_discard),
                                                        onClick = onDiscardPlan,
                                                        variant = NudgyPillButtonVariant.Ghost,
                                                        size = NudgyPillButtonSize.Small,
                                                        testTag = "day_plan_discard_button"
                                                    )
                                                }
                                        }
                                    }

                                    // Action Card 2: Focus Time Proposal
                                    if (message.actionType == ChatActionType.FOCUS_TIME_PROPOSAL && message.focusStartMillis != null && message.focusEndMillis != null) {
                                        var focusScheduled by remember { mutableStateOf(message.focusActionCompleted) }
                                        Spacer(modifier = Modifier.height(10.dp))
                                        // i18n follow-up PR-2 — resolved here, in
                                        // @Composable scope: stringResource cannot be
                                        // called inside the button's onClick below.
                                        val focusTimeLabel = stringResource(R.string.chat_focus_time)
                                        ChatReceiptCard(
                                            icon = NudgyIcons.Clock,
                                            title = stringResource(
                                                R.string.chat_focus_session_title,
                                                message.focusDurationMinutes
                                            ),
                                            meta = "${timeFormat.format(message.focusStartMillis)} – ${timeFormat.format(message.focusEndMillis)}"
                                        ) {
                                            if (focusScheduled) {
                                                ChatScheduledPill()
                                            } else {
                                                NudgyPillButton(
                                                    text = stringResource(R.string.chat_block_time),
                                                    onClick = {
                                                        focusScheduled = true
                                                        onBlockFocusTime(message.focusStartMillis, message.focusEndMillis, focusTimeLabel, message.id)
                                                    },
                                                    modifier = Modifier.padding(start = 8.dp),
                                                    size = NudgyPillButtonSize.Small
                                                )
                                            }
                                        }
                                    }

                                    // S3-6 — Action Card 3: Priority
                                    // Apply (feature 22, Q5 = (a)). The
                                    // DAILY_PLAN reply lists the day in
                                    // priority order; this card applies
                                    // that order to My Day (plannedStart
                                    // stamping, the Plan pick path).
                                    // Renders only on the message the
                                    // pending order is attached to —
                                    // once applied or dismissed, the
                                    // ViewModel clears the pending id and
                                    // the card disappears, leaving the
                                    // numbered reply in history.
                                    if (message.actionType == ChatActionType.DAILY_PLAN &&
                                        message.id == pendingPriorityMessageId
                                    ) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Surface(
                                            modifier = Modifier.fillMaxWidth().testTag("priority_apply_card"),
                                            shape = RoundedCornerShape(18.dp),
                                            color = Color.White,
                                            border = androidx.compose.foundation.BorderStroke(1.dp, NudgyDoneChipBorder)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(14.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.chat_apply_order),
                                                    style = chatCardTitleStyle(),
                                                    color = ink,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                NudgyPillButton(
                                                    text = stringResource(R.string.common_apply),
                                                    onClick = onApplyPriorityOrder,
                                                    modifier = Modifier.padding(start = 8.dp),
                                                    size = NudgyPillButtonSize.Small,
                                                    testTag = "priority_apply_button"
                                                )
                                                NudgyPillButton(
                                                    text = stringResource(R.string.chat_not_now),
                                                    onClick = onDismissPriorityOrder,
                                                    variant = NudgyPillButtonVariant.Ghost,
                                                    size = NudgyPillButtonSize.Small,
                                                    testTag = "priority_dismiss_button",
                                                    contentColor = muted
                                                )
                                            }
                                        }
                                    }

                                    // Contextual Quick Suggestions chips under Nudgy message.
                                    // Chat UX PR-2 (U3): the welcome message's
                                    // own suggestion row is gone — the hero
                                    // quick prompts are the one row on the
                                    // first screen. Rows seeded before this
                                    // change still carry suggestions in Room,
                                    // so the welcome id pattern hides them;
                                    // later messages keep their contextual
                                    // suggestions.
                                    if (message.quickSuggestions.isNotEmpty() &&
                                        !message.id.startsWith(ChatRepository.WELCOME_ID_PREFIX)
                                    ) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            message.quickSuggestions.forEach { suggestion ->
                                                NudgyChip(
                                                    label = suggestion,
                                                    selected = false,
                                                    // C1: disabled while thinking (see
                                                    // quick-prompt pills below).
                                                    enabled = !isThinking,
                                                    action = true,
                                                    onClick = { onSendMessage(suggestion) }
                                                )
                                            }
                                        }
                                    }

                                    // Batch 3 PR-3 — engine card: what
                                    // the turn did (turnItems, thin
                                    // rows since Chat UX PR-2), its
                                    // pills (max 3) and Undo. Only on
                                    // the message the turn state is
                                    // attached to.
                                    val engineTurnItems: List<TurnItem>
                                    val enginePills: List<PillOption>
                                    val engineHasUndo: Boolean
                                    when (val turnState = chatTurnState) {
                                        is ChatTurnState.AwaitingPill -> {
                                            val mine = turnState.messageId == message.id
                                            engineTurnItems = if (mine) turnState.turnItems else emptyList()
                                            enginePills = if (mine) turnState.options else emptyList()
                                            engineHasUndo = mine && turnState.undo != null
                                        }
                                        is ChatTurnState.Undoable -> {
                                            val mine = turnState.messageId == message.id
                                            engineTurnItems = if (mine) turnState.turnItems else emptyList()
                                            enginePills = emptyList()
                                            engineHasUndo = mine
                                        }
                                        else -> {
                                            engineTurnItems = emptyList()
                                            enginePills = emptyList()
                                            engineHasUndo = false
                                        }
                                    }
                                    if (engineTurnItems.isNotEmpty() ||
                                        enginePills.isNotEmpty() || engineHasUndo
                                    ) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        ChatEngineCard(
                                            turnItems = engineTurnItems,
                                            pills = enginePills,
                                            hasUndo = engineHasUndo,
                                            isThinking = isThinking,
                                            onPillTap = onChatPillTap,
                                            onUndoTap = onChatUndoTap,
                                            onTurnItemClick = onTurnItemClick
                                        )
                                    }

                                    // Batch 6 A6: card-bearing items get +2
                                    // at their visual bottom (confirm-card
                                    // margin 12 vs bubble 10).
                                    val hasCard =
                                        (message.actionType == ChatActionType.TASK_PREVIEW && message.associatedTask != null) ||
                                            (message.actionType == ChatActionType.EVENT_CREATED && message.associatedEvent != null) ||
                                            (message.actionType == ChatActionType.DRAFT_PREVIEW &&
                                                ((message.id == pendingDraftMessageId && pendingDraft != null) ||
                                                    (message.id == pendingBrainDumpMessageId && pendingBrainDumpDrafts.isNotEmpty()) ||
                                                    (message.id == pendingPlanMessageId && pendingPlanDrafts.isNotEmpty()))) ||
                                            (message.actionType == ChatActionType.FOCUS_TIME_PROPOSAL &&
                                                message.focusStartMillis != null && message.focusEndMillis != null) ||
                                            (message.actionType == ChatActionType.DAILY_PLAN &&
                                                message.id == pendingPriorityMessageId)
                                    if (hasCard) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // Voice Listening Indicator Banner. During a brain dump
                // (S3-4) the banner stays up between utterances — the
                // recognizer's isListening flickers false while the
                // session restarts it — and shows the transcript heard
                // so far, so the user sees what was caught.
                if (isListening || isBrainDumpActive) {
                    item(key = "listening_banner") {
                        // Batch 6 G1/D6: banner kept (brain-dump
                        // transcript has no toast equivalent), radius
                        // 18 + 1dp line border — was borderless white
                        // on canvas, the weakest separation in the
                        // slice.
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = Color.White,
                            border = androidx.compose.foundation.BorderStroke(1.dp, NudgyCardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = teal,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = if (isBrainDumpActive) stringResource(R.string.chat_listening_brain_dump) else stringResource(R.string.chat_listening),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = ink
                                    )
                                    if (isBrainDumpActive && brainDumpTranscript.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = brainDumpTranscript,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = muted,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Hero — Sprint 7: the intro paragraph moved out to
                // the fixed header above (prototype scr-chat); only
                // the quick-prompt pills stay here, at the top of the
                // thread. The pills are behaviour (S3), not
                // decoration: tapping one sends that command.
                // Batch 6 E1/E3/D2: empty-state-only (thread at most
                // the seeded welcome message) — chips buried at the
                // far end of a reversed list serve nobody. Chips are
                // the prototype chip spec via the action variant.
                if (messages.size <= 1) {
                    item(key = "hero") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                        ) {
                            // Quick Prompt Pills
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                quickPrompts.forEach { prompt ->
                                    NudgyChip(
                                        label = prompt,
                                        selected = false,
                                        // C1: disabled while a reply is
                                        // pending — a second prompt must
                                        // not start a second send run
                                        // (duplicate tasks / double-spent
                                        // turns). The guard in
                                        // ChatViewModel.sendMessage is the
                                        // backstop; this is the visible one.
                                        enabled = !isThinking,
                                        action = true,
                                        onClick = { onSendMessage(prompt) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Ads: rewarded entry — shown ONLY when the free daily chat cap
            // is hit. The reward (+1 AI turn) is granted only after a
            // completed ad view; a closed or skipped ad grants nothing.
            // Local (preFilter) commands still work while capped.
            if (adsEnabled && chatCapState?.isCapped == true) {
                // A failed rewarded load leaves the button tappable as a
                // retry — the user must never be stranded on "Loading ad…".
                val showRewardedRetry = !rewardedAdReady && rewardedLoadError != null
                // Batch 6 F2: radius 18, 1dp line border, flat —
                // was the only elevated surface in the slice.
                // Gating/callbacks/tag untouched.
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White,
                    border = androidx.compose.foundation.BorderStroke(1.dp, NudgyCardBorder),
                    shadowElevation = 0.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.chat_rewarded_title),
                            color = ink,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            // i18n follow-up PR-2 — the trailing-space
                            // lead-in is one format key now (never a
                            // quoted resource): the EN text is identical.
                            text = if (chatCapState.canEarnMoreRewarded) {
                                stringResource(
                                    R.string.chat_rewarded_body,
                                    chatCapState.rewardedTurnsGrantedToday,
                                    chatCapState.maxRewardedTurnsPerDay
                                )
                            } else {
                                stringResource(
                                    R.string.chat_rewarded_exhausted,
                                    chatCapState.maxRewardedTurnsPerDay
                                )
                            },
                            color = muted,
                            fontSize = 13.sp,
                            lineHeight = 19.5.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        // Batch 6 F3: regular .btn pill; disabled is
                        // the chrome track/dim (was a muted slab).
                        // S3-4 — the smoke test taps the offer by tag.
                        NudgyPillButton(
                            text = when {
                                rewardedAdReady || !chatCapState.canEarnMoreRewarded -> stringResource(R.string.chat_rewarded_watch)
                                showRewardedRetry -> stringResource(R.string.chat_rewarded_retry)
                                else -> stringResource(R.string.chat_rewarded_loading)
                            },
                            onClick = if (showRewardedRetry) onRetryRewardedAd else onWatchRewardedAd,
                            enabled = chatCapState.canEarnMoreRewarded &&
                                (rewardedAdReady || rewardedLoadError != null),
                            testTag = "rewarded_watch_button"
                        )
                    }
                }
            }

            // Batch 3 PR-3 — server cap indicator (§4.2): quiet while
            // turns remain; at zero the rewarded entry appears (only
            // while ads are on and a grant is still possible).
            if (chatEngineV2 && serverCapState != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            R.string.chat_engine_remaining, serverCapState.remaining
                        ),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                        color = muted,
                        modifier = Modifier.testTag("chat_engine_cap_remaining")
                    )
                    if (serverCapState.remaining <= 0 && adsEnabled &&
                        serverCapState.rewardedAvailable
                    ) {
                        NudgyPillButton(
                            text = stringResource(R.string.chat_rewarded_watch),
                            onClick = onWatchRewardedAd,
                            enabled = rewardedAdReady || rewardedLoadError != null,
                            size = NudgyPillButtonSize.Small,
                            testTag = "chat_engine_rewarded_button"
                        )
                    }
                }
            }

            // Input Bar — the shared ChatInputBar (the same bar the
            // Quick Chat sheet uses). The floating push-to-talk button
            // is gone (S3-1 restyle): the mic in the bar is the one
            // voice entry point. S3-4: the mic shows Stop while a
            // brain-dump session is open, even between utterances.
            ChatInputBar(
                isThinking = isThinking,
                isListening = isListening || isBrainDumpActive,
                onSendMessage = onSendMessage,
                onStartVoice = onStartVoice,
                onStopVoice = onStopVoice,
                voiceLanguage = voiceLanguage,
                onToggleVoiceLanguage = onToggleVoiceLanguage
            )
            // Sprint 7 — footer note (prototype-verbatim): the
            // assistant never saves directly. Batch 6 A5: .tiny
            // 12sp, margin 8 2 0, input/footer stay pinned
            // (approved structure, IME-proven).
            Text(
                text = stringResource(
                    if (chatEngineV2) R.string.chat_footer_note_v2
                    else R.string.chat_footer_note
                ),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 12.sp, lineHeight = 16.sp
                ),
                color = muted,
                modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 8.dp)
            )
        }

        // Batch 3 PR-3 — TIME suggestion pill (B5): the picker, never
        // a parsed label. Initial time is the evening default.
        if (timePickTaskId != null) {
            NudgyTimePickerDialog(
                initialHour = 19,
                initialMinute = 0,
                onTimeSelected = { hour, minute -> onEngineTimePicked(hour, minute) },
                onDismiss = onEngineTimePickDismissed
            )
        }

        // S3-2 — draft edit dialog: title + date + time. The picker
        // millis are UTC midnight (DatePicker contract): the initial
        // value is built in UTC from the draft's local date, and the
        // picked value comes back through Instant + system ZoneId —
        // never a raw local Calendar read of UTC millis (that shifts
        // the day in negative-offset timezones).
        if (editingDraft != null) {
            val base = editingDraft!!
            // Design Fix Batch 4: shared dialog shell only — the
            // form content is unchanged (Chat content = Batch 6).
            NudgyDialog(
                onDismissRequest = { editingDraft = null; editingBrainDumpIndex = null },
                title = stringResource(R.string.chat_edit_draft),
                dismissButton = {
                    NudgyPillButton(
                        text = stringResource(R.string.common_cancel),
                        onClick = { editingDraft = null; editingBrainDumpIndex = null },
                        modifier = Modifier.fillMaxWidth(),
                        variant = NudgyPillButtonVariant.Ghost
                    )
                },
                confirmButton = {
                    NudgyPillButton(
                        text = stringResource(R.string.common_save),
                        onClick = {
                            val updated = base.withTitle(editTitle.trim().ifBlank { base.title })
                                .withStartTime(editStartMillis)
                            // Chat fix (2026-12-03): a combined-card row
                            // routes back with its index; the single
                            // draft routes through onDraftEdited.
                            val brainDumpIndex = editingBrainDumpIndex
                            if (brainDumpIndex != null) {
                                onBrainDumpDraftEdited(brainDumpIndex, updated)
                            } else {
                                onDraftEdited(updated)
                            }
                            editingDraft = null
                            editingBrainDumpIndex = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            ) {
                    Column {
                        // Batch 6 J1: explicit field border colours
                        // (unfocused line, focused teal — prototype
                        // .field); shell/buttons already Batch 4.
                        OutlinedTextField(
                            shape = NudgyTokens.fieldRadius,
                            value = editTitle,
                            onValueChange = { editTitle = it },
                            label = { Text(stringResource(R.string.common_title)) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = NudgyCardBorder,
                                focusedBorderColor = teal
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("draft_edit_title")
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            NudgyPillButton(
                                text = draftDateFormat.format(editStartMillis),
                                onClick = { showEditDatePicker = true },
                                variant = NudgyPillButtonVariant.Soft,
                                size = NudgyPillButtonSize.Small,
                                testTag = "draft_edit_date_button"
                            )
                            NudgyPillButton(
                                text = timeFormat.format(editStartMillis),
                                onClick = { showEditTimePicker = true },
                                variant = NudgyPillButtonVariant.Soft,
                                size = NudgyPillButtonSize.Small,
                                testTag = "draft_edit_time_button"
                            )
                        }
                    }
            }
        }
        if (showEditDatePicker && editingDraft != null) {
            val (year, month, day) = localDateParts(editStartMillis)
            val utcMidnight = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            NudgyDatePickerDialog(
                initialDateMillis = utcMidnight,
                onDateSelected = { dateMillis ->
                    showEditDatePicker = false
                    val picked = Instant.ofEpochMilli(dateMillis)
                        .atZone(ZoneId.systemDefault()).toLocalDate()
                    val cal = Calendar.getInstance().apply { timeInMillis = editStartMillis }
                    editStartMillis = Calendar.getInstance().apply {
                        set(Calendar.YEAR, picked.year)
                        set(Calendar.MONTH, picked.monthValue - 1)
                        set(Calendar.DAY_OF_MONTH, picked.dayOfMonth)
                        set(Calendar.HOUR_OF_DAY, cal.get(Calendar.HOUR_OF_DAY))
                        set(Calendar.MINUTE, cal.get(Calendar.MINUTE))
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                },
                onDismiss = { showEditDatePicker = false }
            )
        }
        if (showEditTimePicker && editingDraft != null) {
            val cal = Calendar.getInstance().apply { timeInMillis = editStartMillis }
            NudgyTimePickerDialog(
                initialHour = cal.get(Calendar.HOUR_OF_DAY),
                initialMinute = cal.get(Calendar.MINUTE),
                onTimeSelected = { hour, minute ->
                    showEditTimePicker = false
                    val (year, month, day) = localDateParts(editStartMillis)
                    editStartMillis = Calendar.getInstance().apply {
                        set(Calendar.YEAR, year)
                        set(Calendar.MONTH, month)
                        set(Calendar.DAY_OF_MONTH, day)
                        set(Calendar.HOUR_OF_DAY, hour)
                        set(Calendar.MINUTE, minute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                },
                onDismiss = { showEditTimePicker = false }
            )
        }
    }
}

/**
 * Design Fix Batch 6 — shared chat geometry, one spec for the full
 * Chat thread and the Quick Chat sheet (brief §2.2/§3.1): bubble
 * padding 11x14, radius 18, tail corner 6, who label 11/700
 * ls0.22 margin-bottom 4, body 14.5/lh21. The who style is a local
 * copy — the global labelSmall role (12/0.6) serves overlines
 * elsewhere and must not move (brief §0.6).
 */
@Composable
internal fun chatWhoLabelStyle(): TextStyle =
    MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.22.sp
    )

/** Confirm/receipt card title: prototype h4 15/700 (brief C2). */
@Composable
internal fun chatCardTitleStyle(): TextStyle =
    MaterialTheme.typography.titleMedium.copy(
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold
    )

/** Confirm/receipt card meta: 13sp lh19.5 muted (brief C3). */
@Composable
internal fun chatCardMetaStyle(): TextStyle =
    MaterialTheme.typography.bodyMedium.copy(
        fontSize = 13.sp,
        lineHeight = 19.5.sp
    )

/**
 * One chat bubble. [maxBubbleWidth] is 82% of the content column
 * (full Chat: screen − 36dp padding; sheet: content column width),
 * never 82% of the screen (brief B1/I8). The ai bubble keeps its
 * 1dp line border instead of the prototype shadow — flat-card
 * decision, and a borderless white bubble is invisible on the
 * white Quick Chat sheet (brief B3, partial-approved).
 */
@Composable
internal fun ChatBubble(
    senderIsUser: Boolean,
    whoLabel: String,
    text: String,
    maxBubbleWidth: Dp,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp).copy(
            bottomEnd = if (senderIsUser) {
                androidx.compose.foundation.shape.CornerSize(6.dp)
            } else {
                androidx.compose.foundation.shape.CornerSize(18.dp)
            },
            bottomStart = if (senderIsUser) {
                androidx.compose.foundation.shape.CornerSize(18.dp)
            } else {
                androidx.compose.foundation.shape.CornerSize(6.dp)
            }
        ),
        color = if (senderIsUser) NudgyPrimary else Color.White,
        border = if (senderIsUser) {
            null
        } else {
            androidx.compose.foundation.BorderStroke(1.dp, NudgyCardBorder)
        },
        modifier = modifier.widthIn(max = maxBubbleWidth)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
            Text(
                text = whoLabel,
                style = chatWhoLabelStyle(),
                color = if (senderIsUser) NudgyWhoOnTeal else NudgyMuted
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge.copy(
                    color = if (senderIsUser) Color.White else NudgyInk
                )
            )
        }
    }
}

/**
 * Confirm-card shell (brief C1/C2): white, 1.5dp teal border,
 * radius 18, padding 14, title 15/700 alone (no leading icon),
 * margin-bottom 6, then the card content.
 */
@Composable
internal fun ChatConfirmCardShell(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        border = androidx.compose.foundation.BorderStroke(1.5.dp, NudgyPrimary)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = chatCardTitleStyle(),
                color = NudgyInk
            )
            Spacer(modifier = Modifier.height(6.dp))
            content()
        }
    }
}

/**
 * Receipt/focus card (brief §2.4): white, radius 18, padding 14,
 * done-chip border (the established done tint), icon 18 + gap 6,
 * title 15/700, meta 13/lh19.5 muted, action at the end.
 */
@Composable
internal fun ChatReceiptCard(
    icon: ImageVector,
    title: String,
    meta: String,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        border = androidx.compose.foundation.BorderStroke(1.dp, NudgyDoneChipBorder)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = NudgyPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = title,
                        style = chatCardTitleStyle(),
                        color = NudgyInk
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = meta,
                    style = chatCardMetaStyle(),
                    color = NudgyMuted
                )
            }
            action()
        }
    }
}

/**
 * The Scheduled pill (brief §0.5/§2.4): teal-soft fill (was white
 * on the white card — invisible), padding 7x12 unified, Check 14
 * teal + gap 4, text 12.5/700 teal-dark.
 */
@Composable
internal fun ChatScheduledPill(modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(100.dp),
        color = NudgyTealSoft,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = NudgyIcons.Check,
                contentDescription = null,
                tint = NudgyPrimary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.chat_scheduled),
                color = NudgyTealDark,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * i18n follow-up PR-2 — a string in the DRAFT's language, not the app
 * locale. The split header and the conflict warning render in the
 * language the draft was written in (draft.isBengali), so the resource
 * is resolved through a locale-wrapped context instead of
 * stringResource. One resource per pair; the code selects by
 * draft.isBengali — never by switching to the app locale.
 */
@Composable
private fun draftLanguageString(@StringRes id: Int, isBengali: Boolean, vararg args: Any): String {
    val context = LocalContext.current
    val code = if (isBengali) SettingsPreferences.LANGUAGE_BENGALI else SettingsPreferences.LANGUAGE_ENGLISH
    return AppLocale.wrap(context, code).getString(id, *args)
}

/**
 * i18n follow-up PR-2 — resource variant of the domain
 * [formatReminderLead] (DayDates.kt, untouched: DayDatesTest asserts
 * the EN forms). Same collapse rule: whole hours collapse to "{h}h",
 * anything else is plain minutes; a lead of 0 fires at the due time.
 */
@Composable
private fun formatReminderLeadResource(leadMillis: Long): String {
    if (leadMillis <= 0L) return stringResource(R.string.chat_reminder_at_due)
    val totalMinutes = (leadMillis / 60_000L).toInt()
    return if (totalMinutes % 60 == 0) {
        stringResource(R.string.chat_reminder_hours_before, totalMinutes / 60)
    } else {
        stringResource(R.string.chat_reminder_minutes_before, totalMinutes)
    }
}

/**
 * i18n follow-up PR-2 — resource variant of the domain
 * [relativeDayLabel] (DayDates.kt, untouched: DayDatesTest asserts the
 * EN forms). The date itself is locale-formatted by [dayLabel]; only
 * the Today/Tomorrow words come from resources, so the draft meta
 * never renders half-English in the Bengali locale.
 */
@Composable
private fun relativeDayLabelResource(epochMillis: Long, now: Long = System.currentTimeMillis()): String {
    val today = Calendar.getInstance().apply { timeInMillis = now }
    val day = Calendar.getInstance().apply { timeInMillis = epochMillis }
    val sameDay = today.get(Calendar.YEAR) == day.get(Calendar.YEAR) &&
        today.get(Calendar.DAY_OF_YEAR) == day.get(Calendar.DAY_OF_YEAR)
    if (sameDay) return stringResource(R.string.chat_draft_meta_today, dayLabel(epochMillis))
    val tomorrow = Calendar.getInstance().apply {
        timeInMillis = now
        add(Calendar.DAY_OF_YEAR, 1)
    }
    val isTomorrow = tomorrow.get(Calendar.YEAR) == day.get(Calendar.YEAR) &&
        tomorrow.get(Calendar.DAY_OF_YEAR) == day.get(Calendar.DAY_OF_YEAR)
    return if (isTomorrow) stringResource(R.string.chat_draft_meta_tomorrow, dayLabel(epochMillis))
    else dayLabel(epochMillis)
}

/**
 * i18n follow-up PR-2 — the priority word in the chat metas. The
 * enum name ("Medium") would stay English in bn; the Templates keys
 * are the abbreviated "Med", not "Medium", so the chat words get
 * their own keys (same bn values as the Templates keys).
 */
@Composable
private fun priorityLabel(priority: Priority): String = stringResource(
    when (priority) {
        Priority.HIGH -> R.string.chat_priority_high
        Priority.MEDIUM -> R.string.chat_priority_medium
        Priority.LOW -> R.string.chat_priority_low
    }
)
