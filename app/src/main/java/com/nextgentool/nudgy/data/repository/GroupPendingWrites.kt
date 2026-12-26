package com.nextgentool.nudgy.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
 * The outbox store — the ONE process-wide owner of pending-write
 * state (CodeRabbit Major, PR #293): the lock, the published flow,
 * the not-yet-locally-applied set and the inline-operation registry
 * are companion (static) state, so the Hilt-injected repository and
 * the instance [com.nextgentool.nudgy.work.GroupPollWorker]
 * constructs for itself observe and mutate exactly the same outbox.
 * Per-instance state let the worker's pending guard read a stale
 * empty list and overwrite/delete rows the UI had just queued.
 *
 * Every mutation runs under the shared lock, persists with a CHECKED
 * synchronous `commit()` (never `apply()` — its async disk write
 * could lose the entry in a process kill while Room kept the local
 * row, and group rows are invisible to personal sync), and publishes
 * the new list to [flow] inside the same lock, so an older mutation
 * can never overwrite a newer publication. A failed commit publishes
 * nothing and restores the previous in-memory value (Android applies
 * editor changes to the in-memory map BEFORE the disk write, so a
 * commit that returns false would otherwise leave the new value
 * readable — a phantom entry a later drain could send even though
 * its local application never ran): flow, memory and disk stay in
 * agreement, and [put] throws so the caller never reports a write
 * as durable when it is not.
 */
class GroupPendingWriteStore private constructor(
    private val prefs: SharedPreferences
) {

    constructor(context: Context) : this(
        context.getSharedPreferences(
            "nudgy_group_pending_writes", Context.MODE_PRIVATE
        )
    )

    init {
        // Re-read on construction: a process restart (or a fresh
        // worker instance) starts from the durable truth. Mutations
        // commit before publishing, so this can never lose an entry
        // another instance queued.
        synchronized(lock) { sharedFlow.value = readLocked() }
    }

    /** The shared pending list, oldest first — same flow for every instance. */
    val flow: StateFlow<List<GroupPendingWrite>> get() = sharedFlow

    /** Durable snapshot; also republishes so the flow can never lag disk. */
    fun all(): List<GroupPendingWrite> = synchronized(lock) {
        readLocked().also { sharedFlow.value = it }
    }

    private fun readLocked(): List<GroupPendingWrite> {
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
            prefs.edit().remove(KEY_ENTRIES).commit()
            emptyList()
        }
    }

    /**
     * Inserts or replaces (coalesces) one entry by key, durably.
     * [ready] = false holds the entry out of drains until
     * [markReady] — the local row is applied after enqueue, and a
     * background drain must not send the remote write before (or
     * without) its local application. Throws when the checked commit
     * fails: nothing was persisted or published.
     */
    fun put(entry: GroupPendingWrite, ready: Boolean = true): List<GroupPendingWrite> =
        synchronized(lock) {
            val next = (readLocked().filter { it.key != entry.key } + entry)
                .sortedBy { it.createdAtEpochMillis }
            check(saveLocked(next)) { "pending-write outbox commit failed" }
            if (ready) notReadyKeys.remove(entry.key) else notReadyKeys.add(entry.key)
            // Publish the parsed form: JSON round-trip widens/narrows
            // number types (Long 5000 -> Int 5000), and the ack
            // path's compare-and-remove must compare equal against
            // the stored entry or it would refuse forever.
            readLocked().also { sharedFlow.value = it }
        }

    /** Local application finished: the entry may drain now. */
    fun markReady(key: String) {
        synchronized(lock) { notReadyKeys.remove(key) }
    }

    /** True while [key]'s local application has not finished. */
    fun isReady(key: String): Boolean = synchronized(lock) { key !in notReadyKeys }

    fun remove(key: String): List<GroupPendingWrite> = synchronized(lock) {
        val current = readLocked()
        val next = current.filter { it.key != key }
        if (next.size == current.size) return@synchronized current
        if (!saveLocked(next)) return@synchronized current
        notReadyKeys.remove(key)
        readLocked().also { sharedFlow.value = it }
    }

    /**
     * Atomic compare-and-remove for the ack path: removes only if
     * the stored entry is still exactly [expected]. A newer coalesced
     * edit (or a concurrent clear) makes this return false and is
     * left untouched — it still needs its own ack.
     */
    fun removeIfEquals(expected: GroupPendingWrite): Boolean = synchronized(lock) {
        val current = readLocked()
        if (current.firstOrNull { it.key == expected.key } != expected) {
            return@synchronized false
        }
        val next = current.filter { it.key != expected.key }
        if (!saveLocked(next)) return@synchronized false
        notReadyKeys.remove(expected.key)
        sharedFlow.value = readLocked()
        true
    }

    /**
     * Atomic compare-and-update for the failure path: applies
     * [transform] only if the stored entry is still exactly
     * [expected], so a failure record can never overwrite a newer
     * edit or resurrect a cleared entry.
     */
    fun updateIfEquals(
        expected: GroupPendingWrite,
        transform: (GroupPendingWrite) -> GroupPendingWrite
    ): Boolean = synchronized(lock) {
        val current = readLocked()
        if (current.firstOrNull { it.key == expected.key } != expected) {
            return@synchronized false
        }
        val next = (current.filter { it.key != expected.key } + transform(expected))
            .sortedBy { it.createdAtEpochMillis }
        if (!saveLocked(next)) return@synchronized false
        sharedFlow.value = readLocked()
        true
    }

    /** Drops every entry for one group (purge/delete/leave — the group is gone). */
    fun removeForGroup(groupId: String): List<GroupPendingWrite> = synchronized(lock) {
        val current = readLocked()
        val next = current.filter { it.groupId != groupId }
        if (next.size == current.size) return@synchronized current
        if (!saveLocked(next)) return@synchronized current
        notReadyKeys.retainAll(next.map { it.key }.toSet())
        readLocked().also { sharedFlow.value = it }
    }

    fun clear(): List<GroupPendingWrite> = synchronized(lock) {
        val previous = prefs.getString(KEY_ENTRIES, null)
        if (!prefs.edit().remove(KEY_ENTRIES).commit()) {
            Log.w(PENDING_TAG, "pending-write outbox clear commit failed")
            restoreInMemory(previous)
            return@synchronized readLocked()
        }
        notReadyKeys.clear()
        sharedFlow.value = emptyList()
        emptyList()
    }

    /**
     * Checked synchronous persist. False = nothing changed anywhere:
     * the previous value is restored in memory too, because Android's
     * `commit()` updates the in-memory map before attempting the disk
     * write — without the restore, [readLocked] would keep returning
     * the uncommitted value and a drain could send an entry whose
     * local application never ran (or a later successful commit would
     * silently make it durable).
     */
    private fun saveLocked(entries: List<GroupPendingWrite>): Boolean {
        val previous = prefs.getString(KEY_ENTRIES, null)
        val array = JSONArray()
        entries.forEach { array.put(entryToJson(it)) }
        val ok = prefs.edit().putString(KEY_ENTRIES, array.toString()).commit()
        if (!ok) {
            Log.w(PENDING_TAG, "pending-write outbox commit failed")
            restoreInMemory(previous)
        }
        return ok
    }

    /**
     * Puts [previous] back into the in-memory map after a failed
     * commit. `apply()` updates memory synchronously; its queued disk
     * write rewrites the value disk already holds (the failed commit
     * never landed), and queued writes stay ordered ahead of any
     * later commit under this lock.
     */
    private fun restoreInMemory(previous: String?) {
        val editor = prefs.edit()
        if (previous == null) editor.remove(KEY_ENTRIES)
        else editor.putString(KEY_ENTRIES, previous)
        editor.apply()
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
                // Explicit JSONArray: JSONObject.put(String, Object)
                // stringifies a Collection on some org.json builds.
                is List<*> -> json.put(key, JSONArray(value))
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
                // List payloads (e.g. completedBy) must come back as
                // Lists: a raw JSONArray would go to Firestore as-is
                // on drain and never equals another parse.
                is JSONArray -> (0 until value.length()).map { i ->
                    when (val element = value.get(i)) {
                        JSONObject.NULL -> null
                        else -> element
                    }
                }
                else -> value
            }
        }
        return fields
    }

    companion object {
        private const val KEY_ENTRIES = "entries"

        // Process-wide outbox ownership (see class doc): every
        // repository instance shares this lock + flow.
        private val lock = Any()
        private val sharedFlow =
            MutableStateFlow<List<GroupPendingWrite>>(emptyList())
        private val notReadyKeys = mutableSetOf<String>()

        // Inline content operations in flight, by coroutine Job.
        // Sign-out invalidates them so a call that resumes after the
        // outbox clear cannot enqueue the previous account's writes
        // (its recordActivity follow-up runs in the same Job).
        private val inFlightJobs = mutableSetOf<Job>()
        private val invalidatedJobs = mutableSetOf<Job>()

        /** Test seam: a store over a caller-supplied prefs (commit-failure injection). */
        internal fun forTest(prefs: SharedPreferences): GroupPendingWriteStore =
            GroupPendingWriteStore(prefs)

        /**
         * Registers an inline operation. False = this Job was
         * invalidated by sign-out; the caller must not enqueue or
         * apply locally.
         */
        internal fun registerInline(job: Job?): Boolean {
            if (job == null) return true
            return synchronized(lock) {
                if (job in invalidatedJobs) false
                else {
                    inFlightJobs.add(job)
                    true
                }
            }
        }

        internal fun unregisterInline(job: Job?) {
            if (job == null) return
            synchronized(lock) { inFlightJobs.remove(job) }
        }

        internal fun isInvalidated(job: Job?): Boolean {
            if (job == null) return false
            return synchronized(lock) { job in invalidatedJobs }
        }

        /** Sign-out: every inline operation in flight is stale now. */
        internal fun invalidateInFlight() {
            synchronized(lock) {
                invalidatedJobs.addAll(inFlightJobs)
                // Completed jobs never enqueue again; drop them so
                // the set cannot grow across sign-outs.
                invalidatedJobs.retainAll { it.isActive }
            }
        }
    }
}
