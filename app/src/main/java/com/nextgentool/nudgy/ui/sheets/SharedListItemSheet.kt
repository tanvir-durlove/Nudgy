package com.nextgentool.nudgy.ui.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.SharedListCommentEntity
import com.nextgentool.nudgy.data.local.entity.SharedListItemEntity
import com.nextgentool.nudgy.data.repository.GroupActivityEntry
import com.nextgentool.nudgy.data.repository.GroupMember
import com.nextgentool.nudgy.data.repository.activityDisplayText
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyFieldBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Shared-list item sheet (micro-task 5, prototype sheet-listitem):
 * Mark done, Assigned to, Comments, this item's Activity history.
 *
 * Mirrors [GroupTaskDetailSheet] (ModalBottomSheet, skipPartiallyExpanded,
 * NudgyCard, 28dp top corners, verticalScroll, 24dp padding). Two
 * deliberate deviations from the prototype, both per the approved spec:
 * the assign picker is an AlertDialog (the app's running pattern, not
 * the prototype's chiprow), and there is NO Attachments section
 * (attachments are parked to Phase 2, Q2). Any member may assign
 * (Q1=(a)) — unlike group tasks, where only the creator may assign
 * (Q3=(b)); the repo enforces it.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val teal = colorResource(R.color.nudgy_teal)
    val dateFormatter = remember {
        SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault())
    }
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
    var showAssignPicker by remember { mutableStateOf(false) }
    val itemActivity = activity.filter { it.itemId == item.id }

    ModalBottomSheet(
        tonalElevation = 0.dp,
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NudgyCard,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp)
        ) {
            // Header (prototype sheet-listitem): title + meta + close.
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.text,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold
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
                        .size(32.dp)
                        .testTag("shared_list_item_sheet_close")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.shared_list_close_item_cd),
                        tint = NudgyCharcoal,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = { onToggleDone(item) },
                colors = ButtonDefaults.buttonColors(containerColor = teal),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("shared_list_item_sheet_mark_done")
            ) {
                Text(
                    text = if (item.done) stringResource(R.string.common_mark_not_done) else stringResource(R.string.task_detail_mark_done),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
            }
            // Assigned to (prototype sheet-listitem): the line, then the
            // picker — an AlertDialog, the app's running assign pattern
            // (GroupsScreen assignTask), not the prototype's chiprow.
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.shared_list_assigned_to),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp, fontWeight = FontWeight.Bold
                ),
                color = NudgyCharcoal,
                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (item.assigneeUid != null) {
                        stringResource(
                            R.string.common_assigned_to_name,
                            item.assigneeName?.ifBlank { stringResource(R.string.group_member_fallback) }
                                ?: stringResource(R.string.group_member_fallback)
                        )
                    } else {
                        stringResource(R.string.shared_list_not_assigned)
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = NudgyMuted,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { showAssignPicker = true },
                    modifier = Modifier.testTag("shared_list_item_sheet_assign_open")
                ) {
                    Text(
                        text = if (item.assigneeUid != null) stringResource(R.string.common_change) else stringResource(R.string.shared_list_assign),
                        color = teal
                    )
                }
            }
            // Comments (prototype sheet-listitem): oldest first (the
            // repo's observeSharedListComments orders by createdAt ASC).
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.shared_list_comments),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp, fontWeight = FontWeight.Bold
                ),
                color = NudgyCharcoal,
                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp)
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
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = comment.authorName.ifBlank { stringResource(R.string.group_member_fallback) },
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                                ),
                                color = NudgyCharcoal
                            )
                            Text(
                                text = comment.text,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                color = NudgyCharcoal
                            )
                            if (comment.createdAtEpochMillis > 0L) {
                                Text(
                                    text = dateFormatter.format(comment.createdAtEpochMillis),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                                    color = NudgyMuted
                                )
                            }
                        }
                        // Delete is author-or-creator only (the repo
                        // enforces it too); anyone else never sees it.
                        if (comment.authorUid == currentUserUid ||
                            groupCreatorUid == currentUserUid
                        ) {
                            IconButton(
                                onClick = { onDeleteComment(comment.id) },
                                modifier = Modifier
                                    .size(32.dp)
                                    .testTag("delete_shared_list_comment_${comment.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = stringResource(R.string.shared_list_delete_comment_cd),
                                    tint = NudgyMuted,
                                    modifier = Modifier.size(18.dp)
                                )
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
                    placeholder = { Text(stringResource(R.string.shared_list_add_comment_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = teal,
                        unfocusedBorderColor = NudgyFieldBorder
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("add_shared_list_comment_field")
                )
                Button(
                    onClick = {
                        val text = newCommentText.trim()
                        if (text.isEmpty()) return@Button
                        pendingCommentTotal = comments.size
                        onAddComment(text)
                    },
                    enabled = newCommentText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = teal),
                    shape = RoundedCornerShape(100.dp),
                    modifier = Modifier.testTag("add_shared_list_comment_submit")
                ) {
                    Text(
                        text = stringResource(R.string.shared_list_post),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                }
            }
            // Activity history for THIS item only (prototype
            // sheet-listitem): the sentence comes from
            // activityDisplayText — the sheet never invents wording.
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
                itemActivity.forEach { entry ->
                    Column(modifier = Modifier.padding(start = 2.dp, bottom = 10.dp)) {
                        Text(
                            text = activityDisplayText(entry),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = NudgyCharcoal
                        )
                        if (entry.createdAtEpochMillis > 0L) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = dateFormatter.format(entry.createdAtEpochMillis),
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                                color = NudgyMuted
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.common_close), color = NudgyMuted)
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
    // Assign picker — the app's running pattern (GroupsScreen
    // assignTask): an AlertDialog with the member list, the current
    // assignee marked, "Nobody" unassigns. Any member may assign
    // (Q1=(a)); the repo enforces it.
    if (showAssignPicker) {
        AlertDialog(
            tonalElevation = 0.dp,
            onDismissRequest = { showAssignPicker = false },
            title = { Text(stringResource(R.string.shared_list_assign_item)) },
            text = {
                Column(modifier = Modifier.testTag("assign_shared_list_item_dialog")) {
                    Text(
                        text = item.text,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = NudgyCharcoal
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    if (members == null) {
                        Text(
                            text = stringResource(R.string.shared_list_members_loading),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                            color = NudgyMuted
                        )
                    } else {
                        if (item.assigneeUid != null) {
                            Text(
                                text = stringResource(R.string.group_nobody),
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                color = NudgyCharcoal,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("assign_shared_list_item_member_row_nobody")
                                    .clickable {
                                        onAssign(null)
                                        showAssignPicker = false
                                    }
                                    .padding(vertical = 6.dp)
                            )
                        }
                        members.forEach { member ->
                            Text(
                                text = if (member.uid == item.assigneeUid) {
                                    stringResource(R.string.shared_list_assigned_suffix, member.displayName)
                                } else {
                                    member.displayName
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                color = NudgyCharcoal,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("assign_shared_list_item_member_row_${member.uid}")
                                    .clickable {
                                        onAssign(member.uid)
                                        showAssignPicker = false
                                    }
                                    .padding(vertical = 6.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAssignPicker = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}
