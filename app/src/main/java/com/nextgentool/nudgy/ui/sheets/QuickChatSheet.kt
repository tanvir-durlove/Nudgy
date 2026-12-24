package com.nextgentool.nudgy.ui.sheets

import android.app.Activity
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ai.ChatDraft
import com.nextgentool.nudgy.ai.ChatTurnState
import com.nextgentool.nudgy.ai.PillOption
import com.nextgentool.nudgy.ai.TurnItem
import com.nextgentool.nudgy.ui.components.ChatEngineCard
import com.nextgentool.nudgy.ui.components.TurnHistoryToggle
import com.nextgentool.nudgy.ui.components.ChatInputBar
import com.nextgentool.nudgy.ui.components.NudgyIcons
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonSize
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.components.NudgySheet
import com.nextgentool.nudgy.ui.components.NudgyToastHost
import com.nextgentool.nudgy.ui.components.NudgyTimePickerDialog
import com.nextgentool.nudgy.ui.screens.ChatBubble
import com.nextgentool.nudgy.ui.screens.ChatConfirmCardShell
import com.nextgentool.nudgy.ui.screens.ChatMessage
import com.nextgentool.nudgy.ui.theme.NudgyInk
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.viewmodel.ChatVoiceLanguage

/**
 * Sprint 3-1 — Quick Chat sheet (spec Q8(a)): the centre + button
 * opens this compact sheet — input + the last few messages — over
 * whatever tab the user is on. The first message sent here, or the
 * expand button, moves to the full chat; the sheet and the full chat
 * share the same ChatViewModel, so history survives leaving and
 * re-entering the sheet.
 *
 * The sheet never saves anything itself: it only forwards to the
 * shared send pipeline. Since Batch 3 PR-4 the engine turn's card
 * (pills/Undo) and the day-plan apply card render here too, so a
 * voice turn started in the sheet can be answered in the sheet;
 * older action cards still live in the full chat only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickChatSheet(
    messages: List<ChatMessage>,
    isThinking: Boolean,
    isListening: Boolean,
    onSendMessage: (String) -> Unit,
    onExpandToFullChat: () -> Unit,
    onDismiss: () -> Unit,
    onStartVoice: () -> Unit,
    onStopVoice: () -> Unit,
    // Sprint 3-7 (Q6 = (a)) — the explicit EN/বাংলা voice toggle,
    // passed through to the shared input bar (same ViewModel state
    // as the full chat, so the toggle never disagrees).
    voiceLanguage: ChatVoiceLanguage = ChatVoiceLanguage.ENGLISH,
    onToggleVoiceLanguage: () -> Unit = {},
    // Batch 3 PR-4 — the engine turn's card (pills/Undo) and the
    // day-plan apply card render in the sheet too: a voice turn
    // started here must be answerable here, not only after expanding
    // to the full chat. Defaults keep old callers unchanged.
    chatTurnState: ChatTurnState = ChatTurnState.Idle,
    onChatPillTap: (PillOption, Activity?) -> Unit = { _, _ -> },
    onChatUndoTap: () -> Unit = {},
    // Chat UX PR-2 — result-card row tap (same card as full Chat).
    onTurnItemClick: (TurnItem) -> Unit = {},
    // Chat UX PR-3 (U6) — past-turn history, same as full Chat:
    // flag-on only, one expanded card (shared session state).
    chatEngineV2: Boolean = false,
    expandedHistoryMessageId: String? = null,
    onToggleHistoryMessage: (String) -> Unit = {},
    pendingPlanDrafts: List<ChatDraft> = emptyList(),
    pendingPlanMessageId: String? = null,
    onConfirmPlan: () -> Unit = {},
    onDiscardPlan: () -> Unit = {},
    timePickTaskId: String? = null,
    onEngineTimePicked: (Int, Int) -> Unit = { _, _ -> },
    onEngineTimePickDismissed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    // Design Fix Batch 4 (D6): shared sheet chrome — handle, scrim,
    // top-28 shape, 88% cap. Partial-expand behaviour is kept
    // exactly (skipPartiallyExpanded = false). Design Fix Batch 6:
    // content adopts the chrome padding (20 horizontal, 22 + nav
    // bottom) and the prototype content geometry inside it.
    NudgySheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        skipPartiallyExpanded = false,
        applyContentPadding = true
    ) {
        QuickChatSheetContent(
            messages = messages,
            isThinking = isThinking,
            isListening = isListening,
            onSendMessage = onSendMessage,
            onExpandToFullChat = onExpandToFullChat,
            onDismiss = onDismiss,
            onStartVoice = onStartVoice,
            onStopVoice = onStopVoice,
            voiceLanguage = voiceLanguage,
            onToggleVoiceLanguage = onToggleVoiceLanguage,
            chatTurnState = chatTurnState,
            onChatPillTap = onChatPillTap,
            onChatUndoTap = onChatUndoTap,
            onTurnItemClick = onTurnItemClick,
            chatEngineV2 = chatEngineV2,
            expandedHistoryMessageId = expandedHistoryMessageId,
            onToggleHistoryMessage = onToggleHistoryMessage,
            pendingPlanDrafts = pendingPlanDrafts,
            pendingPlanMessageId = pendingPlanMessageId,
            onConfirmPlan = onConfirmPlan,
            onDiscardPlan = onDiscardPlan,
            timePickTaskId = timePickTaskId,
            onEngineTimePicked = onEngineTimePicked,
            onEngineTimePickDismissed = onEngineTimePickDismissed
        )
    }
}

// i18n PR-5: content extracted so the bn render test can compose it
// directly — the ModalBottomSheet Dialog window does not inherit a
// test's LocalContext override (PR-4 finding; production wraps the
// activity context, so it is unaffected).
@Composable
internal fun QuickChatSheetContent(
    messages: List<ChatMessage>,
    isThinking: Boolean,
    isListening: Boolean,
    onSendMessage: (String) -> Unit,
    onExpandToFullChat: () -> Unit,
    onDismiss: () -> Unit,
    onStartVoice: () -> Unit,
    onStopVoice: () -> Unit,
    voiceLanguage: ChatVoiceLanguage = ChatVoiceLanguage.ENGLISH,
    onToggleVoiceLanguage: () -> Unit = {},
    // Batch 3 PR-4 — the engine turn's card (pills/Undo) and the
    // day-plan apply card render in the sheet too: a voice turn
    // started here must be answerable here, not only after expanding
    // to the full chat. Defaults keep old callers unchanged.
    chatTurnState: ChatTurnState = ChatTurnState.Idle,
    onChatPillTap: (PillOption, Activity?) -> Unit = { _, _ -> },
    onChatUndoTap: () -> Unit = {},
    // Chat UX PR-2 — result-card row tap (same card as full Chat).
    onTurnItemClick: (TurnItem) -> Unit = {},
    // Chat UX PR-3 (U6) — past-turn history, same as full Chat:
    // flag-on only, one expanded card (shared session state).
    chatEngineV2: Boolean = false,
    expandedHistoryMessageId: String? = null,
    onToggleHistoryMessage: (String) -> Unit = {},
    pendingPlanDrafts: List<ChatDraft> = emptyList(),
    pendingPlanMessageId: String? = null,
    onConfirmPlan: () -> Unit = {},
    onDiscardPlan: () -> Unit = {},
    timePickTaskId: String? = null,
    onEngineTimePicked: (Int, Int) -> Unit = { _, _ -> },
    onEngineTimePickDismissed: () -> Unit = {},
) {
    // Batch 6 I2: explicit rhythm — header → 4 → subtitle → 12 →
    // thread → 16 → input bar (prototype h3 margin-b 4 + subtitle
    // margin-b 12 + chatbar margin-top 6, I12 gap closes at 16).
    // imePadding stays on the inner column; the ime+nav interaction
    // in the sheet dialog window is a device check (keyboard-gap
    // banked item, not reworked here).
    // Chat UX PR-3 (CodeRabbit PR #276): the sheet is its own
    // dialog window, so the app-level toast host sits BEHIND it —
    // a deleted-task history tap would toast invisibly. A second
    // host inside the sheet (same flow, above the input bar)
    // shows it here; full Chat keeps the app-level one.
    Box {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            // A long engine/plan card must not push its own
            // pill/Undo/apply controls out of reach.
            .verticalScroll(rememberScrollState())
    ) {
        // Batch 6 I3/I4/I5: title 19/700 (headlineMedium is exact
        // sheet-h3), labelled soft expand pill, 40dp close. The
        // title ellipsises so the pill never wraps at 360dp / bn.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.quick_chat_title),
                style = MaterialTheme.typography.headlineMedium,
                color = NudgyInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
            NudgyPillButton(
                text = stringResource(R.string.quick_chat_expand),
                onClick = onExpandToFullChat,
                variant = NudgyPillButtonVariant.Soft,
                size = NudgyPillButtonSize.Small
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = NudgyIcons.Close,
                    contentDescription = stringResource(R.string.common_close),
                    tint = NudgyInk,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        // Batch 6 I6: subtitle .tiny 12sp lh16 muted.
        Text(
            text = stringResource(R.string.quick_chat_subtitle),
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp, lineHeight = 16.sp
            ),
            color = NudgyMuted
        )
        Spacer(modifier = Modifier.height(12.dp))

        // The last few messages only — a compact glance, not the
        // full history. Plain text bubbles; the newest message is
        // at the bottom, directly above the input bar. Batch 6
        // I7/I8: greeting and recent bubbles share the full-Chat
        // bubble spec — max-width 82% of the content column, who
        // label, tail 6, body 14.5/lh21, spacing 10.
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val maxBubbleWidth = maxWidth * 0.82f
            val recent = messages.takeLast(RECENT_MESSAGE_COUNT)
            if (recent.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start
                ) {
                    ChatBubble(
                        senderIsUser = false,
                        whoLabel = "NUDGY",
                        text = stringResource(R.string.quick_chat_greeting),
                        maxBubbleWidth = maxBubbleWidth
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Chat UX PR-3 (U6/U7): same history rule as
                    // full Chat — a past assistant turn with stored
                    // rows (flag-on only, never the live turn) gets
                    // the three-dot toggle + bubble long-press;
                    // expanded shows rows only, no pill/Undo.
                    val liveTurnMessageId = when (
                        val turnState = chatTurnState
                    ) {
                        is ChatTurnState.AwaitingPill ->
                            turnState.messageId
                        is ChatTurnState.Undoable -> turnState.messageId
                        else -> null
                    }
                    recent.forEach { message ->
                        val hasHistory = chatEngineV2 &&
                            !message.senderIsUser &&
                            message.turnItems.isNotEmpty() &&
                            message.id != liveTurnMessageId
                        val historyExpanded = hasHistory &&
                            expandedHistoryMessageId == message.id
                        val historyLabel = stringResource(
                            if (historyExpanded) {
                                R.string.chat_history_hide
                            } else {
                                R.string.chat_history_show
                            }
                        )
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement =
                                    if (message.senderIsUser) {
                                        Arrangement.End
                                    } else {
                                        Arrangement.Start
                                    },
                                verticalAlignment = Alignment.Top
                            ) {
                                ChatBubble(
                                    senderIsUser = message.senderIsUser,
                                    whoLabel = if (message.senderIsUser) {
                                        stringResource(
                                            R.string.chat_sender_you
                                        )
                                    } else {
                                        "NUDGY"
                                    },
                                    text = message.text,
                                    maxBubbleWidth = maxBubbleWidth,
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
                                            .pointerInput(message.id) {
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
                                        expanded = historyExpanded,
                                        onToggle = {
                                            onToggleHistoryMessage(
                                                message.id
                                            )
                                        },
                                        modifier = Modifier.testTag(
                                            "chat_history_toggle_" +
                                                message.id
                                        )
                                    )
                                }
                            }
                            if (historyExpanded) {
                                Spacer(modifier = Modifier.height(10.dp))
                                ChatEngineCard(
                                    turnItems = message.turnItems,
                                    pills = emptyList(),
                                    hasUndo = false,
                                    isThinking = false,
                                    onPillTap = { _, _ -> },
                                    onUndoTap = {},
                                    onTurnItemClick = onTurnItemClick,
                                    cardTestTag = "chat_history_card"
                                )
                            }
                        }
                    }
                }
            }
        }
        // Batch 3 PR-4 — engine card + plan apply card for the
        // latest turn, when that turn's message is among the recent
        // bubbles shown. Same components/pattern as the full chat.
        val recentIds = messages.takeLast(RECENT_MESSAGE_COUNT).map { it.id }
        val engineTurnItems: List<TurnItem>
        val enginePills: List<PillOption>
        val engineHasUndo: Boolean
        when (val turnState = chatTurnState) {
            is ChatTurnState.AwaitingPill -> {
                val mine = turnState.messageId in recentIds
                engineTurnItems = if (mine) turnState.turnItems else emptyList()
                enginePills = if (mine) turnState.options else emptyList()
                engineHasUndo = mine && turnState.undo != null
            }
            is ChatTurnState.Undoable -> {
                val mine = turnState.messageId in recentIds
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
        if (engineTurnItems.isNotEmpty() || enginePills.isNotEmpty() ||
            engineHasUndo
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
        if (pendingPlanDrafts.isNotEmpty() &&
            pendingPlanMessageId in recentIds
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            val timeFormat = java.text.SimpleDateFormat(
                "h:mm a", java.util.Locale.getDefault()
            )
            ChatConfirmCardShell(
                title = stringResource(R.string.chat_day_plan_title) +
                    " — " + pluralStringResource(
                        R.plurals.chat_focus_block_count,
                        pendingPlanDrafts.size,
                        pendingPlanDrafts.size
                    ),
                modifier = Modifier.testTag("quick_chat_plan_card")
            ) {
                pendingPlanDrafts.forEach { item ->
                    val planEnd = item.endEpochMillis
                        ?: (item.startEpochMillis +
                            item.focusDurationMinutes * 60 * 1000L)
                    Text(
                        text = "${item.title} — " +
                            "${timeFormat.format(item.startEpochMillis)} – " +
                            timeFormat.format(planEnd),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyInk,
                        modifier = Modifier.padding(vertical = 3.dp)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    NudgyPillButton(
                        text = stringResource(R.string.chat_save_all),
                        onClick = onConfirmPlan,
                        size = NudgyPillButtonSize.Small,
                        testTag = "quick_chat_plan_confirm_button"
                    )
                    NudgyPillButton(
                        text = stringResource(R.string.chat_discard),
                        onClick = onDiscardPlan,
                        variant = NudgyPillButtonVariant.Ghost,
                        size = NudgyPillButtonSize.Small,
                        testTag = "quick_chat_plan_discard_button"
                    )
                }
            }
        }
        // TIME pill (B5) picker — same dialog as the full chat, so a
        // time pill tapped in the sheet never dead-ends.
        if (timePickTaskId != null) {
            NudgyTimePickerDialog(
                initialHour = 19,
                initialMinute = 0,
                onTimeSelected = { hour, minute ->
                    onEngineTimePicked(hour, minute)
                },
                onDismiss = onEngineTimePickDismissed
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        ChatInputBar(
            isThinking = isThinking,
            isListening = isListening,
            onSendMessage = { text ->
                onSendMessage(text)
                onExpandToFullChat()
            },
            onStartVoice = onStartVoice,
            onStopVoice = onStopVoice,
            voiceLanguage = voiceLanguage,
            onToggleVoiceLanguage = onToggleVoiceLanguage,
            placeholderRes = R.string.quick_chat_input_hint
        )
    }
    NudgyToastHost(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = 84.dp)
    )
    }
}

/** How many of the newest messages the compact sheet shows. */
internal const val RECENT_MESSAGE_COUNT = 3
