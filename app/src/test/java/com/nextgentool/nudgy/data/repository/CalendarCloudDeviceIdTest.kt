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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
 * D2 — the device-id leak close (D2a) and the stable-key design (D2b).
 *
 * Same seams as CalendarSyncDedupTest: in-memory Room, fake provider
 * gateway and a recording Firestore seam. No Firebase client,
 * network, or real calendar is ever touched. The rules ban is proven
 * by diff read + Rules Playground cases (the Firestore emulator is
 * broken on this VM — PROVEN 2026-12-05, 503) — not by a test here.
 *
 * The user is a signed-in (non-guest) test id: the guest path
 * early-returns before the Firestore seam, which would hide the
 * upload/delete/tombstone assertions.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CalendarCloudDeviceIdTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var provider: FakeCalendarProviderGateway
    private lateinit var fakeSync: FakeCalendarEventSync
    private lateinit var repository: CalendarRepository
    private lateinit var taskRepository: TaskRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        org.robolectric.Shadows.shadowOf(context as android.app.Application)
            .grantPermissions(
                android.Manifest.permission.READ_CALENDAR,
                android.Manifest.permission.WRITE_CALENDAR
            )
        context.getSharedPreferences("nudgy_auth_prefs", Context.MODE_PRIVATE)
            .edit().putString("active_user_id", TEST_USER_ID).apply()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        provider = FakeCalendarProviderGateway()
        fakeSync = FakeCalendarEventSync()
        repository = CalendarRepository(context, db, fakeSync, provider)
        taskRepository = TaskRepository(context, db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private val userId get() = taskRepository.currentUserId()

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

    /** The repository fires Firestore uploads/deletes/tombstones from
     *  its own IO scope, so tests that assert on the fake must wait. */
    private fun awaitCondition(message: String, timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(50)
        }
        assertTrue(message, condition())
    }

    private fun linkedEntity(id: String, start: Long, googleEventId: Long? = 42L, uid: String? = "sync-42") =
        CalendarEventEntity(
            id = id, userId = userId, title = "Design review",
            startEpochMillis = start, endEpochMillis = start + 60 * 60 * 1000L,
            locationOrLink = "Google Calendar",
            googleCalendarEventId = googleEventId,
            isFromGoogleCalendar = googleEventId != null,
            googleEventUid = uid
        )

    /** A mocked ADDED/MODIFIED cloud doc. A field absent from [fields]
     *  reads as null — exactly what a payload without that field does. */
    private fun cloudChange(documentId: String, type: DocumentChange.Type, fields: Map<String, Any?>): DocumentChange {
        val doc = Mockito.mock(QueryDocumentSnapshot::class.java)
        Mockito.`when`(doc.id).thenReturn(documentId)
        Mockito.`when`(doc.getString("title")).thenReturn(fields["title"] as? String)
        Mockito.`when`(doc.getLong("startEpochMillis")).thenReturn(fields["startEpochMillis"] as? Long)
        Mockito.`when`(doc.getLong("endEpochMillis")).thenReturn(fields["endEpochMillis"] as? Long)
        Mockito.`when`(doc.getString("locationOrLink")).thenReturn(fields["locationOrLink"] as? String)
        Mockito.`when`(doc.getString("eventType")).thenReturn(fields["eventType"] as? String)
        Mockito.`when`(doc.getBoolean("isAllDay")).thenReturn(fields["isAllDay"] as? Boolean)
        Mockito.`when`(doc.getLong("googleCalendarEventId")).thenReturn(fields["googleCalendarEventId"] as? Long)
        Mockito.`when`(doc.getBoolean("isFromGoogleCalendar")).thenReturn(fields["isFromGoogleCalendar"] as? Boolean)
        val dc = Mockito.mock(DocumentChange::class.java)
        Mockito.`when`(dc.type).thenReturn(type)
        Mockito.`when`(dc.document).thenReturn(doc)
        return dc
    }

    // ------------------------------------------------------------ D2a: payload

    @Test
    fun `payload_hasNoGoogleCalendarEventId_whenLinked`() {
        val payload = buildEventPayload(linkedEntity("e-1", 1000L, googleEventId = 42L))
        assertFalse(payload.containsKey("googleCalendarEventId"))
        assertEquals("e-1", payload["id"])
    }

    @Test
    fun `payload_hasNoGoogleCalendarEventId_whenUnlinked`() {
        val payload = buildEventPayload(linkedEntity("e-1", 1000L, googleEventId = null, uid = null))
        assertFalse(payload.containsKey("googleCalendarEventId"))
    }

    @Test
    fun `payload_keepsAllOtherFields`() {
        val withLocation = buildEventPayload(linkedEntity("e-1", 1000L))
        assertEquals("Design review", withLocation["title"])
        assertEquals(1000L, withLocation["startEpochMillis"])
        assertEquals(1000L + 60 * 60 * 1000L, withLocation["endEpochMillis"])
        assertEquals("MEETING", withLocation["eventType"])
        assertEquals(false, withLocation["isAllDay"])
        assertEquals(true, withLocation["isFromGoogleCalendar"])
        assertEquals("Google Calendar", withLocation["locationOrLink"])
        assertTrue(withLocation.containsKey("updatedAt"))
        val withoutLocation = buildEventPayload(
            linkedEntity("e-2", 2000L).copy(locationOrLink = null)
        )
        assertFalse(withoutLocation.containsKey("locationOrLink"))
    }

    // ------------------------------------------------------------ D2a: cloud handler

    @Test
    fun `cloudAdded_ignoresForeignGoogleId`() = runTest {
        val start = tomorrowAt(10)
        db.calendarDao().insertEvent(linkedEntity("row-1", start))
        val change = cloudChange(
            "row-1", DocumentChange.Type.ADDED,
            mapOf(
                "title" to "Changed title",
                "startEpochMillis" to start,
                "endEpochMillis" to start + 60 * 60 * 1000L,
                "eventType" to "MEETING",
                "isAllDay" to false,
                // A foreign device's provider row id in the payload.
                "googleCalendarEventId" to 9999L
            )
        )
        repository.applyCloudDocumentChanges(listOf(change), TEST_USER_ID)
        val row = db.calendarDao().getEventById("row-1")
        assertEquals("Changed title", row?.title)
        // The foreign id must NOT overwrite the local link.
        assertEquals(42L, row?.googleCalendarEventId)
    }

    @Test
    fun `cloudAdded_preservesLocalLinkWhenPayloadHasNoId`() = runTest {
        val start = tomorrowAt(10)
        db.calendarDao().insertEvent(linkedEntity("row-1", start))
        val change = cloudChange(
            "row-1", DocumentChange.Type.ADDED,
            mapOf(
                "title" to "Design review",
                "startEpochMillis" to start,
                "endEpochMillis" to start + 60 * 60 * 1000L,
                "eventType" to "MEETING",
                "isAllDay" to false
                // No googleCalendarEventId field at all (older payload).
            )
        )
        repository.applyCloudDocumentChanges(listOf(change), TEST_USER_ID)
        val row = db.calendarDao().getEventById("row-1")
        // The :1089 guard: a payload without the link must not unlink
        // the local row — otherwise the export retry would duplicate
        // it in Google Calendar.
        assertEquals(42L, row?.googleCalendarEventId)
        assertTrue(row?.isFromGoogleCalendar == true)
    }

    @Test
    fun `cloudAdded_doesNotLinkUnlinkedRowFromForeignId`() = runTest {
        val start = tomorrowAt(10)
        db.calendarDao().insertEvent(linkedEntity("row-1", start, googleEventId = null, uid = null))
        val change = cloudChange(
            "row-1", DocumentChange.Type.ADDED,
            mapOf(
                "title" to "Design review",
                "startEpochMillis" to start,
                "endEpochMillis" to start + 60 * 60 * 1000L,
                "eventType" to "MEETING",
                "isAllDay" to false,
                "googleCalendarEventId" to 9999L
            )
        )
        repository.applyCloudDocumentChanges(listOf(change), TEST_USER_ID)
        val row = db.calendarDao().getEventById("row-1")
        assertNull(row?.googleCalendarEventId)
        assertFalse(row?.isFromGoogleCalendar == true)
    }

    @Test
    fun `cloudModified_ignoresForeignGoogleId`() = runTest {
        val start = tomorrowAt(10)
        db.calendarDao().insertEvent(linkedEntity("row-1", start))
        val change = cloudChange(
            "row-1", DocumentChange.Type.MODIFIED,
            mapOf(
                "title" to "Design review",
                "startEpochMillis" to start,
                "endEpochMillis" to start + 60 * 60 * 1000L,
                "eventType" to "MEETING",
                "isAllDay" to false,
                "googleCalendarEventId" to 9999L
            )
        )
        repository.applyCloudDocumentChanges(listOf(change), TEST_USER_ID)
        assertEquals(42L, db.calendarDao().getEventById("row-1")?.googleCalendarEventId)
    }

    // ------------------------------------------------------------ D2b: stable key

    @Test
    fun `resolveStableKey_prefersSyncId_thenUid_thenComposite`() {
        val start = tomorrowAt(10)
        val end = start + 60 * 60 * 1000L
        assertEquals("sync-42", resolveStableKey("sync-42", "uid-42@google.com", "Design review", start, end, "com.google"))
        assertEquals("uid-42@google.com", resolveStableKey(null, "uid-42@google.com", "Design review", start, end, "com.google"))
        assertEquals("uid-42@google.com", resolveStableKey("", "uid-42@google.com", "Design review", start, end, "com.google"))
        val composite = resolveStableKey(null, null, "Design review", start, end, "com.google")
        assertTrue(composite.startsWith("cmp-"))
        assertEquals(composite, resolveStableKey(null, null, "Design review", start, end, "com.google"))
        assertNotEquals(composite, resolveStableKey(null, null, "Other title", start, end, "com.google"))
    }

    @Test
    fun `docId_usesStableKey_andSanitizesSlashes`() {
        assertEquals("gcal-sync-42-1000", googleImportIdForStableKey("sync-42", 1000L))
        assertEquals("gcal-cmp-abcdef0123456789-1000", googleImportIdForStableKey("cmp-abcdef0123456789", 1000L))
        assertEquals("gcal-a-b-1000", googleImportIdForStableKey("a/b", 1000L))
        assertTrue(isOldSchemeDocId("gcal-42-1000"))
        assertFalse(isOldSchemeDocId("gcal-sync-42-1000"))
        assertFalse(isOldSchemeDocId("gcal-cmp-abcdef0123456789-1000"))
        assertFalse(isOldSchemeDocId("uuid-a"))
    }

    @Test
    fun `gateway_exposesStableKeyFields`() {
        val start = tomorrowAt(10)
        provider.addEvent(
            FakeGoogleEvent(
                id = 42L, title = "Design review", start = start, end = start + 60 * 60 * 1000L,
                syncId = "sync-42", uid2445 = "uid-42@google.com"
            )
        )
        val instances = provider.queryInstances(start - 1000L, start + 1000L)
        assertEquals(1, instances.size)
        assertEquals("sync-42", instances.single().syncId)
        assertEquals("uid-42@google.com", instances.single().uid2445)
    }

    @Test
    fun `import_usesStableKeyDocId`() = runTest {
        val start = tomorrowAt(10)
        provider.addEvent(
            FakeGoogleEvent(id = 42L, title = "Design review", start = start, end = start + 60 * 60 * 1000L, syncId = "sync-42")
        )
        assertEquals(1, repository.syncGoogleCalendar(userId))
        val row = db.calendarDao().getAllEventsOnce(userId).single()
        assertEquals(googleImportIdForStableKey("sync-42", start), row.id)
        assertEquals("sync-42", row.googleEventUid)
        assertEquals(42L, row.googleCalendarEventId)
        awaitCondition("expected the stable-key doc to be uploaded") {
            fakeSync.uploads.any { it.id == googleImportIdForStableKey("sync-42", start) }
        }
    }

    @Test
    fun `legacyRow_isHealedToStableKeyId_onSync`() = runTest {
        val start = tomorrowAt(10)
        val oldId = googleImportId(42L, start)
        db.calendarDao().insertEvent(
            CalendarEventEntity(
                id = oldId, userId = userId, title = "Design review",
                startEpochMillis = start, endEpochMillis = start + 60 * 60 * 1000L,
                locationOrLink = "Google Calendar",
                googleCalendarEventId = 42L, isFromGoogleCalendar = true,
                googleEventUid = null
            )
        )
        provider.addEvent(
            FakeGoogleEvent(id = 42L, title = "Design review", start = start, end = start + 60 * 60 * 1000L, syncId = "sync-42")
        )
        repository.syncGoogleCalendar(userId)
        val rows = db.calendarDao().getAllEventsOnce(userId)
        assertEquals(1, rows.size)
        assertEquals(googleImportIdForStableKey("sync-42", start), rows.single().id)
        assertEquals("sync-42", rows.single().googleEventUid)
        assertEquals(42L, rows.single().googleCalendarEventId)
        awaitCondition("expected the old doc to be deleted") { fakeSync.deletes.contains(oldId) }
        awaitCondition("expected the healed row to be uploaded") {
            fakeSync.uploads.any { it.id == googleImportIdForStableKey("sync-42", start) }
        }
        awaitCondition("expected the old doc to be tombstoned") { fakeSync.tombstones.containsKey(oldId) }
        // A second sync changes nothing — the heal is one-shot.
        repository.syncGoogleCalendar(userId)
        assertEquals(1, db.calendarDao().getAllEventsOnce(userId).size)
    }

    @Test
    fun `twoDevices_sameSyncId_differentRowIds_shareOneDoc`() = runTest {
        val start = tomorrowAt(10)
        // Device A sees the event under provider row id 42.
        provider.addEvent(
            FakeGoogleEvent(id = 42L, title = "Design review", start = start, end = start + 60 * 60 * 1000L, syncId = "sync-42")
        )
        // Device B sees the SAME event under a different provider row
        // id (777) — its own device-local numbering.
        val providerB = FakeCalendarProviderGateway()
        providerB.addEvent(
            FakeGoogleEvent(id = 777L, title = "Design review", start = start, end = start + 60 * 60 * 1000L, syncId = "sync-42")
        )
        val dbB = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val fakeSyncB = FakeCalendarEventSync()
        val repositoryB = CalendarRepository(context, dbB, fakeSyncB, providerB)
        try {
            repository.syncGoogleCalendar(userId)
            repositoryB.syncGoogleCalendar(userId)
            awaitCondition("device A upload") { fakeSync.uploads.size == 1 }
            awaitCondition("device B upload") { fakeSyncB.uploads.size == 1 }
            val docA = fakeSync.uploads.single().id
            val docB = fakeSyncB.uploads.single().id
            assertEquals(googleImportIdForStableKey("sync-42", start), docA)
            assertEquals(docA, docB)
            assertEquals(777L, dbB.calendarDao().getAllEventsOnce(userId).single().googleCalendarEventId)
        } finally {
            dbB.close()
        }
    }

    // ------------------------------------------------------------ D2b: tombstone

    @Test
    fun `tombstone_blocksReimport`() = runTest {
        val start = tomorrowAt(10)
        val docId = googleImportIdForStableKey("sync-42", start)
        // Another device deleted this occurrence; the tombstone is
        // already in the cloud before this sync starts.
        fakeSync.tombstones[docId] = start
        provider.addEvent(
            FakeGoogleEvent(id = 42L, title = "Design review", start = start, end = start + 60 * 60 * 1000L, syncId = "sync-42")
        )
        assertEquals(0, repository.syncGoogleCalendar(userId))
        assertTrue(db.calendarDao().getAllEventsOnce(userId).isEmpty())
        assertTrue(fakeSync.uploads.isEmpty())
    }

    @Test
    fun `tombstone_writtenWhenReconcileDeletes`() = runTest {
        val start = tomorrowAt(10)
        val docId = googleImportIdForStableKey("sync-42", start)
        provider.addEvent(
            FakeGoogleEvent(id = 42L, title = "Design review", start = start, end = start + 60 * 60 * 1000L, syncId = "sync-42")
        )
        repository.syncGoogleCalendar(userId)
        assertEquals(1, db.calendarDao().getAllEventsOnce(userId).size)
        provider.removeEvent(42L)
        repository.syncGoogleCalendar(userId)
        assertEquals(0, db.calendarDao().getAllEventsOnce(userId).size)
        awaitCondition("expected the doc to be deleted") { fakeSync.deletes.contains(docId) }
        awaitCondition("expected the tombstone to be written") { fakeSync.tombstones[docId] == start }
    }

    @Test
    fun `tombstone_blocksCloudListenerReinsert`() = runTest {
        val start = tomorrowAt(10)
        val change = cloudChange(
            "row-1", DocumentChange.Type.ADDED,
            mapOf(
                "title" to "Design review",
                "startEpochMillis" to start,
                "endEpochMillis" to start + 60 * 60 * 1000L,
                "eventType" to "MEETING",
                "isAllDay" to false
            )
        )
        repository.applyCloudDocumentChanges(listOf(change), TEST_USER_ID, tombstonedDocIds = setOf("row-1"))
        assertNull(db.calendarDao().getEventById("row-1"))
        // Control: the same change without a tombstone inserts the row.
        repository.applyCloudDocumentChanges(listOf(change), TEST_USER_ID)
        assertEquals("Design review", db.calendarDao().getEventById("row-1")?.title)
    }

    @Test
    fun `tombstone_prunedAfterSyncWindowPasses`() = runTest {
        val start = tomorrowAt(10)
        // A tombstone whose occurrence is older than the 7-day window
        // can never be re-imported — the sync prunes it.
        val oldStart = System.currentTimeMillis() - (8 * 24 * 60 * 60 * 1000L)
        fakeSync.tombstones["gcal-sync-old-1"] = oldStart
        // A live tombstone must survive the same sync.
        fakeSync.tombstones["gcal-sync-live-1"] = start
        repository.syncGoogleCalendar(userId)
        awaitCondition("expected the expired tombstone to be pruned") {
            fakeSync.deletedTombstones.contains("gcal-sync-old-1")
        }
        assertTrue(fakeSync.tombstones.containsKey("gcal-sync-live-1"))
        assertFalse(fakeSync.deletedTombstones.contains("gcal-sync-live-1"))
    }

    // ------------------------------------------------------------ D2b: sweep

    @Test
    fun `sweep_deletesOnlySupersededOldSchemeDoc`() = runTest {
        val start = tomorrowAt(10)
        val oldId = googleImportId(42L, start)
        val newId = googleImportIdForStableKey("sync-42", start)
        db.calendarDao().insertEvent(linkedEntity(oldId, start, googleEventId = 42L, uid = null))
        db.calendarDao().insertEvent(linkedEntity(newId, start, googleEventId = 42L, uid = "sync-42"))
        // Precondition for the sweep to be the actor (not the dedup
        // sweep): the dedup flag was already consumed by an earlier
        // build's sync, while the old-scheme sweep has not run yet.
        // No provider event: the import must not heal/merge first.
        context.getSharedPreferences("nudgy_sync_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean("gcal_dedup_sweep_done_$TEST_USER_ID", true).apply()
        repository.syncGoogleCalendar(userId)
        val rows = db.calendarDao().getAllEventsOnce(userId)
        assertEquals(1, rows.size)
        assertEquals(newId, rows.single().id)
        awaitCondition("expected the superseded old doc to be deleted") {
            fakeSync.deletes.contains(oldId)
        }
        // The sweep is one-shot: a second sync deletes nothing more.
        // (The provider event is seeded for the second sync so the
        // surviving row is not stale-reconciled away — with an empty
        // provider and hasSyncedBefore set, reconcile would delete it,
        // which is correct behaviour, not a sweep failure.)
        val deletesAfterFirst = fakeSync.deletes.size
        provider.addEvent(
            FakeGoogleEvent(id = 42L, title = "Design review", start = start, end = start + 60 * 60 * 1000L, syncId = "sync-42")
        )
        repository.syncGoogleCalendar(userId)
        assertEquals(deletesAfterFirst, fakeSync.deletes.size)
        assertEquals(1, db.calendarDao().getAllEventsOnce(userId).size)
    }

    // ------------------------------------------------------------ D2b: restore

    @Test
    fun `restore_nullsForeignRowId_whenStableKeyPresent`() = runTest {
        val start = tomorrowAt(10)
        val counts = repository.restoreEvents(
            listOf(linkedEntity("e-1", start, googleEventId = 42L, uid = "sync-42"))
        )
        assertEquals(1, counts.inserted)
        val row = db.calendarDao().getEventById("e-1")
        // Another device's provider row id must not be trusted here.
        assertNull(row?.googleCalendarEventId)
        assertEquals("sync-42", row?.googleEventUid)
    }

    @Test
    fun `restore_keepsRowId_whenNoStableKey`() = runTest {
        val start = tomorrowAt(10)
        val counts = repository.restoreEvents(
            listOf(linkedEntity("e-1", start, googleEventId = 42L, uid = null))
        )
        assertEquals(1, counts.inserted)
        val row = db.calendarDao().getEventById("e-1")
        assertEquals(42L, row?.googleCalendarEventId)
        assertNull(row?.googleEventUid)
    }
}
