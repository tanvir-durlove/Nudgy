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
    // Identity of this exact enqueue attempt. Coalescing replaces
    // the entry at a key, so local-apply acceptance must travel
    // with the version it belongs to — a key-only marker let a
    // newer edit's cleanup erase an older accepted edit's
    // acceptance and purge its restored snapshot (CodeRabbit
    // Major, PR #295 full review). Null only on entries queued
    // before this field existed (legacy, ready=true).
    val version: String? = null,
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
     * Establishes the active session owner (sign-in / sync start).
     * Entries owned by a DIFFERENT account are the residue of a
     * failed sign-out clear: purge them best-effort, and keep them
     * hidden from the flow if the purge commit fails.
     */
    fun setActiveOwner(uid: String?) {
        synchronized(lock) {
            noteSessionLocked(uid)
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

    /** Current session generation (see [noteSessionTransition]). */
    fun sessionGeneration(): Long = synchronized(lock) { sessionGeneration }

    /**
     * Poll-worker adoption, bound to the session generation the
     * worker captured BEFORE reading the account uid. The worker
     * reads the uid outside this lock, so a sign-out + sign-in as
     * another account can finish in between; unconditional
     * adoption then reset the owner to the stale account and
     * purged the new account's accepted pending writes
     * (CodeRabbit Major, PR #295 full review). Validation runs
     * under the same lock as every session transition
     * ([noteSessionTransition], [setActiveOwner], [clear]): a
     * stale generation, a known session for another account, an
     * active owner for another account, or a quarantined
     * (signed-out) account all refuse — owner and entries stay
     * untouched and the worker must stop. A fresh process (no
     * session noted yet, no active owner) adopts normally.
     * True = adopted.
     */
    fun adoptPendingOwner(uid: String, generation: Long): Boolean =
        synchronized(lock) {
            if (generation != sessionGeneration ||
                (sessionKnown && sessionUid != uid) ||
                (activeOwnerUid != null && activeOwnerUid != uid) ||
                uid in quarantinedOwners
            ) {
                return@synchronized false
            }
            // Adoption establishes this captured session; it is not
            // itself a transition, so the generation the worker
            // holds stays current for its per-group re-checks.
            sessionKnown = true
            sessionUid = uid
            activeOwnerUid = uid
            quarantinedOwners.remove(uid)
            purgeForeignLocked()
            purgeDeadLocked()
            publishLocked()
            true
        }

    /**
     * True while [uid]'s captured [generation] is still the live
     * session — the worker re-checks before each group's
     * reconciliation so an account switch mid-poll stops it
     * instead of reconciling the new account's rows as the old.
     */
    fun isSessionCurrent(uid: String, generation: Long): Boolean =
        synchronized(lock) {
            generation == sessionGeneration &&
                sessionKnown && sessionUid == uid &&
                activeOwnerUid == uid &&
                uid !in quarantinedOwners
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
            if (activeOwnerUid == null && uid !in quarantinedOwners &&
                (!sessionKnown || sessionUid == uid)
            ) {
                noteSessionLocked(uid)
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
        // Acceptance is per VERSION: a predecessor's acceptance
        // must not make the newer unaccepted entry at the same
        // key read as accepted work.
        val readyOk = entry.ready ||
            (notReadyCounts[entry.key] ?: 0) > 0 ||
            tokenOf(entry) in promotionPending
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
                tokenOf(entry) in promotionPending
        }
        if (next.size != current.size) {
            saveLocked(next)
            // Only the purged versions' own acceptance goes with
            // them. An accepted predecessor snapshot for the same
            // key is retained: settle/prepare restores it instead
            // of losing the accepted edit with the rejected newer
            // one (CodeRabbit Major, PR #295 full review).
            val keptTokens = next.map { tokenOf(it) }.toSet()
            current.filter { it !in next && tokenOf(it) !in keptTokens }
                .forEach { promotionPending.remove(tokenOf(it)) }
        }
    }

    /** Removes other accounts' retained entries best-effort. */
    private fun purgeForeignLocked() {
        val owner = activeOwnerUid ?: return
        val current = readLocked()
        val next = current.filter { it.ownerUid == null || it.ownerUid == owner }
        if (next.size != current.size) saveLocked(next)
        // Foreign accepted snapshots must never restore into this
        // session either.
        promotionPending.entries.removeAll { (_, snapshot) ->
            snapshot.entry.ownerUid != null &&
                snapshot.entry.ownerUid != owner
        }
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
            // may settle; a coalesced newer write for the same
            // doc must finish applying first.
            val settleKeys = promotionPending.values
                .map { it.entry.key }
                .distinct()
                .filter { (notReadyCounts[it] ?: 0) == 0 }
            settleKeys.forEach { settleLocked(it) }
            purgeDeadLocked()
            publishLocked()
        }
    }

    /** Acceptance identity of one enqueue attempt (see [GroupPendingWrite.version]). */
    private fun tokenOf(entry: GroupPendingWrite): String =
        entry.version ?: "key:${entry.key}"

    /**
     * Settles one key once no local application is in flight:
     * the stored entry promotes if ITS version was accepted; if
     * the stored entry is an unaccepted (rejected) newer version
     * — or was removed by its cleanup — the latest accepted
     * predecessor snapshot is restored ready=true in its place.
     * A failed commit keeps the snapshot pending for the next
     * drain preparation. Caller holds the lock and has checked
     * the in-flight count is zero.
     */
    private fun settleLocked(key: String) {
        val snapshots = promotionPending.values
            .filter { it.entry.key == key }
        if (snapshots.isEmpty()) return
        val current = readLocked()
        val stored = current.firstOrNull { it.key == key }
        if (stored != null && stored.ready) {
            // Already drainable: every retained acceptance for
            // this key is superseded by the stored version.
            snapshots.forEach { promotionPending.remove(tokenOf(it.entry)) }
            return
        }
        val storedAccepted = stored != null &&
            tokenOf(stored) in promotionPending
        val accepted = if (storedAccepted) {
            // The stored version itself was accepted: promote it,
            // predecessors are superseded.
            stored
        } else {
            // Latest accepted predecessor (edit order, then
            // acceptance order for same-millisecond edits).
            val predecessor = snapshots.maxWithOrNull(
                compareBy({ it.entry.createdAtEpochMillis }, { it.seq })
            ) ?: return
            // Restoration must never resurrect work a delete,
            // group purge or sign-out clear superseded while its
            // local application was still in flight.
            if (predecessor.epoch != clearEpoch ||
                key in supersededKeys ||
                predecessor.entry.groupId in supersededGroups
            ) {
                snapshots.forEach {
                    promotionPending.remove(tokenOf(it.entry))
                }
                return
            }
            predecessor.entry
        }
        val next = (current.filter { it.key != key } +
            accepted.copy(ready = true))
            .sortedBy { it.createdAtEpochMillis }
        if (saveLocked(next)) {
            snapshots.forEach { promotionPending.remove(tokenOf(it.entry)) }
        } else if (stored != null && tokenOf(stored) == tokenOf(accepted)) {
            // Promotion commit failed: keep only the stored
            // version's snapshot; predecessors stay superseded.
            snapshots.filter { tokenOf(it.entry) != tokenOf(accepted) }
                .forEach { promotionPending.remove(tokenOf(it.entry)) }
        }
        // Restore commit failed: keep every snapshot so the next
        // preparation can retry restoring the accepted edit.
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
        // A fresh enqueue for this key/group supersedes any
        // earlier delete/purge marker for it.
        supersededKeys.remove(entry.key)
        supersededGroups.remove(entry.groupId)
        if (trackNotReady) {
            notReadyCounts[entry.key] = (notReadyCounts[entry.key] ?: 0) + 1
            versionEpochs[tokenOf(stored)] = clearEpoch
        }
        // Publish the parsed form: JSON round-trip widens/narrows
        // number types (Long 5000 -> Int 5000), and the ack
        // path's compare-and-remove must compare equal against
        // the stored entry or it would refuse forever.
        publishLocked()
    }

    /**
     * Local application finished for this exact [entry] version:
     * record ITS acceptance (snapshot retained), then settle the
     * key once no overlapping application is still in flight. If
     * a coalesced newer version occupies the key, this acceptance
     * travels with its version through that version's cleanup and
     * restoration instead of being erased by it (CodeRabbit
     * Major, PR #295 full review). A failed promotion commit
     * keeps the entry visible as pending and retries on the next
     * drain preparation — the local row applied, so this is
     * pending work, never a caller failure.
     */
    fun markReady(entry: GroupPendingWrite) {
        synchronized(lock) {
            promotionPending[tokenOf(entry)] = AcceptedSnapshot(
                entry.copy(ready = false),
                ++acceptanceSeq,
                versionEpochs.remove(tokenOf(entry)) ?: clearEpoch
            )
            decrementNotReadyLocked(entry.key)
            if ((notReadyCounts[entry.key] ?: 0) == 0) {
                settleLocked(entry.key)
                purgeDeadLocked()
            }
            publishLocked()
        }
    }

    /**
     * Local application failed for this exact [entry] version and
     * the caller was told so: this attempt's entry must never
     * drain. If the compensating removal also failed, the stored
     * ready=false is the durable rejection — dropping the
     * in-flight count makes it dead (hidden, purge attempted),
     * across restarts too. An accepted predecessor (restored by
     * the cleanup, or retained as a snapshot) settles back to
     * drainable instead of being purged with this rejection.
     */
    fun markRejected(entry: GroupPendingWrite) {
        synchronized(lock) {
            promotionPending.remove(tokenOf(entry))
            versionEpochs.remove(tokenOf(entry))
            decrementNotReadyLocked(entry.key)
            if ((notReadyCounts[entry.key] ?: 0) == 0) {
                settleLocked(entry.key)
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
        // Delete-supersede marker: an application still in flight
        // for this key must not restore its accepted snapshot
        // after the delete lands.
        supersededKeys.add(key)
        val current = readLocked()
        val next = current.filter { it.key != key }
        if (next.size == current.size) {
            // No stored entry, but a retained accepted snapshot
            // for this key must not restore after a delete
            // superseded it.
            promotionPending.entries.removeAll { it.value.entry.key == key }
            return@synchronized publishLocked()
        }
        if (!saveLocked(next)) return@synchronized publishLocked()
        notReadyCounts.remove(key)
        promotionPending.entries.removeAll { it.value.entry.key == key }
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
        // Only the removed version's own acceptance goes. An
        // accepted predecessor snapshot for the same key survives
        // this cleanup removal so restoration/settle can bring
        // the accepted edit back (CodeRabbit Major, PR #295).
        promotionPending.remove(tokenOf(expected))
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
        supersededGroups.add(groupId)
        val current = readLocked()
        supersededKeys.addAll(
            current.filter { it.groupId == groupId }.map { it.key }
        )
        val next = current.filter { it.groupId != groupId }
        if (next.size == current.size) {
            promotionPending.entries.removeAll {
                it.value.entry.groupId == groupId
            }
            return@synchronized publishLocked()
        }
        if (!saveLocked(next)) return@synchronized publishLocked()
        val remainingKeys = next.map { it.key }.toSet()
        notReadyCounts.keys.retainAll(remainingKeys)
        promotionPending.entries.removeAll {
            it.value.entry.groupId == groupId
        }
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
        // Sign-out is a session transition even when the clear
        // commit fails: stale worker adoptions refuse, and no
        // accepted snapshot may restore into the next session.
        noteSessionLocked(null)
        promotionPending.clear()
        clearEpoch++
        val previous = prefs.getString(KEY_ENTRIES, null)
        if (!prefs.edit().remove(KEY_ENTRIES).commit()) {
            Log.w(PENDING_TAG, "pending-write outbox clear commit failed")
            restoreInMemory(previous)
            return@synchronized publishLocked()
        }
        notReadyCounts.clear()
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
        entry.version?.let { put("version", it) }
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
            version = json.optString("version").ifEmpty { null },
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
        // Accepted versions awaiting settle, by version token:
        // the snapshot travels with its version through coalescing
        // replacement and cleanup restoration, so a newer edit's
        // failure cannot erase an older accepted edit.
        private data class AcceptedSnapshot(
            val entry: GroupPendingWrite,
            val seq: Long,
            val epoch: Long
        )
        private val promotionPending =
            mutableMapOf<String, AcceptedSnapshot>()
        private var acceptanceSeq = 0L
        // Resurrection guards for snapshot restoration: keys/groups
        // a delete or purge superseded, and the sign-out clear
        // epoch each in-flight version was enqueued in.
        private val supersededKeys = mutableSetOf<String>()
        private val supersededGroups = mutableSetOf<String>()
        private var clearEpoch = 0L
        private val versionEpochs = mutableMapOf<String, Long>()
        // The signed-in account whose entries may be shown/drained.
        // Null = signed out / not yet established: drains hold,
        // legacy owner-less entries stay visible.
        private var activeOwnerUid: String? = null
        // Accounts that signed out in this process: their retained
        // entries are isolated from successor sessions. A restart
        // loses this set, but then no owner is established either,
        // and the next establishment purges foreign residue.
        private val quarantinedOwners = mutableSetOf<String>()
        // Current auth session identity + generation. Every real
        // identity change (sign-in as another account, sign-out,
        // guest) bumps the generation under the same lock worker
        // adoption validates against, so a worker that read the
        // previous account's uid can never adopt over the new
        // session. Unknown until the first transition/adoption
        // in this process (fresh-process worker adoption).
        private var sessionKnown = false
        private var sessionUid: String? = null
        private var sessionGeneration = 0L

        /** Caller holds [lock]. Same-identity notes are no-ops. */
        private fun noteSessionLocked(uid: String?) {
            if (sessionKnown && sessionUid == uid) return
            sessionKnown = true
            sessionUid = uid
            sessionGeneration++
        }

        /** Session generation without constructing a store (worker capture). */
        fun currentSessionGeneration(): Long =
            synchronized(lock) { sessionGeneration }

        /**
         * Auth session transition (sign-in / sign-out / guest),
         * noted synchronously by AuthManager under the outbox
         * lock — before any async sign-out clear runs. The
         * outgoing active owner is quarantined at once so its
         * entries isolate and drains hold; the new session's
         * establishment (sync start / first write / worker
         * adoption) purges residue as before.
         */
        fun noteSessionTransition(uid: String?) {
            synchronized(lock) {
                if (sessionKnown && sessionUid == uid) return
                noteSessionLocked(uid)
                val active = activeOwnerUid
                if (active != null && active != uid) {
                    quarantinedOwners.add(active)
                    activeOwnerUid = null
                    sharedFlow.value = sharedFlow.value.filter {
                        it.ownerUid == null ||
                            it.ownerUid !in quarantinedOwners
                    }
                }
            }
        }

        /** Test seam: reset process-wide session state between tests. */
        internal fun resetSessionForTest() {
            synchronized(lock) {
                activeOwnerUid = null
                quarantinedOwners.clear()
                notReadyCounts.clear()
                promotionPending.clear()
                acceptanceSeq = 0L
                supersededKeys.clear()
                supersededGroups.clear()
                clearEpoch = 0L
                versionEpochs.clear()
                sessionKnown = false
                sessionUid = null
                sessionGeneration = 0L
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
