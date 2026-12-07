package com.nextgentool.nudgy.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.QueryDocumentSnapshot
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * D1 — a cloud document removal must NEVER delete the user's real
 * Google Calendar event. The REMOVED handler used to mirror
 * deleteEvent (C14(b)): a local row carrying a Google id caused the
 * provider event — a recurring event's whole series — to be deleted.
 * The listener is dead today (nothing calls startCloudSync), so these
 * tests drive the extracted applyCloudDocumentChanges directly; the
 * only production caller of deleteGoogleEventById left is the user's
 * own deleteEvent, pinned below as a merge blocker.
 *
 * Same seams as CalendarSyncDedupTest: in-memory Room, fake provider
 * gateway (deleteAttempts counts every provider delete) and a
 * recording Firestore seam. No Firebase client, network, or real
 * calendar is ever touched.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CalendarCloudRemovedTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var provider: FakeCalendarProviderGateway
    private lateinit var fakeSync: FakeCalendarEventSync
    private lateinit var repository: CalendarRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // Round 8 of the sync tests proved Robolectric does NOT grant
        // calendar permissions by default, so the provider delete in
        // deleteEvent would return 0 at the permission check and the
        // gateway would never be reached. Grant them explicitly — the
        // production permission checks are unchanged.
        org.robolectric.Shadows.shadowOf(context as android.app.Application)
            .grantPermissions(
                android.Manifest.permission.READ_CALENDAR,
                android.Manifest.permission.WRITE_CALENDAR
            )
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        provider = FakeCalendarProviderGateway()
        fakeSync = FakeCalendarEventSync()
        repository = CalendarRepository(context, db, fakeSync, provider)
    }

    @After
    fun tearDown() {
        db.close()
    }

    companion object {
        private const val TEST_USER_ID = "test-user-1"
    }

    private fun tomorrowAt(hour: Int, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            add(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    /** The repository fires Firestore deletes from its own IO scope,
     *  so tests that assert on the fake must wait for them. */
    private fun awaitCondition(message: String, timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(50)
        }
        assertTrue(message, condition())
    }

    private suspend fun seedRow(id: String, googleEventId: Long?, groupId: String? = null) {
        val start = tomorrowAt(10)
        db.calendarDao().insertEvent(
            CalendarEventEntity(
                id = id, userId = TEST_USER_ID, title = "Design review",
                startEpochMillis = start, endEpochMillis = start + 60 * 60 * 1000L,
                googleCalendarEventId = googleEventId,
                isFromGoogleCalendar = googleEventId != null,
                groupId = groupId
            )
        )
    }

    private fun removedChange(documentId: String): DocumentChange {
        val doc = Mockito.mock(QueryDocumentSnapshot::class.java)
        Mockito.`when`(doc.id).thenReturn(documentId)
        val dc = Mockito.mock(DocumentChange::class.java)
        Mockito.`when`(dc.type).thenReturn(DocumentChange.Type.REMOVED)
        Mockito.`when`(dc.document).thenReturn(doc)
        return dc
    }

    // ------------------------------------------------------------ D1: REMOVED

    @Test
    fun `cloudRemoved_doesNotDeleteGoogleEvent`() = runTest {
        val start = tomorrowAt(10)
        provider.addEvent(
            FakeGoogleEvent(id = 100L, title = "Design review", start = start, end = start + 60 * 60 * 1000L)
        )
        seedRow("row-1", 100L)
        repository.applyCloudDocumentChanges(listOf(removedChange("row-1")), TEST_USER_ID)
        // The Google event was never touched — this is the D1 assertion.
        assertEquals(0, provider.deleteAttempts)
        assertEquals(0, provider.deleteSuccesses)
        // The local mirror row is gone, and no Firestore delete was fired.
        assertNull(db.calendarDao().getEventByIdForUser(TEST_USER_ID, "row-1"))
        assertTrue(fakeSync.deletes.isEmpty())
        // The Google event itself is still there.
        assertNotNull(provider.eventById(100L))
    }

    @Test
    fun `cloudRemoved_deletesLocalRowOnly`() = runTest {
        seedRow("row-1", 100L)
        repository.applyCloudDocumentChanges(listOf(removedChange("row-1")), TEST_USER_ID)
        assertNull(db.calendarDao().getEventByIdForUser(TEST_USER_ID, "row-1"))
        assertEquals(0, provider.deleteAttempts)
    }

    @Test
    fun `cloudRemoved_groupRowUntouched`() = runTest {
        val start = tomorrowAt(10)
        provider.addEvent(
            FakeGoogleEvent(id = 100L, title = "Class schedule", start = start, end = start + 60 * 60 * 1000L)
        )
        seedRow("group-row", 100L, groupId = "group-1")
        repository.applyCloudDocumentChanges(listOf(removedChange("group-row")), TEST_USER_ID)
        // The group-row guard: a personal-doc delete must never remove
        // a group row sharing the id.
        assertNotNull(db.calendarDao().getEventByIdForUser(TEST_USER_ID, "group-row"))
        assertEquals(0, provider.deleteAttempts)
    }

    @Test
    fun `cloudRemoved_unlinkedRowDeletesLocally`() = runTest {
        seedRow("local-only", null)
        repository.applyCloudDocumentChanges(listOf(removedChange("local-only")), TEST_USER_ID)
        assertNull(db.calendarDao().getEventByIdForUser(TEST_USER_ID, "local-only"))
        assertEquals(0, provider.deleteAttempts)
    }

    // ------------------------------------------------------------ regression pin: user delete

    @Test
    fun `userDeleteEvent_stillDeletesGoogleEvent`() = runTest {
        val start = tomorrowAt(10)
        provider.addEvent(
            FakeGoogleEvent(id = 100L, title = "Design review", start = start, end = start + 60 * 60 * 1000L)
        )
        seedRow("row-1", 100L)
        repository.deleteEvent("row-1", TEST_USER_ID)
        assertEquals(0, db.calendarDao().getAllEventsOnce(TEST_USER_ID).size)
        assertEquals(1, provider.deleteAttempts)
        assertEquals(1, provider.deleteSuccesses)
        assertNull(provider.eventById(100L))
        awaitCondition("expected the Firestore doc to be deleted") {
            fakeSync.deletes.contains("row-1")
        }
    }

    @Test
    fun `deleteEvent on a group row deletes locally only`() = runTest {
        val start = tomorrowAt(10)
        provider.addEvent(
            FakeGoogleEvent(id = 100L, title = "Class schedule", start = start, end = start + 60 * 60 * 1000L)
        )
        seedRow("group-row", 100L, groupId = "group-1")
        repository.deleteEvent("group-row", TEST_USER_ID)
        assertNull(db.calendarDao().getEventByIdForUser(TEST_USER_ID, "group-row"))
        assertEquals(0, provider.deleteAttempts)
        assertTrue(fakeSync.deletes.isEmpty())
        assertNotNull(provider.eventById(100L))
    }

    // ------------------------------------------------------------ stale reconcile

    @Test
    fun `staleReconcile_doesNotDeleteGoogleEvent`() = runTest {
        val start = tomorrowAt(10)
        provider.addEvent(
            FakeGoogleEvent(id = 42L, title = "Design review", start = start, end = start + 60 * 60 * 1000L, syncId = "sync-42")
        )
        assertEquals(1, repository.syncGoogleCalendar(TEST_USER_ID))
        assertEquals(1, db.calendarDao().getAllEventsOnce(TEST_USER_ID).size)
        // The occurrence is deleted in Google Calendar.
        provider.removeEvent(42L)
        repository.syncGoogleCalendar(TEST_USER_ID)
        // Local row + cloud doc are gone (reconcile), but the provider
        // was never asked to delete anything — there is nothing left
        // to delete.
        assertEquals(0, db.calendarDao().getAllEventsOnce(TEST_USER_ID).size)
        assertEquals(0, provider.deleteAttempts)
        awaitCondition("expected the Firestore doc to be deleted") {
            fakeSync.deletes.contains(googleImportIdForStableKey("sync-42", start))
        }
    }
}
