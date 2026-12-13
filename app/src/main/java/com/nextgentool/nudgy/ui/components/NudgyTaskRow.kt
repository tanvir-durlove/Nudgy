package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyCream
import com.nextgentool.nudgy.ui.theme.NudgyCreamBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyTrack
import com.nextgentool.nudgy.ui.viewmodel.TaskListItem

/** Container shape of a [NudgyTaskRow]. */
enum class TaskRowContainer {
    /** White card: rowRadius 18, 1px line border, padding 14. */
    Card,

    /** No card (inside a section card): dividers separate rows,
     *  padding 12 vertical / 2 horizontal, first/last 2. */
    Flat,

    /** No container or padding of its own — the caller supplies
     *  both (timeline block/point). */
    Bare
}

/** How much meta a [NudgyTaskRow] renders under the title. */
enum class TaskRowMetaMode {
    /**
     * Design Batch 7 (D7) full meta: primary label, estimate,
     * inline cream group chip, assignee inline,
     * `Subtasks d/n` + 86x5 progress bar —
     * FlowRow wrap (prototype nowrap-scroll would clip bn).
     */
    Rich,

    /**
     * Primary label only, plus the legacy group/sample lines.
     * The timeline uses this so it gains no chips/bar from D7;
     * Batch 7 part 2 owns the timeline's title+meta tap-toggle
     * form (D1) and removes the legacy lines there.
     */
    Simple
}

