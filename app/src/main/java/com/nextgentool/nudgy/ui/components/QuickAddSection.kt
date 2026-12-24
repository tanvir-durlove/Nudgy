package com.nextgentool.nudgy.ui.components

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ai.PillOption
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.viewmodel.QuickAddEntry
import com.nextgentool.nudgy.ui.viewmodel.QuickAddPhase
import com.nextgentool.nudgy.ui.viewmodel.QuickAddUiState
import com.nextgentool.nudgy.ui.viewmodel.QuickAddViewModel

/**
 * Batch 4 PR-2 — Quick Add UI wiring (spec §6.2/§7, Q1–Q9).
 *
 * Both entries (Today, Tasks) render this section over the ONE
 * Activity-scoped [QuickAddViewModel] state, so switching screens
 * loses neither a running turn nor its card. The field and Save
 * are the prototype's, verbatim ([QuickAddField]); under it sits
 * exactly one result card:
 * - thinking (flag on): "বুঝছি…" + the submitted line small; the
 *   field is already empty, the next line can be typed, Save
 *   no-ops (Q9 — no double submit, no double cap), no cancel.
 * - result: reply + turn-item rows + at most 3 pills + Undo + dismiss
 *   on the shared [ChatEngineCard]; the cap-left count small,
 *   engine turns only; a simple create keeps its date/priority
 *   refinement row in the card footer (Q6), engine results carry
 *   pills instead.
 * - flag off: today's Saved card verbatim — except a guardrail
 *   refusal, which answers inline in every flag state (Q1) and
 *   never becomes a task title.
 *
 * Screen-owned effects ride the ViewModel's one-shot requests:
 * the Open Chat pill navigates via [onOpenChat], the rewarded
 * pill shows through the ViewModel's gateway (Chat's pattern,
 * ads OFF untouched), the TIME pill opens the same
 * [NudgyTimePickerDialog] Chat/Quick Chat use, sign-in goes
 * through the pill's Activity exactly as in Chat.
 */
@Composable
fun QuickAddSection(
    viewModel: QuickAddViewModel,
    entry: QuickAddEntry,
    placeholder: String,
    onOpenChat: () -> Unit,
    // Chat UX PR-2 — a result row tap opens that task; the host
    // screen owns where its detail lives (Tasks sheet / navigate).
    onOpenTask: (String) -> Unit = {},
    autofocus: Boolean = false,
    onAutofocusConsumed: () -> Unit = {},
    onEmptySubmit: (() -> Unit)? = null,
    onSubmitAccepted: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    var text by remember { mutableStateOf("") }
    val context = LocalContext.current

    // The flag can flip (Remote Config fetch) while this screen
    // is away; the hint switch reads the snapshot on entry.
    // Submit re-reads the flag itself either way.
    LaunchedEffect(Unit) { viewModel.refreshFlag() }

    // §4.2 — the non-create (or failed-capture) line comes back
    // to the field, consumed exactly once. If the next line was
    // already typed while thinking, both survive: the returned
    // capture is appended for editing, never silently dropped
    // and never overwriting the typed line.
    LaunchedEffect(state.returnText) {
        val returned = viewModel.consumeReturnText() ?: return@LaunchedEffect
        text = if (text.isBlank()) returned else "$text $returned"
    }

    LaunchedEffect(state.openChatRequested) {
        if (state.openChatRequested) {
            viewModel.clearOpenChatRequest()
            onOpenChat()
        }
    }

    LaunchedEffect(state.rewardedRequested) {
        if (state.rewardedRequested) {
            val activity = context.findActivity()
            if (activity != null) {
                viewModel.watchRewardedAd(activity)
            } else {
                viewModel.clearRewardedRequest()
            }
        }
    }

    QuickAddContent(
        state = state,
        text = text,
        onTextChange = { text = it },
        onSubmit = { submitted ->
            viewModel.submit(submitted, entry).also { accepted ->
                if (accepted) onSubmitAccepted()
            }
        },
        placeholder = placeholder,
        autofocus = autofocus,
        onAutofocusConsumed = onAutofocusConsumed,
        onEmptySubmit = onEmptySubmit,
        onPillTap = { option, activity ->
            viewModel.onPillTap(option, activity)
        },
        onOpenTask = onOpenTask,
        onUndoTap = { viewModel.onUndoTap() },
        onDismiss = { viewModel.dismiss() },
        onRefineDue = { viewModel.setLastCreatedDue(it) },
        onRefinePriority = { viewModel.setLastCreatedPriority(it) },
        modifier = modifier
    )

    // TIME pill picker — the same dialog (and 19:00 default) as
    // Chat / Quick Chat, so a time pill never dead-ends.
    if (state.timePickTaskId != null) {
        NudgyTimePickerDialog(
            initialHour = 19,
            initialMinute = 0,
            onTimeSelected = { hour, minute ->
                viewModel.onTimePicked(hour, minute)
            },
            onDismiss = { viewModel.onTimePickDismissed() }
        )
    }
}

