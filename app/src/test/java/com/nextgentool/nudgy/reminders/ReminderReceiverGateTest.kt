package com.nextgentool.nudgy.reminders

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.settings.SettingsPreferences
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Design fix 11 (SE-5) — the two notification gates in
 * ReminderReceiver, driven the way the alarm would drive them
 * (onReceive + the real Room DB + the shadow NotificationManager /
 * AlarmManager, the PomodoroReceiverTest pattern).
 *
 * The receiver does its work on Dispatchers.IO, so each test polls
 * (up to 2s) instead of assuming the coroutine finished with
 * onReceive. The receiver builds its repository from the production
 * singleton (NudgyDatabase.getInstance), not an in-memory test DB,
 * so this class seeds through the singleton too. The singleton is
 * NEVER closed here; isolation comes from a distinct user id per
 * test. The two prefs live in the real "nudgy_settings" file — each
 * test sets them explicitly and tearDown restores both to ON.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReminderReceiverGateTest {

    private lateinit var context: Context
    private lateinit var repository: TaskRepository
    private lateinit var notificationManager: NotificationManager
    private lateinit var alarmManager: AlarmManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val db = NudgyDatabase.getInstance(context)
        repository = TaskRepository(context, db)
        notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    }

    @After
    fun tearDown() {
        setPrefs(taskReminders = true, repeatUntilDone = true)
    }

    private fun useUser(userId: String) {
        context.getSharedPreferences("nudgy_auth_prefs", Context.MODE_PRIVATE)
            .edit().putString("active_user_id", userId).apply()
    }

    private fun setPrefs(taskReminders: Boolean, repeatUntilDone: Boolean) {
        context.getSharedPreferences(SettingsPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(SettingsPreferences.KEY_TASK_REMINDERS, taskReminders)
            .putBoolean(SettingsPreferences.KEY_REPEAT_UNTIL_DONE, repeatUntilDone)
            .commit()
    }

    private fun triggerIntent(taskId: String, taskTitle: String): Intent =
        Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderManager.ACTION_TRIGGER_REMINDER
            putExtra(ReminderManager.EXTRA_TASK_ID, taskId)
            putExtra(ReminderManager.EXTRA_TASK_TITLE, taskTitle)
        }

    /** Seeds a task with no due reminder; optionally with a repeat interval. */
    private fun seedTask(userId: String, title: String, repeatMinutes: Int? = null): String {
        val task = runBlocking {
            repository.createTask(
                userId = userId,
                title = title,
                dueEpochMillis = System.currentTimeMillis() + 2 * 24 * 60 * 60 * 1000L,
                reminderSet = false
            )
        }
        if (repeatMinutes != null) {
            runBlocking { repository.updateTask(task.copy(reminderRepeatMinutes = repeatMinutes)) }
        }
        return task.id
    }

    /**
     * Marks the task DONE directly through the DAO. The repository's
     * completion paths would cancel the alarm, which would destroy the
     * stale-alarm state these tests model (process death / restore) —
     * and the DAO keeps isCompleted and status in sync (DONE ⇔ done),
     * so the row stays consistent.
     */
    private fun completeTaskDirectly(userId: String, taskId: String) {
        val now = System.currentTimeMillis()
        runBlocking {
            NudgyDatabase.getInstance(context).taskDao()
                .setTaskCompletionForUser(userId, taskId, true, now, now)
        }
    }

    /** Seeds a completed task (no reminder); optionally with a repeat interval. */
    private fun seedCompletedTask(userId: String, title: String, repeatMinutes: Int? = null): String {
        val taskId = seedTask(userId, title, repeatMinutes)
        completeTaskDirectly(userId, taskId)
        return taskId
    }

    /** Polls until a notification with [title] appears, or false after 2s. */
    private fun awaitNotification(title: String): Boolean {
        val deadline = System.currentTimeMillis() + 2_000L
        while (System.currentTimeMillis() < deadline) {
            if (postedTitles().contains(title)) return true
            Thread.sleep(50)
        }
        return false
    }

    private fun postedTitles(): List<String> =
        shadowOf(notificationManager).allNotifications.mapNotNull {
            it.extras.getString(Notification.EXTRA_TITLE)
        }

    /** The repeat alarms scheduled for [taskId] (their trigger times). */
    private fun repeatAlarmTriggers(taskId: String): List<Long> =
        shadowOf(alarmManager).scheduledAlarms.mapNotNull { alarm ->
            val saved = alarm.operation?.let { shadowOf(it).savedIntent }
            val id = saved?.getStringExtra(ReminderManager.EXTRA_TASK_ID)
            if (saved?.action == ReminderManager.ACTION_TRIGGER_REMINDER && id == taskId) {
                alarm.triggerAtMs
            } else {
                null
            }
        }

    /** Polls until a repeat alarm for [taskId] appears near [expectedTrigger], or false after 2s. */
    private fun awaitRepeatAlarm(taskId: String, expectedTrigger: Long): Boolean {
        val deadline = System.currentTimeMillis() + 2_000L
        while (System.currentTimeMillis() < deadline) {
            if (repeatAlarmTriggers(taskId).any { kotlin.math.abs(it - expectedTrigger) < 60_000L }) {
                return true
            }
            Thread.sleep(50)
        }
        return false
    }

    /** Polls until no repeat alarm for [taskId] remains, or false after 2s. */
    private fun awaitNoRepeatAlarm(taskId: String): Boolean {
        val deadline = System.currentTimeMillis() + 2_000L
        while (System.currentTimeMillis() < deadline) {
            if (repeatAlarmTriggers(taskId).isEmpty()) return true
            Thread.sleep(50)
        }
        return false
    }

    @Test
    fun `task reminders ON posts the reminder`() {
        val userId = "gate-reminders-on"
        useUser(userId)
        setPrefs(taskReminders = true, repeatUntilDone = true)
        val taskId = seedTask(userId, "Gate ON task")
        ReminderReceiver().onReceive(context, triggerIntent(taskId, "Gate ON task"))

        assertTrue(awaitNotification("Gate ON task"))
    }

    @Test
    fun `task reminders OFF posts nothing`() {
        val userId = "gate-reminders-off"
        useUser(userId)
        setPrefs(taskReminders = false, repeatUntilDone = true)
        val taskId = seedTask(userId, "Gate OFF task")
        ReminderReceiver().onReceive(context, triggerIntent(taskId, "Gate OFF task"))

        // The coroutine needs a moment to run before "nothing posted"
        // means anything — wait out the same 2s window the ON test polls.
        Thread.sleep(2_000L)
        assertFalse(postedTitles().contains("Gate OFF task"))
    }

    @Test
    fun `repeat ON schedules the next fire after a trigger`() {
        val userId = "gate-repeat-on"
        useUser(userId)
        setPrefs(taskReminders = true, repeatUntilDone = true)
        val taskId = seedTask(userId, "Gate repeat ON task", repeatMinutes = 30)
        val firedAt = System.currentTimeMillis()
        ReminderReceiver().onReceive(context, triggerIntent(taskId, "Gate repeat ON task"))

        assertTrue(awaitNotification("Gate repeat ON task"))
        assertTrue(awaitRepeatAlarm(taskId, firedAt + 30 * 60 * 1000L))
    }

    @Test
    fun `repeat OFF schedules no next fire but still posts the reminder`() {
        val userId = "gate-repeat-off"
        useUser(userId)
        setPrefs(taskReminders = true, repeatUntilDone = false)
        val taskId = seedTask(userId, "Gate repeat OFF task", repeatMinutes = 30)
        ReminderReceiver().onReceive(context, triggerIntent(taskId, "Gate repeat OFF task"))

        // The reminder itself still fires — only the chain stops.
        assertTrue(awaitNotification("Gate repeat OFF task"))
        Thread.sleep(1_500L)
        assertEquals(emptyList<Long>(), repeatAlarmTriggers(taskId))
    }

    @Test
    fun `task reminders OFF also stops the repeat chain`() {
        val userId = "gate-reminders-off-repeat"
        useUser(userId)
        setPrefs(taskReminders = false, repeatUntilDone = true)
        val taskId = seedTask(userId, "Gate OFF repeat task", repeatMinutes = 30)
        ReminderReceiver().onReceive(context, triggerIntent(taskId, "Gate OFF repeat task"))

        Thread.sleep(2_000L)
        assertFalse(postedTitles().contains("Gate OFF repeat task"))
        assertEquals(emptyList<Long>(), repeatAlarmTriggers(taskId))
    }

    // ------------------------------------------------------------ R2: completed tasks

    @Test
    fun `completed task posts no reminder`() {
        val userId = "gate-completed-no-notify"
        useUser(userId)
        setPrefs(taskReminders = true, repeatUntilDone = true)
        val taskId = seedCompletedTask(userId, "Gate completed task")
        ReminderReceiver().onReceive(context, triggerIntent(taskId, "Gate completed task"))

        // Same 2s window the OFF test waits out: "nothing posted" only
        // means something once the receiver's IO coroutine has run.
        Thread.sleep(2_000L)
        assertFalse(postedTitles().contains("Gate completed task"))
    }

    @Test
    fun `completed task schedules no repeat alarm`() {
        val userId = "gate-completed-no-repeat"
        useUser(userId)
        setPrefs(taskReminders = true, repeatUntilDone = true)
        val taskId = seedCompletedTask(userId, "Gate completed repeat task", repeatMinutes = 30)
        ReminderReceiver().onReceive(context, triggerIntent(taskId, "Gate completed repeat task"))

        Thread.sleep(1_500L)
        assertFalse(postedTitles().contains("Gate completed repeat task"))
        assertEquals(emptyList<Long>(), repeatAlarmTriggers(taskId))
    }

    @Test
    fun `stale alarm for a completed task is cancelled on trigger`() {
        val userId = "gate-completed-stale-cancel"
        useUser(userId)
        setPrefs(taskReminders = true, repeatUntilDone = true)
        val taskId = seedCompletedTask(userId, "Gate stale task")
        // The stale alarm itself: a future trigger that survived the
        // completion (restore / race / crash between write and cancel).
        val scheduled = ReminderManager(context).scheduleReminder(
            taskId, "Gate stale task", System.currentTimeMillis() + 60 * 60 * 1000L
        )
        assertTrue(scheduled)
        assertFalse(repeatAlarmTriggers(taskId).isEmpty())

        ReminderReceiver().onReceive(context, triggerIntent(taskId, "Gate stale task"))

        // The guard's defensive cancel runs on the receiver's IO
        // coroutine — poll until the alarm is gone.
        assertTrue(awaitNoRepeatAlarm(taskId))
        assertFalse(postedTitles().contains("Gate stale task"))
    }

    @Test
    fun `stale mark done on a completed recurring task spawns no duplicate`() {
        val userId = "gate-completed-stale-mark-done"
        useUser(userId)
        setPrefs(taskReminders = true, repeatUntilDone = true)
        // A daily task completed in the app: exactly one next
        // occurrence is spawned by that completion.
        val created = runBlocking {
            repository.createTask(
                userId = userId,
                title = "Gate recurring task",
                dueEpochMillis = System.currentTimeMillis() + 2 * 24 * 60 * 60 * 1000L,
                reminderSet = false,
                recurrenceRule = "DAILY"
            )
        }
        runBlocking { repository.toggleTaskCompletion(created) }
        assertEquals(2, runBlocking { repository.getAllTasksOnce(userId) }.size)
        val completedAt = runBlocking { repository.getTaskById(created.id) }
            ?.completedAtEpochMillis

        // The stale state: an alarm (and its notification) survived
        // the completion, and the user taps "Mark done" on it.
        val scheduled = ReminderManager(context).scheduleReminder(
            created.id, "Gate recurring task",
            System.currentTimeMillis() + 60 * 60 * 1000L
        )
        assertTrue(scheduled)
        val markDone = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderManager.ACTION_MARK_DONE
            putExtra(ReminderManager.EXTRA_TASK_ID, created.id)
            putExtra(ReminderManager.EXTRA_TASK_TITLE, "Gate recurring task")
        }
        ReminderReceiver().onReceive(context, markDone)

        // The already-completed guard cancels the stale alarm on the
        // receiver's IO coroutine — poll until it is gone, then give
        // a (wrong) duplicate spawn a moment to land before counting.
        assertTrue(awaitNoRepeatAlarm(created.id))
        Thread.sleep(500L)
        assertEquals(2, runBlocking { repository.getAllTasksOnce(userId) }.size)
        assertEquals(
            completedAt,
            runBlocking { repository.getTaskById(created.id) }?.completedAtEpochMillis
        )
    }
}
