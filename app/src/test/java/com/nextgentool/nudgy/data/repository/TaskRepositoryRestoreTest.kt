package com.nextgentool.nudgy.data.repository

import android.app.AlarmManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.reminders.ReminderManager
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * R2 — restoreTasks must never (re-)schedule an alarm for a completed
 * task: a backup holds completed rows with reminderSet + a future
 * trigger, and without the guard the alarm fires and the receiver
 * would notify for a done task.
 *
 * Real in-memory Room + real TaskRepository (no Hilt), following the
 * S14Test pattern; the shadow AlarmManager records what
 * restoreTasks scheduled.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TaskRepositoryRestoreTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var repository: TaskRepository
    private lateinit var alarmManager: AlarmManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = TaskRepository(context, db)
        alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    }

    @After
    fun tearDown() {
        db.close()
    }

    private val userId get() = repository.currentUserId()

    private fun backupTask(
        id: String,
        title: String,
        completed: Boolean
    ): TaskEntity {
        val trigger = System.currentTimeMillis() + 60 * 60 * 1000L
        return TaskEntity(
            id = id,
            userId = userId,
            title = title,
            dueDateEpochMillis = trigger + 60 * 60 * 1000L,
            reminderSet = true,
            reminderEpochMillis = trigger,
            isCompleted = completed,
            status = if (completed) TaskStatus.DONE else TaskStatus.TODO,
            completedAtEpochMillis = if (completed) System.currentTimeMillis() else null
        )
    }

    /** The reminder alarms scheduled for [taskId] (their trigger times). */
    private fun scheduledTriggers(taskId: String): List<Long> =
        shadowOf(alarmManager).scheduledAlarms.mapNotNull { alarm ->
            val saved = alarm.operation?.let { shadowOf(it).savedIntent }
            val savedId = saved?.getStringExtra(ReminderManager.EXTRA_TASK_ID)
            if (saved?.action == ReminderManager.ACTION_TRIGGER_REMINDER && savedId == taskId) {
                alarm.triggerAtMs
            } else {
                null
            }
        }

    @Test
    fun `completed task restore schedules no alarm`() = runTest {
        val task = backupTask("restore-completed", "Restore completed", completed = true)

        val counts = repository.restoreTasks(listOf(task))

        // The row itself restores — only the alarm is skipped.
        assertEquals(1, counts.inserted)
        assertEquals(emptyList<Long>(), scheduledTriggers(task.id))
    }

    @Test
    fun `open task restore schedules its alarm`() = runTest {
        val task = backupTask("restore-open", "Restore open", completed = false)

        val counts = repository.restoreTasks(listOf(task))

        assertEquals(1, counts.inserted)
        val triggers = scheduledTriggers(task.id)
        assertEquals(1, triggers.size)
        assertTrue(kotlin.math.abs(triggers.single() - (task.reminderEpochMillis ?: 0)) < 60_000L)
    }
}
