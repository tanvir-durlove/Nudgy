package com.nextgentool.nudgy.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ai.PillOption
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted

/**
 * Batch 3 PR-3 engine card, extracted in PR-4 so the full chat and
 * the Quick Chat sheet render the SAME card: what the turn did
 * ([cardLines]), its pills (max 3, the existing chip pattern) and
 * Undo. Prototype pattern reuse only — white card, 1dp border,
 * teal chips; no new design language, no coral.
 *
 * Batch 4 PR-2 — Quick Add renders its one inline result card
 * (spec §6.2) through this same component: [replyText] on top
 * (the privacy notice rides it the first time and is never
 * hidden), the cap-left count small under the pills ([capRemaining],
 * engine turns only), a dismiss × ([onDismiss]) and an optional
 * [footer] (the simple-create date/priority refinement row, Q6).
 * All four default off, so Chat / Quick Chat render exactly as
 * before.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatEngineCard(
    cardLines: List<String>,
    pills: List<PillOption>,
    hasUndo: Boolean,
    isThinking: Boolean,
    onPillTap: (PillOption, Activity?) -> Unit,
    onUndoTap: () -> Unit,
    modifier: Modifier = Modifier,
    replyText: String = "",
    capRemaining: Int? = null,
    onDismiss: (() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null
) {
    if (cardLines.isEmpty() && pills.isEmpty() && !hasUndo &&
        replyText.isEmpty() && capRemaining == null && footer == null
    ) {
        return
    }
    val ink = colorResource(R.color.nudgy_ink)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("chat_engine_card"),
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        border = BorderStroke(1.dp, NudgyCardBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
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
                if (cardLines.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
            cardLines.forEach { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodyMedium,
                    color = ink
                )
            }
            if (pills.isNotEmpty() || hasUndo) {
                if (cardLines.isNotEmpty() || replyText.isNotEmpty()) {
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

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
