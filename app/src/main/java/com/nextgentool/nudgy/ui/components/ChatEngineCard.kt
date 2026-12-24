package com.nextgentool.nudgy.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ai.PillOption
import com.nextgentool.nudgy.ai.TurnItem
import com.nextgentool.nudgy.ai.TurnItemKind
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Batch 3 PR-3 engine card, extracted in PR-4 so the full chat and
 * the Quick Chat sheet render the SAME card: what the turn did
 * ([turnItems]), its pills (max 3) and Undo.
 *
 * Batch 4 PR-2 — Quick Add renders its one inline result card
 * (spec §6.2) through this same component: [replyText] on top
 * (the privacy notice rides it the first time and is never
 * hidden), the cap-left count small under the pills ([capRemaining],
 * engine turns only), a dismiss × ([onDismiss]) and an optional
 * [footer] (the simple-create date/priority refinement row, Q6).
 * All four default off, so Chat / Quick Chat render exactly as
 * before.
 *
 * Chat UX PR-2 (U1–U3) — visual hierarchy: a message is for
 * reading, a pill is for tapping, this card is the receipt. The
 * card keeps its white surface but gains a 3dp teal bar down its
 * left edge so it never reads as another bubble; each TASK/EVENT
 * is its own thin row (teal dot, one-line title, muted time on
 * the right, chevron when the row opens the live task, hairline
 * divider between rows); a NOTE is a muted small line, never a
 * row. Pills are the teal-tint action chip (see [NudgyChip]).
 * Teal is the only colour; no coral anywhere here.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatEngineCard(
    turnItems: List<TurnItem>,
    pills: List<PillOption>,
    hasUndo: Boolean,
    isThinking: Boolean,
    onPillTap: (PillOption, Activity?) -> Unit,
    onUndoTap: () -> Unit,
    modifier: Modifier = Modifier,
    replyText: String = "",
    capRemaining: Int? = null,
    onDismiss: (() -> Unit)? = null,
    onTurnItemClick: ((TurnItem) -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    // Chat UX PR-3: the past-turn history card reuses this card
    // (rows only — no pills, no Undo) under its own tag, so a
    // test can tell it from the live turn's card.
    cardTestTag: String = "chat_engine_card"
) {
    if (turnItems.isEmpty() && pills.isEmpty() && !hasUndo &&
        replyText.isEmpty() && capRemaining == null && footer == null
    ) {
        return
    }
    val ink = colorResource(R.color.nudgy_ink)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(cardTestTag),
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        border = BorderStroke(1.dp, NudgyCardBorder)
    ) {
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            // U2: the 3dp teal bar — the receipt's edge, distinct
            // from a bubble at a glance.
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(NudgyPrimary)
                    .testTag("chat_engine_card_teal_bar")
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 11.dp, end = 14.dp, top = 14.dp, bottom = 14.dp)
            ) {
                if (replyText.isNotEmpty() || onDismiss != null) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = replyText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ink,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("chat_engine_reply")
                        )
                        if (onDismiss != null) {
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .size(28.dp)
                                    .testTag("chat_engine_dismiss_button")
                            ) {
                                Icon(
                                    imageVector = NudgyIcons.Close,
                                    contentDescription = stringResource(
                                        R.string.focus_dismiss
                                    ),
                                    tint = colorResource(R.color.nudgy_muted),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    if (turnItems.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
                turnItems.forEachIndexed { index, item ->
                    val previous = turnItems.getOrNull(index - 1)
                    if (previous != null &&
                        previous.kind != TurnItemKind.NOTE &&
                        item.kind != TurnItemKind.NOTE
                    ) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = NudgyCardBorder,
                            modifier = Modifier.testTag(
                                "chat_turn_item_divider"
                            )
                        )
                    }
                    TurnItemRow(
                        item = item,
                        ink = ink,
                        onClick = if (item.openable && onTurnItemClick != null) {
                            { onTurnItemClick(item) }
                        } else {
                            null
                        }
                    )
                }
                if (pills.isNotEmpty() || hasUndo) {
                    if (turnItems.isNotEmpty() || replyText.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    // The sheet's context is wrapped — unwrap to the
                    // Activity instead of a direct cast that would
                    // silently null out sign-in/rewarded pills.
                    val pillActivity = LocalContext.current.findActivity()
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pills.forEach { option ->
                            NudgyChip(
                                label = option.pill.label,
                                selected = false,
                                enabled = !isThinking,
                                action = true,
                                testTag = "chat_engine_pill",
                                onClick = { onPillTap(option, pillActivity) }
                            )
                        }
                        if (hasUndo) {
                            NudgyPillButton(
                                text = stringResource(R.string.chat_engine_undo),
                                onClick = onUndoTap,
                                variant = NudgyPillButtonVariant.Ghost,
                                size = NudgyPillButtonSize.Small,
                                testTag = "chat_engine_undo_button"
                            )
                        }
                    }
                }
                if (capRemaining != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            R.string.chat_engine_remaining,
                            capRemaining
                        ),
                        fontSize = 12.sp,
                        color = NudgyMuted,
                        modifier = Modifier.testTag("chat_engine_cap_remaining")
                    )
                }
                if (footer != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(modifier = Modifier.fillMaxWidth()) { footer() }
                }
            }
        }
    }
}

