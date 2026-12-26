package com.nextgentool.nudgy.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowNetwork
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
        // Companion session state (active owner, in-flight counts)
        // is process-wide; reset it so tests cannot leak an owner
        // into each other.
        GroupPendingWriteStore.resetSessionForTest()
        GroupPendingWriteStore(context).clear()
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
        // Assert while writes still fail: reconnecting first lets
        // the background drain ack the entry before the assert
        // reads the flow (race, not a lost write).
        val repo2 = GroupRepository(context, db, fake, syncWaitMs = 150L)
        assertTrue(
            repo2.observePendingWrites().first().any {
                it.op == GroupPendingOp.WRITE_ITEM && it.itemId == task.id
            }
        )
        fake.failWritesWith = null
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
        // Let the inline drain reach the offline gate.
        Thread.sleep(300)
        slowRepo.clearAllLocalGroupsForSignOut()
        reconnect()
        creating.await()

        // The resumed call must not enqueue the previous account's
        // activity (or anything else) after the clear.
        val leftover = slowRepo.observePendingWrites().first()
        assertEquals(
            "",
            leftover.joinToString(",") { "${it.op}:${it.itemId}:${it.attempts}" }
        )
        // group_created history from setup may exist; the task's
        // activity must not have been recorded after the clear.
        assertTrue(
            fake.activity[group.groupId].orEmpty().values
                .none { it["type"] == GroupActivityType.TASK_CREATED }
        )
        slowRepo.stopGroupSync()
    }

    @Test
    fun `merge edit waits behind its failed creation and survives it`() = runTest {
        // CodeRabbit Major (PR #294): the drain guard held back
        // completions behind a failed creation but let merge edits
        // through — the edit set-merged a partial doc into
        // existence and acked away, then the creation's full set
        // overwrote it. The edit must wait, then land after.
        val group = createTestGroup()
        fake.failWritesWith = RuntimeException("network down")
        val task = (repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        ) as GroupResult.Ok).value

        assertTrue(
            repo.updateGroupTask(group.groupId, "user-1", task.copy(title = "Final"))
                is GroupResult.Ok
        )
        val edit = repo.observePendingWrites().first()
            .first { it.op == GroupPendingOp.WRITE_ITEM && it.merge && it.itemId == task.id }
        assertEquals(0, edit.attempts)
        assertNull(fake.items[group.groupId]?.get(task.id))

        fake.failWritesWith = null
        repo.retryPendingGroupWrites()
        awaitCondition { repo.observePendingWrites().first().isEmpty() }
        assertEquals(1, fake.items[group.groupId]?.size)
        assertEquals("Final", fake.items[group.groupId]?.get(task.id)?.get("title"))
    }

    @Test
    fun `outbox commit failure returns Err and applies nothing locally`() = runTest {
        // CodeRabbit Major (PR #294): a failed outbox commit threw
        // past the caller — the ViewModels only read GroupResult,
        // so the UI error handling never saw it.
        val group = createTestGroup()
        val failingRepo = GroupRepository(
            context, db, fake, syncWaitMs = 150L,
            pendingWriteStore = GroupPendingWriteStore.forTest(FailingCommitPrefs())
        )
        val result = failingRepo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        )
        assertEquals(
            GroupResult.Err(GroupError.POST_TASK_FAILED), result
        )
        assertTrue(db.taskDao().getAllTasksOnce("user-1").isEmpty())
        assertTrue(failingRepo.observePendingWrites().first().isEmpty())
        failingRepo.stopGroupSync()
    }

    @Test
    fun `activity failure neither fails nor duplicates group creation`() = runTest {
        // CodeRabbit Major (PR #294): recordActivity is documented
        // best-effort but threw on outbox commit failure — inside
        // createGroup's retry loop that re-ran the whole creation
        // and duplicated the group.
        val failingRepo = GroupRepository(
            context, db, fake, syncWaitMs = 150L,
            pendingWriteStore = GroupPendingWriteStore.forTest(FailingCommitPrefs())
        )
        val result = failingRepo.createGroup("user-1", "Creator", "DIU 41")
        assertTrue(result is GroupResult.Ok)
        assertEquals(1, fake.createGroupDocsCalls)
        assertEquals(1, fake.groups.size)
        failingRepo.stopGroupSync()
    }

    @Test
    fun `completion snapshot decision never acks from cache`() {
        // CodeRabbit Major (PR #294): a stale cached snapshot
        // showing the desired state acked the queued completion
        // away without it reaching the server.
        fun decide(
            exists: Boolean = true,
            matches: Boolean = true,
            cache: Boolean = false,
            pending: Boolean = false
        ) = completionSnapshotDecision(exists, matches, cache, pending)

        assertEquals(CompletionSnapshotDecision.ACK_DESIRED, decide())
        assertEquals(
            CompletionSnapshotDecision.WAIT_FOR_SERVER, decide(cache = true)
        )
        assertEquals(
            CompletionSnapshotDecision.WAIT_FOR_SERVER, decide(pending = true)
        )
        assertEquals(
            CompletionSnapshotDecision.WAIT_FOR_SERVER,
            decide(exists = false, matches = false, cache = true)
        )
        assertEquals(
            CompletionSnapshotDecision.GONE,
            decide(exists = false, matches = false)
        )
        assertEquals(
            CompletionSnapshotDecision.WRITE, decide(matches = false)
        )
        assertEquals(
            CompletionSnapshotDecision.WRITE,
            decide(matches = false, cache = true)
        )
    }


    @Test
    fun `failed sign-out clear isolates retained entries from the next account`() {
        // CodeRabbit Major (PR #295): the clear commit failed, the
        // old entries were restored to the live map, sign-out
        // finished anyway, and the next account's drain could send
        // the previous account's edit under its own session.
        val prefs = FailingCommitPrefs()
        prefs.failCommits = false
        val store = GroupPendingWriteStore.forTest(prefs)
        store.setActiveOwner("user-1")
        store.put(storeEntry().copy(ownerUid = "user-1"))
        assertEquals(listOf("k1"), store.flow.value.map { it.key })

        prefs.failCommits = true
        // The clear fails: the entry is retained on disk...
        assertTrue(store.clear().isEmpty())
        assertTrue(prefs.getString("entries", null)!!.contains("Homework"))
        // ...but isolated: signed out, nobody sees it...
        assertTrue(store.flow.value.isEmpty())
        assertTrue(store.all().isEmpty())
        // ...and the next account cannot see or drain it even
        // while storage still fails (its purge cannot land yet).
        store.setActiveOwner("user-2")
        assertTrue(store.flow.value.isEmpty())
        assertTrue(store.all().isEmpty())
        assertTrue(prefs.getString("entries", null)!!.contains("Homework"))

        // Storage recovers: establishing the next session purges
        // the residue for good.
        prefs.failCommits = false
        store.setActiveOwner("user-2")
        assertTrue(store.all().isEmpty())
        assertFalse(
            prefs.getString("entries", null)?.contains("Homework") == true
        )
        store.clear()
    }

    @Test
    fun `rejected write whose removal fails never replays after restart`() = runTest {
        // CodeRabbit Minor (PR #295): outbox commit succeeded,
        // local apply failed, compensating removal failed — the
        // caller got Err but the entry stayed eligible and a
        // restart (losing the in-memory not-ready marker) replayed
        // it to the server.
        val group = createTestGroup()
        val prefs = FailingCommitPrefs()
        prefs.failCommits = false
        val failingRepo = GroupRepository(
            context, db, fake, syncWaitMs = 150L,
            pendingWriteStore = GroupPendingWriteStore.forTest(prefs)
        )
        val result = failingRepo.createGroupTask(
            group.groupId, "user-1", "Rejected", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false,
            onLocalCreated = {
                // Local apply fails AFTER the row insert, and the
                // compensating outbox removal will fail too.
                prefs.failCommits = true
                throw RuntimeException("local apply boom")
            }
        )
        assertEquals(GroupResult.Err(GroupError.POST_TASK_FAILED), result)
        // Retained on disk as ready=false, but dead: not visible,
        // not drainable.
        assertTrue(prefs.getString("entries", null)!!.contains("Rejected"))
        assertTrue(prefs.getString("entries", null)!!.contains("\"ready\":false"))
        assertTrue(failingRepo.observePendingWrites().first().isEmpty())

        // Simulated restart: a fresh store over the same prefs
        // still cannot see/drain it while storage fails...
        val restarted = GroupPendingWriteStore.forTest(prefs)
        assertTrue(restarted.flow.value.isEmpty())
        assertTrue(restarted.all().isEmpty())
        // ...and once storage recovers it is purged, never sent.
        prefs.failCommits = false
        GroupPendingWriteStore.forTest(prefs)
        assertFalse(
            prefs.getString("entries", null)?.contains("Rejected") == true
        )
        failingRepo.retryPendingGroupWrites()
        assertTrue(
            fake.items[group.groupId].orEmpty().values
                .none { it["title"] == "Rejected" }
        )
        failingRepo.stopGroupSync()
    }

    @Test
    fun `child deletes drain behind a failed list creation`() = runTest {
        // CodeRabbit Minor (PR #295): DELETE_LIST_ITEM and
        // DELETE_COMMENT were blocked behind a failed WRITE_LIST
        // creation, contrary to the delete exemption — the child
        // vanished locally but stayed visible to other members.
        val group = createTestGroup()
        fake.failListCreateWith = RuntimeException("list create cannot clear")
        val list = (repo.createSharedList(
            group.groupId, "user-1", "Creator", "Shopping"
        ) as GroupResult.Ok).value
        val item1 = (repo.addSharedListItem(
            group.groupId, list.id, "user-1", "Creator", "Milk"
        ) as GroupResult.Ok).value
        val item2 = (repo.addSharedListItem(
            group.groupId, list.id, "user-1", "Creator", "Eggs"
        ) as GroupResult.Ok).value
        val comment = (repo.addSharedListComment(
            group.groupId, list.id, item1.id, "user-1", "Creator", "oat"
        ) as GroupResult.Ok).value

        assertTrue(
            repo.deleteSharedListComment(
                group.groupId, list.id, item1.id, "user-1", comment.id
            ) is GroupResult.Ok
        )
        assertTrue(
            repo.deleteSharedListItem(group.groupId, list.id, "user-1", item2.id)
                is GroupResult.Ok
        )
        // One more pass with the list creation still failing: the
        // deletes must drain (ack away), while the surviving item
        // creation still waits behind its parent.
        repo.retryPendingGroupWrites()
        val pending = repo.observePendingWrites().first()
        assertTrue(pending.none { it.op == GroupPendingOp.DELETE_LIST_ITEM })
        assertTrue(pending.none { it.op == GroupPendingOp.DELETE_COMMENT })
        val waitingItem = pending.first {
            it.op == GroupPendingOp.WRITE_LIST_ITEM && it.itemId == item1.id
        }
        assertEquals(0, waitingItem.attempts)
        assertTrue(pending.any { it.op == GroupPendingOp.WRITE_LIST })

        fake.failListCreateWith = null
        repo.retryPendingGroupWrites()
        awaitCondition { repo.observePendingWrites().first().isEmpty() }
        assertEquals("Shopping", fake.sharedLists[group.groupId]?.get(list.id)?.get("name"))
        assertEquals(
            "Milk",
            fake.sharedItems[group.groupId]?.get(list.id)?.get(item1.id)?.get("text")
        )
        assertNull(fake.sharedItems[group.groupId]?.get(list.id)?.get(item2.id))
    }

    @Test
    fun `reconnect restarts a cache-gated completion drain`() = runTest {
        // CodeRabbit Minor (PR #295): a completion held at
        // WAIT_FOR_SERVER ends its drain attempt with no queued
        // mutation, and reconnecting alone never restarted the
        // drain (the NetworkCallback only updated the status pill).
        val group = createTestGroup()
        val task = (repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        ) as GroupResult.Ok).value

        fake.failWritesWith =
            IllegalStateException("completion state not yet confirmed by server")
        assertTrue(
            repo.setGroupTaskCompleted(group.groupId, task.id, "user-1", true)
                is GroupResult.Ok
        )
        assertTrue(
            repo.observePendingWrites().first().any {
                it.op == GroupPendingOp.COMPLETION && it.itemId == task.id
            }
        )

        // Connectivity returns: the registered callback drains
        // without any sync start, listener change or manual retry.
        fake.failWritesWith = null
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callbacks = Shadows.shadowOf(manager).networkCallbacks
        assertTrue(callbacks.isNotEmpty())
        callbacks.forEach { it.onAvailable(ShadowNetwork.newInstance(1)) }

        awaitCondition { repo.observePendingWrites().first().isEmpty() }
        assertEquals(
            listOf("user-1"),
            fake.items[group.groupId]?.get(task.id)?.get("completedBy")
        )
        assertEquals(1, fake.items[group.groupId]?.get(task.id)?.get("completedCount"))
    }

    @Test
    fun `alarm scheduling failure keeps the outbox entry and the write lands`() = runTest {
        // CodeRabbit Minor (PR #295): the Room row committed, then
        // alarm scheduling threw IllegalStateException (only
        // SecurityException was caught) into the enqueue cleanup,
        // which removed the outbox entry — the row never reached
        // the server and poll reconciliation deleted it.
        val alarmRepo = GroupRepository(
            context, db, fake, syncWaitMs = 150L,
            groupTaskAlarmScheduler = {
                throw IllegalStateException("alarm limit reached")
            }
        )
        val group = (alarmRepo.createGroup("user-1", "Creator", "DIU 41")
            as GroupResult.Ok).value
        val created = alarmRepo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            System.currentTimeMillis() + 3_600_000L,
            Priority.MEDIUM, TaskCategory.WORK, true
        )
        val task = (created as GroupResult.Ok).value
        assertNotNull(db.taskDao().getTaskById(task.id))
        awaitCondition { alarmRepo.observePendingWrites().first().isEmpty() }
        assertEquals("Homework", fake.items[group.groupId]?.get(task.id)?.get("title"))

        // Completion has the same post-insert alarm step.
        val completed = alarmRepo.setGroupTaskCompleted(
            group.groupId, task.id, "user-1", true
        )
        assertTrue(completed is GroupResult.Ok)
        awaitCondition { alarmRepo.observePendingWrites().first().isEmpty() }
        assertEquals(
            listOf("user-1"),
            fake.items[group.groupId]?.get(task.id)?.get("completedBy")
        )
        alarmRepo.stopGroupSync()
    }

    // ---- store-level pins (PR #293 Major fixes) ----

    private fun storeEntry(
        key: String = "k1",
        title: String = "Homework",
        createdAt: Long = 1_000L,
        version: String? = null
    ) = GroupPendingWrite(
        key = key,
        op = GroupPendingOp.WRITE_ITEM,
        groupId = "g1",
        itemId = "item-1",
        version = version,
        fields = mapOf("title" to title),
        createdAtEpochMillis = createdAt
    )

    @Test
    fun `instances share one flow and one lock`() {
        val ui = GroupPendingWriteStore(context)
        val worker = GroupPendingWriteStore(context)

        ui.put(storeEntry())
        // The worker instance sees the UI's queued write at once —
        // its pending guard can no longer read a stale empty list.
        assertEquals(listOf("k1"), worker.flow.value.map { it.key })
        assertEquals(listOf("k1"), worker.all().map { it.key })

        worker.remove("k1")
        assertTrue(ui.flow.value.isEmpty())
    }

    @Test
    fun `put is durable on return`() {
        val store = GroupPendingWriteStore(context)
        store.put(storeEntry())
        // Checked synchronous commit: the raw prefs already hold the
        // entry when put returns — no async apply() window in which
        // a process kill could keep the Room row but lose the write.
        val raw = context
            .getSharedPreferences("nudgy_group_pending_writes", Context.MODE_PRIVATE)
            .getString("entries", null)
        assertTrue(raw!!.contains("Homework"))
        // A fresh instance (process restart) reads it back.
        assertEquals(
            listOf("k1"),
            GroupPendingWriteStore(context).flow.value.map { it.key }
        )
    }

    @Test
    fun `failed commit throws and publishes nothing`() {
        val failing = FailingCommitPrefs()
        val store = GroupPendingWriteStore.forTest(failing)
        try {
            store.put(storeEntry())
            fail("put must throw when the checked commit fails")
        } catch (expected: IllegalStateException) {
            // expected
        }
        assertTrue(store.flow.value.isEmpty())
        // No phantom: Android's commit() already updated the
        // in-memory map when it returns false, so without the
        // store's restore all() would still read the entry back
        // and a later drain could send a write whose local
        // application never ran (CodeRabbit Major, PR #294).
        assertTrue(store.all().isEmpty())
        assertNull(failing.getString("entries", null))
    }

    @Test
    fun `failed commit preserves the previous entry`() {
        val prefs = FailingCommitPrefs()
        prefs.failCommits = false
        val store = GroupPendingWriteStore.forTest(prefs)
        store.put(storeEntry(title = "Draft"))

        prefs.failCommits = true
        try {
            store.put(storeEntry(title = "Final", createdAt = 2_000L))
            fail("put must throw when the checked commit fails")
        } catch (expected: IllegalStateException) {
            // expected
        }
        // The uncommitted edit is nowhere: memory, flow and disk
        // still hold the previous entry, and a failed remove/clear
        // likewise leaves it in place.
        assertEquals(listOf("Draft"), store.all().map { it.fields["title"] })
        assertEquals(listOf("Draft"), store.remove("k1").map { it.fields["title"] })
        assertEquals(listOf("Draft"), store.clear().map { it.fields["title"] })
        assertEquals(listOf("Draft"), store.all().map { it.fields["title"] })
    }

    @Test
    fun `compare-and-remove refuses a newer coalesced edit`() {
        val store = GroupPendingWriteStore(context)
        val sent = storeEntry(title = "Draft")
        store.put(sent)
        // A newer edit replaces the key while the send is in flight.
        val newer = storeEntry(title = "Final", createdAt = 2_000L)
        store.put(newer)

        assertFalse(store.removeIfEquals(sent))
        assertEquals(listOf(newer), store.all())

        assertTrue(store.removeIfEquals(newer))
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `compare-and-update refuses newer edit and cleared entry`() {
        val store = GroupPendingWriteStore(context)
        val sent = storeEntry(title = "Draft")
        store.put(sent)
        val newer = storeEntry(title = "Final", createdAt = 2_000L)
        store.put(newer)

        // Failure record for the old send must not overwrite the edit.
        assertFalse(
            store.updateIfEquals(sent) { it.copy(attempts = it.attempts + 1) }
        )
        assertEquals(listOf(newer), store.all())

        // Nor resurrect an entry a concurrent clear removed.
        store.clear()
        assertFalse(
            store.updateIfEquals(newer) { it.copy(attempts = it.attempts + 1) }
        )
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `not-ready entry is held out of drains until local apply finishes`() {
        val store = GroupPendingWriteStore(context)
        val entry = storeEntry(version = "v1")
        store.put(entry, ready = false)
        assertFalse(store.isReady("k1"))
        store.markReady(entry)
        assertTrue(store.isReady("k1"))
        assertTrue(store.flow.value.single().ready)
    }

    @Test
    fun `accepted edit survives newer overlapping edit failure`() {
        // CodeRabbit Major (PR #295 full review): edit A applies
        // while newer edit B occupies the same key, so A's
        // acceptance was only a key marker; B's cleanup removal
        // erased the marker, restored A ready=false, and B's
        // rejection then purged the accepted A — storage healthy,
        // no restart, edit lost.
        val store = GroupPendingWriteStore(context)
        store.setActiveOwner("user-1")
        val editA = storeEntry(title = "Draft", version = "v-a")
            .copy(ownerUid = "user-1")
        store.put(editA, ready = false)
        // B coalesces over A before either application finishes;
        // B's cleanup snapshot is A as published (ready=false).
        val previous = store.flow.value.single { it.key == "k1" }
        assertFalse(previous.ready)
        val editB = storeEntry(title = "Final", createdAt = 2_000L, version = "v-b")
            .copy(ownerUid = "user-1")
        store.put(editB, ready = false)

        // A finishes first: accepted, but B still in flight.
        store.markReady(editA)
        assertEquals(listOf("Final"), store.flow.value.map { it.fields["title"] })

        // B's local apply fails: cleanup removes B, restores A,
        // then the rejection releases the last in-flight count.
        assertTrue(store.removeIfEquals(store.flow.value.single()))
        store.put(previous, ready = previous.ready, trackNotReady = false)
        store.markRejected(editB)

        // A is back, drainable — not purged with B's rejection.
        val restored = store.flow.value.single()
        assertEquals("Draft", restored.fields["title"])
        assertTrue(restored.ready)
        assertEquals("v-a", restored.version)
    }

    @Test
    fun `latest accepted edit survives two newer failures`() {
        // Chain form of the same Major: A and B both accepted,
        // C fails and its cleanup restores B's snapshot; B must
        // settle drainable, and a further failure restoring a
        // rejected snapshot must still fall back to the latest
        // accepted version instead of purging it.
        val store = GroupPendingWriteStore(context)
        store.setActiveOwner("user-1")
        val editA = storeEntry(title = "Draft", version = "v-a")
            .copy(ownerUid = "user-1")
        store.put(editA, ready = false)
        val editB = storeEntry(title = "Final", createdAt = 2_000L, version = "v-b")
            .copy(ownerUid = "user-1")
        store.put(editB, ready = false)
        store.markReady(editA)
        store.markReady(editB)
        // B settled ready; A's acceptance is superseded.
        assertTrue(store.flow.value.single().ready)
        assertEquals("Final", store.flow.value.single().fields["title"])

        val previous = store.flow.value.single()
        val editC = storeEntry(title = "Broken", createdAt = 3_000L, version = "v-c")
            .copy(ownerUid = "user-1")
        store.put(editC, ready = false)
        assertTrue(store.removeIfEquals(store.flow.value.single()))
        store.put(previous, ready = previous.ready, trackNotReady = false)
        store.markRejected(editC)
        val restored = store.flow.value.single()
        assertEquals("Final", restored.fields["title"])
        assertTrue(restored.ready)
    }

    @Test
    fun `accepted snapshot never resurrects after delete supersede or clear`() {
        // The retained snapshot must only restore a predecessor a
        // newer failure displaced — never work a delete or the
        // sign-out clear superseded while it was still applying.
        val store = GroupPendingWriteStore(context)
        store.setActiveOwner("user-1")
        val edit = storeEntry(title = "Draft", version = "v-a")
            .copy(ownerUid = "user-1")
        store.put(edit, ready = false)
        store.remove("k1")
        store.markReady(edit)
        assertTrue(store.flow.value.isEmpty())
        assertTrue(store.all().isEmpty())

        val edit2 = storeEntry(
            key = "k2", title = "Final", createdAt = 2_000L, version = "v-b"
        ).copy(ownerUid = "user-1")
        store.put(edit2, ready = false)
        store.clear()
        store.markReady(edit2)
        assertTrue(store.flow.value.isEmpty())
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `merge edit waits behind unready creation and lands after it`() = runTest {
        // CodeRabbit Major (PR #295 full review): the creation's
        // ready-promotion commit fails, leaving it accepted but
        // ready=false; the selector skipped it without blocking
        // dependents, so the ready merge edit drained and acked
        // first and the creation's later full set (Homework)
        // overwrote the edit (Final).
        val group = createTestGroup()
        val prefs = FailingCommitPrefs()
        prefs.failCommits = false
        // Fail only commits that would promote the Homework
        // creation to ready=true; every other commit lands.
        prefs.failWhenEntries = { entries ->
            Regex("\"ready\":true,(?:\"version\":\"[^\"]*\",)?\"fields\":\\{[^}]*\"title\":\"Homework\"")
                .containsMatchIn(entries)
        }
        val selectiveRepo = GroupRepository(
            context, db, fake, syncWaitMs = 150L,
            pendingWriteStore = GroupPendingWriteStore.forTest(prefs)
        )
        val task = (selectiveRepo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        ) as GroupResult.Ok).value
        val creation = selectiveRepo.observePendingWrites().first()
            .single { it.op == GroupPendingOp.WRITE_ITEM && !it.merge }
        assertFalse(creation.ready)
        assertNull(fake.items[group.groupId]?.get(task.id))

        assertTrue(
            selectiveRepo.updateGroupTask(
                group.groupId, "user-1", task.copy(title = "Final")
            ) is GroupResult.Ok
        )
        // The edit is ready but held behind the unready creation:
        // never attempted, nothing reached the server.
        val edit = selectiveRepo.observePendingWrites().first()
            .single { it.op == GroupPendingOp.WRITE_ITEM && it.merge }
        assertTrue(edit.ready)
        assertEquals(0, edit.attempts)
        assertNull(fake.items[group.groupId]?.get(task.id))

        // Storage recovers: creation promotes and drains first,
        // then the edit lands on top of it.
        prefs.failWhenEntries = null
        selectiveRepo.retryPendingGroupWrites()
        awaitCondition { selectiveRepo.observePendingWrites().first().isEmpty() }
        assertEquals(1, fake.items[group.groupId]?.size)
        assertEquals("Final", fake.items[group.groupId]?.get(task.id)?.get("title"))
        selectiveRepo.stopGroupSync()
    }

    @Test
    fun `stale worker adoption cannot purge the new account pending writes`() {
        // CodeRabbit Major (PR #295 full review): the worker read
        // account A's uid, sign-out + sign-in as B finished, then
        // unconditional adoption reset the owner to A and purged
        // B's accepted pending writes.
        val store = GroupPendingWriteStore(context)
        // Fresh process: no session noted yet (setUp's clear notes
        // a signed-out session, which is a different state — a
        // worker reading a uid then is stale by definition).
        GroupPendingWriteStore.resetSessionForTest()
        val freshGeneration = store.sessionGeneration()
        assertTrue(store.adoptPendingOwner("user-1", freshGeneration))
        assertTrue(store.isSessionCurrent("user-1", freshGeneration))

        // A second worker tick captures the generation, then the
        // account switch completes before it adopts: sign-out
        // notes the transition, B establishes and queues work.
        val staleGeneration = store.sessionGeneration()
        GroupPendingWriteStore.noteSessionTransition(null)
        store.clear()
        store.setActiveOwner("user-2")
        store.put(
            storeEntry(key = "k2", title = "B work", version = "v-b")
                .copy(ownerUid = "user-2")
        )
        assertEquals(listOf("k2"), store.flow.value.map { it.key })

        // The stale worker refuses: B's owner and entry untouched.
        assertFalse(store.adoptPendingOwner("user-1", staleGeneration))
        assertFalse(store.isSessionCurrent("user-1", staleGeneration))
        assertEquals(listOf("k2"), store.flow.value.map { it.key })
        assertEquals("B work", store.flow.value.single().fields["title"])

        // A worker for the live session still adopts normally.
        val liveGeneration = store.sessionGeneration()
        assertTrue(store.adoptPendingOwner("user-2", liveGeneration))
        assertTrue(store.isSessionCurrent("user-2", liveGeneration))
        assertEquals(listOf("k2"), store.flow.value.map { it.key })
    }


    @Test
    fun `published entry equals stored entry across number and list fields`() {
        // JSON round-trip narrows Long 5000 to Int and lists to
        // JSONArray; the published flow entry must still compare
        // equal to the stored one or compare-and-remove refuses
        // forever and the drain spins on the entry.
        val store = GroupPendingWriteStore(context)
        store.put(
            storeEntry().copy(
                fields = mapOf(
                    "dueDateEpochMillis" to 5000L,
                    "completedBy" to listOf("user-1")
                )
            )
        )
        val published = store.flow.value.single()
        assertEquals(listOf("user-1"), published.fields["completedBy"])
        assertTrue(store.removeIfEquals(published))
        assertTrue(store.all().isEmpty())
    }

    /**
     * SharedPreferences whose commit fails on demand (disk-full
     * model). Models REAL Android semantics: `commit()`/`apply()`
     * update the in-memory map first; a failed commit only means
     * the disk write failed — the new value stays readable unless
     * the store restores it (CodeRabbit Major, PR #294).
     */
    private class FailingCommitPrefs : SharedPreferences {
        var failCommits = true
        // Selective failure: fail only commits whose entries JSON
        // matches (e.g. one entry's ready-promotion), while every
        // other commit lands — the transient-storage shape behind
        // the unready-creation Major.
        var failWhenEntries: ((String) -> Boolean)? = null
        private val values = mutableMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String, defValue: String?): String? =
            values[key] as? String ?: defValue
        override fun getStringSet(
            key: String,
            defValues: MutableSet<String>?
        ): MutableSet<String>? = defValues
        override fun getInt(key: String, defValue: Int): Int = defValue
        override fun getLong(key: String, defValue: Long): Long = defValue
        override fun getFloat(key: String, defValue: Float): Float = defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = defValue
        override fun contains(key: String): Boolean = key in values
        override fun edit(): SharedPreferences.Editor = Editor()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false
            override fun putString(key: String, value: String?) = apply {
                pending[key] = value
            }
            override fun putStringSet(key: String, values: MutableSet<String>?) = this
            override fun putInt(key: String, value: Int) = this
            override fun putLong(key: String, value: Long) = this
            override fun putFloat(key: String, value: Float) = this
            override fun putBoolean(key: String, value: Boolean) = this
            override fun remove(key: String) = apply { pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                val entries = pending["entries"] as? String
                val selectiveFail = entries != null &&
                    failWhenEntries?.invoke(entries) == true
                applyToMemory()
                return !failCommits && !selectiveFail
            }
            override fun apply() = applyToMemory()
            private fun applyToMemory() {
                if (clearAll) values.clear()
                for ((key, value) in pending) {
                    if (value == null) values.remove(key) else values[key] = value
                }
            }
        }
    }
}
