package com.nextgentool.nudgy.work

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ForegroundUpdater
import androidx.work.ProgressUpdater
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import com.google.common.util.concurrent.ListenableFuture
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.GroupEntity
import com.nextgentool.nudgy.data.repository.FakeGroupRemoteGateway
import com.nextgentool.nudgy.data.repository.GroupRepository
import com.nextgentool.nudgy.data.repository.GroupResult
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Shared lists (micro-task 6): the poll orchestration, driven directly
 * against a fake gateway — the baseline tick applies everything and
 * records the watermarks, later ticks pick up only newer docs and
 * reconcile remotely deleted rows away. The worker builds its own
 * repository inside doWork, so the test calls the internal
 * [GroupPollWorker.pollSharedLists] with a repo wired to the fake.
 * doWork's guards (guest, inactive pause, night skip) are covered by
 * the device test, like MorningBriefWorker.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GroupPollWorkerTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var fake: FakeGroupRemoteGateway
    private lateinit var repo: GroupRepository
    private lateinit var worker: GroupPollWorker
    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fake = FakeGroupRemoteGateway()
        repo = GroupRepository(context, db, fake)
        worker = GroupPollWorker(context, workerParameters())
        prefs = context.getSharedPreferences("test_group_poll_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
    }

    @After
    fun tearDown() {
        repo.stopGroupSync()
        db.close()
        prefs.edit().clear().apply()
    }

    /** A worker instance with no WorkManager — the test never calls doWork. */
    private fun workerParameters(): WorkerParameters {
        val executor = Executors.newSingleThreadExecutor()
        return WorkerParameters(
            UUID.randomUUID(),
            Data.EMPTY,
            emptySet(),
            WorkerParameters.RuntimeExtras(),
            1,
            executor,
            WorkerFactory.getDefaultWorkerFactory(),
            ProgressUpdater { _, _, _ -> immediateVoidFuture() },
            ForegroundUpdater { _, _, _ -> immediateVoidFuture() }
        )
    }

    /** A ListenableFuture already completed with null — the test never awaits it. */
    private fun immediateVoidFuture(): ListenableFuture<Void> {
        val done = CompletableFuture<Void?>().apply { complete(null) }
        return object : ListenableFuture<Void> {
            override fun addListener(listener: Runnable, executor: Executor) {
                done.thenRunAsync(listener, executor)
            }

            override fun cancel(mayInterruptIfRunning: Boolean): Boolean =
                done.cancel(mayInterruptIfRunning)

            override fun isCancelled(): Boolean = done.isCancelled
            override fun isDone(): Boolean = done.isDone
            override fun get(): Void? = done.get()
            override fun get(timeout: Long, unit: TimeUnit): Void? = done.get(timeout, unit)
        }
    }

    private suspend fun createTestGroup(): GroupEntity {
        val result = repo.createGroup("user-1", "Creator", "DIU 41")
        return (result as GroupResult.Ok).value
    }

    /** One remote list + item + comment, as the real gateway would store them. */
    private fun seedRemote(groupId: String, at: Long) {
        fake.seedSharedList(
            groupId, "l-1",
            mapOf(
                "name" to "Monthly shopping",
                "createdByUid" to "user-2", "createdByName" to "Bob",
                "createdAt" to at
            )
        )
        fake.seedSharedListItem(
            groupId, "l-1", "i-1",
            mapOf(
                "text" to "Milk 2 L",
                "addedByUid" to "user-2", "addedByName" to "Bob",
                "done" to false, "createdAt" to at, "updatedAt" to at
            )
        )
        fake.seedSharedListComment(
            "i-1", "c-1",
            mapOf(
                "authorUid" to "user-2", "authorName" to "Bob",
                "text" to "Full-cream", "createdAt" to at
            )
        )
    }

    @Test
    fun `baseline tick applies lists items and comments`() = runTest {
        val group = createTestGroup()
        val t0 = 1_700_000_000_000L
        seedRemote(group.groupId, t0)

        worker.pollSharedLists(repo, prefs, group.groupId, t0)

        assertEquals("Monthly shopping", db.sharedListDao().getListById("l-1")?.name)
        assertEquals("Milk 2 L", db.sharedListItemDao().getItemById("i-1")?.text)
        assertEquals(
            "Full-cream",
            db.sharedListCommentDao().getCommentsOnce("i-1").singleOrNull()?.text
        )
    }

    @Test
    fun `later tick picks up newer and updated docs and the overlap re-apply is a no-op`() = runTest {
        val group = createTestGroup()
        val t0 = 1_700_000_000_000L
        seedRemote(group.groupId, t0)
        worker.pollSharedLists(repo, prefs, group.groupId, t0)

        // A new item and an edit land remotely after the baseline tick.
        fake.seedSharedListItem(
            group.groupId, "l-1", "i-2",
            mapOf(
                "text" to "Rice 5 kg",
                "addedByUid" to "user-2", "addedByName" to "Bob",
                "done" to false, "createdAt" to t0 + 10_000L, "updatedAt" to t0 + 10_000L
            )
        )
        fake.seedSharedListItem(
            group.groupId, "l-1", "i-1",
            mapOf(
                "text" to "Oat milk 2 L",
                "addedByUid" to "user-2", "addedByName" to "Bob",
                "done" to false, "createdAt" to t0, "updatedAt" to t0 + 10_000L
            )
        )
        worker.pollSharedLists(repo, prefs, group.groupId, t0 + 20_000L)

        assertEquals("Oat milk 2 L", db.sharedListItemDao().getItemById("i-1")?.text)
        assertEquals("Rice 5 kg", db.sharedListItemDao().getItemById("i-2")?.text)
        assertEquals(2, db.sharedListItemDao().getItemsOnce("l-1").size)

        // A third tick with nothing new changes nothing (the 60s
        // overlap re-applies the same docs as updates, not arrivals).
        worker.pollSharedLists(repo, prefs, group.groupId, t0 + 30_000L)
        assertEquals(2, db.sharedListItemDao().getItemsOnce("l-1").size)
        assertEquals("Oat milk 2 L", db.sharedListItemDao().getItemById("i-1")?.text)
    }

    @Test
    fun `later tick picks up a comment added after the baseline`() = runTest {
        val group = createTestGroup()
        val t0 = 1_700_000_000_000L
        seedRemote(group.groupId, t0)
        worker.pollSharedLists(repo, prefs, group.groupId, t0)

        fake.seedSharedListComment(
            "i-1", "c-2",
            mapOf(
                "authorUid" to "user-2", "authorName" to "Bob",
                "text" to "Low-fat", "createdAt" to t0 + 10_000L
            )
        )
        worker.pollSharedLists(repo, prefs, group.groupId, t0 + 20_000L)

        assertEquals(
            listOf("c-1", "c-2"),
            db.sharedListCommentDao().getCommentsOnce("i-1").map { it.id }
        )
    }

    @Test
    fun `later tick reconciles remotely deleted lists items and comments away`() = runTest {
        val group = createTestGroup()
        val t0 = 1_700_000_000_000L
        seedRemote(group.groupId, t0)
        fake.seedSharedList(
            group.groupId, "l-2",
            mapOf(
                "name" to "Eid shopping",
                "createdByUid" to "user-2", "createdByName" to "Bob",
                "createdAt" to t0
            )
        )
        fake.seedSharedListItem(
            group.groupId, "l-2", "i-2",
            mapOf(
                "text" to "Rice",
                "addedByUid" to "user-2", "addedByName" to "Bob",
                "done" to false, "createdAt" to t0, "updatedAt" to t0
            )
        )
        fake.seedSharedListComment(
            "i-2", "c-2",
            mapOf(
                "authorUid" to "user-2", "authorName" to "Bob",
                "text" to "Basmati", "createdAt" to t0
            )
        )
        worker.pollSharedLists(repo, prefs, group.groupId, t0)
        checkNotNull(db.sharedListDao().getListById("l-2"))

        // Deleted remotely between ticks.
        fake.sharedLists[group.groupId]?.remove("l-2")
        fake.sharedItems[group.groupId]?.get("l-2")?.remove("i-2")
        fake.sharedComments.remove("i-2")
        worker.pollSharedLists(repo, prefs, group.groupId, t0 + 20_000L)

        assertNull(db.sharedListDao().getListById("l-2"))
        assertNull(db.sharedListItemDao().getItemById("i-2"))
        assertTrue(db.sharedListCommentDao().getCommentsOnce("i-2").isEmpty())
        // The surviving list is untouched.
        checkNotNull(db.sharedListDao().getListById("l-1"))
    }
}
