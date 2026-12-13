package com.nextgentool.nudgy.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.ui.components.NudgyIcons
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.components.NudgySheet
import com.nextgentool.nudgy.ui.components.categoryLabel
import com.nextgentool.nudgy.ui.components.priorityLabel
import com.nextgentool.nudgy.ui.theme.NudgyBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyCream
import com.nextgentool.nudgy.ui.theme.NudgyCreamBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Read-only detail for a group task, shown to members (non-creators).
 * Members can only toggle their own local completion — never edit or delete
 * the shared item. Creators get EditTaskSheet instead (see GroupsScreen).
 * Design Batch 4: shared sheet chrome (NudgySheet), close X 40dp
 * (GT-3), kv meta rows, ghost Close + teal Mark-done pair gap 10.
 */
@Composable
fun GroupTaskDetailSheet(
    task: TaskEntity,
    groupName: String,
    onDismiss: () -> Unit,
    onToggleComplete: (TaskEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val dateFormatter = remember {
        SimpleDateFormat("EEEE, MMM d · h:mm a", Locale.getDefault())
    }

    NudgySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            // Group tagchip + close X (GT-3: this sheet had none).
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Batch 9 GT-1: prototype .tagchip.grp — cream fill,
                // #FBE3D3 border, ink text.
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(NudgyCream)
                        .border(1.dp, NudgyCreamBorder, RoundedCornerShape(100.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = groupName,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 11.5.sp, fontWeight = FontWeight.Medium
                        ),
                        color = NudgyCharcoal
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = NudgyIcons.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = NudgyCharcoal,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = task.title,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 19.sp, fontWeight = FontWeight.Bold
                ),
                color = NudgyCharcoal
            )
            if (!task.description.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = task.description!!,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = NudgyCharcoal
                )
            }
            // Batch 4: kv meta rows (divider + pad 9, key muted 14,
            // value medium 14 right) — same facts, existing strings.
            Spacer(modifier = Modifier.height(12.dp))
            GroupTaskKvRow(
                label = stringResource(R.string.task_detail_due),
                value = dateFormatter.format(task.dueDateEpochMillis)
            )
            // Sprint 5-5 (feature 36): the assignee's name — blank
            // reads "Member".
            if (task.assigneeUid != null) {
                GroupTaskKvRow(
                    label = stringResource(R.string.shared_list_assigned_to),
                    value = task.assigneeName?.ifBlank {
                        stringResource(R.string.group_member_fallback)
                    } ?: stringResource(R.string.group_member_fallback)
                )
            }
            GroupTaskKvRow(
                label = stringResource(R.string.task_detail_priority),
                value = priorityLabel(task.priority)
            )
            GroupTaskKvRow(
                label = stringResource(R.string.common_category_label),
                value = categoryLabel(task.category)
            )
            if (task.reminderSet) {
                GroupTaskKvRow(
                    label = stringResource(R.string.common_reminder),
                    value = stringResource(R.string.group_task_reminder_set)
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                // Batch 9 GT-3 (D7): prototype order — teal
                // Mark-done first/left, ghost second.
                NudgyPillButton(
                    text = if (task.isCompleted) {
                        stringResource(R.string.common_mark_not_done)
                    } else {
                        stringResource(R.string.common_mark_as_done)
                    },
                    onClick = { onToggleComplete(task); onDismiss() },
                    modifier = Modifier.weight(1f)
                )
                NudgyPillButton(
                    text = stringResource(R.string.common_close),
                    onClick = onDismiss,
                    variant = NudgyPillButtonVariant.Ghost,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** Batch 4 kv row: top divider, pad 9, muted key / medium value. */
@Composable
private fun GroupTaskKvRow(label: String, value: String) {
    HorizontalDivider(color = NudgyBorder, thickness = 1.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            color = NudgyMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp, fontWeight = FontWeight.Medium
            ),
            color = NudgyCharcoal,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}
