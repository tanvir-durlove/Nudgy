package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.ui.components.EisenhowerMatrix
import com.nextgentool.nudgy.ui.components.TaskBoard
import com.nextgentool.nudgy.ui.theme.NudgyBackground
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.ui.viewmodel.TaskListItem
import java.util.Calendar
import org.junit.Rule
import org.junit.Test

/**
 * Design Batch 5 goldens (brief §9): (a) Matrix content-height quads
 * with divider qitem rows, seed 2/1/1/0; (b) Board stacked sections
 * with bcard meta, seed 2/1/1 non-sample; (c) Calendar month grid
 * specimen on a fixed day via the `todayMillis` seam (today fill vs
 * selected outline, item dots). Seeds use NO_DUE_DATE / fixed dates
 * so no golden is today-dependent (Matrix Q1/Q3 urgency uses due=now
 * but qitems render title only).
 */
class DesignBatch5SnapshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    private fun item(
        id: String,
        title: String,
        status: TaskStatus = TaskStatus.TODO,
        priority: Priority = Priority.MEDIUM,
        due: Long = TaskRepository.NO_DUE_DATE,
        estimate: Int? = null,
        completed: Boolean = false
    ) = TaskListItem(
        task = TaskEntity(
            id = id,
            userId = "u1",
            title = title,
            status = status,
            priority = priority,
            dueDateEpochMillis = due,
            estimatedMinutes = estimate,
            isCompleted = completed
        )
    )

    @Test
    fun matrixSpecimen_quads() {
        val now = System.currentTimeMillis()
        val items = listOf(
            item("q1a", "Fix the login crash", priority = Priority.HIGH, due = now),
            item("q1b", "Reply to the client", priority = Priority.HIGH, due = now),
            item("q2a", "Plan next sprint", priority = Priority.HIGH),
            item("q3a", "Book the venue", due = now)
        )
        paparazzi.snapshot {
            NudgyTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NudgyBackground)
                        .padding(18.dp)
                ) {
                    EisenhowerMatrix(
                        items = items,
                        onMoveTask = { _, _ -> },
                        onTaskClick = {}
                    )
                }
            }
        }
    }

    @Test
    fun boardSpecimen_stacked() {
        val items = listOf(
            item(
                "a", "Write the release notes",
                priority = Priority.HIGH, estimate = 45
            ),
            item("b", "Water the plants", estimate = 10),
            item(
                "c", "Design the empty state",
                status = TaskStatus.IN_PROGRESS, estimate = 90
            ),
            item(
                "d", "Ship the beta build",
                status = TaskStatus.DONE, completed = true
            )
        )
        paparazzi.snapshot {
            NudgyTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NudgyBackground)
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    TaskBoard(
                        items = items,
                        onMoveTask = { _, _, _, _ -> },
                        onTaskClick = {}
                    )
                }
            }
        }
    }

    @Test
    fun calendarMonth_fixedDay() {
        fun dayMillis(day: Int): Long = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, day, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        paparazzi.snapshot {
            NudgyTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NudgyBackground)
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    MonthGridCard(
                        selectedDayMillis = dayMillis(18),
                        daysWithItems = setOf(dayMillis(16), dayMillis(18), dayMillis(21)),
                        onDayClick = {},
                        todayMillis = dayMillis(16)
                    )
                }
            }
        }
    }
}
