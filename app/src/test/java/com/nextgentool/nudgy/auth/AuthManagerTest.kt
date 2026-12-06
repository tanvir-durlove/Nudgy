package com.nextgentool.nudgy.auth

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.repository.FakeAccountDeleteRemote
import com.nextgentool.nudgy.data.repository.FakeGroupRemoteGateway
import com.nextgentool.nudgy.data.repository.GroupRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S3 PR-1 — AuthManager.deleteAccount against the [FakeAccountDeleteRemote]
 * seam + a real [GroupRepository] over [FakeGroupRemoteGateway] (no
 * FirebaseApp, no live project). The FirebaseAuth/FirebaseUser are
 * Mockito mocks: Robolectric runs no FirebaseApp, so the real auth is
 * always null there and the signed-in path could never run without
 * the authOverride seam.
 *
 * deleteAccount runs in AuthManager's own deleteScope (Main.immediate),
 * so the tests set Main to the test dispatcher (the
 * SettingsViewModelTest vmTest pattern) and pump it until the
 * onSuccess/onError callback fires — the IO hops run on real threads,
 * so the wait loop interleaves advanceUntilIdle with a short real
 * sleep, the same drain trick CalendarSyncDedupTest uses.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthManagerTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private var repo: GroupRepository? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        repo?.stopGroupSync()
        repo = null
        db.close()
        context.getSharedPreferences(AuthManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }

    /** runTest with Main on the test dispatcher (vmTest pattern). */
    private fun deleteTest(block: suspend TestScope.() -> Unit) = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        try {
            block()
        } finally {
            // Drain real-thread IO before resetMain (PR #128 pattern):
            // the delete coroutine resumes onto Main from IO threads.
            Thread.sleep(500)
            Dispatchers.resetMain()
        }
    }

    private fun mockUser(uid: String): FirebaseUser {
        val user = Mockito.mock(FirebaseUser::class.java)
        Mockito.`when`(user.uid).thenReturn(uid)
        Mockito.`when`(user.delete()).thenReturn(Tasks.forResult(null))
        return user
    }

    private fun mockAuth(user: FirebaseUser): FirebaseAuth {
        val auth = Mockito.mock(FirebaseAuth::class.java)
        Mockito.`when`(auth.currentUser).thenReturn(user)
        return auth
    }

    private fun createManager(
        auth: FirebaseAuth,
        fakeGroups: FakeGroupRemoteGateway,
        remote: FakeAccountDeleteRemote
    ): AuthManager {
        repo = GroupRepository(context, db, fakeGroups)
        return AuthManager(
            context,
            groupRepository = repo,
            accountDeleteRemote = remote,
            authOverride = auth
        )
    }

    /**
     * Pumps the test scheduler until [done] is true. The delete runs on
     * deleteScope with real-IO hops, so advanceUntilIdle alone can
     * return while an IO thread is still working — the short real
     * sleep lets those threads land, then the next pump runs the
     * Main resumption and the callback.
     */
    private suspend fun TestScope.awaitDeleteCompletion(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000L
        while (!done()) {
            advanceUntilIdle()
            if (done()) break
            if (System.currentTimeMillis() > deadline) {
                error("deleteAccount did not complete within 10s")
            }
            Thread.sleep(50)
        }
        advanceUntilIdle()
    }

    // ------------------------------------------------------------ S3 PR-1: account deletion

    @Test
    fun `deleteAccount with groups cleans up own groups and traces in other groups`() =
        deleteTest {
            val fakeGroups = FakeGroupRemoteGateway().apply {
                // Own group A (creator user-1) with a shared list,
                // item and comment, plus a second member.
                createGroupDoc("ga", "Group A", "user-1", "Creator", "AAAAAA")
                members.getOrPut("ga") { mutableMapOf() }["user-1"] =
                    mutableMapOf("displayName" to "Creator", "joinedAt" to 1L)
                members.getOrPut("ga") { mutableMapOf() }["user-2"] =
                    mutableMapOf("displayName" to "Bob", "joinedAt" to 2L)
                mirrors.getOrPut("user-1") { mutableMapOf() }["ga"] =
                    mutableMapOf("groupId" to "ga", "groupName" to "Group A", "code" to "AAAAAA")
                mirrors.getOrPut("user-2") { mutableMapOf() }["ga"] =
                    mutableMapOf("groupId" to "ga", "groupName" to "Group A", "code" to "AAAAAA")
                codes["AAAAAA"] = mutableMapOf("groupId" to "ga")
                seedSharedList(
                    "ga", "l-a",
                    mapOf(
                        "name" to "Groceries", "createdByUid" to "user-1",
                        "createdByName" to "Creator"
                    )
                )
                seedSharedListItem(
                    "ga", "l-a", "si-a",
                    mapOf("text" to "Milk", "addedByUid" to "user-1", "addedByName" to "Creator")
                )
                seedSharedListComment(
                    "si-a", "c-a",
                    mapOf("authorUid" to "user-1", "authorName" to "Creator", "text" to "Buy 2L")
                )
                // Own group B (creator user-1) with 501 activity docs.
                createGroupDoc("gb", "Group B", "user-1", "Creator", "BBBBBB")
                members.getOrPut("gb") { mutableMapOf() }["user-1"] =
                    mutableMapOf("displayName" to "Creator", "joinedAt" to 1L)
                mirrors.getOrPut("user-1") { mutableMapOf() }["gb"] =
                    mutableMapOf("groupId" to "gb", "groupName" to "Group B", "code" to "BBBBBB")
                codes["BBBBBB"] = mutableMapOf("groupId" to "gb")
                repeat(501) { i ->
                    activity.getOrPut("gb") { mutableMapOf() }["a-$i"] = mutableMapOf(
                        "actorUid" to "user-1", "type" to "task_created",
                        "createdAt" to System.currentTimeMillis()
                    )
                }
                // Other group C (creator user-2, user-1 joined):
                // user-1's traces — own comment, own list, own
                // completedBy.
                createGroupDoc("gc", "Group C", "user-2", "Creator", "CCCCCC")
                members.getOrPut("gc") { mutableMapOf() }["user-2"] =
                    mutableMapOf("displayName" to "Creator", "joinedAt" to 1L)
                members.getOrPut("gc") { mutableMapOf() }["user-1"] =
                    mutableMapOf("displayName" to "Member", "joinedAt" to 2L)
                mirrors.getOrPut("user-2") { mutableMapOf() }["gc"] =
                    mutableMapOf("groupId" to "gc", "groupName" to "Group C", "code" to "CCCCCC")
                mirrors.getOrPut("user-1") { mutableMapOf() }["gc"] =
                    mutableMapOf("groupId" to "gc", "groupName" to "Group C", "code" to "CCCCCC")
                codes["CCCCCC"] = mutableMapOf("groupId" to "gc")
                seedSharedList(
                    "gc", "l-mine",
                    mapOf(
                        "name" to "My list", "createdByUid" to "user-1",
                        "createdByName" to "Member"
                    )
                )
                seedSharedListItem(
                    "gc", "l-mine", "si-mine",
                    mapOf("text" to "Eggs", "addedByUid" to "user-1", "addedByName" to "Member")
                )
                seedSharedList(
                    "gc", "l-theirs",
                    mapOf(
                        "name" to "Their list", "createdByUid" to "user-2",
                        "createdByName" to "Creator"
                    )
                )
                seedSharedListItem(
                    "gc", "l-theirs", "si-theirs",
                    mapOf("text" to "Bread", "addedByUid" to "user-2", "addedByName" to "Creator")
                )
                seedSharedListComment(
                    "si-theirs", "c-mine",
                    mapOf("authorUid" to "user-1", "authorName" to "Member", "text" to "Whole wheat")
                )
                seedItem(
                    "gc", "i-1",
                    mapOf(
                        "kind" to "TASK", "title" to "Homework",
                        "completedBy" to listOf("user-1"), "completedCount" to 1L,
                        "updatedAt" to System.currentTimeMillis()
                    )
                )
            }
            val remote = FakeAccountDeleteRemote(fakeGroups = fakeGroups)
            val user = mockUser("user-1")
            val manager = createManager(mockAuth(user), fakeGroups, remote)
            var onSuccessCalled = false
            var onErrorCalled = false

            manager.deleteAccount(
                onComplete = { onSuccessCalled = true },
                onError = { onErrorCalled = true }
            )
            awaitDeleteCompletion { onSuccessCalled || onErrorCalled }

            assertTrue(onSuccessCalled)
            assertFalse(onErrorCalled)
            Mockito.verify(user).delete()

            // Own groups: gone remotely — docs, codes, mirrors,
            // subcollections including shared lists and 501 activity.
            assertNull(fakeGroups.groups["ga"])
            assertNull(fakeGroups.groups["gb"])
            assertNull(fakeGroups.codes["AAAAAA"])
            assertNull(fakeGroups.codes["BBBBBB"])
            assertTrue(fakeGroups.members["ga"].isNullOrEmpty())
            assertTrue(fakeGroups.members["gb"].isNullOrEmpty())
            assertNull(fakeGroups.mirrors["user-1"]?.get("ga"))
            assertNull(fakeGroups.mirrors["user-1"]?.get("gb"))
            assertNull(fakeGroups.mirrors["user-2"]?.get("ga"))
            assertTrue(fakeGroups.sharedLists["ga"].isNullOrEmpty())
            assertTrue(fakeGroups.sharedItems["ga"].isNullOrEmpty())
            assertTrue(fakeGroups.sharedComments["si-a"].isNullOrEmpty())
            assertTrue(fakeGroups.activity["gb"].isNullOrEmpty())
            // Other group: alive, membership intact, user-1's traces
            // gone — own list deleted whole, the other's list keeps
            // only user-2's item, own comment and completedBy swept.
            assertTrue(fakeGroups.groups.containsKey("gc"))
            assertTrue(fakeGroups.members["gc"]?.containsKey("user-1") == true)
            assertTrue(fakeGroups.mirrors["user-1"]?.containsKey("gc") == true)
            assertNull(fakeGroups.sharedLists["gc"]?.get("l-mine"))
            assertTrue(fakeGroups.sharedLists["gc"]?.containsKey("l-theirs") == true)
            assertNull(fakeGroups.sharedItems["gc"]?.get("l-theirs")?.get("si-mine"))
            assertTrue(fakeGroups.sharedItems["gc"]?.get("l-theirs")?.containsKey("si-theirs") == true)
            assertTrue(fakeGroups.sharedComments["si-theirs"].isNullOrEmpty())
            val swept = fakeGroups.items["gc"]?.get("i-1")
            assertEquals(emptyList<String>(), swept?.get("completedBy"))
            assertEquals(0L, swept?.get("completedCount"))
            // The user's own subcollections and user doc are gone.
            assertNull(remote.userDocs["user-1"])
            assertTrue(remote.purgedSubcollections.contains("user-1/tasks"))
            assertTrue(remote.purgedSubcollections.contains("user-1/memories"))
            assertTrue(remote.purgedSubcollections.contains("user-1/events"))
        }

    @Test
    fun `deleteAccount skips a group that is already deleted and deletes the rest`() =
        deleteTest {
            // A group deleted in an earlier attempt: its group doc is
            // gone, so getGroupFields returns null and the retry must
            // delete the rest instead of aborting (the §1.8 retry
            // semantics — GROUP_NOT_FOUND means "already deleted").
            val fakeGroups = FakeGroupRemoteGateway().apply {
                createGroupDoc("ga", "Group A", "user-1", "Creator", "AAAAAA")
                members.getOrPut("ga") { mutableMapOf() }["user-1"] =
                    mutableMapOf("displayName" to "Creator", "joinedAt" to 1L)
                mirrors.getOrPut("user-1") { mutableMapOf() }["ga"] =
                    mutableMapOf("groupId" to "ga", "groupName" to "Group A", "code" to "AAAAAA")
                codes["AAAAAA"] = mutableMapOf("groupId" to "ga")
                groups.remove("ga") // already gone in an earlier attempt
                createGroupDoc("gb", "Group B", "user-1", "Creator", "BBBBBB")
                members.getOrPut("gb") { mutableMapOf() }["user-1"] =
                    mutableMapOf("displayName" to "Creator", "joinedAt" to 1L)
                mirrors.getOrPut("user-1") { mutableMapOf() }["gb"] =
                    mutableMapOf("groupId" to "gb", "groupName" to "Group B", "code" to "BBBBBB")
                codes["BBBBBB"] = mutableMapOf("groupId" to "gb")
            }
            val remote = FakeAccountDeleteRemote(fakeGroups = fakeGroups)
            val user = mockUser("user-1")
            val manager = createManager(mockAuth(user), fakeGroups, remote)
            var onSuccessCalled = false
            var onErrorCalled = false

            manager.deleteAccount(
                onComplete = { onSuccessCalled = true },
                onError = { onErrorCalled = true }
            )
            awaitDeleteCompletion { onSuccessCalled || onErrorCalled }

            assertTrue(onSuccessCalled)
            assertFalse(onErrorCalled)
            Mockito.verify(user).delete()
            assertNull(fakeGroups.groups["gb"])
        }

    @Test
    fun `deleteAccount runs the own-group cascade before the membership purge`() =
        deleteTest {
            // The §1.6 order trap: purging membership first would DENY
            // the cascade's subcollection reads (all require
            // isGroupMember). Both fakes log to the same list; the
            // cascade entry must precede the first membership purge
            // entry. The other group (user-1 is a member, not creator)
            // is what the purge has left to do — the own group's
            // mirror dies inside its own cascade.
            val log = mutableListOf<String>()
            val fakeGroups = FakeGroupRemoteGateway().apply {
                callLog = log
                createGroupDoc("ga", "Group A", "user-1", "Creator", "AAAAAA")
                members.getOrPut("ga") { mutableMapOf() }["user-1"] =
                    mutableMapOf("displayName" to "Creator", "joinedAt" to 1L)
                mirrors.getOrPut("user-1") { mutableMapOf() }["ga"] =
                    mutableMapOf("groupId" to "ga", "groupName" to "Group A", "code" to "AAAAAA")
                codes["AAAAAA"] = mutableMapOf("groupId" to "ga")
                createGroupDoc("gc", "Group C", "user-2", "Creator", "CCCCCC")
                members.getOrPut("gc") { mutableMapOf() }["user-2"] =
                    mutableMapOf("displayName" to "Creator", "joinedAt" to 1L)
                members.getOrPut("gc") { mutableMapOf() }["user-1"] =
                    mutableMapOf("displayName" to "Member", "joinedAt" to 2L)
                mirrors.getOrPut("user-2") { mutableMapOf() }["gc"] =
                    mutableMapOf("groupId" to "gc", "groupName" to "Group C", "code" to "CCCCCC")
                mirrors.getOrPut("user-1") { mutableMapOf() }["gc"] =
                    mutableMapOf("groupId" to "gc", "groupName" to "Group C", "code" to "CCCCCC")
                codes["CCCCCC"] = mutableMapOf("groupId" to "gc")
            }
            val remote = FakeAccountDeleteRemote(fakeGroups = fakeGroups, callLog = log)
            val user = mockUser("user-1")
            val manager = createManager(mockAuth(user), fakeGroups, remote)
            var onSuccessCalled = false

            manager.deleteAccount(
                onComplete = { onSuccessCalled = true },
                onError = {}
            )
            awaitDeleteCompletion { onSuccessCalled }

            assertTrue(onSuccessCalled)
            val cascadeIndex = log.indexOf("deleteGroupDocs:ga")
            val purgeIndex = log.indexOfFirst { it.startsWith("purge:") }
            assertTrue(cascadeIndex >= 0)
            assertTrue(purgeIndex > cascadeIndex)
        }

    @Test
    fun `deleteAccount aborts and keeps the account when the second group cascade fails`() =
        deleteTest {
            // B1: a partial failure aborts the deletion — the account
            // stays intact so the user can retry. The first group is
            // already deleted (no rollback — documented); the retry
            // then deletes the rest and returns Ok.
            val fakeGroups = FakeGroupRemoteGateway().apply {
                createGroupDoc("ga", "Group A", "user-1", "Creator", "AAAAAA")
                members.getOrPut("ga") { mutableMapOf() }["user-1"] =
                    mutableMapOf("displayName" to "Creator", "joinedAt" to 1L)
                mirrors.getOrPut("user-1") { mutableMapOf() }["ga"] =
                    mutableMapOf("groupId" to "ga", "groupName" to "Group A", "code" to "AAAAAA")
                codes["AAAAAA"] = mutableMapOf("groupId" to "ga")
                createGroupDoc("gb", "Group B", "user-1", "Creator", "BBBBBB")
                members.getOrPut("gb") { mutableMapOf() }["user-1"] =
                    mutableMapOf("displayName" to "Creator", "joinedAt" to 1L)
                mirrors.getOrPut("user-1") { mutableMapOf() }["gb"] =
                    mutableMapOf("groupId" to "gb", "groupName" to "Group B", "code" to "BBBBBB")
                codes["BBBBBB"] = mutableMapOf("groupId" to "gb")
                failDeleteGroupOnceForGroup = "gb"
            }
            val remote = FakeAccountDeleteRemote(fakeGroups = fakeGroups)
            val user = mockUser("user-1")
            val manager = createManager(mockAuth(user), fakeGroups, remote)
            var onErrorCalled = false
            var onSuccessCalled = false

            manager.deleteAccount(
                onComplete = { onSuccessCalled = true },
                onError = { onErrorCalled = true }
            )
            awaitDeleteCompletion { onSuccessCalled || onErrorCalled }

            assertTrue(onErrorCalled)
            assertFalse(onSuccessCalled)
            Mockito.verify(user, Mockito.never()).delete()
            // First group deleted, second still there, user doc intact.
            assertNull(fakeGroups.groups["ga"])
            assertTrue(fakeGroups.groups.containsKey("gb"))
            assertTrue(remote.userDocs.containsKey("user-1"))

            // Retry: now the cascade succeeds and the account is deleted.
            var retried = false
            manager.deleteAccount(
                onComplete = { retried = true },
                onError = {}
            )
            awaitDeleteCompletion { retried }
            assertTrue(retried)
            Mockito.verify(user).delete()
            assertNull(fakeGroups.groups["gb"])
        }
}
