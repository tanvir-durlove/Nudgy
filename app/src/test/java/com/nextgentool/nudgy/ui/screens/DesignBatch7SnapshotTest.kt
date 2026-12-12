package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.nextgentool.nudgy.data.local.entity.ProjectEntity
import com.nextgentool.nudgy.data.local.entity.TagEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.ui.components.NudgyChip
import com.nextgentool.nudgy.ui.components.NudgyTaskRow
import com.nextgentool.nudgy.ui.components.QuickAddTask
import com.nextgentool.nudgy.ui.components.TaskRowContainer
import com.nextgentool.nudgy.ui.components.TaskRowMetaMode
import com.nextgentool.nudgy.ui.components.TaskViewMode
import com.nextgentool.nudgy.ui.components.colorFromHex
import com.nextgentool.nudgy.ui.theme.NudgyBackground
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.viewmodel.TaskListItem
import org.junit.Rule
import org.junit.Test

/**
 * Design Batch 7 goldens (brief §9): (a) task-row states — card +
 * flat + timeline block: pdot -> checkbox order, checked/unchecked,
 * high/med/low dots (coral on the high dot only), rich meta with
 * estimate + project/tag chips + cream group chip + assignee +
 * Subtasks d/n bar, sample chip + delete; (b) Today hero (fixed
 * seed percent/date line, Plan/Focus stacked in the left column)
 * + quick-add with an empty field and the always-teal Save;
 * (c) Tasks header — backbar, search, saved/filter chips (selected
 * teal/white, user-colour leading dots), seg, one card row.
 * Stateless seeds only (the stateful screens are not statically
 * renderable); fixed strings/dates, no today-dependence. The
 * backbar/search/seg/row/hero are the real extracted/internal
 * composables; only card shells around them are replicated.
 */
