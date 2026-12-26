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
    // The account that queued this write. A drain may only send an
    // entry under its owner's session: if the sign-out clear commit
    // fails, the retained entries stay isolated from the next
    // account instead of draining under it (CodeRabbit Major,
    // PR #295). Null only on entries queued before this field
    // existed — those keep the old drain-under-active-session
    // behaviour so an app update cannot strand legit pending work.
    val ownerUid: String? = null,
    // Durable local-apply acceptance. Entries are stored
    // ready=false and promoted (a checked commit) only after the
    // local row applied; an entry whose local apply failed and
    // whose compensating removal also failed therefore stays
    // ready=false on disk and can never replay after a restart
    // (CodeRabbit Minor, PR #295). Legacy entries default true.
    val ready: Boolean = true,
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
        // another instance queued. Dead entries (stored ready=false
        // with no local application in flight in this process — a
        // rejected write whose removal failed, or a kill mid-apply)
        // are purged best-effort and stay hidden either way.
        synchronized(lock) {
            purgeDeadLocked()
            publishLocked()
        }
    }

    /**
     * The shared pending list, oldest first — same flow for every
     * instance. Only entries the ACTIVE session may see/drain are
     * published: another account's retained entries (sign-out clear
     * commit failed) and dead rejected entries stay on disk,
     * isolated, until a purge commit lands or their owner returns.
     */
    val flow: StateFlow<List<GroupPendingWrite>> get() = sharedFlow

    /** Visible snapshot; also republishes so the flow can never lag disk. */
    fun all(): List<GroupPendingWrite> = synchronized(lock) { publishLocked() }

    /** Raw presence, including isolated/dead entries the flow hides. */
    fun containsKey(key: String): Boolean = synchronized(lock) {
        readLocked().any { it.key == key }
    }

    /** True once a session owner is known (drains require one). */
    fun hasActiveOwner(): Boolean = synchronized(lock) { activeOwnerUid != null }

    /**
     * Establishes the active session owner (sign-in / sync start /
     * poll worker). Entries owned by a DIFFERENT account are the
     * residue of a failed sign-out clear: purge them best-effort,
     * and keep them hidden from the flow if the purge commit fails.
     */
    fun setActiveOwner(uid: String?) {
        synchronized(lock) {
            activeOwnerUid = uid
            if (uid != null) {
                // This account's session is established again; its
                // entries are its own to drain.
                quarantinedOwners.remove(uid)
                purgeForeignLocked()
            }
            purgeDeadLocked()
            publishLocked()
        }
    }

    /**
     * First write of a session whose sync start has not run yet:
     * adopt its owner so the entry is visible/drainable. Never
     * overrides a known owner — a stale call from the previous
     * account must not re-adopt the session.
     */
    fun adoptOwnerIfNone(uid: String) {
        synchronized(lock) {
            // A quarantined (signed-out) account never re-adopts
            // the session through a stray write; only its next
            // session establishment un-quarantines it.
            if (activeOwnerUid == null && uid !in quarantinedOwners) {
                activeOwnerUid = uid
                quarantinedOwners.remove(uid)
                purgeForeignLocked()
                purgeDeadLocked()
                publishLocked()
            }
        }
    }

    private fun isVisibleLocked(entry: GroupPendingWrite): Boolean {
        // Isolation targets sign-out residue: entries whose owner
        // signed out (quarantined at clear) stay hidden until that
        // account's session is established again. An entry queued
        // by a non-active uid without a sign-out is that account's
        // live work (its auth session is the one sending), so it
        // stays visible/drainable.
        val ownerOk = entry.ownerUid == null ||
            entry.ownerUid == activeOwnerUid ||
            entry.ownerUid !in quarantinedOwners
        val readyOk = entry.ready ||
            (notReadyCounts[entry.key] ?: 0) > 0 ||
            entry.key in promotionPendingKeys
        return ownerOk && readyOk
    }

    private fun publishLocked(): List<GroupPendingWrite> {
        val visible = readLocked().filter { isVisibleLocked(it) }
        sharedFlow.value = visible
        return visible
    }

    /** Removes dead entries best-effort; hidden by the flow regardless. */
    private fun purgeDeadLocked() {
        val current = readLocked()
        val next = current.filter { entry ->
            entry.ready ||
                (notReadyCounts[entry.key] ?: 0) > 0 ||
                entry.key in promotionPendingKeys
        }
        if (next.size != current.size) saveLocked(next)
    }

    /** Removes other accounts' retained entries best-effort. */
    private fun purgeForeignLocked() {
        val owner = activeOwnerUid ?: return
        val current = readLocked()
        val next = current.filter { it.ownerUid == null || it.ownerUid == owner }
        if (next.size != current.size) saveLocked(next)
    }

    /**
     * Drain preparation: retry ready-promotions whose commit
     * failed after local application, and purge dead entries.
     * Foreign entries are NOT purged here — only session
     * establishment ([setActiveOwner]) may drop another account's
     * residue, never a drain running under a stale owner.
     */
    fun prepareForDrain() {
        synchronized(lock) {
            // Only keys with no local application still in flight
            // may promote; a coalesced newer write for the same
            // doc must finish applying first.
            val promotable = promotionPendingKeys.filter {
                (notReadyCounts[it] ?: 0) == 0
            }
            if (promotable.isNotEmpty()) {
                val current = readLocked()
                val next = current.map { entry ->
                    if (entry.key in promotable && !entry.ready) {
                        entry.copy(ready = true)
                    } else {
                        entry
                    }
                }
                if (next == current || saveLocked(next)) {
                    promotionPendingKeys.removeAll(promotable.toSet())
                }
            }
            purgeDeadLocked()
            publishLocked()
        }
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
     * [ready] = false stores the entry not-yet-accepted: it holds
     * out of drains until [markReady] promotes it with a checked
     * commit after the local row applied — so a rejected write
     * (local apply failed, compensating removal failed) is durably
     * distinguishable from accepted work and never replays after a
     * restart. Throws when the checked commit fails: nothing was
     * persisted or published.
     *
     * [trackNotReady] counts this call as one in-flight local
     * application for the key (coalesced writes to one doc can
     * overlap); the restore-previous path passes false because the
     * previous entry's own application is already counted.
     */
    fun put(
        entry: GroupPendingWrite,
        ready: Boolean = true,
        trackNotReady: Boolean = !ready
    ): List<GroupPendingWrite> = synchronized(lock) {
        val stored = entry.copy(ready = ready)
        val next = (readLocked().filter { it.key != entry.key } + stored)
            .sortedBy { it.createdAtEpochMillis }
        check(saveLocked(next)) { "pending-write outbox commit failed" }
        if (trackNotReady) {
            notReadyCounts[entry.key] = (notReadyCounts[entry.key] ?: 0) + 1
        }
        // Publish the parsed form: JSON round-trip widens/narrows
        // number types (Long 5000 -> Int 5000), and the ack
        // path's compare-and-remove must compare equal against
        // the stored entry or it would refuse forever.
        publishLocked()
    }

    /**
     * Local application finished: promote the entry to drainable
     * with a checked commit once no overlapping application for
     * the same key is still in flight. A failed promotion commit
     * keeps the entry visible as pending and retries on the next
     * drain preparation — the local row applied, so this is
     * pending work, never a caller failure.
     */
    fun markReady(key: String) {
        synchronized(lock) {
            decrementNotReadyLocked(key)
            if ((notReadyCounts[key] ?: 0) > 0) {
                // A coalesced newer application for this doc is
                // still in flight; remember this acceptance so the
                // entry promotes when the last application ends
                // (ready or rejected) instead of reading as dead.
                promotionPendingKeys.add(key)
                publishLocked()
                return@synchronized
            }
            promoteLocked(key)
            publishLocked()
        }
    }

    /** Checked ready=true promotion for one key; failure stays pending. */
    private fun promoteLocked(key: String) {
        val current = readLocked()
        val entry = current.firstOrNull { it.key == key }
        if (entry == null || entry.ready) {
            promotionPendingKeys.remove(key)
            return
        }
        val next = current.map {
            if (it.key == key) it.copy(ready = true) else it
        }
        if (saveLocked(next)) {
            promotionPendingKeys.remove(key)
        } else {
            promotionPendingKeys.add(key)
        }
    }

    /**
     * Local application failed and the caller was told so: this
     * attempt's entry must never drain. If the compensating
     * removal also failed, the stored ready=false is the durable
     * rejection — dropping the in-flight count makes it dead
     * (hidden, purge attempted), across restarts too. A coalesced
     * previous entry restored by the cleanup, whose own local
     * application already finished, promotes instead of purging.
     */
    fun markRejected(key: String) {
        synchronized(lock) {
            decrementNotReadyLocked(key)
            if ((notReadyCounts[key] ?: 0) == 0 &&
                key in promotionPendingKeys
            ) {
                promoteLocked(key)
            }
            purgeDeadLocked()
            publishLocked()
        }
    }

    private fun decrementNotReadyLocked(key: String) {
        val count = (notReadyCounts[key] ?: 0) - 1
        if (count <= 0) notReadyCounts.remove(key) else notReadyCounts[key] = count
    }

    /** True while no local application for [key] is in flight. */
    fun isReady(key: String): Boolean = synchronized(lock) {
        (notReadyCounts[key] ?: 0) == 0
    }

    fun remove(key: String): List<GroupPendingWrite> = synchronized(lock) {
        val current = readLocked()
        val next = current.filter { it.key != key }
        if (next.size == current.size) return@synchronized publishLocked()
        if (!saveLocked(next)) return@synchronized publishLocked()
        notReadyCounts.remove(key)
        promotionPendingKeys.remove(key)
        publishLocked()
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
        promotionPendingKeys.remove(expected.key)
        publishLocked()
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
        publishLocked()
        true
    }

    /** Drops every entry for one group (purge/delete/leave — the group is gone). */
    fun removeForGroup(groupId: String): List<GroupPendingWrite> = synchronized(lock) {
        val current = readLocked()
        val next = current.filter { it.groupId != groupId }
        if (next.size == current.size) return@synchronized publishLocked()
        if (!saveLocked(next)) return@synchronized publishLocked()
        val remainingKeys = next.map { it.key }.toSet()
        notReadyCounts.keys.retainAll(remainingKeys)
        promotionPendingKeys.retainAll(remainingKeys)
        publishLocked()
    }

    /**
     * Sign-out clear. The session owner is dropped FIRST: if the
     * clear commit fails, the retained entries are owned by the
     * previous account and stay hidden/undrainable under whoever
     * signs in next (their session establishment purges them
     * best-effort) — a failed clear can no longer hand the next
     * account the previous account's queue.
     */
    fun clear(): List<GroupPendingWrite> = synchronized(lock) {
        // Quarantine the outgoing account even if the clear commit
        // succeeds: retained entries (commit failed) and any stray
        // later write from that account stay isolated until its
        // next session establishment.
        activeOwnerUid?.let { quarantinedOwners.add(it) }
        activeOwnerUid = null
        val previous = prefs.getString(KEY_ENTRIES, null)
        if (!prefs.edit().remove(KEY_ENTRIES).commit()) {
            Log.w(PENDING_TAG, "pending-write outbox clear commit failed")
            restoreInMemory(previous)
            return@synchronized publishLocked()
        }
        notReadyCounts.clear()
        promotionPendingKeys.clear()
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
        entry.ownerUid?.let { put("ownerUid", it) }
        put("ready", entry.ready)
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
            ownerUid = json.optString("ownerUid").ifEmpty { null },
            ready = json.optBoolean("ready", true),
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
        // In-flight local applications per key (coalesced writes
        // to one doc can overlap; promotion waits for the last).
        private val notReadyCounts = mutableMapOf<String, Int>()
        // Locally applied entries whose ready-promotion commit
        // failed; retried at drain preparation.
        private val promotionPendingKeys = mutableSetOf<String>()
        // The signed-in account whose entries may be shown/drained.
        // Null = signed out / not yet established: drains hold,
        // legacy owner-less entries stay visible.
        private var activeOwnerUid: String? = null
        // Accounts that signed out in this process: their retained
        // entries are isolated from successor sessions. A restart
        // loses this set, but then no owner is established either,
        // and the next establishment purges foreign residue.
        private val quarantinedOwners = mutableSetOf<String>()

        /** Test seam: reset process-wide session state between tests. */
        internal fun resetSessionForTest() {
            synchronized(lock) {
                activeOwnerUid = null
                quarantinedOwners.clear()
                notReadyCounts.clear()
                promotionPendingKeys.clear()
            }
        }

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
