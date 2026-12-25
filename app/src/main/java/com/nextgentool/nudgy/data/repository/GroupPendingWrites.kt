package com.nextgentool.nudgy.data.repository

import android.content.Context
import android.util.Log
import com.google.firebase.firestore.FieldValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Groups offline local-first — the durable pending-write outbox.
 *
 * Before this, every group content write awaited the Firestore server
 * ack BEFORE the local Room row was written. Offline, Firestore queues
 * the mutation in its own cache and the await simply never returns:
 * the task the creator just made never appeared in their own list and
 * no error ever surfaced.
 *
 * Now the order is reversed for content writes (group tasks/schedules,
 * edits, deletes, completion, notices, shared lists/items/comments,
 * activity): validate → write the local row → record the remote write
 * here → attempt the sync with a short wait budget. The entry stays
 * until the server acks; a failure (or a wait-budget timeout while
 * offline) leaves it pending with its attempt count + last error, the
 * UI shows the pending count with a retry, and the drain re-runs on
 * group-sync start, on every new write, and on manual retry.
 *
 * Idempotency: every entry targets a client-generated doc id and the
 * drain re-sends the same set/merge/delete against that id, so a retry
 * can never duplicate a doc. Notices/activity used to be `.add()`
 * (server-generated id — a retry would duplicate); they now write to a
 * client id too. The one non-idempotent payload, the completion
 * increment, is guarded in the gateway (read-check before increment).
 *
 * Storage is SharedPreferences JSON — the CalendarRepository
 * pending-delete/update precedent — so no Room migration is needed.
 * Payload values are plain types; the two Firestore sentinels the
 * repository uses (serverTimestamp, delete) are encoded as marker
 * objects and rebuilt fresh on every drain attempt.
 *
 * Deliberately NOT in the outbox: create/join/leave/delete group.
 * Those need server truth (join-code uniqueness, membership checks,
 * the delete cascade's rules reads) — a local-first group would be a
 * lie the next sync could not honour. They stay server-first and fail
 * visibly offline, as before.
 */
enum class GroupPendingOp {
    WRITE_ITEM,
    DELETE_ITEM,
    COMPLETION,
    NOTICE,
    ACTIVITY,
    WRITE_LIST,
    DELETE_LIST,
    WRITE_LIST_ITEM,
    DELETE_LIST_ITEM,
    WRITE_COMMENT,
    DELETE_COMMENT
}

/**
 * One queued remote write. [key] is deterministic per target so a
 * newer write to the same doc coalesces over the older queued one
 * (latest state wins — e.g. complete then reopen offline drains as
 * one reopen). [fields] is the plain-type payload (sentinels encoded,
 * see [encodePendingFields]).
 */
data class GroupPendingWrite(
    val key: String,
    val op: GroupPendingOp,
    val groupId: String,
    val listId: String? = null,
    val itemId: String? = null,
    val commentId: String? = null,
    val uid: String? = null,
    val completed: Boolean? = null,
    val merge: Boolean = false,
    val fields: Map<String, Any?> = emptyMap(),
    val createdAtEpochMillis: Long = System.currentTimeMillis(),
    val attempts: Int = 0,
    val lastError: String? = null
) {
    companion object {
        fun keyFor(
            op: GroupPendingOp,
            groupId: String,
            listId: String? = null,
            itemId: String? = null,
            commentId: String? = null,
            uid: String? = null,
            merge: Boolean = false,
            // Distinguishes merge payloads that touch different field
            // sets on the same doc (edit vs assign, done vs assign):
            // coalescing those over each other would silently drop
            // the earlier field set. Same-variant writes coalesce.
            variant: String = ""
        ): String = listOf(
            op.name, groupId, listId ?: "", itemId ?: "",
            commentId ?: "", uid ?: "", if (merge) "merge" else "set",
            variant
        ).joinToString("|")
    }
}

private const val PENDING_TAG = "GroupPendingWrites"
private const val MARKER_SERVER_TIMESTAMP = "__serverTimestamp"
private const val MARKER_DELETE = "__delete"

/**
 * Payload markers the repository uses instead of FieldValue sentinels
 * in outbox-bound payloads (FieldValue has no public type accessor, so
 * it cannot be serialized reliably). [decodePendingFields] mints the
 * real sentinel on every drain attempt.
 */
internal object PendingServerTimestamp
internal object PendingDelete

/** Encodes a repository payload (plain types + markers) for storage. */
internal fun encodePendingFields(fields: Map<String, Any>): Map<String, Any?> =
    fields.mapValues { (_, value) ->
        when (value) {
            PendingDelete -> mapOf(MARKER_DELETE to true)
            PendingServerTimestamp -> mapOf(MARKER_SERVER_TIMESTAMP to true)
            else -> value
        }
    }

/** Rebuilds a drain payload, minting fresh sentinels for the markers. */
internal fun decodePendingFields(fields: Map<String, Any?>): Map<String, Any> =
    fields.mapValues { (_, value) ->
        when {
            value is Map<*, *> && value.containsKey(MARKER_DELETE) ->
                FieldValue.delete()
            value is Map<*, *> && value.containsKey(MARKER_SERVER_TIMESTAMP) ->
                FieldValue.serverTimestamp()
            value is Number -> value.toLong()
            else -> value as Any
        }
    }

/**
 * The outbox store. All access is synchronized on the store instance;
 * the repository is the only writer. Reads are cheap (one prefs
 * string) and happen on IO threads.
 */
class GroupPendingWriteStore(context: Context) {

    private val prefs = context.getSharedPreferences(
        "nudgy_group_pending_writes", Context.MODE_PRIVATE
    )

    @Synchronized
    fun all(): List<GroupPendingWrite> {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                entryFromJson(array.optJSONObject(i))
            }.sortedBy { it.createdAtEpochMillis }
        } catch (e: Exception) {
            // A corrupt outbox must never crash a write path. The
            // local rows still exist; dropping the queue loses only
            // the not-yet-acked remote copies, and the pending banner
            // clearing is the visible signal.
            Log.w(PENDING_TAG, "Corrupt pending-writes outbox; dropping: ${e.message}")
            prefs.edit().remove(KEY_ENTRIES).apply()
            emptyList()
        }
    }

    /** Inserts or replaces (coalesces) one entry by key. Returns the stored list. */
    @Synchronized
    fun put(entry: GroupPendingWrite): List<GroupPendingWrite> {
        val next = all().filter { it.key != entry.key } + entry
        save(next)
        return next.sortedBy { it.createdAtEpochMillis }
    }

    @Synchronized
    fun remove(key: String): List<GroupPendingWrite> {
        val next = all().filter { it.key != key }
        save(next)
        return next
    }

    /** Drops every entry for one group (purge/delete/leave — the group is gone). */
    @Synchronized
    fun removeForGroup(groupId: String): List<GroupPendingWrite> {
        val next = all().filter { it.groupId != groupId }
        save(next)
        return next
    }

    @Synchronized
    fun clear(): List<GroupPendingWrite> {
        prefs.edit().remove(KEY_ENTRIES).apply()
        return emptyList()
    }

    private fun save(entries: List<GroupPendingWrite>) {
        val array = JSONArray()
        entries.forEach { array.put(entryToJson(it)) }
        prefs.edit().putString(KEY_ENTRIES, array.toString()).apply()
    }

    private fun entryToJson(entry: GroupPendingWrite): JSONObject = JSONObject().apply {
        put("key", entry.key)
        put("op", entry.op.name)
        put("groupId", entry.groupId)
        entry.listId?.let { put("listId", it) }
        entry.itemId?.let { put("itemId", it) }
        entry.commentId?.let { put("commentId", it) }
        entry.uid?.let { put("uid", it) }
        entry.completed?.let { put("completed", it) }
        put("merge", entry.merge)
        put("fields", fieldsToJson(entry.fields))
        put("createdAt", entry.createdAtEpochMillis)
        put("attempts", entry.attempts)
        entry.lastError?.let { put("lastError", it) }
    }

    private fun entryFromJson(json: JSONObject?): GroupPendingWrite? {
        if (json == null) return null
        val op = try {
            GroupPendingOp.valueOf(json.getString("op"))
        } catch (e: Exception) {
            return null
        }
        return GroupPendingWrite(
            key = json.getString("key"),
            op = op,
            groupId = json.getString("groupId"),
            listId = json.optString("listId").ifEmpty { null },
            itemId = json.optString("itemId").ifEmpty { null },
            commentId = json.optString("commentId").ifEmpty { null },
            uid = json.optString("uid").ifEmpty { null },
            completed = if (json.has("completed")) json.getBoolean("completed") else null,
            merge = json.optBoolean("merge", false),
            fields = fieldsFromJson(json.optJSONObject("fields")),
            createdAtEpochMillis = json.optLong("createdAt", 0L),
            attempts = json.optInt("attempts", 0),
            lastError = json.optString("lastError").ifEmpty { null }
        )
    }

    private fun fieldsToJson(fields: Map<String, Any?>): JSONObject {
        val json = JSONObject()
        for ((key, value) in fields) {
            when (value) {
                null -> json.put(key, JSONObject.NULL)
                is Map<*, *> -> json.put(key, JSONObject(value.mapKeys { it.key.toString() }))
                else -> json.put(key, value)
            }
        }
        return json
    }

    private fun fieldsFromJson(json: JSONObject?): Map<String, Any?> {
        if (json == null) return emptyMap()
        val fields = mutableMapOf<String, Any?>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            fields[key] = when (val value = json.get(key)) {
                JSONObject.NULL -> null
                is JSONObject -> {
                    val map = mutableMapOf<String, Any?>()
                    val inner = value.keys()
                    while (inner.hasNext()) {
                        val innerKey = inner.next()
                        map[innerKey] = value.get(innerKey)
                    }
                    map
                }
                else -> value
            }
        }
        return fields
    }

    private companion object {
        const val KEY_ENTRIES = "entries"
    }
}
