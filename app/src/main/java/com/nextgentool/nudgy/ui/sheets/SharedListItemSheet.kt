package com.nextgentool.nudgy.ui.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.SharedListCommentEntity
import com.nextgentool.nudgy.data.local.entity.SharedListItemEntity
import com.nextgentool.nudgy.data.repository.GroupActivityEntry
import com.nextgentool.nudgy.data.repository.GroupMember
import com.nextgentool.nudgy.ui.components.NudgyIcons
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgySheet
import com.nextgentool.nudgy.ui.screens.ActivityKvRow
import com.nextgentool.nudgy.ui.screens.AssignChip
import com.nextgentool.nudgy.ui.theme.NudgyBorder
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyFieldBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary

/**
 * Shared-list item sheet (micro-task 5, prototype sheet-listitem):
 * Mark done, Assigned to, Comments, this item's Activity history.
 *
 * Mirrors [GroupTaskDetailSheet] (shared NudgySheet chrome since
 * Batch 4, verticalScroll). Design Batch 3 (D6,
 * PO re-opened the K7 dialog pattern): assign is the prototype's
 * member chiprow, comments are .bubble.ai bubbles, activity is kv
 * rows, and the extra Close button is gone (the header close +
 * drag/scrim dismiss carry the a11y). Batch 4: NudgySheet chrome,
 * Mark done/Post are NudgyPillButtons; header close was already
 * 40/22 and the comment bubbles already at radius 18/6, pad 11x14,
 * who-label 11/700 (canvas-tint+border deviation stands). Still NO
 * Attachments section (parked, Q2). Any member
 * may assign (Q1=(a)) — unlike group tasks, where only the creator
 * may assign (Q3=(b)); the repo enforces it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SharedListItemSheet(
    item: SharedListItemEntity,
    listName: String,
    groupName: String,
    members: List<GroupMember>?,
    comments: List<SharedListCommentEntity>,
    activity: List<GroupActivityEntry>,
    currentUserUid: String,
    groupCreatorUid: String,
    onDismiss: () -> Unit,
    onToggleDone: (SharedListItemEntity) -> Unit,
    onAssign: (String?) -> Unit,
    onAddComment: (String) -> Unit,
    onDeleteComment: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // The comment field clears only when the new comment actually lands
    // in the flow (same pending-total pattern as the add-item card).
    var newCommentText by remember(item.id) { mutableStateOf("") }
    var pendingCommentTotal by remember(item.id) { mutableStateOf<Int?>(null) }
    LaunchedEffect(comments, pendingCommentTotal) {
        val pending = pendingCommentTotal ?: return@LaunchedEffect
        if (comments.size > pending) {
            newCommentText = ""
            pendingCommentTotal = null
        }
    }
    val itemActivity = activity.filter { it.itemId == item.id }

    NudgySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                // Batch 10 X-14: keyboard inset INSIDE the sheet
                // (ModalBottomSheet is a separate window; the
                // Groups host column's imePadding cannot reach
                // here) — mirrors TaskDetailSheet.
                .imePadding()
                .verticalScroll(rememberScrollState())
        ) {
            // Header (prototype sheet-listitem): title + meta + close.
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.text,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 19.sp, fontWeight = FontWeight.Bold
                        ),
                        color = NudgyCharcoal,
                        modifier = Modifier.testTag("shared_list_item_sheet_title")
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.shared_list_meta_format, listName, groupName),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                        color = NudgyMuted
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("shared_list_item_sheet_close")
                ) {
                    Icon(
                        imageVector = NudgyIcons.Close,
                        contentDescription = stringResource(R.string.shared_list_close_item_cd),
                        tint = NudgyCharcoal,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            NudgyPillButton(
                text = if (item.done) {
                    stringResource(R.string.common_mark_not_done)
                } else {
                    stringResource(R.string.task_detail_mark_done)
                },
                onClick = { onToggleDone(item) },
                modifier = Modifier.fillMaxWidth(),
                testTag = "shared_list_item_sheet_mark_done"
            )
            // Assigned to (prototype sheet-listitem): the line, then
            // the member chiprow (Batch 3 D6 — the PO re-opened the
            // K7 dialog pattern). Any member may assign (Q1=(a));
            // the current assignee's chip is teal (.chip.on), self
            // reads "Name (you)", "Nobody" unassigns.
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.shared_list_assigned_to),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp, fontWeight = FontWeight.Bold
                ),
                color = NudgyCharcoal,
                modifier = Modifier.padding(start = 2.dp, bottom = 10.dp)
            )
            Text(
                text = if (item.assigneeUid != null) {
                    val assigneeName = item.assigneeName
                        ?.ifBlank { stringResource(R.string.group_member_fallback) }
                        ?: stringResource(R.string.group_member_fallback)
                    stringResource(
                        R.string.common_assigned_to_name,
                        if (item.assigneeUid == currentUserUid) {
                            stringResource(R.string.group_assign_you, assigneeName)
                        } else {
                            assigneeName
                        }
                    )
                } else {
                    stringResource(R.string.shared_list_not_assigned)
                },
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                color = NudgyMuted,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            if (members == null) {
                Text(
                    text = stringResource(R.string.shared_list_members_loading),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = NudgyMuted
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .padding(horizontal = 2.dp, vertical = 3.dp)
                        .testTag("assign_shared_list_item_chiprow")
                ) {
                    if (item.assigneeUid != null) {
                        AssignChip(
                            label = stringResource(R.string.group_nobody),
                            selected = false,
                            testTag = "assign_shared_list_item_chip_nobody",
                            onClick = { onAssign(null) }
                        )
                    }
                    members.forEach { member ->
                        val name = member.displayName
                            .ifBlank { stringResource(R.string.group_member_fallback) }
                        AssignChip(
                            label = if (member.uid == currentUserUid) {
                                stringResource(R.string.group_assign_you, name)
                            } else {
                                name
                            },
                            selected = member.uid == item.assigneeUid,
                            testTag = "assign_shared_list_item_chip_${member.uid}",
                            onClick = { onAssign(member.uid) }
                        )
                    }
                }
            }
            // Comments (prototype sheet-listitem): oldest first (the
            // repo's observeSharedListComments orders by createdAt
            // ASC). Batch 3 (S13): .bubble.ai bubbles — white on the
            // sheet's canvas tint, r18 with a 6dp bottom-left corner,
            // pad 11x14, who 11/700 uppercase, mb8. Delete-comment
            // (author-or-creator) stays, as a 40dp target.
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.shared_list_comments),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp, fontWeight = FontWeight.Bold
                ),
                color = NudgyCharcoal,
                modifier = Modifier.padding(start = 2.dp, bottom = 10.dp)
            )
            if (comments.isEmpty()) {
                Text(
                    text = stringResource(R.string.shared_list_no_comments),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = NudgyMuted,
                    modifier = Modifier.padding(start = 2.dp, bottom = 4.dp)
                )
            } else {
                comments.forEach { comment ->
                    BoxWithConstraints {
                        val bubbleMaxWidth = maxWidth * 0.82f
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    // Batch 9 S13: prototype bubble
                                    // max-width 82% (bg canvas+border
                                    // kept, approved deviation D3).
                                    .widthIn(max = bubbleMaxWidth)
                                    .clip(
                                        RoundedCornerShape(
                                            topStart = 18.dp, topEnd = 18.dp,
                                            bottomEnd = 18.dp, bottomStart = 6.dp
                                        )
                                    )
                                    .background(NudgyCanvas)
                                    .border(
                                        BorderStroke(1.dp, NudgyCardBorder),
                                        RoundedCornerShape(
                                            topStart = 18.dp, topEnd = 18.dp,
                                            bottomEnd = 18.dp, bottomStart = 6.dp
                                        )
                                    )
                                    .padding(horizontal = 14.dp, vertical = 11.dp)
                            ) {
                                Column {
                                    Text(
                                        text = comment.authorName
                                            .ifBlank { stringResource(R.string.group_member_fallback) }
                                            .uppercase(),
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.22.sp
                                        ),
                                        color = NudgyMuted,
                                        modifier = Modifier.padding(bottom = 4.dp)
                                    )
                                    Text(
                                        text = comment.text,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = 14.5.sp, lineHeight = 21.sp
                                        ),
                                        color = NudgyCharcoal
                                    )
                                }
                            }
                            if (comment.authorUid == currentUserUid ||
                                groupCreatorUid == currentUserUid
                            ) {
                                IconButton(
                                    onClick = { onDeleteComment(comment.id) },
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("delete_shared_list_comment_${comment.id}")
                                ) {
                                    Icon(
                                        imageVector = NudgyIcons.Trash,
                                        contentDescription = stringResource(R.string.shared_list_delete_comment_cd),
                                        tint = NudgyMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = newCommentText,
                    onValueChange = { newCommentText = it },
                    placeholder = {
                        Text(
                            stringResource(R.string.shared_list_add_comment_hint),
                            color = NudgyDim
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NudgyPrimary,
                        unfocusedBorderColor = NudgyFieldBorder
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("add_shared_list_comment_field")
                )
                NudgyPillButton(
                    text = stringResource(R.string.shared_list_post),
                    onClick = {
                        val text = newCommentText.trim()
                        if (text.isEmpty()) return@NudgyPillButton
                        pendingCommentTotal = comments.size
                        onAddComment(text)
                    },
                    enabled = newCommentText.isNotBlank(),
                    testTag = "add_shared_list_comment_submit"
                )
            }
            // Activity history for THIS item only (prototype
            // sheet-listitem): Batch 3 (S16) kv rows — short date
            // left, sentence right, pad9 dividers.
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.group_activity_history),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp, fontWeight = FontWeight.Bold
                ),
                color = NudgyCharcoal,
                modifier = Modifier.padding(start = 2.dp, bottom = 10.dp)
            )
            if (itemActivity.isEmpty()) {
                Text(
                    text = stringResource(R.string.group_no_activity),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = NudgyMuted,
                    modifier = Modifier.padding(start = 2.dp)
                )
            } else {
                itemActivity.forEachIndexed { index, entry ->
                    if (index > 0) {
                        HorizontalDivider(color = NudgyBorder, thickness = 1.dp)
                    }
                    ActivityKvRow(entry)
                }
            }
            // Batch 3 (S17): no extra Close button — the header close
            // (40dp, labelled), drag handle and scrim dismiss suffice.
        }
    }
}