/**
 * One thin result row (U3): teal dot, title on one line with
 * ellipsis, the snapshot time muted on the right, and a chevron
 * only when [onClick] can open the live task. A NOTE renders as a
 * muted small line instead — a warning is not a task.
 */
@Composable
private fun TurnItemRow(
    item: TurnItem,
    ink: Color,
    onClick: (() -> Unit)?
) {
    if (item.kind == TurnItemKind.NOTE) {
        Text(
            text = item.title,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            color = NudgyMuted,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp)
                .testTag("chat_turn_item_note")
        )
        return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_turn_item_row")
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button) { onClick() }
                } else {
                    Modifier
                }
            )
            .padding(vertical = 7.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(NudgyPrimary, CircleShape)
                .testTag("chat_turn_item_dot")
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!item.note.isNullOrBlank()) {
                Text(
                    text = item.note,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = NudgyMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("chat_turn_item_row_note")
                )
            }
        }
        if (item.startMillis != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = turnItemTimeLabel(item.startMillis),
                fontSize = 12.5.sp,
                color = NudgyMuted,
                maxLines = 1,
                modifier = Modifier.testTag("chat_turn_item_time")
            )
        }
        if (onClick != null) {
            Icon(
                imageVector = NudgyIcons.ChevronRight,
                contentDescription = null,
                tint = NudgyMuted,
                modifier = Modifier
                    .padding(start = 2.dp)
                    .size(18.dp)
                    .testTag("chat_turn_item_chevron")
            )
        }
    }
}

/** "Thu, Dec 24 · 9:00 AM" — the old card line's date+time, muted. */
private fun turnItemTimeLabel(millis: Long): String {
    val date = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
        .format(Date(millis))
    val time = SimpleDateFormat("h:mm a", Locale.getDefault())
        .format(Date(millis))
    return "$date · $time"
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Chat UX PR-3 (U6) — the three-dot (⋮) toggle beside a past
 * assistant bubble whose stored turn rows can be re-opened.
 * Tapping toggles that message's row list under the bubble (one
 * open at a time — the ViewModel holds the single expanded id);
 * long-pressing the bubble does the same. The dots are muted
 * while closed and teal while open — teal is the only colour,
 * no coral. A plain drawn glyph, not a new NudgyIcons entry, so
 * the icon specimen golden stays untouched.
 */
@Composable
fun TurnHistoryToggle(
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = stringResource(
        if (expanded) {
            R.string.chat_history_hide
        } else {
            R.string.chat_history_show
        }
    )
    IconButton(
        onClick = onToggle,
        modifier = modifier
            .size(40.dp)
            .semantics { contentDescription = label }
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(3.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            repeat(3) {
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .background(
                            if (expanded) NudgyPrimary else NudgyMuted,
                            CircleShape
                        )
                )
            }
        }
    }
}