/**
 * Design Batch 7 — the shared task-row system, implemented once
 * for Today and Tasks (prototype `.task`, P:141-158/1504-1516):
 * priority dot (9dp, margin-top 6) -> checkbox -> body, top
 * aligned. The checkbox reports 34x22 with its hit box extending
 * 6dp above/below, so its 22dp visual box aligns with the title
 * top; the gap after it is 6dp (34 + 6 = prototype footprint
 * 28 + gap 12), so the title x is
 * pad14 + dot9 + gap12 + 34 + gap6 = 75dp on card
 * rows. Title 15.5/500 (timeline 14.5 via [titleFontSize]),
 * done = strikethrough + sub colour. Meta margin-top 5, gaps
 * 6 vertical / 10 horizontal, wrapping.
 *
 * Toggle routing is unchanged: the checkbox calls [onToggle]
 * only — the same VM -> use-case -> repository path that counts
 * completions for ads. No local state flip, no second path. The
 * checkbox is a nested toggleable inside the optional row
 * [onClick] clickable; the child wins the tap over row-open and
 * its checked state is findable in the semantics tree.
 *
 * Sample rows (Sprint 6-3): chip + one-tap delete live in an end
 * column OUTSIDE the row clickable (testTags findable in the
 * merged tree, delete is its own TalkBack element, one tap, no
 * confirm). In [TaskRowMetaMode.Simple] the chip keeps its
 * legacy in-body position until part 2 restyles the timeline.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NudgyTaskRow(
    item: TaskListItem,
    metaLabel: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onDeleteSample: ((TaskEntity) -> Unit)? = null,
    container: TaskRowContainer = TaskRowContainer.Card,
    metaMode: TaskRowMetaMode = TaskRowMetaMode.Rich,
    showDot: Boolean = true,
    isFirst: Boolean = false,
    isLast: Boolean = false,
    titleFontSize: TextUnit = 15.5.sp,
    titleWeight: FontWeight = FontWeight.Medium,
    metaFontSize: TextUnit = 12.5.sp
) {
    val task = item.task
    val rich = metaMode == TaskRowMetaMode.Rich
    val showSampleEndColumn = rich && task.isSample

    @Composable
    fun RowContent(contentModifier: Modifier) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = contentModifier
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(priorityDotColor(task.priority))
                )
                Spacer(modifier = Modifier.width(12.dp))
            }
            NudgyCheckbox(
                checked = task.isCompleted,
                onCheckedChange = { onToggle() },
                contentDescription = task.title
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = titleFontSize,
                        fontWeight = titleWeight,
                        textDecoration = if (task.isCompleted) {
                            TextDecoration.LineThrough
                        } else {
                            TextDecoration.None
                        }
                    ),
                    color = if (task.isCompleted) NudgyMuted else NudgyCharcoal
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 5.dp)
                ) {
                    Text(
                        text = metaLabel,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = metaFontSize
                        ),
                        color = NudgyMuted
                    )
                    if (rich) {
                        task.estimatedMinutes?.let { estimate ->
                            Text(
                                text = formatMinutesLocalized(estimate),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = metaFontSize
                                ),
                                color = NudgyMuted
                            )
                        }
                        if (task.groupId != null) {
                            // Prototype .tagchip.grp: cream fill,
                            // cream border, ink 11.5/500. Generic
                            // "Group" — no group-name plumbing (D7).
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(NudgyCream)
                                    .border(1.dp, NudgyCreamBorder, CircleShape)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.group_name_fallback),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = NudgyCharcoal
                                )
                            }
                            if (task.assigneeUid != null) {
                                Text(
                                    text = "· " + (task.assigneeName?.ifBlank {
                                        stringResource(R.string.group_member_fallback)
                                    } ?: stringResource(R.string.group_member_fallback)),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = metaFontSize
                                    ),
                                    color = NudgyMuted
                                )
                            }
                        }
                        if (item.subtaskTotal > 0) {
                            Text(
                                text = stringResource(
                                    R.string.task_row_subtasks,
                                    item.subtaskDone,
                                    item.subtaskTotal
                                ),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = metaFontSize
                                ),
                                color = NudgyMuted
                            )
                            // Prototype .subprog: 86x5 track, teal
                            // fill. Top padding centres the 5dp
                            // bar on the meta text line.
                            Box(
                                modifier = Modifier
                                    .padding(top = 7.dp)
                                    .width(86.dp)
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .background(NudgyTrack)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(
                                            item.subtaskDone.toFloat() /
                                                item.subtaskTotal.toFloat()
                                        )
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(NudgyPrimary)
                                )
                            }
                        }
                        if (item.attachmentCount > 0) {
                            // Paperclip + count: the task has files
                            // attached (detail sheet). Muted meta
                            // styling, same line as estimate/subtasks.
                            val attachmentsCd = stringResource(
                                R.string.task_row_attachments_cd,
                                item.attachmentCount
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.semantics {
                                    contentDescription = attachmentsCd
                                }
                            ) {
                                Icon(
                                    imageVector = NudgyIcons.Paperclip,
                                    contentDescription = null,
                                    tint = NudgyMuted,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = item.attachmentCount.toString(),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = metaFontSize
                                    ),
                                    color = NudgyMuted
                                )
                            }
                        }
                    }
                }
                if (!rich) {
                    // Legacy Simple-mode lines (timeline until
                    // Batch 7 part 2): group badge + assignee,
                    // then the sample chip, each on its own row.
                    if (task.groupId != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(NudgyTealSoft)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.group_name_fallback),
                                style = MaterialTheme.typography.bodySmall,
                                color = NudgyAccent
                            )
                        }
                        if (task.assigneeUid != null) {
                            Text(
                                text = "· ${task.assigneeName?.ifBlank { stringResource(R.string.group_member_fallback) } ?: stringResource(R.string.group_member_fallback)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = NudgyMuted
                            )
                        }
                    }
                    if (task.isSample) {
                        Spacer(modifier = Modifier.height(6.dp))
                        SampleChip()
                    }
                }
            }
        }
    }

    @Composable
    fun SampleEndColumn(endModifier: Modifier) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = endModifier
        ) {
            SampleChip()
            if (onDeleteSample != null) {
                SampleDeleteButton(
                    task = task,
                    onDeleteSample = { onDeleteSample?.invoke(task) }
                )
            }
        }
    }

    when (container) {
        TaskRowContainer.Card -> {
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = NudgyTokens.rowRadius,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = NudgyTokens.cardElevation,
                border = BorderStroke(1.dp, NudgyCardBorder)
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // The clickable sits BEFORE the padding in the
                    // chain, so the 14dp padding stays inside the
                    // tap area; the sample end column is outside
                    // it (see KDoc).
                    RowContent(
                        contentModifier = Modifier
                            .weight(1f)
                            .then(
                                if (onClick != null) {
                                    Modifier.clickable { onClick() }
                                } else {
                                    Modifier
                                }
                            )
                            .padding(14.dp)
                    )
                    if (showSampleEndColumn) {
                        SampleEndColumn(
                            endModifier = Modifier.padding(end = 14.dp, top = 14.dp)
                        )
                    }
                }
            }
        }
        TaskRowContainer.Flat -> {
            Row(
                verticalAlignment = Alignment.Top,
                modifier = modifier
                    .fillMaxWidth()
                    .padding(
                        start = 2.dp,
                        end = 2.dp,
                        top = if (isFirst) 2.dp else 12.dp,
                        bottom = if (isLast) 2.dp else 12.dp
                    )
            ) {
                RowContent(
                    contentModifier = Modifier
                        .weight(1f)
                        .then(
                            if (onClick != null) {
                                Modifier.clickable { onClick() }
                            } else {
                                Modifier
                            }
                        )
                )
                if (showSampleEndColumn) {
                    Spacer(modifier = Modifier.width(12.dp))
                    SampleEndColumn(endModifier = Modifier)
                }
            }
        }
        TaskRowContainer.Bare -> {
            Row(
                verticalAlignment = Alignment.Top,
                modifier = modifier.fillMaxWidth()
            ) {
                RowContent(contentModifier = Modifier.weight(1f))
                // Simple-mode sample delete stays at the row end,
                // as before; the chip is in the body (legacy).
                if (!rich && task.isSample && onDeleteSample != null) {
                    SampleDeleteButton(
                        task = task,
                        onDeleteSample = { onDeleteSample(task) }
                    )
                }
            }
        }
    }
}