/**
 * The stateless half: field + the one card, driven entirely by
 * [state]. Split out so UI tests pin every card state (thinking,
 * created, conflict pill, cap done, guest, flag-off Saved)
 * without a ViewModel. [onSubmit] returns whether the line was
 * accepted; a rejected submit (thinking) keeps the typed line in
 * the field (Q9).
 */
@Composable
internal fun QuickAddContent(
    state: QuickAddUiState,
    text: String,
    onTextChange: (String) -> Unit,
    onSubmit: (String) -> Boolean,
    placeholder: String,
    autofocus: Boolean = false,
    onAutofocusConsumed: () -> Unit = {},
    onEmptySubmit: (() -> Unit)? = null,
    onPillTap: (PillOption, Activity?) -> Unit = { _, _ -> },
    onUndoTap: () -> Unit = {},
    onOpenTask: (String) -> Unit = {},
    onDismiss: () -> Unit = {},
    onRefineDue: (Long) -> Unit = {},
    onRefinePriority: (Priority) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    fun submit() {
        // Q9: while a turn thinks, Save/Enter no-ops — the typed
        // next line stays, no double submit, no double cap. Save
        // stays teal either way (D5).
        if (state.isThinking) return
        if (text.isBlank()) {
            onEmptySubmit?.invoke()
            focusRequester.requestFocus()
            keyboardController?.show()
            return
        }
        if (onSubmit(text)) {
            onTextChange("")
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        QuickAddField(
            text = text,
            onTextChange = onTextChange,
            placeholderText = placeholder,
            showSaveButton = true,
            canCreate = text.isNotBlank() && !state.isThinking,
            onSubmit = { submit() },
            autofocus = autofocus,
            onAutofocusConsumed = onAutofocusConsumed,
            focusRequester = focusRequester
        )

        when {
            state.isThinking && state.engineV2 -> {
                Spacer(modifier = Modifier.height(8.dp))
                QuickAddThinkingCard(thinkingText = state.thinkingText)
            }
            state.phase == QuickAddPhase.RESULT -> {
                val createdTask = state.createdTask
                if (!state.engineV2 && createdTask != null &&
                    state.replyText.isEmpty()
                ) {
                    // Flag off = today's Saved card, verbatim
                    // (spec §3 step 2), Done and × included.
                    Spacer(modifier = Modifier.height(8.dp))
                    QuickAddSavedCard(
                        task = createdTask,
                        onDue = onRefineDue,
                        onPriority = onRefinePriority,
                        onDismiss = onDismiss
                    )
                } else if (state.replyText.isNotEmpty() ||
                    state.turnItems.isNotEmpty() ||
                    state.pills.isNotEmpty() || state.hasUndo ||
                    state.capRemaining != null || createdTask != null
                ) {
                    Spacer(modifier = Modifier.height(8.dp))
                    ChatEngineCard(
                        turnItems = state.turnItems,
                        pills = state.pills.take(3),
                        hasUndo = state.hasUndo,
                        isThinking = false,
                        onPillTap = onPillTap,
                        onUndoTap = onUndoTap,
                        replyText = state.replyText,
                        capRemaining = state.capRemaining,
                        onDismiss = onDismiss,
                        onTurnItemClick = { item ->
                            item.id?.let(onOpenTask)
                        },
                        // Q6: simple creates keep the refinement
                        // row; engine results (no createdTask)
                        // carry pills only.
                        footer = if (createdTask != null &&
                            state.engineV2
                        ) {
                            {
                                QuickAddRefinementRow(
                                    task = createdTask,
                                    onDue = onRefineDue,
                                    onPriority = onRefinePriority
                                )
                            }
                        } else {
                            null
                        }
                    )
                }
            }
            else -> Unit
        }
    }
}

/**
 * Q9 thinking state: "বুঝছি…" + the submitted line small, on the
 * same white 1dp radius-18 card. No cancel button — the proxy
 * turn is running and its cap may already be spent; the result
 * lands in this card's place.
 */
@Composable
private fun QuickAddThinkingCard(
    thinkingText: String?,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("quick_add_thinking_card"),
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        border = BorderStroke(1.dp, NudgyCardBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = stringResource(R.string.quick_add_thinking),
                style = MaterialTheme.typography.bodyMedium,
                color = colorResource(R.color.nudgy_ink)
            )
            if (!thinkingText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = thinkingText,
                    fontSize = 12.5.sp,
                    color = NudgyMuted
                )
            }
        }
    }
}
