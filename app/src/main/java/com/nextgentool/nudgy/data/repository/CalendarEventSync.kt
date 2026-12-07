package com.nextgentool.nudgy.data.repository

import android.content.Context
import android.util.Log
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Sprint 2-1 — the Firestore side of calendar sync, behind a seam.
 *
 * The repository's sync paths (Google import, export retry, deletes)
 * only ever need two awaited Firestore calls. The real implementation
 * below does exactly what the repository used to do inline. Tests
 * inject a fake so no Firestore client, network, or FirebaseApp is
 * ever touched on the JVM — and so the "same occurrence on two
 * devices → one Firestore doc" requirement is testable as a real
 * assertion (both devices' uploads must target the same doc id).
 *
 * startCloudSync's listener is NOT behind this seam: it is a
 * long-lived snapshot listener, not a per-call write, and no S2-1
 * test drives it.
 */
interface CalendarEventSync {
    /** Awaited upload of one event doc; true only when the write completed. */
    suspend fun uploadEventAwaited(userId: String, event: CalendarEventEntity): Boolean

    /** Awaited delete of one event doc; true only when the delete completed. */
    suspend fun deleteEventAwaited(userId: String, eventId: String): Boolean

    /**
     * D2 — awaited write of one event tombstone
     * (`users/{uid}/eventTombstones/{tombstoneId}`, where the id is the
     * deleted event's document id). True only when the write completed.
     * A tombstone means "this occurrence was deliberately deleted — a
     * later import must not resurrect it" (Google sync lag can
     * otherwise re-upload a doc another device just deleted).
     */
    suspend fun writeTombstoneAwaited(userId: String, tombstoneId: String, startEpochMillis: Long): Boolean

    /** D2 — awaited list of tombstones: document id → occurrence start. */
    suspend fun listTombstonesAwaited(userId: String): Map<String, Long>

    /** D2 — awaited delete of one tombstone (pruning); true on success. */
    suspend fun deleteTombstoneAwaited(userId: String, tombstoneId: String): Boolean
}

/**
 * D2 — the Firestore payload for one event, extracted so unit tests
 * can prove what goes to the cloud without a Firebase client.
 *
 * The device-specific provider row id (`googleCalendarEventId`) is
 * deliberately NOT in the payload: it is a per-device row id, and a
 * foreign id in a cloud doc is what let another device trust it as
 * its own provider key. The doc id (event.id) carries the
 * cross-device identity now (stable-key scheme).
 */
internal fun buildEventPayload(event: CalendarEventEntity): Map<String, Any> {
    val payload = hashMapOf<String, Any>(
        "id" to event.id,
        "userId" to event.userId,
        "title" to event.title,
        "startEpochMillis" to event.startEpochMillis,
        "endEpochMillis" to event.endEpochMillis,
        "eventType" to event.eventType,
        "isAllDay" to event.isAllDay,
        "updatedAt" to FieldValue.serverTimestamp()
    )
    if (event.locationOrLink != null) payload["locationOrLink"] = event.locationOrLink
    payload["isFromGoogleCalendar"] = event.isFromGoogleCalendar
    return payload
}

class RealCalendarEventSync(
    private val context: Context,
    private val scope: CoroutineScope
) : CalendarEventSync {

    /** Fire-and-forget wrapper for the ordinary call sites. */
    fun uploadEvent(userId: String, event: CalendarEventEntity) {
        scope.launch { uploadEventAwaited(userId, event) }
    }

    /** Fire-and-forget wrapper for the ordinary call sites. */
    fun deleteEvent(userId: String, eventId: String) {
        scope.launch { deleteEventAwaited(userId, eventId) }
    }

    override suspend fun uploadEventAwaited(userId: String, event: CalendarEventEntity): Boolean {
        if (userId == com.nextgentool.nudgy.auth.AuthManager.GUEST_USER_ID) return true
        return try {
            val dbId = context.getString(R.string.firestore_database_id)
            val firestore = FirebaseFirestore.getInstance(dbId)
            firestore.collection("users")
                .document(userId)
                .collection("events")
                .document(event.id)
                .set(buildEventPayload(event), SetOptions.merge())
                .await()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Sync event to Firestore failed: ${e.message}")
            false
        }
    }

    override suspend fun deleteEventAwaited(userId: String, eventId: String): Boolean {
        if (userId == com.nextgentool.nudgy.auth.AuthManager.GUEST_USER_ID) return true
        return try {
            val dbId = context.getString(R.string.firestore_database_id)
            val firestore = FirebaseFirestore.getInstance(dbId)
            firestore.collection("users")
                .document(userId)
                .collection("events")
                .document(eventId)
                .delete()
                .await()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Delete event from Firestore failed: ${e.message}")
            false
        }
    }

    override suspend fun writeTombstoneAwaited(userId: String, tombstoneId: String, startEpochMillis: Long): Boolean {
        if (userId == com.nextgentool.nudgy.auth.AuthManager.GUEST_USER_ID) return true
        return try {
            val dbId = context.getString(R.string.firestore_database_id)
            val firestore = FirebaseFirestore.getInstance(dbId)
            firestore.collection("users")
                .document(userId)
                .collection("eventTombstones")
                .document(tombstoneId)
                .set(
                    mapOf(
                        "startEpochMillis" to startEpochMillis,
                        "deletedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
                .await()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Write event tombstone failed: ${e.message}")
            false
        }
    }

    override suspend fun listTombstonesAwaited(userId: String): Map<String, Long> {
        if (userId == com.nextgentool.nudgy.auth.AuthManager.GUEST_USER_ID) return emptyMap()
        return try {
            val dbId = context.getString(R.string.firestore_database_id)
            val firestore = FirebaseFirestore.getInstance(dbId)
            val snapshot = firestore.collection("users")
                .document(userId)
                .collection("eventTombstones")
                .get()
                .await()
            // A tombstone without a start can never be pruned by the
            // sync-window rule — keep it rather than drop it.
            snapshot.documents.associate { it.id to (it.getLong("startEpochMillis") ?: Long.MAX_VALUE) }
        } catch (e: Exception) {
            Log.w(TAG, "List event tombstones failed: ${e.message}")
            emptyMap()
        }
    }

    override suspend fun deleteTombstoneAwaited(userId: String, tombstoneId: String): Boolean {
        if (userId == com.nextgentool.nudgy.auth.AuthManager.GUEST_USER_ID) return true
        return try {
            val dbId = context.getString(R.string.firestore_database_id)
            val firestore = FirebaseFirestore.getInstance(dbId)
            firestore.collection("users")
                .document(userId)
                .collection("eventTombstones")
                .document(tombstoneId)
                .delete()
                .await()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Delete event tombstone failed: ${e.message}")
            false
        }
    }

    companion object {
        private const val TAG = "CalendarEventSync"
    }
}
