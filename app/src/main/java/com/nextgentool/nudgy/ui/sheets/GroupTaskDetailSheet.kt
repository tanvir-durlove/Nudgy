package com.nextgentool.nudgy.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.ui.components.categoryLabel
import com.nextgentool.nudgy.ui.components.priorityLabel
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Read-only detail for a group task, shown to members (non-creators).
 * Members can only toggle their own local completion — never edit or delete
 * the shared item. Creators get EditTaskSheet instead (see GroupsScreen).
 * Design Batch 3 (S18): local geometry only — pad20, title 19/700,
 * Mark-done pill44; the shared sheet chrome system is Batch 4. The
 * extra Close button is gone (drag/scrim dismiss; Batch 3 S17 rule).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupTaskDetailSheet(
    task: TaskEntity,
    groupName: String,
    onDismiss: () -> Unit,
    onToggleComplete: (TaskEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dateFormatter = remember {
        SimpleDateFormat("EEEE, MMM d · h:mm a", Locale.getDefault())
    }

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
                .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 22.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(NudgyTealSoft)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = groupName,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 11.5.sp, fontWeight = FontWeight.Medium
                    ),
                    color = NudgyAccent
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = task.title,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 19.sp, fontWeight = FontWeight.Bold
                ),
                color = NudgyCharcoal
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = dateFormatter.format(task.dueDateEpochMillis),
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted
            )
            // Sprint 5-5 (feature 36): the assignee's name — blank
            // reads "Member".
            if (task.assigneeUid != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(
                        R.string.common_assigned_to_name,
                        task.assigneeName?.ifBlank { stringResource(R.string.group_member_fallback) }
                            ?: stringResource(R.string.group_member_fallback)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyMuted
                )
            }
            if (!task.description.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = task.description!!,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyCharcoal
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.task_detail_priority_meta, priorityLabel(task.priority)),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                    color = NudgyMuted
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = categoryLabel(task.category),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                    color = NudgyMuted
                )
                if (task.reminderSet) {
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.group_task_reminder_set),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                        color = NudgyMuted
                    )
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = { onToggleComplete(task); onDismiss() },
                colors = ButtonDefaults.buttonColors(containerColor = NudgyPrimary),
                shape = RoundedCornerShape(100.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
            ) {
                Text(
                    text = if (task.isCompleted) stringResource(R.string.common_mark_not_done) else stringResource(R.string.common_mark_as_done),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 15.sp, fontWeight = FontWeight.Medium
                    ),
                    color = Color.White
                )
            }
        }
    }
}
