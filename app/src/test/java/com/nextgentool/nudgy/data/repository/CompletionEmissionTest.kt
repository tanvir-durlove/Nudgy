package com.nextgentool.nudgy.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.ads.CompletionEvent
import com.nextgentool.nudgy.ads.CompletionListener
import com.nextgentool.nudgy.ads.CompletionSource
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.TaskStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Ads placement — repository completion emission. Exactly one event
 * per real not-done → done transition, from both repositories:
 * personal and group tasks count (D2 amended, both group paths —
 * list toggle through TaskRepository and GroupRepository's
 * per-member toggle); subtasks, shared-list items, un-complete,
 * already-done re-taps and restore emit nothing. Source passthrough
 * for chat/background/detail.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CompletionEmissionTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var fake: FakeGroupRemoteGateway
    private lateinit var taskRepo: TaskRepository
    private lateinit var groupRepo: GroupRepository
    private val events = mutableListOf<CompletionEvent>()

    private val listener = object : CompletionListener {
        override fun onTaskCompleted(event: CompletionEvent) {
            events += event
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fake = FakeGroupRemoteGateway()
        taskRepo = TaskRepository(context, db, completionListener = listener)
        groupRepo = GroupRepository(context, db, fake, completionListener = listener)
    }

    @After
    fun tearDown() {
        groupRepo.stopGroupSync()
        db.close()
    }

    private val userId get() = taskRepo.currentUserId()

    private suspend fun createTodo(title: String): TaskEntity =
        taskRepo.createTask(userId = userId, title = title)

    private suspend fun fresh(id: String): TaskEntity =
        checkNotNull(db.taskDao().getTaskById(id))

    private suspend fun awaitCondition(check: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (!check()) {
            if (System.currentTimeMillis() > deadline) error("condition not met")
            delay(25)
        }
    }

    private suspend fun createTestGroup(): String {
        val result = groupRepo.createGroup("user-1", "Creator", "DIU 41")
        val entity = (result as GroupResult.Ok).value
        awaitCondition { fake.itemListenerCount(entity.groupId) == 1 }
        return entity.groupId
    }

    @Test
    fun `toggle completion emits exactly once and un-complete emits nothing`() = runTest {
        val task = createTodo("A")
        taskRepo.toggleTaskCompletion(task)
        assertEquals(1, events.size)
        assertEquals(CompletionSource.UI_LIST, events[0].source)
        assertEquals(null, events[0].groupId)

        // Un-complete: no event, no decrement signal of any kind.
        taskRepo.toggleTaskCompletion(fresh(task.id))
        assertEquals(1, events.size)

        // Re-complete is a fresh transition: emits again.
        taskRepo.toggleTaskCompletion(fresh(task.id))
        assertEquals(2, events.size)
    }

    @Test
    fun `already done re-tap with stale entity emits nothing`() = runTest {
        val task = createTodo("A")
        taskRepo.toggleTaskCompletion(task)
        assertEquals(1, events.size)
        // The receiver's forced copy shape: passed entity says
        // not-completed, fresh row is already done — no transition.
        taskRepo.toggleTaskCompletion(fresh(task.id).copy(isCompleted = false))
        assertEquals(1, events.size)
    }

    @Test
    fun `updateTask detail completion emits with detail source`() = runTest {
        val task = createTodo("A")
        taskRepo.updateTask(
            task.copy(status = TaskStatus.DONE),
            CompletionSource.UI_DETAIL
        )
        assertEquals(1, events.size)
        assertEquals(CompletionSource.UI_DETAIL, events[0].source)
        // Editing the already-done task emits nothing.
        taskRepo.updateTask(fresh(task.id).copy(title = "A2"), CompletionSource.UI_DETAIL)
        assertEquals(1, events.size)
    }

    @Test
    fun `board drag into done emits and re-drop emits nothing`() = runTest {
        val a = createTodo("A")
        val b = createTodo("B")
        assertTrue(
            taskRepo.moveTaskToPosition(a, TaskStatus.DONE, 0, emptyList())
        )
        assertEquals(1, events.size)
        assertEquals(CompletionSource.UI_BOARD, events[0].source)
        // Re-drop inside Done: no transition, no event.
        taskRepo.moveTaskToPosition(fresh(a.id), TaskStatus.DONE, 0, emptyList())
        assertEquals(1, events.size)
        // Dragging B out of TODO into IN_PROGRESS is not a completion.
        taskRepo.moveTaskToPosition(b, TaskStatus.IN_PROGRESS, 0, emptyList())
        assertEquals(1, events.size)
    }

    @Test
    fun `group row toggled from a list counts like a personal task`() = runTest {
        db.taskDao().insertTask(
            TaskEntity(
                id = "g-1", userId = userId, title = "Group homework",
                groupId = "group-1"
            )
        )
        taskRepo.toggleTaskCompletion(fresh("g-1"))
        assertEquals(1, events.size)
        assertEquals("group-1", events[0].groupId)
    }

    @Test
    fun `subtask completion emits nothing`() = runTest {
        val parent = createTodo("Parent")
        val subtask = taskRepo.createSubtask(parent.id, "Child")
        checkNotNull(subtask)
        taskRepo.toggleTaskCompletion(subtask)
        assertEquals(0, events.size)
    }

    @Test
    fun `chat and background sources pass through for the trigger to skip`() = runTest {
        val a = createTodo("A")
        val b = createTodo("B")
        taskRepo.toggleTaskCompletion(a, CompletionSource.CHAT)
        taskRepo.toggleTaskCompletion(b, CompletionSource.BACKGROUND)
        assertEquals(
            listOf(CompletionSource.CHAT, CompletionSource.BACKGROUND),
            events.map { it.source }
        )
    }

    @Test
    fun `restore emits nothing`() = runTest {
        taskRepo.restoreTasks(
            listOf(
                TaskEntity(
                    id = "r-1", userId = userId, title = "Restored done",
                    status = TaskStatus.DONE, isCompleted = true
                )
            )
        )
        assertEquals(0, events.size)
    }

    @Test
    fun `group repository completion emits once per member transition`() = runTest {
        val groupId = createTestGroup()
        db.taskDao().insertTask(
            TaskEntity(id = "i-1", userId = "user-1", title = "Homework", groupId = groupId)
        )
        fake.seedItem(
            groupId, "i-1",
            mapOf(
                "kind" to "TASK", "title" to "Homework",
                "dueDateEpochMillis" to 2000L, "priority" to "MEDIUM",
                "category" to "WORK", "reminderSet" to false
            )
        )
        val on = groupRepo.setGroupTaskCompleted(groupId, "i-1", "user-1", true)
        assertTrue(on is GroupResult.Ok)
        assertEquals(1, events.size)
        assertEquals(groupId, events[0].groupId)
        assertEquals(CompletionSource.UI_LIST, events[0].source)

        // Completing twice: no second transition, no second event.
        groupRepo.setGroupTaskCompleted(groupId, "i-1", "user-1", true)
        assertEquals(1, events.size)

        // Un-complete: nothing. Re-complete: a fresh transition.
        groupRepo.setGroupTaskCompleted(groupId, "i-1", "user-1", false)
        assertEquals(1, events.size)
        groupRepo.setGroupTaskCompleted(
            groupId, "i-1", "user-1", true, CompletionSource.UI_DETAIL
        )
        assertEquals(2, events.size)
        assertEquals(CompletionSource.UI_DETAIL, events[1].source)
    }

    @Test
    fun `shared list item done emits nothing`() = runTest {
        val groupId = createTestGroup()
        val list = (groupRepo.createSharedList(
            groupId, "user-1", "Creator", "Monthly shopping"
        ) as GroupResult.Ok).value
        val item = (groupRepo.addSharedListItem(
            groupId, list.id, "user-1", "Creator", "Milk 2 L"
        ) as GroupResult.Ok).value
        assertTrue(
            groupRepo.setSharedListItemDone(groupId, list.id, "user-1", item.id, true)
                is GroupResult.Ok
        )
        assertEquals(0, events.size)
    }
}
