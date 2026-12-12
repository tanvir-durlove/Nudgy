package com.nextgentool.nudgy.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ui.components.ChatInputBar
import com.nextgentool.nudgy.ui.components.NudgyIcons
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonSize
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.components.NudgySheet
import com.nextgentool.nudgy.ui.screens.ChatBubble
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
 * shared send pipeline (guardrails → prefilter → local fallback).
 * Action cards (task / event / focus) live in the full chat only —
 * here the recent messages are plain text bubbles.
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
            onToggleVoiceLanguage = onToggleVoiceLanguage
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
    onToggleVoiceLanguage: () -> Unit = {}
) {
    // Batch 6 I2: explicit rhythm — header → 4 → subtitle → 12 →
    // thread → 16 → input bar (prototype h3 margin-b 4 + subtitle
    // margin-b 12 + chatbar margin-top 6, I12 gap closes at 16).
    // imePadding stays on the inner column; the ime+nav interaction
    // in the sheet dialog window is a device check (keyboard-gap
    // banked item, not reworked here).
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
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
                    recent.forEach { message ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (message.senderIsUser) {
                                Arrangement.End
                            } else {
                                Arrangement.Start
                            }
                        ) {
                            ChatBubble(
                                senderIsUser = message.senderIsUser,
                                whoLabel = if (message.senderIsUser) {
                                    stringResource(R.string.chat_sender_you)
                                } else {
                                    "NUDGY"
                                },
                                text = message.text,
                                maxBubbleWidth = maxBubbleWidth
                            )
                        }
                    }
                }
            }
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
}

/** How many of the newest messages the compact sheet shows. */
internal const val RECENT_MESSAGE_COUNT = 3
