package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted

/**
 * Sprint 6-3 (feature 40, Q3=(a)) — the onboarding sample marker.
 *
 * One shared chip, rendered by every surface that shows a task row
 * (Tasks list, Today rows, Board card, Plan rows): a task seeded by
 * the tutorial carries [TaskEntity.isSample], and the chip is the
 * unmistakable label — never the title, so renaming a sample keeps
 * its marker and a real task can never match it by accident.
 * The chip text is a string resource (the S6-2 language setting
 * renders it in বাংলা when "bn" is chosen).
 *
 * Design Batch 7 (D8): the chip takes the prototype `.tagchip`
 * values — canvas background, 1px line border, 11.5sp/500 sub
 * text, padding 2x8 — instead of the old teal tint.
 */
@Composable
fun SampleChip(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(NudgyCanvas)
            .border(1.dp, NudgyCardBorder, CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .testTag("sample_chip")
    ) {
        Text(
            text = stringResource(R.string.sample_chip),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = NudgyMuted
        )
    }
}

/**
 * The sample row's delete (spec §6): the row's own delete button
 * removes that sample — no detail sheet, no buried menu. Deleting
 * a sample deletes only that row (the delete path is the same
 * TaskRepository.deleteTask the Tasks list uses); once deleted it
 * never comes back, because the seed runs once, gated by
 * has_seen_onboarding.
 *
 * Device test 2026-12-22: Tanvir asked for a warning before ANY
 * delete from All Tasks, so the tap now asks first — the shared
 * dialog pattern (ghost Cancel / destructive confirm, same
 * strings as EditTaskSheet). Centralised here so every surface
 * that renders the button (Tasks, Today, Board, Plan) asks.
 *
 * Design Batch 7 (D8): explicit 40dp target; callers keep it
 * outside the row's clickable so the tap never opens the row.
 */
@Composable
fun SampleDeleteButton(
    task: TaskEntity,
    onDeleteSample: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showConfirm by remember(task.id) { mutableStateOf(false) }
    IconButton(
        onClick = { showConfirm = true },
        modifier = modifier
            .size(40.dp)
            .testTag("sample_delete_${task.id}")
    ) {
        Icon(
            modifier = Modifier.size(18.dp),
            imageVector = NudgyIcons.Trash,
            contentDescription = stringResource(R.string.sample_delete_content),
            tint = NudgyAccent
        )
    }
    if (showConfirm) {
        NudgyDialog(
            onDismissRequest = { showConfirm = false },
            title = stringResource(R.string.edit_task_delete_title),
            text = stringResource(R.string.edit_task_delete_body, task.title),
            dismissButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { showConfirm = false },
                    variant = NudgyPillButtonVariant.Ghost,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_delete),
                    onClick = {
                        showConfirm = false
                        onDeleteSample()
                    },
                    variant = NudgyPillButtonVariant.Destructive,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        )
    }
}
