package com.nextgentool.nudgy.auth

import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.repository.FakeAccountDeleteRemote
import com.nextgentool.nudgy.data.repository.FakeGroupRemoteGateway
import com.nextgentool.nudgy.data.repository.GroupRepository
import kotlinx.coroutines.runBlocking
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * S3 PR-1 — AuthManager.deleteAccount against the [FakeAccountDeleteRemote]
 * seam + a real [GroupRepository] over [FakeGroupRemoteGateway] (no
 * FirebaseApp, no live project). The FirebaseAuth/FirebaseUser are
 * Mockito mocks: Robolectric runs no FirebaseApp, so the real auth is
 * always null there and the signed-in path could never run without
 * the authOverride seam.
 *
 * deleteAccount runs in AuthManager's own deleteScope
 * (Dispatchers.Main.immediate) on the REAL main dispatcher, and the
 * tests pump Robolectric's main looper until the onSuccess/onError
 * callback fires (see [awaitDeleteCompletion]) — the IO hops run on
 * real threads, so the wait loop interleaves looper pumps with a
 * short real sleep, the same drain trick CalendarSyncDedupTest uses.
 * An earlier version routed Main through a test dispatcher (the
 * SettingsViewModelTest vmTest pattern) and every test timed out —
 * the delete coroutine never ran under the test scheduler.
 */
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

    /**
     * Plain runBlocking — NO test Main dispatcher. deleteAccount runs
     * in AuthManager's own deleteScope (Dispatchers.Main.immediate),
     * and routing Main.immediate through a test dispatcher left the
     * delete coroutine stranded in run 1279 (all four tests timed out
     * at 10s even though the same repository call completes fine in
     * GroupRepositoryTest): the launch / Main resumptions never ran
     * under the test scheduler. With the real main dispatcher the
     * delete posts to Robolectric's main looper, which
     * [awaitDeleteCompletion] pumps. Real-IO hops run on real
     * threads, as in production.
     */
    private fun deleteTest(block: suspend () -> Unit) = runBlocking { block() }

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
            authOverride = auth,
            // S3 PR-1: the real CredentialManager binder has no
            // implementation under Robolectric — the success path
            // hung forever in CI (runs 1278-1282) at
            // clearCredentialState. No-op here; production runs the
            // real clear.
            clearCredentialStateOverride = {}
        )
    }

    /**
     * Seeds one group through the fake's own create path (group doc +
     * code doc + creator member doc + creator mirror). The mirror
     * carries groupId/groupName/code — exactly what
     * deleteOwnedGroupsAndClearTraces reads from it.
     */
    private suspend fun FakeGroupRemoteGateway.seedGroup(
        groupId: String,
        name: String,
        code: String,
        creatorId: String,
        creatorName: String
    ) {
        createGroupDocs(
            groupId,
            mapOf("name" to name, "creatorUid" to creatorId, "code" to code),
            code,
            mapOf("groupId" to groupId),
            mapOf("uid" to creatorId, "displayName" to creatorName),
            mapOf("groupId" to groupId, "groupName" to name, "code" to code)
        )
    }

    /** Seeds one non-creator member (member doc + mirror) in a group. */
    private suspend fun FakeGroupRemoteGateway.seedMember(
        groupId: String,
        name: String,
        code: String,
        userId: String,
        displayName: String
    ) {
        joinMemberDocs(
            groupId,
            userId,
            mapOf("uid" to userId, "displayName" to displayName),
            mapOf("groupId" to groupId, "groupName" to name, "code" to code)
        )
    }

    /**
     * Pumps Robolectric's main looper until [done] is true. The delete
     * coroutine lives on Dispatchers.Main.immediate (the real main
     * dispatcher now — see [deleteTest]), so its launch and every Main
     * resumption post to the paused main looper; idle() runs them on
     * this thread, and the short real sleep lets the IO hops land in
     * between. This also pumps the Task listener behind
     * user.delete().await(), which is registered on the main thread.
     */
    private fun awaitDeleteCompletion(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000L
        while (!done()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) break
            if (System.currentTimeMillis() > deadline) {
                error("deleteAccount did not complete within 10s")
            }
            Thread.sleep(50)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    // ------------------------------------------------------------ S3 PR-1: account deletion

    @Test
    fun `deleteAccount with groups cleans up own groups and traces in other groups`() =
        deleteTest {
            val fakeGroups = FakeGroupRemoteGateway()
            // Own group A (creator user-1) with a shared list,
            // item and comment, plus a second member.
            fakeGroups.seedGroup("ga", "Group A", "AAAAAA", "user-1", "Creator")
            fakeGroups.seedMember("ga", "Group A", "AAAAAA", "user-2", "Bob")
            fakeGroups.seedSharedList(
                "ga", "l-a",
                mapOf(
                    "name" to "Groceries", "createdByUid" to "user-1",
                    "createdByName" to "Creator"
                )
            )
            fakeGroups.seedSharedListItem(
                "ga", "l-a", "si-a",
                mapOf("text" to "Milk", "addedByUid" to "user-1", "addedByName" to "Creator")
            )
            fakeGroups.seedSharedListComment(
                "si-a", "c-a",
                mapOf("authorUid" to "user-1", "authorName" to "Creator", "text" to "Buy 2L")
            )
            // Own group B (creator user-1) with 501 activity docs.
            fakeGroups.seedGroup("gb", "Group B", "BBBBBB", "user-1", "Creator")
            repeat(501) { i ->
                fakeGroups.activity.getOrPut("gb") { mutableMapOf() }["a-$i"] = mutableMapOf(
                    "actorUid" to "user-1", "type" to "task_created",
                    "createdAt" to System.currentTimeMillis()
                )
            }
            // Other group C (creator user-2, user-1 joined):
            // user-1's traces — own comment, own list, own
            // completedBy.
            fakeGroups.seedGroup("gc", "Group C", "CCCCCC", "user-2", "Creator")
            fakeGroups.seedMember("gc", "Group C", "CCCCCC", "user-1", "Member")
            fakeGroups.seedSharedList(
                "gc", "l-mine",
                mapOf(
                    "name" to "My list", "createdByUid" to "user-1",
                    "createdByName" to "Member"
                )
            )
            fakeGroups.seedSharedListItem(
                "gc", "l-mine", "si-mine",
                mapOf("text" to "Eggs", "addedByUid" to "user-1", "addedByName" to "Member")
            )
            fakeGroups.seedSharedList(
                "gc", "l-theirs",
                mapOf(
                    "name" to "Their list", "createdByUid" to "user-2",
                    "createdByName" to "Creator"
                )
            )
            fakeGroups.seedSharedListItem(
                "gc", "l-theirs", "si-theirs",
                mapOf("text" to "Bread", "addedByUid" to "user-2", "addedByName" to "Creator")
            )
            fakeGroups.seedSharedListComment(
                "si-theirs", "c-mine",
                mapOf("authorUid" to "user-1", "authorName" to "Member", "text" to "Whole wheat")
            )
            fakeGroups.seedItem(
                "gc", "i-1",
                mapOf(
                    "kind" to "TASK", "title" to "Homework",
                    "completedBy" to listOf("user-1"), "completedCount" to 1L,
                    "updatedAt" to System.currentTimeMillis()
                )
            )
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
            // Other group: alive, other members intact — but user-1
            // is gone from it entirely: their member doc and mirror
            // are removed by the membership purge (step 2 of
            // deleteAccount — the brief's test 1 requires "own member
            // docs + mirrors gone in ALL groups"), and their traces
            // are gone too — own list deleted whole, the other's list
            // keeps only user-2's item, own comment and completedBy
            // swept.
            assertTrue(fakeGroups.groups.containsKey("gc"))
            assertTrue(fakeGroups.members["gc"]?.containsKey("user-2") == true)
            assertTrue(fakeGroups.mirrors["user-2"]?.containsKey("gc") == true)
            assertTrue(fakeGroups.members["gc"]?.containsKey("user-1") != true)
            assertNull(fakeGroups.mirrors["user-1"]?.get("gc"))
            assertNull(fakeGroups.sharedLists["gc"]?.get("l-mine"))
            assertTrue(fakeGroups.sharedLists["gc"]?.containsKey("l-theirs") == true)
            assertNull(fakeGroups.sharedItems["gc"]?.get("l-theirs")?.get("si-mine"))
            assertTrue(fakeGroups.sharedItems["gc"]?.get("l-theirs")?.containsKey("si-theirs") == true)
            assertTrue(fakeGroups.sharedComments["si-theirs"].isNullOrEmpty())
            val swept = fakeGroups.items["gc"]?.get("i-1")
            assertEquals(emptyList<String>(), swept?.get("completedBy"))
            // completedCount is written back as an Int by
            // completionToFields (List.size), so compare as a Number,
            // not as a Long — assertEquals(0L, ...) fails on the type.
            assertEquals(0L, (swept?.get("completedCount") as? Number)?.toLong())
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
            val fakeGroups = FakeGroupRemoteGateway()
            fakeGroups.seedGroup("ga", "Group A", "AAAAAA", "user-1", "Creator")
            fakeGroups.groups.remove("ga") // already gone in an earlier attempt
            fakeGroups.seedGroup("gb", "Group B", "BBBBBB", "user-1", "Creator")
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
            val fakeGroups = FakeGroupRemoteGateway()
            fakeGroups.callLog = log
            fakeGroups.seedGroup("ga", "Group A", "AAAAAA", "user-1", "Creator")
            fakeGroups.seedGroup("gc", "Group C", "CCCCCC", "user-2", "Creator")
            fakeGroups.seedMember("gc", "Group C", "CCCCCC", "user-1", "Member")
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
            val fakeGroups = FakeGroupRemoteGateway()
            fakeGroups.seedGroup("ga", "Group A", "AAAAAA", "user-1", "Creator")
            fakeGroups.seedGroup("gb", "Group B", "BBBBBB", "user-1", "Creator")
            fakeGroups.failDeleteGroupOnceForGroup = "gb"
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
    // ------------------------------------------------- group poll wiring
    // The hourly GroupPollWorker had a schedule() with no caller, so
    // background shared-list sync and notice summaries never ran.
    // AuthManager's auth-state listener now schedules on every
    // signed-in event; these tests capture that listener off the
    // mock FirebaseAuth and fire it, with the scheduler seam
    // counting calls (no WorkManager under Robolectric). The
    // KEEP/unique-work dedup itself is WorkManager's, proven by
    // GroupPollWorkerTest's request test + the unique name.

    /** A mock auth whose currentUser the test flips, capturing the listener. */
    private class CapturedAuth {
        var current: FirebaseUser? = null
        var listener: FirebaseAuth.AuthStateListener? = null
        val auth: FirebaseAuth = Mockito.mock(FirebaseAuth::class.java)

        init {
            Mockito.`when`(auth.currentUser).thenAnswer { current }
            Mockito.doAnswer { invocation ->
                listener = invocation.getArgument<FirebaseAuth.AuthStateListener>(0)
                null
            }.`when`(auth).addAuthStateListener(
                Mockito.any(FirebaseAuth.AuthStateListener::class.java)
            )
        }

        fun fire() {
            val captured = listener ?: error("AuthManager registered no auth-state listener")
            captured.onAuthStateChanged(auth)
        }
    }

    @Test
    fun `signed-in auth event schedules the group poll, repeat events re-schedule`() {
        val captured = CapturedAuth()
        var schedules = 0
        AuthManager(
            context,
            authOverride = captured.auth,
            groupPollSchedulerOverride = { schedules++ }
        )
        // Registration alone (mock never fires it) schedules nothing;
        // in production Firebase fires once on registration with the
        // returning user, which is the app-start schedule.
        assertEquals(0, schedules)

        captured.current = mockUser("user-1")
        captured.fire()
        assertEquals(1, schedules)

        // A repeat signed-in event (re-registration, account switch)
        // calls schedule again — enqueueUniquePeriodicWork(KEEP)
        // keeps exactly one poll, so this can never duplicate it.
        captured.fire()
        assertEquals(2, schedules)
    }

    @Test
    fun `signed-out auth event and guest mode never schedule the group poll`() {
        val captured = CapturedAuth()
        var schedules = 0
        val manager = AuthManager(
            context,
            authOverride = captured.auth,
            groupPollSchedulerOverride = { schedules++ }
        )

        captured.current = null
        captured.fire()
        assertEquals(0, schedules)

        manager.continueAsGuest()
        assertEquals(0, schedules)
    }
}
