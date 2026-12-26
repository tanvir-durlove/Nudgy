package com.nextgentool.nudgy.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.GroupEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskCategory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Groups offline local-first: content writes land in Room first and
 * queue in the pending-write outbox until the server acks. The fake's
 * [FakeGroupRemoteGateway.writeGate] models Firestore offline (the
 * mutation queues, the ack never arrives); completing it models
 * reconnect. [FakeGroupRemoteGateway.failWritesWith] models a server
 * rejection / still-unreachable retry.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GroupOfflineLocalFirstTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var fake: FakeGroupRemoteGateway
    private lateinit var repo: GroupRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // The outbox is SharedPreferences-backed; start each test empty.
        context.getSharedPreferences("nudgy_group_pending_writes", Context.MODE_PRIVATE)
            .edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fake = FakeGroupRemoteGateway()
        repo = GroupRepository(context, db, fake, syncWaitMs = 150L)
    }

    @After
    fun tearDown() {
        fake.writeGate?.complete(Unit)
        repo.stopGroupSync()
        db.close()
    }

    private suspend fun awaitCondition(timeoutMs: Long = 5_000L, check: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!check()) {
            if (System.currentTimeMillis() > deadline) {
                error("condition not met within ${timeoutMs}ms")
            }
            delay(25)
        }
    }

    private suspend fun createTestGroup(): GroupEntity {
        val result = repo.createGroup("user-1", "Creator", "DIU 41")
        val entity = (result as GroupResult.Ok).value
        awaitCondition { fake.itemListenerCount(entity.groupId) == 1 }
        return entity
    }

    private fun goOffline() {
        fake.writeGate = CompletableDeferred()
    }

    private fun reconnect() {
        fake.writeGate?.complete(Unit)
        fake.writeGate = null
    }

    @Test
    fun `offline create task is visible locally at once and syncs on reconnect`() = runTest {
        val group = createTestGroup()
        goOffline()

        val created = repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        )
        val task = (created as GroupResult.Ok).value
        // The creator sees it in their own list immediately...
        assertNotNull(db.taskDao().getTaskById(task.id))
        // ...the server has not seen it yet...
        assertNull(fake.items[group.groupId]?.get(task.id))
        // ...and the pending state says so honestly.
        assertTrue(
            repo.observePendingWrites().first().any {
                it.op == GroupPendingOp.WRITE_ITEM && it.itemId == task.id
            }
        )
        // A poll reconcile against the (still empty) remote must not
        // wipe the not-yet-acked local row.
        repo.reconcileGroupItems("user-1", group.groupId, emptySet())
        assertNotNull(db.taskDao().getTaskById(task.id))

        reconnect()
        awaitCondition { repo.observePendingWrites().first().isEmpty() }
        assertEquals("Homework", fake.items[group.groupId]?.get(task.id)?.get("title"))
        assertEquals(1, fake.items[group.groupId]?.size)
    }

    @Test
    fun `offline create then delete before reconnect never resurrects`() = runTest {
        val group = createTestGroup()
        goOffline()
        val task = (repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        ) as GroupResult.Ok).value

        val deleted = repo.deleteGroupItem(group.groupId, "user-1", task.id, isTask = true)
        assertTrue(deleted is GroupResult.Ok)
        assertNull(db.taskDao().getTaskById(task.id))
        // The queued create was superseded by the delete.
        val pendingOps = repo.observePendingWrites().first()
            .filter { it.itemId == task.id }.map { it.op }
        assertEquals(listOf(GroupPendingOp.DELETE_ITEM), pendingOps)

        reconnect()
        awaitCondition { repo.observePendingWrites().first().isEmpty() }
        assertNull(fake.items[group.groupId]?.get(task.id))
    }

    @Test
    fun `failed sync keeps the local row pending and manual retry lands it once`() = runTest {
        val group = createTestGroup()
        fake.failWritesWith = RuntimeException("network down")

        val task = (repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        ) as GroupResult.Ok).value
        assertNotNull(db.taskDao().getTaskById(task.id))
        val pending = repo.observePendingWrites().first()
            .first { it.op == GroupPendingOp.WRITE_ITEM && it.itemId == task.id }
        assertTrue(pending.attempts >= 1)
        assertEquals("network down", pending.lastError)
        assertNull(fake.items[group.groupId]?.get(task.id))

        fake.failWritesWith = null
        repo.retryPendingGroupWrites()
        awaitCondition { repo.observePendingWrites().first().isEmpty() }
        // Same client id on every attempt: exactly one remote doc.
        assertEquals(1, fake.items[group.groupId]?.size)
        assertEquals("Homework", fake.items[group.groupId]?.get(task.id)?.get("title"))
        // A second retry with an empty outbox changes nothing.
        repo.retryPendingGroupWrites()
        assertEquals(1, fake.items[group.groupId]?.size)
    }

    @Test
    fun `offline completion flips locally and counts once after reconnect`() = runTest {
        val group = createTestGroup()
        val task = (repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        ) as GroupResult.Ok).value

        goOffline()
        val result = repo.setGroupTaskCompleted(group.groupId, task.id, "user-1", true)
        assertTrue(result is GroupResult.Ok)
        assertEquals(1, (result as GroupResult.Ok).value.completedCount)
        assertTrue(db.taskDao().getTaskById(task.id)?.isCompleted == true)
        assertTrue(
            repo.observePendingWrites().first().any {
                it.op == GroupPendingOp.COMPLETION && it.itemId == task.id
            }
        )

        reconnect()
        awaitCondition { repo.observePendingWrites().first().isEmpty() }
        assertEquals(
            listOf("user-1"),
            fake.items[group.groupId]?.get(task.id)?.get("completedBy")
        )
        assertEquals(1, fake.items[group.groupId]?.get(task.id)?.get("completedCount"))

        // Completing again is a no-op for the shared count.
        val again = repo.setGroupTaskCompleted(group.groupId, task.id, "user-1", true)
        assertEquals(1, (again as GroupResult.Ok).value.completedCount)
    }

    @Test
    fun `offline edit wins over a stale polled doc and coalesces`() = runTest {
        val group = createTestGroup()
        val task = (repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        ) as GroupResult.Ok).value

        goOffline()
        assertTrue(
            repo.updateGroupTask(group.groupId, "user-1", task.copy(title = "Draft")) is GroupResult.Ok
        )
        assertTrue(
            repo.updateGroupTask(group.groupId, "user-1", task.copy(title = "Final")) is GroupResult.Ok
        )
        assertEquals("Final", db.taskDao().getTaskById(task.id)?.title)
        // Two offline edits coalesce into one queued write.
        val edits = repo.observePendingWrites().first().filter {
            it.op == GroupPendingOp.WRITE_ITEM && it.itemId == task.id && it.merge
        }
        assertEquals(1, edits.size)
        assertEquals("Final", edits.single().fields["title"])

        // A stale snapshot arriving mid-pending must not revert it.
        repo.applyPolledDocs(
            "user-1", group.groupId,
            listOf(
                GroupItemDoc(
                    id = task.id, kind = "TASK", title = "Homework",
                    dueDateEpochMillis = 5000L
                )
            )
        )
        assertEquals("Final", db.taskDao().getTaskById(task.id)?.title)

        reconnect()
        awaitCondition { repo.observePendingWrites().first().isEmpty() }
        assertEquals("Final", fake.items[group.groupId]?.get(task.id)?.get("title"))
    }

    @Test
    fun `offline notice and shared list stay visible and sync once`() = runTest {
        val group = createTestGroup()
        goOffline()

        val notice = (repo.createGroupNotice(
            group.groupId, "user-1", "Creator", "Class at 10"
        ) as GroupResult.Ok).value
        assertEquals(
            listOf("Class at 10"),
            repo.observeNotices(group.groupId).first().map { it.text }
        )
        // A snapshot without the pending notice must not hide it.
        fake.emitNotices(group.groupId, emptyList())
        assertEquals(
            listOf("Class at 10"),
            repo.observeNotices(group.groupId).first().map { it.text }
        )

        val list = (repo.createSharedList(
            group.groupId, "user-1", "Creator", "Shopping"
        ) as GroupResult.Ok).value
        val item = (repo.addSharedListItem(
            group.groupId, list.id, "user-1", "Creator", "Milk"
        ) as GroupResult.Ok).value
        assertNotNull(db.sharedListDao().getListById(list.id))
        assertNotNull(db.sharedListItemDao().getItemById(item.id))
        // Reconcile against the empty remote keeps both.
        repo.reconcileSharedLists(group.groupId, emptySet())
        repo.reconcileSharedListItems(list.id, emptySet())
        assertNotNull(db.sharedListDao().getListById(list.id))
        assertNotNull(db.sharedListItemDao().getItemById(item.id))

        reconnect()
        awaitCondition { repo.observePendingWrites().first().isEmpty() }
        assertEquals(1, fake.notices[group.groupId]?.size)
        assertEquals("Class at 10", fake.notices[group.groupId]?.get(notice.id)?.get("text"))
        assertEquals("Shopping", fake.sharedLists[group.groupId]?.get(list.id)?.get("name"))
        assertEquals(
            "Milk",
            fake.sharedItems[group.groupId]?.get(list.id)?.get(item.id)?.get("text")
        )
    }

    @Test
    fun `offline delete shared list item syncs on reconnect`() = runTest {
        val group = createTestGroup()
        val list = (repo.createSharedList(
            group.groupId, "user-1", "Creator", "Shopping"
        ) as GroupResult.Ok).value
        val item = (repo.addSharedListItem(
            group.groupId, list.id, "user-1", "Creator", "Milk"
        ) as GroupResult.Ok).value

        goOffline()
        assertTrue(
            repo.deleteSharedListItem(group.groupId, list.id, "user-1", item.id) is GroupResult.Ok
        )
        assertNull(db.sharedListItemDao().getItemById(item.id))
        assertTrue(
            repo.observePendingWrites().first().any {
                it.op == GroupPendingOp.DELETE_LIST_ITEM && it.itemId == item.id
            }
        )

        reconnect()
        awaitCondition { repo.observePendingWrites().first().isEmpty() }
        assertTrue(fake.sharedItems[group.groupId]?.get(list.id).isNullOrEmpty())
    }

    @Test
    fun `pending writes survive a new repository instance`() = runTest {
        val group = createTestGroup()
        fake.failWritesWith = RuntimeException("network down")
        val task = (repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        ) as GroupResult.Ok).value
        repo.stopGroupSync()

        // A fresh instance (process restart) reads the same outbox.
        fake.failWritesWith = null
        val repo2 = GroupRepository(context, db, fake, syncWaitMs = 150L)
        assertTrue(
            repo2.observePendingWrites().first().any {
                it.op == GroupPendingOp.WRITE_ITEM && it.itemId == task.id
            }
        )
        repo2.retryPendingGroupWrites()
        awaitCondition { repo2.observePendingWrites().first().isEmpty() }
        assertEquals("Homework", fake.items[group.groupId]?.get(task.id)?.get("title"))
        repo2.stopGroupSync()
    }

    @Test
    fun `second instance sees pending writes queued by the first`() = runTest {
        // GroupPollWorker constructs its own repository; its guards
        // must see what the injected instance queued (shared outbox
        // owner), or a poll reconcile deletes the offline row.
        val group = createTestGroup()
        goOffline()
        val list = (repo.createSharedList(
            group.groupId, "user-1", "Creator", "Shopping"
        ) as GroupResult.Ok).value

        val workerRepo = GroupRepository(context, db, fake, syncWaitMs = 150L)
        assertTrue(
            workerRepo.observePendingWrites().first().any {
                it.op == GroupPendingOp.WRITE_LIST && it.listId == list.id
            }
        )
        // The worker's reconcile against the empty remote keeps it.
        workerRepo.reconcileSharedLists(group.groupId, emptySet())
        assertNotNull(db.sharedListDao().getListById(list.id))

        reconnect()
        awaitCondition { repo.observePendingWrites().first().isEmpty() }
        workerRepo.stopGroupSync()
    }

    @Test
    fun `completion waits behind its failed creation`() = runTest {
        val group = createTestGroup()
        fake.failWritesWith = RuntimeException("network down")
        val task = (repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        ) as GroupResult.Ok).value

        // Completing while the creation is still failing: the
        // completion must stay queued behind it, never drained
        // against the missing remote doc (which would ack it away
        // as "deleted remotely").
        assertTrue(
            repo.setGroupTaskCompleted(group.groupId, task.id, "user-1", true)
                is GroupResult.Ok
        )
        val completion = repo.observePendingWrites().first()
            .first { it.op == GroupPendingOp.COMPLETION && it.itemId == task.id }
        assertEquals(0, completion.attempts)
        assertNull(fake.items[group.groupId]?.get(task.id))

        fake.failWritesWith = null
        repo.retryPendingGroupWrites()
        awaitCondition { repo.observePendingWrites().first().isEmpty() }
        assertEquals(
            listOf("user-1"),
            fake.items[group.groupId]?.get(task.id)?.get("completedBy")
        )
        assertEquals(1, fake.items[group.groupId]?.get(task.id)?.get("completedCount"))
    }

    @Test
    fun `sign-out during inline sync does not resurrect activity`() = runTest {
        val group = createTestGroup()
        // Long wait budget: the inline drain is still blocked on the
        // offline gate when sign-out clears the outbox.
        val slowRepo = GroupRepository(context, db, fake, syncWaitMs = 5_000L)
        goOffline()
        val creating = async {
            slowRepo.createGroupTask(
                group.groupId, "user-1", "Homework", null,
                5000L, Priority.MEDIUM, TaskCategory.WORK, false
            )
        }
        awaitCondition {
            slowRepo.observePendingWrites().first().any {
                it.op == GroupPendingOp.WRITE_ITEM
            }
        }
        slowRepo.clearAllLocalGroupsForSignOut()
        reconnect()
        creating.await()

        // The resumed call must not enqueue the previous account's
        // activity (or anything else) after the clear.
        assertTrue(slowRepo.observePendingWrites().first().isEmpty())
        assertTrue(fake.activity[group.groupId].isNullOrEmpty())
        slowRepo.stopGroupSync()
    }
}
