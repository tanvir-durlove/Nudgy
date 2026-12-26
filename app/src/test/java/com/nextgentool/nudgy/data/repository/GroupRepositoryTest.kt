package com.nextgentool.nudgy.data.repository

import android.app.AlarmManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.auth.AuthManager
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.GroupEntity
import com.nextgentool.nudgy.data.local.entity.GroupMemberEntity
import com.nextgentool.nudgy.data.local.entity.SharedListCommentEntity
import com.nextgentool.nudgy.data.local.entity.SharedListEntity
import com.nextgentool.nudgy.data.local.entity.SharedListItemEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.work.GroupPollWorker
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskCategory
import com.nextgentool.nudgy.data.model.TaskStatus
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Sprint 5-0 — GroupRepository tests against [FakeGroupRemoteGateway]
 * (no FirebaseApp, no live project). In-memory Room for the local side.
 *
 * The repository launches listener attach on Dispatchers.IO
 * (startGroupSync), so tests that create/join wait for the fake to
 * record the registration before asserting or tearing down — otherwise
 * the attach coroutine could still be running when the database closes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GroupRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var fake: FakeGroupRemoteGateway
    private lateinit var repo: GroupRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // Offline local-first outbox is prefs-backed; start empty so
        // a previous test's pending writes cannot leak into this one.
        context.getSharedPreferences("nudgy_group_pending_writes", Context.MODE_PRIVATE)
            .edit().clear().commit()
        GroupPendingWriteStore.resetSessionForTest()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fake = FakeGroupRemoteGateway()
        repo = GroupRepository(context, db, fake)
    }

    @After
    fun tearDown() {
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

    private suspend fun createTestGroup(
        creatorId: String = "user-1",
        name: String = "DIU 41"
    ): GroupEntity {
        val result = repo.createGroup(creatorId, "Creator", name)
        val entity = (result as GroupResult.Ok).value
        awaitCondition { fake.itemListenerCount(entity.groupId) == 1 }
        return entity
    }

    // ---------------------------------------------------------------- create

    @Test
    fun `createGroup rejects a guest and a blank name without touching the gateway`() = runTest {
        assertTrue(repo.createGroup(AuthManager.GUEST_USER_ID, "G", "DIU") is GroupResult.Err)
        assertTrue(repo.createGroup("user-1", "Tanvir", "   ") is GroupResult.Err)
        assertEquals(0, fake.createGroupDocsCalls)
    }

    @Test
    fun `createGroup writes group, code, member and mirror docs and a local row`() = runTest {
        val entity = createTestGroup()
        assertEquals("DIU 41", entity.name)
        assertEquals("user-1", entity.creatorUid)
        assertEquals(6, entity.code.length)
        assertTrue(entity.code.all { it in "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" })
        val stored = fake.groups[entity.groupId]
        checkNotNull(stored)
        assertEquals("DIU 41", stored["name"])
        assertEquals(entity.code, stored["code"])
        assertEquals(entity.groupId, fake.codes[entity.code]?.get("groupId"))
        assertEquals("Creator", fake.members[entity.groupId]?.get("user-1")?.get("displayName"))
        assertEquals("DIU 41", fake.mirrors["user-1"]?.get(entity.groupId)?.get("groupName"))
        checkNotNull(db.groupDao().getGroupById(entity.groupId))
    }

    @Test
    fun `createGroup retries once when the first code collides`() = runTest {
        fake.collideFirstCodeCheck = true
        val entity = createTestGroup()
        assertEquals(1, fake.createGroupDocsCalls)
        assertEquals(entity.groupId, fake.codes[entity.code]?.get("groupId"))
    }

    // ---------------------------------------------------------------- join

    @Test
    fun `joinGroup rejects a guest, a blank code and an unknown code`() = runTest {
        assertTrue(repo.joinGroup(AuthManager.GUEST_USER_ID, "G", "ABC123") is GroupResult.Err)
        assertTrue(repo.joinGroup("user-2", "Bob", "  ") is GroupResult.Err)
        assertTrue(repo.joinGroup("user-2", "Bob", "NOPE99") is GroupResult.Err)
        assertEquals(0, fake.joinMemberDocsCalls)
    }

    @Test
    fun `joinGroup writes member and mirror docs and a local row`() = runTest {
        fake.seedGroup(
            "g-1",
            mapOf("name" to "DIU 41", "code" to "ABC123", "creatorUid" to "user-1")
        )
        fake.codes["ABC123"] = mutableMapOf("groupId" to "g-1")
        val result = repo.joinGroup("user-2", "Bob", "abc123")
        val entity = (result as GroupResult.Ok).value
        assertEquals("g-1", entity.groupId)
        assertEquals("DIU 41", entity.name)
        assertEquals("Bob", fake.members["g-1"]?.get("user-2")?.get("displayName"))
        assertEquals("ABC123", fake.members["g-1"]?.get("user-2")?.get("code"))
        assertEquals("g-1", fake.mirrors["user-2"]?.get("g-1")?.get("groupId"))
        checkNotNull(db.groupDao().getGroupById("g-1"))
        awaitCondition { fake.itemListenerCount("g-1") == 1 }
    }

    @Test
    fun `joinGroup is a no-op success when already a member`() = runTest {
        db.groupDao().insertGroup(
            GroupEntity("g-1", "DIU 41", "ABC123", "user-1")
        )
        fake.codes["ABC123"] = mutableMapOf("groupId" to "g-1")
        val result = repo.joinGroup("user-1", "Creator", "ABC123")
        assertTrue(result is GroupResult.Ok)
        assertEquals(0, fake.joinMemberDocsCalls)
    }

    @Test
    fun `joinGroup restores locally when already a member remotely instead of rewriting the member doc`() = runTest {
        val group = createTestGroup()
        // Fresh install: the local row is gone, but the creator is
        // still a member in Firestore (member doc + mirror present).
        db.groupDao().deleteGroupById(group.groupId)
        val joinCallsBefore = fake.joinMemberDocsCalls
        val mirrorCallsBefore = fake.writeMembershipMirrorCalls
        val activityBefore = fake.activity[group.groupId]?.size ?: 0

        val result = repo.joinGroup("user-1", "Creator", group.code)

        val entity = (result as GroupResult.Ok).value
        assertEquals(group.groupId, entity.groupId)
        // No member-doc write was attempted: the live rules deny a
        // set on an existing member doc (no allow update), and the
        // fake models that denial — the old code fails this test.
        assertEquals(joinCallsBefore, fake.joinMemberDocsCalls)
        // The mirror was rewritten so the restore survives.
        assertEquals(mirrorCallsBefore + 1, fake.writeMembershipMirrorCalls)
        checkNotNull(db.groupDao().getGroupById(group.groupId))
        // A restore records no MEMBER_JOINED entry.
        assertEquals(activityBefore, fake.activity[group.groupId]?.size ?: 0)
        awaitCondition { fake.itemListenerCount(group.groupId) == 1 }
    }

    // ---------------------------------------------------------------- restore

    @Test
    fun `restoreGroupsFromMirror restores a group from its mirror after a fresh install`() = runTest {
        val group = createTestGroup()
        // Fresh install: Room is wiped, the mirror in Firestore survives.
        db.groupDao().deleteGroupById(group.groupId)
        assertNull(db.groupDao().getGroupById(group.groupId))

        repo.restoreGroupsFromMirror("user-1")

        val restored = db.groupDao().getGroupById(group.groupId)
        checkNotNull(restored)
        assertEquals("DIU 41", restored.name)
        assertEquals(group.code, restored.code)
        assertEquals("user-1", restored.creatorUid)
        // A second restore never duplicates.
        repo.restoreGroupsFromMirror("user-1")
        assertEquals(1, db.groupDao().getGroupIdsOnce().size)
    }

    @Test
    fun `restoreGroupsFromMirror purges a local group with no mirror entry but keeps mirrored ones`() = runTest {
        val group = createTestGroup()
        db.groupDao().insertGroup(
            GroupEntity("g-orphan", "Orphan", "ORPHAN1", "user-9")
        )

        repo.restoreGroupsFromMirror("user-1")

        assertNull(db.groupDao().getGroupById("g-orphan"))
        checkNotNull(db.groupDao().getGroupById(group.groupId))
    }

    @Test
    fun `restoreGroupsFromMirror is a no-op with no mirrors`() = runTest {
        repo.restoreGroupsFromMirror("user-1")
        assertTrue(db.groupDao().getGroupIdsOnce().isEmpty())
    }

    // ---------------------------------------------------------------- sign-out clear (S1)

    @Test
    fun `signOutClear_removesGroupsAndMembers`() = runTest {
        val group = createTestGroup()
        seedMember(group.groupId, "user-2", "Bob")
        // Group rows under TWO userIds: the userId-scoped deletes would
        // miss the previous account's rows — the sign-out clear must not.
        db.taskDao().insertTask(
            TaskEntity(id = "t-1", userId = "user-1", title = "Homework", groupId = group.groupId)
        )
        db.taskDao().insertTask(
            TaskEntity(id = "t-2", userId = "user-2", title = "Other member's task", groupId = group.groupId)
        )
        db.calendarDao().insertEvent(
            CalendarEventEntity(id = "e-1", userId = "user-1", title = "Study", startEpochMillis = 1000L, endEpochMillis = 2000L, groupId = group.groupId)
        )
        db.calendarDao().insertEvent(
            CalendarEventEntity(id = "e-2", userId = "user-2", title = "Other", startEpochMillis = 1000L, endEpochMillis = 2000L, groupId = group.groupId)
        )
        // A personal task/event must SURVIVE the clear.
        db.taskDao().insertTask(TaskEntity(id = "t-keep", userId = "user-1", title = "Personal"))
        db.calendarDao().insertEvent(
            CalendarEventEntity(id = "e-keep", userId = "user-1", title = "Personal", startEpochMillis = 1000L, endEpochMillis = 2000L)
        )
        db.sharedListDao().insertList(
            SharedListEntity(id = "l-1", groupId = group.groupId, name = "Monthly shopping", createdByUid = "user-1", createdByName = "Creator")
        )
        db.sharedListItemDao().insertItem(
            SharedListItemEntity(id = "i-1", listId = "l-1", groupId = group.groupId, text = "Milk 2 L", addedByUid = "user-1", addedByName = "Creator")
        )
        db.sharedListCommentDao().insertComment(
            SharedListCommentEntity(id = "c-1", itemId = "i-1", listId = "l-1", groupId = group.groupId, authorUid = "user-1", authorName = "Creator", text = "Full-cream")
        )
        // In-memory listener state: seed a notice + activity snapshot
        // through the attached listeners so the clear has something to drop.
        awaitCondition { fake.noticeListenerCount(group.groupId) == 1 }
        awaitCondition { fake.activityListenerCount(group.groupId) == 1 }
        fake.emitNotices(group.groupId, listOf(GroupNotice("n-1", group.groupId, "user-1", "Creator", "Hi", 1000L)))
        fake.emitActivity(group.groupId, listOf(GroupActivityEntry(id = "a-1", groupId = group.groupId, actorUid = "user-1", actorName = "Creator", type = "MEMBER_JOINED", createdAtEpochMillis = 1000L)))
        awaitCondition { repo.observeNotices(group.groupId).first().size == 1 }
        awaitCondition { repo.observeActivity(group.groupId).first().size == 1 }

        repo.clearAllLocalGroupsForSignOut()

        assertTrue(db.groupDao().getGroupsFlow().first().isEmpty())
        assertTrue(db.groupDao().getGroupIdsOnce().isEmpty())
        assertTrue(db.groupMemberDao().getMembersOnce(group.groupId).isEmpty())
        assertTrue(db.taskDao().getTaskIdsByGroupId("user-1", group.groupId).isEmpty())
        assertTrue(db.taskDao().getTaskIdsByGroupId("user-2", group.groupId).isEmpty())
        assertTrue(db.taskDao().getAllGroupTaskIds().isEmpty())
        assertTrue(db.calendarDao().getEventIdsByGroupId("user-1", group.groupId).isEmpty())
        assertTrue(db.calendarDao().getEventIdsByGroupId("user-2", group.groupId).isEmpty())
        assertNull(db.sharedListDao().getListById("l-1"))
        assertTrue(db.sharedListItemDao().getItemsOnce("l-1").isEmpty())
        assertTrue(db.sharedListCommentDao().getCommentsOnce("i-1").isEmpty())
        // Listeners stopped, in-memory state dropped.
        assertEquals(0, fake.itemListenerCount(group.groupId))
        assertEquals(0, fake.noticeListenerCount(group.groupId))
        assertEquals(0, fake.activityListenerCount(group.groupId))
        assertTrue(repo.observeNotices(group.groupId).first().isEmpty())
        assertTrue(repo.observeActivity(group.groupId).first().isEmpty())
        assertTrue(repo.observeCompletions().first().isEmpty())
        // Personal rows survive.
        checkNotNull(db.taskDao().getTaskById("t-keep"))
        assertTrue(db.calendarDao().getEventsForDayOnce("user-1", 0L, 3000L).any { it.id == "e-keep" })
    }

    @Test
    fun `signOutClear_thenSignInRestoresFromMirror`() = runTest {
        val group = createTestGroup()

        repo.clearAllLocalGroupsForSignOut()
        assertNull(db.groupDao().getGroupById(group.groupId))

        // Sign-in again: the mirror (source of truth) brings the group back.
        repo.restoreGroupsFromMirror("user-1")
        val restored = db.groupDao().getGroupById(group.groupId)
        checkNotNull(restored)
        assertEquals("DIU 41", restored.name)
        assertEquals(group.code, restored.code)
        // And the sync that follows re-attaches the listeners.
        repo.startGroupSync("user-1")
        awaitCondition { fake.itemListenerCount(group.groupId) == 1 }
    }

    @Test
    fun `staleCodeJoinAfterSignOut_noLongerFalseSuccess`() = runTest {
        val group = createTestGroup()
        // A signs out: local group data is wiped.
        repo.clearAllLocalGroupsForSignOut()
        assertNull(db.groupDao().getGroupById(group.groupId))

        // B (never a member) joins with A's code: the member doc must
        // really be created — the old no-op path (local row present =>
        // Ok without any membership write) must not fire.
        val result = repo.joinGroup("user-2", "Bob", group.code)
        assertTrue(result is GroupResult.Ok)
        checkNotNull(fake.members[group.groupId]?.get("user-2"))
        checkNotNull(db.groupDao().getGroupById(group.groupId))
        awaitCondition { fake.itemListenerCount(group.groupId) == 1 }
    }

    @Test
    fun `signOutClear_removesPollWorkerState`() = runTest {
        val group = createTestGroup()
        val prefs = context.getSharedPreferences(GroupPollWorker.PREFS_NAME, Context.MODE_PRIVATE)
        val prefixes = listOf(
            GroupPollWorker.KEY_LAST_SEEN_PREFIX,
            GroupPollWorker.KEY_LAST_SEEN_NOTICE_PREFIX,
            GroupPollWorker.KEY_LAST_SEEN_SHARED_ITEMS_PREFIX,
            GroupPollWorker.KEY_LAST_SEEN_SHARED_COMMENTS_PREFIX,
            GroupPollWorker.KEY_SEEN_NOTICE_IDS_PREFIX,
            GroupPollWorker.KEY_LAST_RECONCILE_PREFIX,
            GroupPollWorker.KEY_LAST_EXISTENCE_CHECK_PREFIX,
            GroupPollWorker.KEY_LAST_DELETE_AT_PREFIX,
            GroupPollWorker.KEY_LAST_PROCESSED_DELETE_AT_PREFIX
        )
        prefs.edit().apply {
            for (prefix in prefixes) putLong(prefix + group.groupId, 123L)
        }.apply()
        for (prefix in prefixes) assertTrue(prefs.contains(prefix + group.groupId))

        repo.clearAllLocalGroupsForSignOut()

        for (prefix in prefixes) assertFalse(prefs.contains(prefix + group.groupId))
    }

    // ---------------------------------------------------------------- members

    @Test
    fun `refreshGroupMembers replaces the cache and survives a failed refresh`() = runTest {
        val group = createTestGroup()
        fake.members[group.groupId] = mutableMapOf(
            "user-2" to mutableMapOf("uid" to "user-2", "displayName" to "Bob"),
            "user-1" to mutableMapOf("uid" to "user-1", "displayName" to "Amy")
        )
        val fresh = repo.refreshGroupMembers(group.groupId)
        assertEquals(listOf("Amy", "Bob"), fresh.map { it.displayName })
        assertEquals(2, db.groupMemberDao().getMembersOnce(group.groupId).size)
        fake.failNextWith = RuntimeException("network down")
        val cached = repo.refreshGroupMembers(group.groupId)
        assertEquals(listOf("Amy", "Bob"), cached.map { it.displayName })
    }

    // Step 2-2 — Profile Edit fan-out: the member doc and the
    // local cache row take the new name in EVERY group the user
    // belongs to. A stale mirror (no member doc left in that
    // group) is skipped, not fatal — the other groups still rename.
    @Test
    fun `updateMemberDisplayName renames the member doc and cache row in every group`() = runTest {
        val groupA = createTestGroup()
        val groupB = createTestGroup(name = "Family")
        repo.refreshGroupMembers(groupA.groupId)
        repo.refreshGroupMembers(groupB.groupId)
        fake.mirrors["user-1"]?.set(
            "g-stale",
            mutableMapOf("groupId" to "g-stale", "groupName" to "Gone")
        )

        repo.updateMemberDisplayName("user-1", "Tanvir")

        assertEquals("Tanvir", fake.members[groupA.groupId]?.get("user-1")?.get("displayName"))
        assertEquals("Tanvir", fake.members[groupB.groupId]?.get("user-1")?.get("displayName"))
        assertEquals(
            "Tanvir",
            db.groupMemberDao().getMembersOnce(groupA.groupId)
                .first { it.uid == "user-1" }.displayName
        )
        assertEquals(
            "Tanvir",
            db.groupMemberDao().getMembersOnce(groupB.groupId)
                .first { it.uid == "user-1" }.displayName
        )
    }

    @Test
    fun `updateMemberDisplayName is a no-op for a guest`() = runTest {
        val group = createTestGroup()
        repo.updateMemberDisplayName(AuthManager.GUEST_USER_ID, "Nobody")
        assertEquals("Creator", fake.members[group.groupId]?.get("user-1")?.get("displayName"))
    }

    // ---------------------------------------------------------------- completion

    @Test
    fun `setGroupTaskCompleted toggles shared completion and the local flag`() = runTest {
        val group = createTestGroup()
        db.taskDao().insertTask(
            TaskEntity(id = "i-1", userId = "user-1", title = "Homework", groupId = group.groupId)
        )
        fake.seedItem(
            group.groupId, "i-1",
            mapOf(
                "kind" to "TASK", "title" to "Homework",
                "dueDateEpochMillis" to 2000L, "priority" to "MEDIUM",
                "category" to "WORK", "reminderSet" to false
            )
        )
        val on = repo.setGroupTaskCompleted(group.groupId, "i-1", "user-1", true)
        val completed = (on as GroupResult.Ok).value
        assertEquals(listOf("user-1"), completed.completedBy)
        assertEquals(1, completed.completedCount)
        assertEquals(listOf("user-1"), fake.items[group.groupId]?.get("i-1")?.get("completedBy"))
        assertEquals(1, fake.items[group.groupId]?.get("i-1")?.get("completedCount"))
        val local = db.taskDao().getTaskById("i-1")
        checkNotNull(local)
        assertTrue(local.isCompleted)
        assertEquals(TaskStatus.DONE, local.status)

        // Completing twice changes nothing — one member counted once.
        val again = repo.setGroupTaskCompleted(group.groupId, "i-1", "user-1", true)
        assertEquals(1, (again as GroupResult.Ok).value.completedCount)

        val off = repo.setGroupTaskCompleted(group.groupId, "i-1", "user-1", false)
        val reopened = (off as GroupResult.Ok).value
        assertEquals(emptyList<String>(), reopened.completedBy)
        assertEquals(0, reopened.completedCount)
        val localAfter = db.taskDao().getTaskById("i-1")
        checkNotNull(localAfter)
        assertTrue(!localAfter.isCompleted)
        assertEquals(TaskStatus.TODO, localAfter.status)
    }

    @Test
    fun `setGroupTaskCompleted on a missing item is an Err`() = runTest {
        val group = createTestGroup()
        val result = repo.setGroupTaskCompleted(group.groupId, "no-such-item", "user-1", true)
        assertTrue(result is GroupResult.Err)
    }

    // ---------------------------------------------------------------- notices

    @Test
    fun `createGroupNotice is creator-only and validates text`() = runTest {
        val group = createTestGroup()
        assertTrue(
            repo.createGroupNotice(
                group.groupId, AuthManager.GUEST_USER_ID, "G", "Hello"
            ) is GroupResult.Err
        )
        assertTrue(
            repo.createGroupNotice(group.groupId, "user-1", "Creator", "   ") is GroupResult.Err
        )
        assertTrue(
            repo.createGroupNotice(group.groupId, "user-1", "Creator", "x".repeat(2001))
                    is GroupResult.Err
        )
        assertTrue(
            repo.createGroupNotice(group.groupId, "user-2", "Bob", "Hello") is GroupResult.Err
        )
        val result = repo.createGroupNotice(group.groupId, "user-1", "Creator", "Class at 10")
        val notice = (result as GroupResult.Ok).value
        assertEquals("Class at 10", notice.text)
        assertEquals("Class at 10", fake.notices[group.groupId]?.get(notice.id)?.get("text"))
        val listed = repo.getGroupNotices(group.groupId)
        assertEquals(listOf("Class at 10"), listed.map { it.text })
    }

    @Test
    fun `getGroupNotices returns empty on a failed read`() = runTest {
        val group = createTestGroup()
        fake.failNextWith = RuntimeException("network down")
        assertEquals(emptyList<GroupNotice>(), repo.getGroupNotices(group.groupId))
    }

    // ---------------------------------------------------------------- notices (S5-3: live flow + poll query)

    @Test
    fun `notices listener feeds the flow and replaces the list on every snapshot`() = runTest {
        val group = createTestGroup()
        awaitCondition { fake.noticeListenerCount(group.groupId) == 1 }
        val first = listOf(
            GroupNotice("n-1", group.groupId, "user-1", "Creator", "Class at 10", 2_000L)
        )
        fake.emitNotices(group.groupId, first)
        assertEquals(first, repo.observeNotices(group.groupId).first())
        val second = listOf(
            GroupNotice("n-2", group.groupId, "user-1", "Creator", "Moved to 11", 3_000L),
            GroupNotice("n-1", group.groupId, "user-1", "Creator", "Class at 10", 2_000L)
        )
        fake.emitNotices(group.groupId, second)
        assertEquals(second, repo.observeNotices(group.groupId).first())
    }

    @Test
    fun `refreshNotices feeds the flow and returns the fresh list`() = runTest {
        val group = createTestGroup()
        awaitCondition { fake.noticeListenerCount(group.groupId) == 1 }
        fake.seedNotice(
            group.groupId, "n-1",
            mapOf("authorUid" to "user-1", "authorName" to "Creator",
                "text" to "Class at 10", "createdAt" to 2_000L)
        )
        val refreshed = repo.refreshNotices(group.groupId)
        assertEquals(listOf("Class at 10"), refreshed.map { it.text })
        assertEquals(listOf("Class at 10"), repo.observeNotices(group.groupId).first().map { it.text })
    }

    @Test
    fun `createGroupNotice appears in the flow at once`() = runTest {
        val group = createTestGroup()
        awaitCondition { fake.noticeListenerCount(group.groupId) == 1 }
        val result = repo.createGroupNotice(group.groupId, "user-1", "Creator", "Class at 10")
        assertTrue(result is GroupResult.Ok)
        assertEquals(
            listOf("Class at 10"),
            repo.observeNotices(group.groupId).first().map { it.text }
        )
    }

    @Test
    fun `purgeLocalGroup drops the group's notices from the flow`() = runTest {
        val group = createTestGroup()
        awaitCondition { fake.noticeListenerCount(group.groupId) == 1 }
        repo.createGroupNotice(group.groupId, "user-1", "Creator", "Class at 10")
        assertEquals(1, repo.observeNotices(group.groupId).first().size)
        repo.purgeLocalGroup("user-1", group.groupId)
        assertEquals(emptyList<GroupNotice>(), repo.observeNotices(group.groupId).first())
    }

    @Test
    fun `queryGroupNoticesSince returns only notices past the watermark window`() = runTest {
        val group = createTestGroup()
        fake.seedNotice(
            group.groupId, "n-old",
            mapOf("authorUid" to "user-1", "authorName" to "Creator",
                "text" to "Old", "createdAt" to 1_000_000L)
        )
        fake.seedNotice(
            group.groupId, "n-new",
            mapOf("authorUid" to "user-1", "authorName" to "Creator",
                "text" to "New", "createdAt" to 2_000_000L)
        )
        val found = repo.queryGroupNoticesSince(group.groupId, 1_900_000L)
        assertEquals(listOf("n-new"), found.map { it.id })
    }

    // ---------------------------------------------------------------- leave / delete

    @Test
    fun `leaveGroup removes membership and purges locally, creator cannot leave`() = runTest {
        val group = createTestGroup()
        repo.joinGroup("user-2", "Bob", group.code)
        awaitCondition { fake.itemListenerCount(group.groupId) == 1 }
        val left = repo.leaveGroup("user-2", group.groupId)
        assertTrue(left is GroupResult.Ok)
        assertNull(fake.members[group.groupId]?.get("user-2"))
        assertNull(fake.mirrors["user-2"]?.get(group.groupId))
        assertNull(db.groupDao().getGroupById(group.groupId))
        assertTrue(repo.leaveGroup("user-1", group.groupId) is GroupResult.Err)
    }

    @Test
    fun `deleteGroup removes everything remotely and locally, non-creator cannot delete`() = runTest {
        val group = createTestGroup()
        repo.joinGroup("user-2", "Bob", group.code)
        fake.seedItem(
            group.groupId, "i-1",
            mapOf("kind" to "TASK", "title" to "Homework")
        )
        assertTrue(repo.deleteGroup("user-2", group.groupId) is GroupResult.Err)
        val deleted = repo.deleteGroup("user-1", group.groupId)
        assertTrue(deleted is GroupResult.Ok)
        assertTrue(fake.groups.isEmpty())
        assertTrue(fake.codes.isEmpty())
        assertTrue(fake.members[group.groupId].isNullOrEmpty())
        assertNull(fake.mirrors["user-2"]?.get(group.groupId))
        assertNull(db.groupDao().getGroupById(group.groupId))
    }

    // ---------------------------------------------------------------- D3: group delete retry

    @Test
    fun `deleteGroup mid-cascade failure leaves the creator a member, retry succeeds`() = runTest {
        val group = createTestGroup()
        repo.joinGroup("user-2", "Bob", group.code)
        fake.seedItem(
            group.groupId, "i-1",
            mapOf("kind" to "TASK", "title" to "Homework")
        )
        // Fail after step 6 (mirrors): items, notices, activity,
        // shared lists, other members and mirrors are gone, but the
        // code doc, the creator's member doc and the group doc remain
        // — the creator is still a member, so the retry must succeed.
        fake.failDeleteGroupAfterSteps = 6
        val first = repo.deleteGroup("user-1", group.groupId)
        assertTrue(first is GroupResult.Err)
        // Half-deleted state, exactly as the failure left it.
        assertTrue(fake.items[group.groupId].isNullOrEmpty())
        assertTrue(fake.members[group.groupId]?.containsKey("user-1") == true)
        assertFalse(fake.groups[group.groupId].isNullOrEmpty())
        // Retry: the creator is still a member, so the cascade re-reads
        // and finishes — group doc gone, everything gone, local purged.
        val retried = repo.deleteGroup("user-1", group.groupId)
        assertTrue(retried is GroupResult.Ok)
        assertTrue(fake.groups.isEmpty())
        assertTrue(fake.codes.isEmpty())
        assertTrue(fake.members[group.groupId].isNullOrEmpty())
        assertNull(fake.mirrors["user-1"]?.get(group.groupId))
        assertNull(db.groupDao().getGroupById(group.groupId))
    }

    @Test
    fun `deleteGroup deletes the creator member doc only in the final batch with the group doc`() = runTest {
        val group = createTestGroup()
        repo.joinGroup("user-2", "Bob", group.code)
        fake.seedItem(
            group.groupId, "i-1",
            mapOf("kind" to "TASK", "title" to "Homework")
        )
        assertTrue(repo.deleteGroup("user-1", group.groupId) is GroupResult.Ok)
        val creatorMemberPath = "groups/${group.groupId}/members/user-1"
        val groupPath = "groups/${group.groupId}"
        // The creator's member doc appears in exactly one batch — the
        // last — together with the group doc, never earlier.
        val batchesWithCreator = fake.deleteBatches.filter { creatorMemberPath in it }
        assertEquals(1, batchesWithCreator.size)
        assertEquals(listOf(creatorMemberPath, groupPath), fake.deleteBatches.last())
        assertEquals(batchesWithCreator.single(), fake.deleteBatches.last())
    }

    @Test
    fun `deleteGroup removes more than 500 activity docs`() = runTest {
        val group = createTestGroup()
        val activityDocs = fake.activity.getOrPut(group.groupId) { mutableMapOf() }
        val before = activityDocs.size
        repeat(501) { i ->
            activityDocs["a-$i"] = mutableMapOf(
                "actorUid" to "user-1", "type" to "task_created",
                "createdAt" to System.currentTimeMillis()
            )
        }
        assertEquals(before + 501, fake.activity[group.groupId]?.size)
        assertTrue(repo.deleteGroup("user-1", group.groupId) is GroupResult.Ok)
        assertTrue(fake.activity[group.groupId].isNullOrEmpty())
        assertTrue(fake.groups.isEmpty())
    }

    // ---------------------------------------------------------------- S3 PR-1: shared-lists cascade + owned-group cleanup

    @Test
    fun `deleteGroup removes shared lists, their items and comments too`() = runTest {
        val group = createTestGroup()
        fake.seedSharedList(
            group.groupId, "l-1",
            mapOf("name" to "Groceries", "createdByUid" to "user-1", "createdByName" to "Creator")
        )
        fake.seedSharedListItem(
            group.groupId, "l-1", "si-1",
            mapOf("text" to "Milk", "addedByUid" to "user-1", "addedByName" to "Creator")
        )
        fake.seedSharedListComment(
            "si-1", "c-1",
            mapOf("authorUid" to "user-1", "authorName" to "Creator", "text" to "Buy 2L")
        )
        // Before S3 PR-1 the cascade never touched sharedLists, so an
        // ordinary group delete orphaned the list, its items and its
        // comments under the deleted group doc (their delete rules read
        // the group doc, so they could never be deleted again).
        assertTrue(repo.deleteGroup("user-1", group.groupId) is GroupResult.Ok)
        assertTrue(fake.groups.isEmpty())
        assertTrue(fake.sharedLists[group.groupId].isNullOrEmpty())
        assertTrue(fake.sharedItems[group.groupId].isNullOrEmpty())
        assertTrue(fake.sharedComments["si-1"].isNullOrEmpty())
        assertNull(db.groupDao().getGroupById(group.groupId))
    }

    @Test
    fun `deleteOwnedGroupsAndClearTraces deletes own groups and clears traces in other groups`() = runTest {
        // Own group A: shared list + item + comment, plus a second member.
        val ownA = createTestGroup(name = "Own A")
        // The local row must go first: joinGroup treats a present
        // local row as "re-join = no-op" and writes NO member doc or
        // mirror (staleCodeJoinAfterSignOut test) — without this the
        // "second member" below would be vacuous.
        db.groupDao().deleteGroupById(ownA.groupId)
        repo.joinGroup("user-2", "Bob", ownA.code)
        fake.seedSharedList(
            ownA.groupId, "l-a",
            mapOf("name" to "Groceries", "createdByUid" to "user-1", "createdByName" to "Creator")
        )
        fake.seedSharedListItem(
            ownA.groupId, "l-a", "si-a",
            mapOf("text" to "Milk", "addedByUid" to "user-1", "addedByName" to "Creator")
        )
        fake.seedSharedListComment(
            "si-a", "c-a",
            mapOf("authorUid" to "user-1", "authorName" to "Creator", "text" to "Buy 2L")
        )
        // Own group B: 501 activity docs (the D3 pagination case).
        val ownB = createTestGroup(name = "Own B")
        val activityDocs = fake.activity.getOrPut(ownB.groupId) { mutableMapOf() }
        repeat(501) { i ->
            activityDocs["a-$i"] = mutableMapOf(
                "actorUid" to "user-1", "type" to "task_created",
                "createdAt" to System.currentTimeMillis()
            )
        }
        // Other group C (creator user-2, user-1 joined): user-1's traces.
        val other = createTestGroup(creatorId = "user-2", name = "Other")
        // Same no-op trap as Own A: drop the local row first so the
        // join really writes user-1's member doc + mirror.
        db.groupDao().deleteGroupById(other.groupId)
        repo.joinGroup("user-1", "Member", other.code)
        fake.seedSharedList(
            other.groupId, "l-mine",
            mapOf("name" to "My list", "createdByUid" to "user-1", "createdByName" to "Member")
        )
        fake.seedSharedListItem(
            other.groupId, "l-mine", "si-mine",
            mapOf("text" to "Eggs", "addedByUid" to "user-1", "addedByName" to "Member")
        )
        fake.seedSharedList(
            other.groupId, "l-theirs",
            mapOf("name" to "Their list", "createdByUid" to "user-2", "createdByName" to "Creator")
        )
        fake.seedSharedListItem(
            other.groupId, "l-theirs", "si-mine",
            mapOf("text" to "Eggs", "addedByUid" to "user-1", "addedByName" to "Member")
        )
        fake.seedSharedListItem(
            other.groupId, "l-theirs", "si-theirs",
            mapOf("text" to "Bread", "addedByUid" to "user-2", "addedByName" to "Creator")
        )
        fake.seedSharedListComment(
            "si-theirs", "c-mine",
            mapOf("authorUid" to "user-1", "authorName" to "Member", "text" to "Whole wheat")
        )
        fake.seedItem(
            other.groupId, "i-1",
            mapOf(
                "kind" to "TASK", "title" to "Homework",
                "completedBy" to listOf("user-1"), "completedCount" to 1L,
                "updatedAt" to System.currentTimeMillis()
            )
        )

        assertTrue(repo.deleteOwnedGroupsAndClearTraces("user-1") is GroupResult.Ok)

        // Own groups: gone remotely (docs, codes, members, mirrors,
        // subcollections including shared lists) and locally.
        assertNull(fake.groups[ownA.groupId])
        assertNull(fake.groups[ownB.groupId])
        assertNull(fake.codes[ownA.code])
        assertNull(fake.codes[ownB.code])
        assertTrue(fake.members[ownA.groupId].isNullOrEmpty())
        assertTrue(fake.members[ownB.groupId].isNullOrEmpty())
        assertNull(fake.mirrors["user-1"]?.get(ownA.groupId))
        assertNull(fake.mirrors["user-1"]?.get(ownB.groupId))
        assertNull(fake.mirrors["user-2"]?.get(ownA.groupId))
        assertTrue(fake.sharedLists[ownA.groupId].isNullOrEmpty())
        assertTrue(fake.sharedItems[ownA.groupId].isNullOrEmpty())
        assertTrue(fake.sharedComments["si-a"].isNullOrEmpty())
        assertTrue(fake.activity[ownB.groupId].isNullOrEmpty())
        assertNull(db.groupDao().getGroupById(ownA.groupId))
        assertNull(db.groupDao().getGroupById(ownB.groupId))

        // Other group: alive, membership intact — but user-1's traces
        // are gone. The list user-1 created is gone whole; the list
        // user-2 created stays, minus user-1's item and comment; the
        // completedBy sweep removed user-1.
        assertTrue(fake.groups.containsKey(other.groupId))
        assertTrue(fake.members[other.groupId]?.containsKey("user-1") == true)
        assertTrue(fake.mirrors["user-1"]?.containsKey(other.groupId) == true)
        assertNull(fake.sharedLists[other.groupId]?.get("l-mine"))
        assertTrue(fake.sharedLists[other.groupId]?.containsKey("l-theirs") == true)
        assertNull(fake.sharedItems[other.groupId]?.get("l-theirs")?.get("si-mine"))
        assertTrue(fake.sharedItems[other.groupId]?.get("l-theirs")?.containsKey("si-theirs") == true)
        assertTrue(fake.sharedComments["si-theirs"].isNullOrEmpty())
        val swept = fake.items[other.groupId]?.get("i-1")
        assertEquals(emptyList<String>(), swept?.get("completedBy"))
        // completedCount is written back as an Int by completionToFields
        // (List.size), so compare as a Number, not as a Long.
        assertEquals(0L, (swept?.get("completedCount") as? Number)?.toLong())
        checkNotNull(db.groupDao().getGroupById(other.groupId))
    }

    @Test
    fun `deleteOwnedGroupsAndClearTraces retries a group whose mirrors are already gone`() = runTest {
        // The D3 final-batch failure window: the cascade deleted the
        // mirrors (and the other members, and the code doc) and then
        // died before the final batch — the group doc and the creator's
        // member doc are alive, the local row is alive, but no mirror
        // exists. restoreGroupsFromMirror would purge exactly this
        // local row as "left on another device", so enumeration must
        // come from the mirror UNION local rows, not the mirror alone.
        val group = createTestGroup()
        // Drop the local row first so the join really writes user-2's
        // member doc + mirror (otherwise joinGroup no-ops on the
        // present local row and the "mirrors already gone" premise
        // below would be vacuous for user-2).
        db.groupDao().deleteGroupById(group.groupId)
        repo.joinGroup("user-2", "Bob", group.code)
        fake.mirrors["user-1"]?.remove(group.groupId)
        fake.mirrors["user-2"]?.remove(group.groupId)
        assertTrue(fake.groups.containsKey(group.groupId))
        checkNotNull(db.groupDao().getGroupById(group.groupId))

        assertTrue(repo.deleteOwnedGroupsAndClearTraces("user-1") is GroupResult.Ok)
        assertTrue(fake.groups.isEmpty())
        assertNull(db.groupDao().getGroupById(group.groupId))
    }

    // ---------------------------------------------------------------- S5-2: creator-only writes (Q3=(b))

    @Test
    fun `createGroupTask is creator-only and writes the shared doc plus the local row`() = runTest {
        val group = createTestGroup()
        val memberResult = repo.createGroupTask(
            group.groupId, "user-2", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        )
        assertTrue(memberResult is GroupResult.Err)
        assertEquals(
            GroupError.ONLY_CREATOR_CHANGE_TASKS,
            (memberResult as GroupResult.Err).error
        )
        assertTrue(fake.items[group.groupId].isNullOrEmpty())

        val blankResult = repo.createGroupTask(
            group.groupId, "user-1", "   ", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        )
        assertTrue(blankResult is GroupResult.Err)

        val created = repo.createGroupTask(
            group.groupId, "user-1", "Homework", "Chapter 3",
            5000L, Priority.HIGH, TaskCategory.WORK, true
        )
        val task = (created as GroupResult.Ok).value
        assertEquals("Homework", task.title)
        assertEquals(group.groupId, task.groupId)
        assertEquals("TASK", fake.items[group.groupId]?.get(task.id)?.get("kind"))
        assertEquals("Homework", fake.items[group.groupId]?.get(task.id)?.get("title"))
        checkNotNull(db.taskDao().getTaskById(task.id))
    }

    @Test
    fun `createGroupSchedule is creator-only`() = runTest {
        val group = createTestGroup()
        val memberResult = repo.createGroupSchedule(
            group.groupId, "user-2", "Class", 5000L, 6000L, null, "EVENT"
        )
        assertTrue(memberResult is GroupResult.Err)
        assertTrue(fake.items[group.groupId].isNullOrEmpty())

        val created = repo.createGroupSchedule(
            group.groupId, "user-1", "Class", 5000L, 6000L, null, "EVENT"
        )
        val event = (created as GroupResult.Ok).value
        assertEquals("Class", event.title)
        assertEquals(group.groupId, event.groupId)
        assertEquals("SCHEDULE", fake.items[group.groupId]?.get(event.id)?.get("kind"))
    }

    @Test
    fun `updateGroupTask is creator-only and preserves local completion`() = runTest {
        val group = createTestGroup()
        val created = repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        )
        val task = (created as GroupResult.Ok).value
        // Complete it locally first (as the member would see it).
        db.taskDao().insertTask(task.copy(isCompleted = true, status = TaskStatus.DONE))

        val memberResult = repo.updateGroupTask(
            group.groupId, "user-2", task.copy(title = "Hijacked")
        )
        assertTrue(memberResult is GroupResult.Err)
        assertEquals("Homework", fake.items[group.groupId]?.get(task.id)?.get("title"))

        val updated = repo.updateGroupTask(
            group.groupId, "user-1", task.copy(title = "Homework (revised)")
        )
        assertTrue(updated is GroupResult.Ok)
        assertEquals(
            "Homework (revised)",
            fake.items[group.groupId]?.get(task.id)?.get("title")
        )
        val local = db.taskDao().getTaskById(task.id)
        checkNotNull(local)
        assertTrue(local.isCompleted)
        assertEquals(TaskStatus.DONE, local.status)
    }

    @Test
    fun `deleteGroupItem is creator-only`() = runTest {
        val group = createTestGroup()
        val created = repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            5000L, Priority.MEDIUM, TaskCategory.WORK, false
        )
        val task = (created as GroupResult.Ok).value

        val memberResult = repo.deleteGroupItem(group.groupId, "user-2", task.id, true)
        assertTrue(memberResult is GroupResult.Err)
        checkNotNull(fake.items[group.groupId]?.get(task.id))

        val deleted = repo.deleteGroupItem(group.groupId, "user-1", task.id, true)
        assertTrue(deleted is GroupResult.Ok)
        assertNull(fake.items[group.groupId]?.get(task.id))
        assertNull(db.taskDao().getTaskById(task.id))
    }

    // ---------------------------------------------------------------- S5-2: completion flow + leave sweep (Q6)

    @Test
    fun `listener upsert feeds the shared completion flow`() = runTest {
        val group = createTestGroup()
        fake.emitItemChanges(
            group.groupId,
            listOf(
                GroupItemChange.Upsert(
                    GroupItemDoc(
                        id = "i-1", kind = "TASK", title = "Homework",
                        dueDateEpochMillis = 5000L,
                        completedBy = listOf("user-1", "user-2"), completedCount = 2
                    )
                )
            )
        )
        val map = repo.observeCompletions().first { it["i-1"]?.completedCount == 2 }
        assertEquals(listOf("user-1", "user-2"), map["i-1"]?.completedBy)
        // The task row lands locally through the same upsert — but the
        // flow updates BEFORE the row insert in applyGroupTaskDoc, so
        // await the row (it guarantees the flow is already set) rather
        // than asserting it straight after the flow emission.
        awaitCondition { db.taskDao().getTaskById("i-1") != null }
        checkNotNull(db.taskDao().getTaskById("i-1"))
    }

    @Test
    fun `setGroupTaskCompleted updates the shared completion flow`() = runTest {
        val group = createTestGroup()
        db.taskDao().insertTask(
            TaskEntity(id = "i-1", userId = "user-1", title = "Homework", groupId = group.groupId)
        )
        fake.seedItem(
            group.groupId, "i-1",
            mapOf(
                "kind" to "TASK", "title" to "Homework",
                "dueDateEpochMillis" to 2000L, "priority" to "MEDIUM",
                "category" to "WORK", "reminderSet" to false
            )
        )
        val result = repo.setGroupTaskCompleted(group.groupId, "i-1", "user-1", true)
        assertTrue(result is GroupResult.Ok)
        val map = repo.observeCompletions().first { it["i-1"]?.completedCount == 1 }
        assertEquals(listOf("user-1"), map["i-1"]?.completedBy)
    }

    @Test
    fun `leaveGroup sweeps the leaver out of the shared counts`() = runTest {
        val group = createTestGroup()
        repo.joinGroup("user-2", "Bob", group.code)
        fake.seedItem(
            group.groupId, "i-1",
            mapOf(
                "kind" to "TASK", "title" to "Homework",
                "completedBy" to listOf("user-1", "user-2"), "completedCount" to 2,
                "updatedAt" to System.currentTimeMillis()
            )
        )
        fake.seedItem(
            group.groupId, "i-2",
            mapOf(
                "kind" to "TASK", "title" to "Reading",
                "completedBy" to listOf("user-1"), "completedCount" to 1,
                "updatedAt" to System.currentTimeMillis()
            )
        )
        val left = repo.leaveGroup("user-2", group.groupId)
        assertTrue(left is GroupResult.Ok)
        // Only the item user-2 had completed changes; the other is untouched.
        assertEquals(listOf("user-1"), fake.items[group.groupId]?.get("i-1")?.get("completedBy"))
        assertEquals(1, fake.items[group.groupId]?.get("i-1")?.get("completedCount"))
        assertEquals(listOf("user-1"), fake.items[group.groupId]?.get("i-2")?.get("completedBy"))
        assertEquals(1, fake.items[group.groupId]?.get("i-2")?.get("completedCount"))
    }

    // ---------------------------------------------------------------- listeners + poll

    @Test
    fun `listener upsert lands a group task locally, group delete purges it`() = runTest {
        val group = createTestGroup()
        fake.emitItemChanges(
            group.groupId,
            listOf(
                GroupItemChange.Upsert(
                    GroupItemDoc(
                        id = "i-1", kind = "TASK", title = "Homework",
                        dueDateEpochMillis = 5000L
                    )
                )
            )
        )
        awaitCondition { db.taskDao().getTaskById("i-1") != null }
        val landed = db.taskDao().getTaskById("i-1")
        checkNotNull(landed)
        assertEquals(group.groupId, landed.groupId)
        fake.emitGroupDeleted(group.groupId)
        awaitCondition { db.groupDao().getGroupById(group.groupId) == null }
        assertNull(db.taskDao().getTaskById("i-1"))
    }

    @Test
    fun `applyPolledDocs inserts new items and preserves local completion`() = runTest {
        val group = createTestGroup()
        val doc = GroupItemDoc(
            id = "i-9", kind = "TASK", title = "Polled",
            dueDateEpochMillis = 5000L
        )
        assertEquals(1, repo.applyPolledDocs("user-1", group.groupId, listOf(doc)))
        assertEquals(0, repo.applyPolledDocs("user-1", group.groupId, listOf(doc)))
        val completed = db.taskDao().getTaskById("i-9")!!.copy(
            isCompleted = true, status = TaskStatus.DONE
        )
        db.taskDao().insertTask(completed)
        assertEquals(
            0,
            repo.applyPolledDocs(
                "user-1", group.groupId,
                listOf(doc.copy(title = "Polled (edited)"))
            )
        )
        val kept = db.taskDao().getTaskById("i-9")
        checkNotNull(kept)
        assertTrue(kept.isCompleted)
        assertEquals("Polled (edited)", kept.title)
    }

    @Test
    fun `reconciliation preserves a locally planned date and start`() = runTest {
        val group = createTestGroup()
        val doc = GroupItemDoc(
            id = "i-plan", kind = "TASK", title = "Planned",
            dueDateEpochMillis = 5000L
        )
        assertEquals(1, repo.applyPolledDocs("user-1", group.groupId, listOf(doc)))
        // "Start my day" stamps the plan onto the local row only.
        val planned = db.taskDao().getTaskById("i-plan")!!.copy(
            plannedDate = "2026-11-23",
            plannedStartEpochMillis = 9 * 3_600_000L,
            carriedOverFromDate = "2026-11-22",
            // The existing local-state preservation, asserted together
            // so a future reconcile change cannot silently drop it.
            isCompleted = true, status = TaskStatus.DONE, boardOrder = 7
        )
        db.taskDao().insertTask(planned)
        // A later snapshot re-applies the doc (edited title still lands).
        assertEquals(
            0,
            repo.applyPolledDocs(
                "user-1", group.groupId,
                listOf(doc.copy(title = "Planned (edited)"))
            )
        )
        val kept = db.taskDao().getTaskById("i-plan")
        checkNotNull(kept)
        assertEquals("Planned (edited)", kept.title)
        assertEquals("2026-11-23", kept.plannedDate)
        assertEquals(9 * 3_600_000L, kept.plannedStartEpochMillis)
        assertEquals("2026-11-22", kept.carriedOverFromDate)
        assertTrue(kept.isCompleted)
        assertEquals(TaskStatus.DONE, kept.status)
        assertEquals(7, kept.boardOrder)
    }

    @Test
    fun `reconciliation leaves planned fields null on a never-planned row`() = runTest {
        val group = createTestGroup()
        val doc = GroupItemDoc(
            id = "i-unplanned", kind = "TASK", title = "Unplanned",
            dueDateEpochMillis = 5000L
        )
        assertEquals(1, repo.applyPolledDocs("user-1", group.groupId, listOf(doc)))
        assertEquals(
            0,
            repo.applyPolledDocs(
                "user-1", group.groupId,
                listOf(doc.copy(title = "Unplanned (edited)"))
            )
        )
        val kept = db.taskDao().getTaskById("i-unplanned")
        checkNotNull(kept)
        assertEquals("Unplanned (edited)", kept.title)
        assertNull(kept.plannedDate)
        assertNull(kept.plannedStartEpochMillis)
        assertNull(kept.carriedOverFromDate)
    }

    @Test
    fun `getGroupDeleteSignal returns the stored signal and false for a missing group`() = runTest {
        fake.seedGroup(
            "g-1",
            mapOf("name" to "DIU 41", "lastDeleteAt" to 12345L)
        )
        assertEquals(true to 12345L, repo.getGroupDeleteSignal("g-1"))
        assertEquals(false to -1L, repo.getGroupDeleteSignal("no-such-group"))
    }

    @Test
    fun `restoreGroupsFromMirror restores membership and purges stale local groups`() = runTest {
        fake.seedGroup(
            "g-1",
            mapOf("name" to "DIU 41", "code" to "ABC123", "creatorUid" to "user-1")
        )
        fake.mirrors["user-1"] = mutableMapOf(
            "g-1" to mutableMapOf(
                "groupId" to "g-1", "groupName" to "DIU 41", "code" to "ABC123"
            )
        )
        db.groupDao().insertGroup(GroupEntity("g-stale", "Old", "ZZZ999", "user-9"))
        repo.restoreGroupsFromMirror("user-1")
        checkNotNull(db.groupDao().getGroupById("g-1"))
        assertNull(db.groupDao().getGroupById("g-stale"))
    }

    // ---------------------------------------------------------------- S5-4: leave / rejoin + delete cascade + exact alarm (Q9)

    @Test
    fun `leaveGroup then rejoin with the same code succeeds and restores membership`() = runTest {
        val group = createTestGroup()
        repo.joinGroup("user-2", "Bob", group.code)
        awaitCondition { fake.itemListenerCount(group.groupId) == 1 }
        assertTrue(repo.leaveGroup("user-2", group.groupId) is GroupResult.Ok)
        assertNull(fake.members[group.groupId]?.get("user-2"))
        assertNull(fake.mirrors["user-2"]?.get(group.groupId))
        assertNull(db.groupDao().getGroupById(group.groupId))

        val rejoined = repo.joinGroup("user-2", "Bob", group.code)
        assertTrue(rejoined is GroupResult.Ok)
        assertEquals(group.groupId, (rejoined as GroupResult.Ok).value.groupId)
        assertEquals("Bob", fake.members[group.groupId]?.get("user-2")?.get("displayName"))
        assertEquals(group.groupId, fake.mirrors["user-2"]?.keys?.singleOrNull())
        checkNotNull(db.groupDao().getGroupById(group.groupId))
        awaitCondition { fake.itemListenerCount(group.groupId) == 1 }
    }

    @Test
    fun `deleteGroup removes notices too`() = runTest {
        val group = createTestGroup()
        val notice = repo.createGroupNotice(group.groupId, "user-1", "Creator", "Exam on Friday")
        assertTrue(notice is GroupResult.Ok)
        assertEquals(1, fake.notices[group.groupId]?.size)
        assertTrue(repo.deleteGroup("user-1", group.groupId) is GroupResult.Ok)
        assertTrue(fake.notices[group.groupId].isNullOrEmpty())
        assertTrue(fake.groups.isEmpty())
        assertTrue(fake.codes.isEmpty())
    }

    /**
     * Alarm assertions go through Robolectric's shadow AlarmManager —
     * the repository builds its own ReminderManager on the application
     * context, so the scheduled alarms are visible here. Each test uses
     * a distinct due offset so its trigger can never collide with
     * another test's alarm (±5s tolerance for the ms between the test
     * and the repository computing the trigger).
     */
    private fun scheduledTriggers(): List<Long> {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return shadowOf(am).scheduledAlarms.map { it.triggerAtMs }
    }

    private fun assertAlarmScheduled(expectedTrigger: Long) {
        assertTrue(
            "expected an alarm at ~$expectedTrigger, got ${scheduledTriggers()}",
            scheduledTriggers().any { abs(it - expectedTrigger) < 5_000L }
        )
    }

    private fun assertAlarmAbsent(expectedTrigger: Long) {
        assertTrue(
            "expected no alarm at ~$expectedTrigger, got ${scheduledTriggers()}",
            scheduledTriggers().none { abs(it - expectedTrigger) < 5_000L }
        )
    }

    @Test
    fun `createGroupTask with a reminder arms an exact alarm on the creator phone`() = runTest {
        val group = createTestGroup()
        val now = System.currentTimeMillis()
        val due = now + 10 * 3_600_000L
        val created = repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            due, Priority.MEDIUM, TaskCategory.WORK, true
        )
        assertTrue(created is GroupResult.Ok)
        // The 2h-before-due lead: trigger = due - 2h.
        assertAlarmScheduled(due - 2 * 3_600_000L)
    }

    @Test
    fun `a group task arriving by poll arms its alarm`() = runTest {
        val group = createTestGroup()
        val now = System.currentTimeMillis()
        val doc = GroupItemDoc(
            id = "t-arrive", kind = "TASK", title = "Arrived",
            dueDateEpochMillis = now + 11 * 3_600_000L,
            reminderSet = true,
            reminderEpochMillis = now + 9 * 3_600_000L
        )
        repo.applyPolledDocs("user-1", group.groupId, listOf(doc))
        checkNotNull(db.taskDao().getTaskById("t-arrive"))
        assertAlarmScheduled(now + 9 * 3_600_000L)
    }

    @Test
    fun `turning a group task reminder off cancels its alarm`() = runTest {
        val group = createTestGroup()
        val now = System.currentTimeMillis()
        val due = now + 12 * 3_600_000L
        val created = repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            due, Priority.MEDIUM, TaskCategory.WORK, true
        )
        val task = (created as GroupResult.Ok).value
        assertAlarmScheduled(due - 2 * 3_600_000L)

        val updated = repo.updateGroupTask(
            group.groupId, "user-1", task.copy(reminderSet = false, reminderEpochMillis = null)
        )
        assertTrue(updated is GroupResult.Ok)
        assertAlarmAbsent(due - 2 * 3_600_000L)
    }

    @Test
    fun `a reminder-off arrival cancels the armed alarm`() = runTest {
        val group = createTestGroup()
        val now = System.currentTimeMillis()
        val due = now + 13 * 3_600_000L
        val created = repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            due, Priority.MEDIUM, TaskCategory.WORK, true
        )
        val task = (created as GroupResult.Ok).value
        assertAlarmScheduled(due - 2 * 3_600_000L)

        val doc = GroupItemDoc(
            id = task.id, kind = "TASK", title = "Homework",
            dueDateEpochMillis = due, reminderSet = false, reminderEpochMillis = null
        )
        repo.applyPolledDocs("user-1", group.groupId, listOf(doc))
        assertAlarmAbsent(due - 2 * 3_600_000L)
    }

    @Test
    fun `completing a group task cancels its alarm and reopening re-arms it`() = runTest {
        val group = createTestGroup()
        val now = System.currentTimeMillis()
        val due = now + 14 * 3_600_000L
        val created = repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            due, Priority.MEDIUM, TaskCategory.WORK, true
        )
        val task = (created as GroupResult.Ok).value
        assertAlarmScheduled(due - 2 * 3_600_000L)

        assertTrue(repo.setGroupTaskCompleted(group.groupId, task.id, "user-1", true) is GroupResult.Ok)
        assertAlarmAbsent(due - 2 * 3_600_000L)

        assertTrue(repo.setGroupTaskCompleted(group.groupId, task.id, "user-1", false) is GroupResult.Ok)
        assertAlarmScheduled(due - 2 * 3_600_000L)
    }

    @Test
    fun `reconcileGroupItems with an empty set cancels the group alarms`() = runTest {
        val group = createTestGroup()
        val now = System.currentTimeMillis()
        val due = now + 15 * 3_600_000L
        val created = repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            due, Priority.MEDIUM, TaskCategory.WORK, true
        )
        assertTrue(created is GroupResult.Ok)
        assertAlarmScheduled(due - 2 * 3_600_000L)

        repo.reconcileGroupItems("user-1", group.groupId, emptySet())
        assertNull(db.taskDao().getTaskById((created as GroupResult.Ok).value.id))
        assertAlarmAbsent(due - 2 * 3_600_000L)
    }

    // ---------------------------------------------------------------- S5-5: assign + activity history (feature 36, Q10=(a))

    private suspend fun createTaskWithMember(
        group: GroupEntity,
        title: String = "Homework"
    ): TaskEntity {
        // One repo instance plays both users here: drop the local row
        // first, so user-2's join exercises the real remote path —
        // otherwise joinGroup's re-join no-op returns the cached row
        // and user-2 never becomes a remote member (the S5-1 VM-test
        // pattern). The join re-inserts the row (same groupId,
        // creatorUid from the remote fields), so the creator checks
        // below still see user-1 as creator.
        db.groupDao().deleteGroupById(group.groupId)
        repo.joinGroup("user-2", "Bob", group.code)
        repo.refreshGroupMembers(group.groupId)
        val created = repo.createGroupTask(
            group.groupId, "user-1", title, null,
            System.currentTimeMillis() + 10 * 3_600_000L,
            Priority.MEDIUM, TaskCategory.WORK, false
        )
        return (created as GroupResult.Ok).value
    }

    @Test
    fun `assignGroupTask as creator writes the remote doc and the local row and records history`() = runTest {
        val group = createTestGroup()
        val task = createTaskWithMember(group)
        val result = repo.assignGroupTask(group.groupId, "user-1", task.id, "user-2")
        assertTrue(result is GroupResult.Ok)
        val remote = fake.items[group.groupId]?.get(task.id)
        checkNotNull(remote)
        assertEquals("user-2", remote["assigneeUid"])
        assertEquals("Bob", remote["assigneeName"])
        val local = db.taskDao().getTaskById(task.id)
        checkNotNull(local)
        assertEquals("user-2", local.assigneeUid)
        assertEquals("Bob", local.assigneeName)
        val history = repo.refreshActivity(group.groupId)
        assertTrue(history.any {
            it.type == GroupActivityType.TASK_ASSIGNED &&
                it.itemId == task.id && it.assigneeUid == "user-2" &&
                it.assigneeName == "Bob"
        })
    }

    @Test
    fun `assignGroupTask as a member is denied and nothing changes`() = runTest {
        val group = createTestGroup()
        val task = createTaskWithMember(group)
        val result = repo.assignGroupTask(group.groupId, "user-2", task.id, "user-2")
        assertTrue(result is GroupResult.Err)
        assertNull(fake.items[group.groupId]?.get(task.id)?.get("assigneeUid"))
        assertNull(db.taskDao().getTaskById(task.id)?.assigneeUid)
    }

    @Test
    fun `assignGroupTask to a non-member is denied`() = runTest {
        val group = createTestGroup()
        val task = createTaskWithMember(group)
        val result = repo.assignGroupTask(group.groupId, "user-1", task.id, "user-9")
        assertTrue(result is GroupResult.Err)
        assertNull(db.taskDao().getTaskById(task.id)?.assigneeUid)
    }

    @Test
    fun `assignGroupTask on a missing task is denied`() = runTest {
        val group = createTestGroup()
        repo.joinGroup("user-2", "Bob", group.code)
        val result = repo.assignGroupTask(group.groupId, "user-1", "no-such-task", "user-2")
        assertTrue(result is GroupResult.Err)
    }

    @Test
    fun `assignGroupTask with null unassigns and records TASK_UNASSIGNED`() = runTest {
        val group = createTestGroup()
        val task = createTaskWithMember(group)
        assertTrue(repo.assignGroupTask(group.groupId, "user-1", task.id, "user-2") is GroupResult.Ok)
        val unassigned = repo.assignGroupTask(group.groupId, "user-1", task.id, null)
        assertTrue(unassigned is GroupResult.Ok)
        val doc = groupItemDocFromFields(
            task.id, fake.items[group.groupId]?.get(task.id) ?: emptyMap()
        )
        checkNotNull(doc)
        assertNull(doc.assigneeUid)
        assertNull(doc.assigneeName)
        val local = db.taskDao().getTaskById(task.id)
        checkNotNull(local)
        assertNull(local.assigneeUid)
        assertNull(local.assigneeName)
        val history = repo.refreshActivity(group.groupId)
        assertTrue(history.any { it.type == GroupActivityType.TASK_UNASSIGNED && it.itemId == task.id })
    }

    @Test
    fun `assignGroupTask preserves the local completion and never re-arms the alarm`() = runTest {
        val group = createTestGroup()
        // Real remote join (see createTaskWithMember): the local row
        // from createTestGroup would make joinGroup no-op.
        db.groupDao().deleteGroupById(group.groupId)
        repo.joinGroup("user-2", "Bob", group.code)
        repo.refreshGroupMembers(group.groupId)
        val now = System.currentTimeMillis()
        val due = now + 12 * 3_600_000L
        val created = repo.createGroupTask(
            group.groupId, "user-1", "Homework", null,
            due, Priority.MEDIUM, TaskCategory.WORK, true
        )
        val task = (created as GroupResult.Ok).value
        assertTrue(repo.setGroupTaskCompleted(group.groupId, task.id, "user-1", true) is GroupResult.Ok)
        assertAlarmAbsent(due - 2 * 3_600_000L)
        assertTrue(repo.assignGroupTask(group.groupId, "user-1", task.id, "user-2") is GroupResult.Ok)
        val local = db.taskDao().getTaskById(task.id)
        checkNotNull(local)
        assertTrue(local.isCompleted)
        assertEquals(TaskStatus.DONE, local.status)
        assertEquals("user-2", local.assigneeUid)
        assertAlarmAbsent(due - 2 * 3_600_000L)
    }

    @Test
    fun `creating a group and joining record GROUP_CREATED and MEMBER_JOINED`() = runTest {
        val group = createTestGroup()
        // Same one-instance-two-users trap as createTaskWithMember:
        // drop the local row so the join takes the real remote path.
        db.groupDao().deleteGroupById(group.groupId)
        repo.joinGroup("user-2", "Bob", group.code)
        val history = repo.refreshActivity(group.groupId)
        val types = history.map { it.type }.toSet()
        assertTrue(types.contains(GroupActivityType.GROUP_CREATED))
        assertTrue(types.contains(GroupActivityType.MEMBER_JOINED))
        val joined = history.first { it.type == GroupActivityType.MEMBER_JOINED }
        assertEquals("user-2", joined.actorUid)
        assertEquals("Bob", joined.actorName)
    }

    @Test
    fun `completing and reopening record TASK_COMPLETED and TASK_REOPENED`() = runTest {
        val group = createTestGroup()
        val task = createTaskWithMember(group)
        assertTrue(repo.setGroupTaskCompleted(group.groupId, task.id, "user-2", true) is GroupResult.Ok)
        assertTrue(repo.setGroupTaskCompleted(group.groupId, task.id, "user-2", false) is GroupResult.Ok)
        val history = repo.refreshActivity(group.groupId)
        assertTrue(history.any { it.type == GroupActivityType.TASK_COMPLETED && it.actorUid == "user-2" })
        assertTrue(history.any { it.type == GroupActivityType.TASK_REOPENED && it.actorUid == "user-2" })
    }

    @Test
    fun `sending a notice records NOTICE_SENT and creating a task records TASK_CREATED`() = runTest {
        val group = createTestGroup()
        val task = createTaskWithMember(group)
        assertTrue(
            repo.createGroupNotice(group.groupId, "user-1", "Creator", "Exam on Friday")
                is GroupResult.Ok
        )
        val history = repo.refreshActivity(group.groupId)
        assertTrue(history.any { it.type == GroupActivityType.TASK_CREATED && it.itemId == task.id })
        assertTrue(history.any { it.type == GroupActivityType.NOTICE_SENT && it.itemTitle == "Exam on Friday" })
    }

    @Test
    fun `leaving records MEMBER_LEFT and the entry survives the local purge`() = runTest {
        val group = createTestGroup()
        repo.joinGroup("user-2", "Bob", group.code)
        assertTrue(repo.leaveGroup("user-2", group.groupId) is GroupResult.Ok)
        val history = repo.refreshActivity(group.groupId)
        assertTrue(history.any {
            it.type == GroupActivityType.MEMBER_LEFT && it.actorUid == "user-2"
        })
    }

    @Test
    fun `deleteGroup removes the activity history too`() = runTest {
        val group = createTestGroup()
        createTaskWithMember(group)
        assertTrue(repo.refreshActivity(group.groupId).isNotEmpty())
        assertTrue(repo.deleteGroup("user-1", group.groupId) is GroupResult.Ok)
        assertTrue(fake.activity[group.groupId].isNullOrEmpty())
        assertTrue(repo.getGroupActivity(group.groupId).isEmpty())
    }

    @Test
    fun `activity listener feeds the flow on attach and on emit`() = runTest {
        val group = createTestGroup()
        awaitCondition { fake.activityListenerCount(group.groupId) == 1 }
        // The GROUP_CREATED entry recorded during createGroup arrives
        // with the listener's initial snapshot.
        val initial = repo.observeActivity(group.groupId).first()
        assertTrue(initial.any { it.type == GroupActivityType.GROUP_CREATED })
        val entry = GroupActivityEntry(
            id = "a-live", groupId = group.groupId, actorUid = "user-2",
            actorName = "Bob", type = GroupActivityType.TASK_COMPLETED,
            itemId = "t-1", itemTitle = "Homework",
            createdAtEpochMillis = System.currentTimeMillis()
        )
        fake.emitActivity(group.groupId, listOf(entry))
        awaitCondition {
            repo.observeActivity(group.groupId).first().any { it.id == "a-live" }
        }
    }

    @Test
    fun `purgeLocalGroup drops the activity flow entry`() = runTest {
        val group = createTestGroup()
        createTaskWithMember(group)
        awaitCondition { fake.activityListenerCount(group.groupId) == 1 }
        assertTrue(repo.observeActivity(group.groupId).first().isNotEmpty())
        repo.purgeLocalGroup("user-1", group.groupId)
        assertTrue(repo.observeActivity(group.groupId).first().isEmpty())
    }

    @Test
    fun `a polled task doc carries the assignee onto the local row`() = runTest {
        val group = createTestGroup()
        val now = System.currentTimeMillis()
        val doc = GroupItemDoc(
            id = "t-arrive", kind = "TASK", title = "Arrived",
            dueDateEpochMillis = now + 11 * 3_600_000L,
            assigneeUid = "user-2", assigneeName = "Bob"
        )
        repo.applyPolledDocs("user-1", group.groupId, listOf(doc))
        val local = db.taskDao().getTaskById("t-arrive")
        checkNotNull(local)
        assertEquals("user-2", local.assigneeUid)
        assertEquals("Bob", local.assigneeName)
    }

    // ---------------------------------------------------------------- shared lists (micro-task 2)

    @Test
    fun `createSharedList and addSharedListItem round-trip locally and remotely, and done flips`() = runTest {
        val group = createTestGroup()
        val listResult = repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping")
        val list = (listResult as GroupResult.Ok).value
        assertEquals("Monthly shopping", fake.sharedLists[group.groupId]?.get(list.id)?.get("name"))
        assertEquals("user-1", fake.sharedLists[group.groupId]?.get(list.id)?.get("createdByUid"))
        checkNotNull(db.sharedListDao().getListById(list.id))
        assertTrue(repo.observeSharedLists(group.groupId).first().any { it.id == list.id })

        val itemResult = repo.addSharedListItem(
            group.groupId, list.id, "user-1", "Creator", "Milk 2 L"
        )
        val item = (itemResult as GroupResult.Ok).value
        assertEquals("Milk 2 L", fake.sharedItems[group.groupId]?.get(list.id)?.get(item.id)?.get("text"))
        checkNotNull(db.sharedListItemDao().getItemById(item.id))
        assertEquals(1, repo.getSharedListItemCount(list.id))
        assertEquals(0, repo.getSharedListDoneCount(list.id))

        assertTrue(repo.setSharedListItemDone(group.groupId, list.id, "user-1", item.id, true) is GroupResult.Ok)
        val done = db.sharedListItemDao().getItemById(item.id)
        checkNotNull(done)
        assertTrue(done.done)
        assertEquals("user-1", done.doneByUid)
        assertEquals(true, fake.sharedItems[group.groupId]?.get(list.id)?.get(item.id)?.get("done"))
        assertEquals(1, repo.getSharedListDoneCount(list.id))
        assertTrue(
            fake.activity[group.groupId]?.values?.any { it["type"] == "list_item_completed" } == true
        )
    }

    @Test
    fun `applyPolledSharedListDocs upserts remote docs into local rows and reconciles them away`() = runTest {
        val group = createTestGroup()
        val now = System.currentTimeMillis()
        val list = SharedListDoc(
            id = "l-1", groupId = group.groupId, name = "Monthly shopping",
            createdByUid = "user-2", createdByName = "Bob", createdAtEpochMillis = now
        )
        val item = SharedListItemDoc(
            id = "i-1", listId = "l-1", groupId = group.groupId, text = "Milk 2 L",
            addedByUid = "user-2", addedByName = "Bob",
            createdAtEpochMillis = now, updatedAtEpochMillis = now
        )
        val comment = SharedListCommentDoc(
            id = "c-1", itemId = "i-1", listId = "l-1", groupId = group.groupId,
            authorUid = "user-2", authorName = "Bob", text = "Buy the full-cream one",
            createdAtEpochMillis = now
        )
        assertEquals(
            1,
            repo.applyPolledSharedListDocs(group.groupId, listOf(list), listOf(item), listOf(comment))
        )
        // A second apply is an update, not a new arrival.
        assertEquals(
            0,
            repo.applyPolledSharedListDocs(group.groupId, listOf(list), listOf(item), listOf(comment))
        )
        assertEquals("Monthly shopping", db.sharedListDao().getListById("l-1")?.name)
        assertEquals("Milk 2 L", db.sharedListItemDao().getItemById("i-1")?.text)
        assertEquals(
            "Buy the full-cream one",
            db.sharedListCommentDao().getCommentsOnce("i-1").singleOrNull()?.text
        )
        repo.reconcileSharedLists(group.groupId, emptySet())
        assertNull(db.sharedListDao().getListById("l-1"))
        assertNull(db.sharedListItemDao().getItemById("i-1"))
        assertTrue(db.sharedListCommentDao().getCommentsOnce("i-1").isEmpty())
    }

    @Test
    fun `renameSharedList keeps the list items and comments`() = runTest {
        // REPLACE regression (run 1077): re-inserting the existing list
        // row deleted it and CASCADE-wiped its items + comments.
        val group = createTestGroup()
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        val item = (repo.addSharedListItem(group.groupId, list.id, "user-1", "Creator", "Milk 2 L") as GroupResult.Ok).value
        (repo.addSharedListComment(group.groupId, list.id, item.id, "user-1", "Creator", "Full-cream") as GroupResult.Ok)
        assertTrue(repo.renameSharedList(group.groupId, "user-1", list.id, "Eid shopping") is GroupResult.Ok)
        assertEquals("Eid shopping", db.sharedListDao().getListById(list.id)?.name)
        assertEquals("Milk 2 L", db.sharedListItemDao().getItemById(item.id)?.text)
        assertEquals(
            "Full-cream",
            db.sharedListCommentDao().getCommentsOnce(item.id).singleOrNull()?.text
        )
    }

    @Test
    fun `setSharedListItemDone keeps the item comments`() = runTest {
        // REPLACE regression (run 1077): re-inserting the existing item
        // row deleted it and CASCADE-wiped its comments.
        val group = createTestGroup()
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        val item = (repo.addSharedListItem(group.groupId, list.id, "user-1", "Creator", "Milk 2 L") as GroupResult.Ok).value
        (repo.addSharedListComment(group.groupId, list.id, item.id, "user-1", "Creator", "Full-cream") as GroupResult.Ok)
        assertTrue(repo.setSharedListItemDone(group.groupId, list.id, "user-1", item.id, true) is GroupResult.Ok)
        assertTrue(db.sharedListItemDao().getItemById(item.id)?.done == true)
        assertEquals(
            "Full-cream",
            db.sharedListCommentDao().getCommentsOnce(item.id).singleOrNull()?.text
        )
    }

    @Test
    fun `renameSharedList only allows the list creator or the group creator`() = runTest {
        val group = createTestGroup()
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        // user-2 is neither the list creator nor the group creator.
        assertTrue(
            repo.renameSharedList(group.groupId, "user-2", list.id, "Eid shopping") is GroupResult.Err
        )
        assertEquals("Monthly shopping", db.sharedListDao().getListById(list.id)?.name)
        assertTrue(
            repo.renameSharedList(group.groupId, "user-1", list.id, "Eid shopping") is GroupResult.Ok
        )
        assertEquals("Eid shopping", db.sharedListDao().getListById(list.id)?.name)
        assertEquals("Eid shopping", fake.sharedLists[group.groupId]?.get(list.id)?.get("name"))
    }

    @Test
    fun `deleteSharedList removes remote docs and local rows`() = runTest {
        val group = createTestGroup()
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        val item = (repo.addSharedListItem(group.groupId, list.id, "user-1", "Creator", "Milk 2 L") as GroupResult.Ok).value
        (repo.addSharedListComment(group.groupId, list.id, item.id, "user-1", "Creator", "Full-cream") as GroupResult.Ok)
        assertTrue(repo.deleteSharedList(group.groupId, "user-1", list.id) is GroupResult.Ok)
        assertTrue(fake.sharedLists[group.groupId]?.containsKey(list.id) != true)
        assertTrue(fake.sharedItems[group.groupId]?.get(list.id).isNullOrEmpty())
        assertTrue(fake.sharedComments[item.id].isNullOrEmpty())
        assertNull(db.sharedListDao().getListById(list.id))
        assertNull(db.sharedListItemDao().getItemById(item.id))
        assertTrue(db.sharedListCommentDao().getCommentsOnce(item.id).isEmpty())
        assertTrue(
            fake.activity[group.groupId]?.values?.any { it["type"] == "list_deleted" } == true
        )
    }

    // ---- Shared lists (micro-task 6): verification round ----

    private suspend fun seedMember(groupId: String, uid: String, displayName: String) {
        db.groupMemberDao().insertMembers(
            listOf(GroupMemberEntity(groupId = groupId, uid = uid, displayName = displayName))
        )
    }

    private fun activityTypes(groupId: String): Set<String> =
        fake.activity[groupId]?.values?.mapNotNull { it["type"] as? String }?.toSet()
            ?: emptySet()

    @Test
    fun `assignSharedListItem lets any member assign to a member and records the activity`() = runTest {
        val group = createTestGroup()
        seedMember(group.groupId, "user-2", "Tanvir")
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        val item = (repo.addSharedListItem(group.groupId, list.id, "user-1", "Creator", "Milk 2 L") as GroupResult.Ok).value
        // user-2 is a plain member, not the creator — Q1=(a).
        assertTrue(repo.assignSharedListItem(group.groupId, list.id, "user-2", item.id, "user-2") is GroupResult.Ok)
        val assigned = db.sharedListItemDao().getItemById(item.id)
        checkNotNull(assigned)
        assertEquals("user-2", assigned.assigneeUid)
        assertEquals("Tanvir", assigned.assigneeName)
        assertEquals(
            "user-2",
            fake.sharedItems[group.groupId]?.get(list.id)?.get(item.id)?.get("assigneeUid")
        )
        assertTrue(activityTypes(group.groupId).contains("list_item_assigned"))
    }

    @Test
    fun `assignSharedListItem refuses a non-member assignee`() = runTest {
        val group = createTestGroup()
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        val item = (repo.addSharedListItem(group.groupId, list.id, "user-1", "Creator", "Milk 2 L") as GroupResult.Ok).value
        assertTrue(repo.assignSharedListItem(group.groupId, list.id, "user-1", item.id, "user-9") is GroupResult.Err)
        assertNull(db.sharedListItemDao().getItemById(item.id)?.assigneeUid)
        assertFalse(activityTypes(group.groupId).contains("list_item_assigned"))
    }

    @Test
    fun `assignSharedListItem with null unassigns and records no activity`() = runTest {
        val group = createTestGroup()
        seedMember(group.groupId, "user-2", "Tanvir")
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        val item = (repo.addSharedListItem(group.groupId, list.id, "user-1", "Creator", "Milk 2 L") as GroupResult.Ok).value
        assertTrue(repo.assignSharedListItem(group.groupId, list.id, "user-1", item.id, "user-2") is GroupResult.Ok)
        assertTrue(repo.assignSharedListItem(group.groupId, list.id, "user-1", item.id, null) is GroupResult.Ok)
        val unassigned = db.sharedListItemDao().getItemById(item.id)
        checkNotNull(unassigned)
        assertNull(unassigned.assigneeUid)
        assertNull(unassigned.assigneeName)
        // Exactly one assigned entry — unassign records no history.
        assertEquals(
            1,
            fake.activity[group.groupId]?.values?.count { it["type"] == "list_item_assigned" }
        )
    }

    @Test
    fun `addSharedListComment rejects blank text and round-trips a comment with its activity`() = runTest {
        val group = createTestGroup()
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        val item = (repo.addSharedListItem(group.groupId, list.id, "user-1", "Creator", "Milk 2 L") as GroupResult.Ok).value
        assertTrue(repo.addSharedListComment(group.groupId, list.id, item.id, "user-1", "Creator", "   ") is GroupResult.Err)
        val comment = (repo.addSharedListComment(group.groupId, list.id, item.id, "user-1", "Creator", "Full-cream") as GroupResult.Ok).value
        assertEquals(
            "Full-cream",
            db.sharedListCommentDao().getCommentsOnce(item.id).singleOrNull()?.text
        )
        assertEquals("Full-cream", fake.sharedComments[item.id]?.get(comment.id)?.get("text"))
        assertTrue(activityTypes(group.groupId).contains("list_item_commented"))
    }

    @Test
    fun `deleteSharedListComment allows the author and the group creator but not another member`() = runTest {
        val group = createTestGroup()
        seedMember(group.groupId, "user-2", "Tanvir")
        seedMember(group.groupId, "user-3", "Karim")
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        val item = (repo.addSharedListItem(group.groupId, list.id, "user-1", "Creator", "Milk 2 L") as GroupResult.Ok).value
        val byAuthor = (repo.addSharedListComment(group.groupId, list.id, item.id, "user-2", "Tanvir", "By author") as GroupResult.Ok).value
        val byOther = (repo.addSharedListComment(group.groupId, list.id, item.id, "user-2", "Tanvir", "By other") as GroupResult.Ok).value
        // Another member (user-3) may not delete user-2's comment.
        assertTrue(repo.deleteSharedListComment(group.groupId, list.id, item.id, "user-3", byOther.id) is GroupResult.Err)
        assertEquals(
            "By other",
            db.sharedListCommentDao().getCommentsOnce(item.id).singleOrNull { it.id == byOther.id }?.text
        )
        // The author may delete their own.
        assertTrue(repo.deleteSharedListComment(group.groupId, list.id, item.id, "user-2", byAuthor.id) is GroupResult.Ok)
        assertNull(db.sharedListCommentDao().getCommentsOnce(item.id).singleOrNull { it.id == byAuthor.id })
        // The group creator may delete anyone's.
        assertTrue(repo.deleteSharedListComment(group.groupId, list.id, item.id, "user-1", byOther.id) is GroupResult.Ok)
        assertTrue(db.sharedListCommentDao().getCommentsOnce(item.id).isEmpty())
    }

    @Test
    fun `shared list writes reject a guest and an unknown group`() = runTest {
        val group = createTestGroup()
        assertTrue(repo.createSharedList(group.groupId, AuthManager.GUEST_USER_ID, "", "Monthly shopping") is GroupResult.Err)
        assertTrue(repo.createSharedList("no-such-group", "user-1", "Creator", "Monthly shopping") is GroupResult.Err)
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        assertTrue(repo.addSharedListItem(group.groupId, list.id, AuthManager.GUEST_USER_ID, "", "Milk") is GroupResult.Err)
        assertTrue(repo.addSharedListItem("no-such-group", list.id, "user-1", "Creator", "Milk") is GroupResult.Err)
    }

    @Test
    fun `createSharedList and addSharedListItem reject blank text`() = runTest {
        val group = createTestGroup()
        assertTrue(repo.createSharedList(group.groupId, "user-1", "Creator", "   ") is GroupResult.Err)
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        assertTrue(repo.addSharedListItem(group.groupId, list.id, "user-1", "Creator", "   ") is GroupResult.Err)
        assertTrue(repo.renameSharedList(group.groupId, "user-1", list.id, "   ") is GroupResult.Err)
        assertEquals("Monthly shopping", db.sharedListDao().getListById(list.id)?.name)
    }

    @Test
    fun `shared list lifecycle covers create add assign comment done reopen delete item delete list`() = runTest {
        val group = createTestGroup()
        seedMember(group.groupId, "user-2", "Tanvir")
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        assertTrue(activityTypes(group.groupId).contains("list_created"))
        val item = (repo.addSharedListItem(group.groupId, list.id, "user-1", "Creator", "Milk 2 L") as GroupResult.Ok).value
        assertTrue(activityTypes(group.groupId).contains("list_item_added"))
        assertTrue(repo.assignSharedListItem(group.groupId, list.id, "user-1", item.id, "user-2") is GroupResult.Ok)
        assertTrue(activityTypes(group.groupId).contains("list_item_assigned"))
        assertTrue(repo.addSharedListComment(group.groupId, list.id, item.id, "user-1", "Creator", "Full-cream") is GroupResult.Ok)
        assertTrue(activityTypes(group.groupId).contains("list_item_commented"))
        assertTrue(repo.setSharedListItemDone(group.groupId, list.id, "user-1", item.id, true) is GroupResult.Ok)
        assertTrue(activityTypes(group.groupId).contains("list_item_completed"))
        assertTrue(repo.setSharedListItemDone(group.groupId, list.id, "user-1", item.id, false) is GroupResult.Ok)
        assertTrue(activityTypes(group.groupId).contains("list_item_reopened"))
        val beforeDelete = activityTypes(group.groupId).size
        assertTrue(repo.deleteSharedListItem(group.groupId, list.id, "user-1", item.id) is GroupResult.Ok)
        // Item delete has no history entry (the seven list types have none).
        assertEquals(beforeDelete, activityTypes(group.groupId).size)
        assertTrue(repo.deleteSharedList(group.groupId, "user-1", list.id) is GroupResult.Ok)
        assertTrue(activityTypes(group.groupId).contains("list_deleted"))
        assertNull(db.sharedListDao().getListById(list.id))
    }

    @Test
    fun `deleteSharedListItem allows the adder and the group creator but not another member`() = runTest {
        val group = createTestGroup()
        seedMember(group.groupId, "user-2", "Tanvir")
        seedMember(group.groupId, "user-3", "Karim")
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        val byMember = (repo.addSharedListItem(group.groupId, list.id, "user-2", "Tanvir", "Milk") as GroupResult.Ok).value
        // Another member may not delete user-2's item.
        assertTrue(repo.deleteSharedListItem(group.groupId, list.id, "user-3", byMember.id) is GroupResult.Err)
        checkNotNull(db.sharedListItemDao().getItemById(byMember.id))
        // The adder may.
        assertTrue(repo.deleteSharedListItem(group.groupId, list.id, "user-2", byMember.id) is GroupResult.Ok)
        assertNull(db.sharedListItemDao().getItemById(byMember.id))
        val byCreator = (repo.addSharedListItem(group.groupId, list.id, "user-1", "Creator", "Rice") as GroupResult.Ok).value
        // The group creator may delete anyone's item.
        assertTrue(repo.deleteSharedListItem(group.groupId, list.id, "user-1", byCreator.id) is GroupResult.Ok)
        assertNull(db.sharedListItemDao().getItemById(byCreator.id))
    }

    @Test
    fun `deleteSharedList allows the list creator and the group creator but not another member`() = runTest {
        val group = createTestGroup()
        seedMember(group.groupId, "user-2", "Tanvir")
        seedMember(group.groupId, "user-3", "Karim")
        val byMember = (repo.createSharedList(group.groupId, "user-2", "Tanvir", "Member list") as GroupResult.Ok).value
        // Another member may not delete user-2's list.
        assertTrue(repo.deleteSharedList(group.groupId, "user-3", byMember.id) is GroupResult.Err)
        checkNotNull(db.sharedListDao().getListById(byMember.id))
        // The list creator may delete their own, even as a plain member.
        assertTrue(repo.deleteSharedList(group.groupId, "user-2", byMember.id) is GroupResult.Ok)
        assertNull(db.sharedListDao().getListById(byMember.id))
        val byCreator = (repo.createSharedList(group.groupId, "user-1", "Creator", "Creator list") as GroupResult.Ok).value
        // A plain member may not delete the creator's list.
        assertTrue(repo.deleteSharedList(group.groupId, "user-2", byCreator.id) is GroupResult.Err)
        checkNotNull(db.sharedListDao().getListById(byCreator.id))
        // The group creator may.
        assertTrue(repo.deleteSharedList(group.groupId, "user-1", byCreator.id) is GroupResult.Ok)
        assertNull(db.sharedListDao().getListById(byCreator.id))
    }

    @Test
    fun `reconcileSharedListItems and reconcileSharedListComments drop remotely deleted rows`() = runTest {
        val group = createTestGroup()
        val now = System.currentTimeMillis()
        val list = SharedListDoc(
            id = "l-1", groupId = group.groupId, name = "Monthly shopping",
            createdByUid = "user-2", createdByName = "Bob", createdAtEpochMillis = now
        )
        val itemA = SharedListItemDoc(
            id = "i-1", listId = "l-1", groupId = group.groupId, text = "Milk",
            addedByUid = "user-2", addedByName = "Bob",
            createdAtEpochMillis = now, updatedAtEpochMillis = now
        )
        val itemB = SharedListItemDoc(
            id = "i-2", listId = "l-1", groupId = group.groupId, text = "Rice",
            addedByUid = "user-2", addedByName = "Bob",
            createdAtEpochMillis = now, updatedAtEpochMillis = now
        )
        val commentA = SharedListCommentDoc(
            id = "c-1", itemId = "i-1", listId = "l-1", groupId = group.groupId,
            authorUid = "user-2", authorName = "Bob", text = "Full-cream",
            createdAtEpochMillis = now
        )
        val commentB = SharedListCommentDoc(
            id = "c-2", itemId = "i-1", listId = "l-1", groupId = group.groupId,
            authorUid = "user-2", authorName = "Bob", text = "Low-fat",
            createdAtEpochMillis = now
        )
        repo.applyPolledSharedListDocs(group.groupId, listOf(list), listOf(itemA, itemB), listOf(commentA, commentB))
        repo.reconcileSharedListItems("l-1", setOf("i-1"))
        assertNull(db.sharedListItemDao().getItemById("i-2"))
        checkNotNull(db.sharedListItemDao().getItemById("i-1"))
        repo.reconcileSharedListComments("i-1", setOf("c-1"))
        assertEquals(listOf("c-1"), db.sharedListCommentDao().getCommentsOnce("i-1").map { it.id })
    }

    @Test
    fun `applyPolledSharedListDocs skips an item whose list is missing`() = runTest {
        val group = createTestGroup()
        val now = System.currentTimeMillis()
        val orphan = SharedListItemDoc(
            id = "i-9", listId = "l-9", groupId = group.groupId, text = "Orphan",
            addedByUid = "user-2", addedByName = "Bob",
            createdAtEpochMillis = now, updatedAtEpochMillis = now
        )
        assertEquals(0, repo.applyPolledSharedListDocs(group.groupId, emptyList(), listOf(orphan), emptyList()))
        assertNull(db.sharedListItemDao().getItemById("i-9"))
    }

    @Test
    fun `purgeLocalGroup removes the group's shared lists`() = runTest {
        val group = createTestGroup()
        val list = (repo.createSharedList(group.groupId, "user-1", "Creator", "Monthly shopping") as GroupResult.Ok).value
        val item = (repo.addSharedListItem(group.groupId, list.id, "user-1", "Creator", "Milk 2 L") as GroupResult.Ok).value
        (repo.addSharedListComment(group.groupId, list.id, item.id, "user-1", "Creator", "Full-cream") as GroupResult.Ok)
        repo.purgeLocalGroup("user-1", group.groupId)
        assertNull(db.sharedListDao().getListById(list.id))
        assertNull(db.sharedListItemDao().getItemById(item.id))
        assertTrue(db.sharedListCommentDao().getCommentsOnce(item.id).isEmpty())
        assertNull(db.groupDao().getGroupById(group.groupId))
    }
}