class DesignBatch7SnapshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    private fun item(
        id: String,
        title: String,
        priority: Priority = Priority.MEDIUM,
        completed: Boolean = false,
        estimate: Int? = null,
        isSample: Boolean = false,
        groupId: String? = null,
        assigneeName: String? = null,
        project: ProjectEntity? = null,
        tags: List<TagEntity> = emptyList(),
        subtaskDone: Int = 0,
        subtaskTotal: Int = 0
    ) = TaskListItem(
        task = TaskEntity(
            id = id,
            userId = "u1",
            title = title,
            priority = priority,
            dueDateEpochMillis = TaskRepository.NO_DUE_DATE,
            estimatedMinutes = estimate,
            isCompleted = completed,
            status = if (completed) TaskStatus.DONE else TaskStatus.TODO,
            groupId = groupId,
            assigneeUid = if (assigneeName != null) "u2" else null,
            assigneeName = assigneeName,
            isSample = isSample
        ),
        tags = tags,
        project = project,
        subtaskDone = subtaskDone,
        subtaskTotal = subtaskTotal
    )

    @Composable
    private fun SpecimenColumn(content: @Composable () -> Unit) {
        NudgyTheme {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NudgyBackground)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    content()
                }
            }
        }
    }

    @Test
    fun taskRowSpecimen_states() {
        paparazzi.snapshot {
            SpecimenColumn {
                // Card, high (coral dot), rich meta in full.
                NudgyTaskRow(
                    item = item(
                        "a", "Fix the login crash",
                        priority = Priority.HIGH,
                        estimate = 45,
                        groupId = "g1",
                        assigneeName = "Kazim",
                        project = ProjectEntity(
                            id = "p1", userId = "u1",
                            name = "Home", color = "#0F766E"
                        ),
                        tags = listOf(
                            TagEntity(
                                id = "t1", userId = "u1",
                                name = "Errands", color = "#2563EB"
                            )
                        ),
                        subtaskDone = 1,
                        subtaskTotal = 3
                    ),
                    metaLabel = "Today, 5:00 PM",
                    onToggle = {},
                    onClick = {}
                )
                // Card, medium (teal dot), checked + strikethrough.
                NudgyTaskRow(
                    item = item("b", "Water the plants", completed = true),
                    metaLabel = "No date",
                    onToggle = {},
                    onClick = {}
                )
                // Card, low (dim dot), sample chip + delete column.
                NudgyTaskRow(
                    item = item(
                        "c", "Try a sample task",
                        priority = Priority.LOW,
                        isSample = true
                    ),
                    metaLabel = "No date",
                    onToggle = {},
                    onClick = {},
                    onDeleteSample = {}
                )
                // Flat rows in a section card: first/last padding 2,
                // divider between.
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = NudgyTokens.cardRadius,
                    color = NudgyCard,
                    shadowElevation = NudgyTokens.cardElevation,
                    border = BorderStroke(1.dp, NudgyCardBorder)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        NudgyTaskRow(
                            item = item("d", "Book the venue"),
                            metaLabel = "Tomorrow, 9:00 AM",
                            onToggle = {},
                            onClick = {},
                            container = TaskRowContainer.Flat,
                            metaMode = TaskRowMetaMode.Rich,
                            isFirst = true
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(NudgyCardBorder)
                        )
                        NudgyTaskRow(
                            item = item(
                                "e", "Ship the beta build",
                                priority = Priority.LOW,
                                completed = true
                            ),
                            metaLabel = "No date",
                            onToggle = {},
                            onClick = {},
                            container = TaskRowContainer.Flat,
                            metaMode = TaskRowMetaMode.Rich,
                            isLast = true
                        )
                    }
                }
                // Timeline block: teal-soft shell, title + meta only
                // (D1 — no checkbox/dot/chips; whole block toggles).
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = NudgyTealSoft
                ) {
                    TimelineTaskContent(
                        item = item("f", "Dentist", priority = Priority.HIGH),
                        metaLabel = "3:00 – 3:45 PM · 45 min",
                        onToggle = {},
                        onDeleteSample = null,
                        modifier = Modifier.padding(
                            horizontal = 12.dp,
                            vertical = 10.dp
                        )
                    )
                }
            }
        }
    }

    @Test
    fun todaySpecimen_heroQuickAdd() {
        paparazzi.snapshot {
            SpecimenColumn {
                TodayHeroCard(
                    dateLine = "Monday, Nov 16 · 2 of 5 done",
                    percent = 40,
                    onPlanClick = {},
                    onFocusClick = {},
                    onStatisticsClick = {}
                )
                Spacer(modifier = Modifier.height(4.dp))
                // Quick-add card shell as on Today; the field +
                // always-teal Save are the real QuickAddTask.
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = NudgyTokens.cardRadius,
                    color = NudgyCard,
                    shadowElevation = NudgyTokens.cardElevation,
                    border = BorderStroke(1.dp, NudgyCardBorder)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "QUICK ADD — DUE TODAY",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = NudgyMuted,
                            letterSpacing = 0.65.sp
                        )
                        Spacer(modifier = Modifier.height(9.dp))
                        QuickAddTask(
                            onCreate = {},
                            isCreating = false,
                            lastCreatedTask = null,
                            onLastCreatedDue = {},
                            onLastCreatedPriority = {},
                            onDismissLastCreated = {},
                            showSaveButton = true,
                            placeholder = "Add a task for today…"
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "New tasks land in your Timeline " +
                                "below, right away.",
                            fontSize = 12.5.sp,
                            color = NudgyMuted,
                            modifier = Modifier.padding(start = 2.dp)
                        )
                    }
                }
            }
        }
    }

    @Test
    fun tasksSpecimen_headerChips() {
        paparazzi.snapshot {
            NudgyTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NudgyBackground)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Real backbar (own 10/18/8/12 padding).
                        TasksBackBar(
                            totalCount = 5,
                            onBackClick = {},
                            onNavigateToTemplates = {}
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp)
                        ) {
                            TasksSearchField(value = "", onValueChange = {})
                            Spacer(modifier = Modifier.height(12.dp))
                            // Saved views: MY FILTERS + RadioButton chips.
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(vertical = 3.dp)
                            ) {
                                Text(
                                    text = "MY FILTERS",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = NudgyMuted,
                                    modifier = Modifier.padding(start = 2.dp)
                                )
                                NudgyChip(
                                    label = "Everything",
                                    selected = true,
                                    onClick = {},
                                    role = Role.RadioButton
                                )
                                NudgyChip(
                                    label = "Work",
                                    selected = false,
                                    onClick = {},
                                    role = Role.RadioButton
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            // Filters: Checkbox chips, user-colour dots.
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(
                                    start = 2.dp,
                                    top = 3.dp,
                                    bottom = 3.dp
                                )
                            ) {
                                NudgyChip(
                                    label = "Project: Home",
                                    selected = true,
                                    onClick = {},
                                    role = Role.Checkbox,
                                    leadingDotColor = colorFromHex("#0F766E")
                                )
                                NudgyChip(
                                    label = "Tag: Errands",
                                    selected = false,
                                    onClick = {},
                                    role = Role.Checkbox,
                                    leadingDotColor = colorFromHex("#2563EB")
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "“My filters” are views you saved. " +
                                    "Tap a filter to narrow the list — " +
                                    "tap it again to clear it.",
                                fontSize = 12.sp,
                                color = NudgyMuted,
                                modifier = Modifier.padding(start = 2.dp)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            ViewModeSeg(
                                viewMode = TaskViewMode.LIST,
                                onModeChange = {}
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "List view — every matching task " +
                                    "in one list.",
                                fontSize = 12.sp,
                                color = NudgyMuted,
                                modifier = Modifier.padding(start = 2.dp)
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            TaskRow(
                                item = item(
                                    "a", "Write the release notes",
                                    estimate = 30,
                                    project = ProjectEntity(
                                        id = "p1", userId = "u1",
                                        name = "Home", color = "#0F766E"
                                    )
                                ),
                                onToggle = {},
                                onClick = {},
                                onDeleteSample = {}
                            )
                        }
                    }
                }
            }
        }
    }
}
