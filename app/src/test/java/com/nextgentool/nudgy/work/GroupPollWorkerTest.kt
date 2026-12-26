package com.nextgentool.nudgy.work

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import androidx.work.NetworkType
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.GroupEntity
import com.nextgentool.nudgy.data.repository.FakeGroupRemoteGateway
import com.nextgentool.nudgy.data.repository.GroupRepository
import com.nextgentool.nudgy.data.repository.GroupResult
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
import java.util.concurrent.TimeUnit

/**
 * Shared lists (micro-task 6): the poll orchestration, driven directly
 * against a fake gateway — the baseline tick applies everything and
 * records the watermarks, later ticks pick up only newer docs and
 * reconcile remotely deleted rows away. The worker builds its own
 * repository inside doWork, so the test calls the internal
 * [GroupPollWorker.pollSharedLists] with a repo wired to the fake.
 * The orchestration takes no worker state, so it lives in the
 * worker's companion — no WorkManager instance is needed to test
 * it. doWork's guards (guest, inactive pause, night skip) are
 * covered by the device test, like MorningBriefWorker.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GroupPollWorkerTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var fake: FakeGroupRemoteGateway
    private lateinit var repo: GroupRepository
    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fake = FakeGroupRemoteGateway()
        repo = GroupRepository(context, db, fake)
        prefs = context.getSharedPreferences("test_group_poll_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
    }

    @After
    fun tearDown() {
        repo.stopGroupSync()
        db.close()
        prefs.edit().clear().apply()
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
    fun `poll request repeats hourly, needs network, and targets this worker`() {
        val request = GroupPollWorker.buildRequest()
        assertEquals(
            TimeUnit.HOURS.toMillis(1),
            request.workSpec.intervalDuration
        )
        assertEquals(
            NetworkType.CONNECTED,
            request.workSpec.constraints.requiredNetworkType
        )
        assertEquals(
            GroupPollWorker::class.java.name,
            request.workSpec.workerClassName
        )
    }

    @Test
    fun `recordAppOpen stamps the key the inactive pause reads`() {
        val pollPrefs = context.getSharedPreferences(
            GroupPollWorker.PREFS_NAME, Context.MODE_PRIVATE
        )
        pollPrefs.edit().clear().apply()
        val before = System.currentTimeMillis()
        GroupPollWorker.recordAppOpen(context)
        val stamped = pollPrefs.getLong(GroupPollWorker.KEY_LAST_APP_OPEN, 0L)
        assertTrue(stamped >= before)
        assertTrue(stamped <= System.currentTimeMillis())
        pollPrefs.edit().clear().apply()
    }

    @Test
    fun `baseline tick applies lists items and comments`() = runTest {
        val group = createTestGroup()
        val t0 = 1_700_000_000_000L
        seedRemote(group.groupId, t0)

        GroupPollWorker.pollSharedLists(repo, prefs, group.groupId, t0)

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
        GroupPollWorker.pollSharedLists(repo, prefs, group.groupId, t0)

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
        GroupPollWorker.pollSharedLists(repo, prefs, group.groupId, t0 + 20_000L)

        assertEquals("Oat milk 2 L", db.sharedListItemDao().getItemById("i-1")?.text)
        assertEquals("Rice 5 kg", db.sharedListItemDao().getItemById("i-2")?.text)
        assertEquals(2, db.sharedListItemDao().getItemsOnce("l-1").size)

        // A third tick with nothing new changes nothing (the 60s
        // overlap re-applies the same docs as updates, not arrivals).
        GroupPollWorker.pollSharedLists(repo, prefs, group.groupId, t0 + 30_000L)
        assertEquals(2, db.sharedListItemDao().getItemsOnce("l-1").size)
        assertEquals("Oat milk 2 L", db.sharedListItemDao().getItemById("i-1")?.text)
    }

    @Test
    fun `later tick picks up a comment added after the baseline`() = runTest {
        val group = createTestGroup()
        val t0 = 1_700_000_000_000L
        seedRemote(group.groupId, t0)
        GroupPollWorker.pollSharedLists(repo, prefs, group.groupId, t0)

        fake.seedSharedListComment(
            "i-1", "c-2",
            mapOf(
                "authorUid" to "user-2", "authorName" to "Bob",
                "text" to "Low-fat", "createdAt" to t0 + 10_000L
            )
        )
        GroupPollWorker.pollSharedLists(repo, prefs, group.groupId, t0 + 20_000L)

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
        GroupPollWorker.pollSharedLists(repo, prefs, group.groupId, t0)
        checkNotNull(db.sharedListDao().getListById("l-2"))

        // Deleted remotely between ticks.
        fake.sharedLists[group.groupId]?.remove("l-2")
        fake.sharedItems[group.groupId]?.get("l-2")?.remove("i-2")
        fake.sharedComments.remove("i-2")
        GroupPollWorker.pollSharedLists(repo, prefs, group.groupId, t0 + 20_000L)

        assertNull(db.sharedListDao().getListById("l-2"))
        assertNull(db.sharedListItemDao().getItemById("i-2"))
        assertTrue(db.sharedListCommentDao().getCommentsOnce("i-2").isEmpty())
        // The surviving list is untouched.
        checkNotNull(db.sharedListDao().getListById("l-1"))
    }
}
