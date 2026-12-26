package com.nextgentool.nudgy.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ads.CompletionEvent
import com.nextgentool.nudgy.ads.CompletionListener
import com.nextgentool.nudgy.ads.CompletionSource
import com.nextgentool.nudgy.auth.AuthManager
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.GroupEntity
import com.nextgentool.nudgy.data.local.entity.GroupMemberEntity
import com.nextgentool.nudgy.data.local.entity.SharedListCommentEntity
import com.nextgentool.nudgy.data.local.entity.SharedListEntity
import com.nextgentool.nudgy.data.local.entity.SharedListItemEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskCategory
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.reminders.ReminderManager
import com.nextgentool.nudgy.work.GroupPollWorker
import java.security.SecureRandom
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Group repository (Phase 1 group core + Phase 3 delete/leave/member list + Sprint 5-0 foundation).
 *
 * Firestore layout (shared docs, NOT per-member copies):
 *   groups/{gid}                         — name, code, creatorUid, creatorName, timestamps
 *   groups/{gid}/members/{uid}           — membership + display name
 *   groups/{gid}/items/{itemId}          — kind TASK | SCHEDULE + item payload
 *                                          + completedBy [uid] + completedCount (S5-0)
 *   groups/{gid}/notices/{noticeId}      — authorUid, authorName, text, createdAt (S5-0, text-only)
 *   groupCodes/{CODE}                    — doc id IS the code (atomic uniqueness via existence)
 *   users/{uid}/groupMemberships/{gid}   — per-user mirror for fast group listing
 *
 * Locally, group items live in the SAME Room tables as personal items, distinguished
 * by TaskEntity.groupId / CalendarEventEntity.groupId (non-null = group row).
 *
 * Completion is SHARED since Sprint 5-0 (feature 31): a member's completion
 * is written to the item doc as completedBy + completedCount (see
 * [setGroupTaskCompleted] — one member counted once, toggle removes).
 * The LOCAL isCompleted flag is still the member's own state and is
 * preserved on every listener/poll upsert.
 *
 * Group arrivals are the deliberate exception to the personal-path M4 gap: when a
 * group task arrives (listener or poll), its exact alarm is scheduled immediately.
 *
 * Firestore access goes ONLY through [GroupRemoteGateway] (Sprint 5-0 seam):
 * production uses [FirestoreGroupRemoteGateway]; tests inject a fake, so no
 * FirebaseApp is ever touched by a unit test. The listener and poll paths
 * go through the seam too (the gateway converts snapshots to [GroupItemDoc]).
 */
/**
 * i18n PR-2 (§4.5) — a group failure as a code, not a message string.
 * The repository never builds user-visible text: the UI maps a code to a
 * localized string ([groupErrorStringRes]). The raw exception behind a
 * failure is still logged at the call site (Log.w) — the code only
 * replaces what the user sees. BN-origin messages (shared lists,
 * comments) and EN-origin ones share one code per meaning, e.g.
 * [GROUP_NOT_FOUND] covers both "Group not found." and
 * "গ্রুপটি পাওয়া যায়নি।".
 */
enum class GroupError {
    SIGN_IN_CREATE_GROUP,
    ENTER_GROUP_NAME,
    CREATE_GROUP_FAILED,
    SIGN_IN_JOIN_GROUP,
    ENTER_JOIN_CODE,
    CODE_NO_MATCH,
    GROUP_UNAVAILABLE,
    JOIN_FAILED,
    SIGN_IN_CHANGE_TASKS,
    GROUP_NOT_FOUND,
    ONLY_CREATOR_CHANGE_TASKS,
    ENTER_TASK_TITLE,
    POST_TASK_FAILED,
    ENTER_SCHEDULE_TITLE,
    POST_SCHEDULE_FAILED,
    SAVE_TASK_FAILED,
    DELETE_ITEM_FAILED,
    SIGN_IN_UPDATE_TASK,
    TASK_UNAVAILABLE,
    TASK_NOT_IN_GROUP,
    UPDATE_TASK_FAILED,
    SIGN_IN_SEND_NOTICE,
    WRITE_NOTICE_FIRST,
    NOTICE_TOO_LONG,
    ONLY_CREATOR_SEND_NOTICE,
    SEND_NOTICE_FAILED,
    MEMBER_NOT_IN_GROUP,
    ASSIGN_TASK_FAILED,
    SIGN_IN_LEAVE_GROUP,
    CREATOR_CANNOT_LEAVE,
    LEAVE_GROUP_FAILED,
    SIGN_IN_DELETE_GROUP,
    ONLY_CREATOR_DELETE_GROUP,
    DELETE_GROUP_FAILED,
    SIGN_IN_USE_LISTS,
    LIST_NOT_FOUND,
    LIST_NOT_IN_GROUP,
    ENTER_LIST_NAME,
    CREATE_LIST_FAILED,
    RENAME_LIST_NOT_ALLOWED,
    RENAME_LIST_FAILED,
    DELETE_LIST_NOT_ALLOWED,
    DELETE_LIST_FAILED,
    ENTER_ITEM_NAME,
    ITEM_NOT_FOUND,
    ITEM_NOT_IN_LIST,
    ADD_ITEM_FAILED,
    UPDATE_ITEM_FAILED,
    DELETE_ITEM_NOT_ALLOWED,
    ENTER_COMMENT,
    COMMENT_NOT_FOUND,
    COMMENT_NOT_IN_ITEM,
    SEND_COMMENT_FAILED,
    DELETE_COMMENT_FAILED,
    DELETE_COMMENT_NOT_ALLOWED,
    ASSIGN_ITEM_FAILED,
}

sealed class GroupResult<out T> {
    data class Ok<T>(val value: T) : GroupResult<T>()
    data class Err(val error: GroupError) : GroupResult<Nothing>()
}

/**
 * How one local-first content write ended. [FAILED] is the only
 * outcome the caller turns into a [GroupResult.Err]: the outbox
 * commit or the local application failed, so nothing durable
 * happened. [PENDING] (offline, ack not yet arrived) is still a
 * success — the local row + outbox entry are durable and the
 * pending banner carries the not-yet-synced state.
 */
private enum class EnqueueOutcome { ACKED, PENDING, FAILED }

/** A group member row, as stored in groups/{gid}/members/{uid}. */
data class GroupMember(val uid: String, val displayName: String)

class GroupRepository(
    private val context: Context,
    database: NudgyDatabase = NudgyDatabase.getInstance(context),
    remoteGateway: GroupRemoteGateway? = null,
    // Ads placement — optional seam (TaskRepository precedent):
    // manual constructions emit nowhere; Hilt supplies the
    // InterstitialTrigger so group completions count (D2 amended).
    private val completionListener: CompletionListener = CompletionListener.NoOp,
    // Offline local-first: how long a content write waits for the
    // server ack before returning with the write still pending.
    // Online acks land well inside this; offline the local row +
    // outbox entry are already durable, so returning is honest —
    // the pending flow/banner carries the not-yet-synced state.
    // Tests inject a small budget for the offline paths.
    private val syncWaitMs: Long = DEFAULT_SYNC_WAIT_MS,
    // Test seam: a store over commit-failing prefs (outbox
    // persistence failure). Production always uses the context one.
    pendingWriteStore: GroupPendingWriteStore? = null,
    // Test seam: replaces the group-task alarm step so a test can
    // make scheduling throw (alarm-limit IllegalStateException)
    // after the Room row committed. Production always uses
    // ReminderManager via scheduleGroupTaskAlarm.
    private val groupTaskAlarmScheduler: ((TaskEntity) -> Unit)? = null
) {
    private val groupDao = database.groupDao()
    private val groupMemberDao = database.groupMemberDao()
    private val taskDao = database.taskDao()
    private val calendarDao = database.calendarDao()
    // Shared lists (micro-task 2): the local mirror of
    // groups/{gid}/sharedLists (+ items + comments).
    private val sharedListDao = database.sharedListDao()
    private val sharedListItemDao = database.sharedListItemDao()
    private val sharedListCommentDao = database.sharedListCommentDao()
    private val reminderManager = ReminderManager(context)
    private val dbId = context.getString(R.string.firestore_database_id)
    private val remote: GroupRemoteGateway =
        remoteGateway ?: FirestoreGroupRemoteGateway(dbId)
    private val repoScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val groupListeners = mutableMapOf<String, () -> Unit>()
    private val groupDocListeners = mutableMapOf<String, () -> Unit>()
    /**
     * Sprint 5-2 (feature 31): the shared completion per item doc,
     * as the listeners and the poll last reported it (keyed by item
     * id). In-memory only — no new Room table: the listeners re-fire
     * the full snapshot on every attach, so the counts repopulate on
     * restart, and the poll upsert path feeds the same map. The UI
     * filters it through [effectiveCompletion] (current members only).
     * [MutableStateFlow] is thread-safe: writers are the listener
     * scope, the poll path and [setGroupTaskCompleted].
     */
    private val completionFlow =
        MutableStateFlow<Map<String, GroupCompletion>>(emptyMap())

    /** The shared completion map (raw — the UI filters it to current members). */
    fun observeCompletions(): Flow<Map<String, GroupCompletion>> = completionFlow

    /**
     * Sprint 5-3 (feature 32): the notices per group, newest first,
     * as the listener last reported them. In-memory only — no new Room
     * table: the listener re-fires the full snapshot on every attach,
     * so the list repopulates on restart, and [refreshNotices] + the
     * optimistic prepend in [createGroupNotice] feed the same map.
     * [MutableStateFlow] is thread-safe: writers are the listener
     * scope, the refresh path and [createGroupNotice].
     */
    private val noticesFlow =
        MutableStateFlow<Map<String, List<GroupNotice>>>(emptyMap())

    /** The notices of one group, newest first (empty until the first snapshot). */
    fun observeNotices(groupId: String): Flow<List<GroupNotice>> =
        noticesFlow.map { it[groupId] ?: emptyList() }

    private val noticeListeners = mutableMapOf<String, () -> Unit>()

    /**
     * Sprint 5-5 (feature 36, Q10=(a)): the activity history per
     * group, newest first, as the listener last reported it.
     * In-memory only — no new Room table: the listener re-fires the
     * full snapshot on every attach, so the list repopulates on
     * restart, and [refreshActivity] + the optimistic prepend in
     * [recordActivity] feed the same map. [MutableStateFlow] is
     * thread-safe: writers are the listener scope, the refresh path
     * and [recordActivity].
     */
    private val activityFlow =
        MutableStateFlow<Map<String, List<GroupActivityEntry>>>(emptyMap())

    /** The activity history of one group, newest first (empty until the first snapshot). */
    fun observeActivity(groupId: String): Flow<List<GroupActivityEntry>> =
        activityFlow.map { it[groupId] ?: emptyList() }

    private val activityListeners = mutableMapOf<String, () -> Unit>()

    // ---------------------------------------------------------------- offline local-first outbox

    /**
     * Durable pending remote writes (see [GroupPendingWriteStore]).
     * Content writes apply locally first, enqueue here, then attempt
     * the sync; the entry leaves only on server ack. The flow is the
     * honest not-yet-synced state the Groups banner + retry read.
     */
    // One process-wide outbox owner (store companion): this instance
    // and GroupPollWorker's own repository share the lock, the flow
    // and the drain coordination below, so a write queued by the UI
    // is visible to the worker's guards before it can overwrite or
    // reconcile-delete the local row (CodeRabbit Major, PR #293).
    private val pendingStore = pendingWriteStore ?: GroupPendingWriteStore(context)
    private val pendingFlow = pendingStore.flow

    /** Pending (not yet server-acked) group writes, oldest first. */
    fun observePendingWrites(): Flow<List<GroupPendingWrite>> = pendingFlow

    /**
     * Snapshot for guards (reconcile/listener must not wipe pending
     * rows). The flow is the process-wide shared one and every store
     * mutation publishes inside the store lock, so this can never be
     * a stale per-instance list.
     */
    private fun pendingWrites(): List<GroupPendingWrite> = pendingFlow.value

    private fun hasPendingForItem(itemId: String): Boolean =
        pendingWrites().any { it.itemId == itemId }

    /**
     * Enqueues [entry] (coalescing any older write to the same doc)
     * and attempts the sync, waiting up to [waitMs] for the ack. The
     * drain itself runs in [repoScope], so a wait-budget timeout does
     * not cancel it: offline, the Firestore mutation stays queued in
     * the SDK and the entry clears itself when the ack lands on
     * reconnect. A failed attempt records attempts/lastError and the
     * entry stays for the next drain (sync start, next write, manual
     * retry). [EnqueueOutcome.FAILED] when the outbox commit or the
     * local application failed — the caller maps it to its
     * [GroupResult.Err] code instead of letting the exception escape
     * past the UI's error handling (the ViewModels only read
     * GroupResult). Cancellation still propagates.
     */
    private suspend fun enqueueLocalAndSync(
        entry: GroupPendingWrite,
        ownerUid: String,
        waitMs: Long = syncWaitMs,
        localApply: suspend () -> Unit
    ): EnqueueOutcome {
        // Sign-out invalidation: an inline call that was in flight
        // when the outbox was cleared must not enqueue (or locally
        // apply) the previous account's write after cleanup — its
        // recordActivity follow-up runs in the same Job and is
        // refused here.
        val job = currentCoroutineContext()[Job]
        if (!GroupPendingWriteStore.registerInline(job)) return EnqueueOutcome.PENDING
        try {
            // The entry is stamped with its account and stored
            // not-yet-accepted (ready=false): a drain may only send
            // it under the owner's session, and only after the
            // local application promotes it (CodeRabbit Major +
            // Minor, PR #295).
            pendingStore.adoptOwnerIfNone(ownerUid)
            // Each attempt gets its own version: acceptance is
            // recorded against this version, so an overlapping
            // newer edit's cleanup cannot erase it (CodeRabbit
            // Major, PR #295 full review).
            val storedEntry = entry.copy(
                ownerUid = ownerUid,
                ready = false,
                version = UUID.randomUUID().toString()
            )
            val previous = pendingWrites().firstOrNull { it.key == entry.key }
            // Outbox first, local row second: an observer who sees
            // the row (Room flow) always sees the pending entry too.
            // put() commits synchronously and throws on failure, so
            // the local row is never applied without a durable entry
            // behind it. The entry is held not-ready until the local
            // application finishes, so a background drain cannot send
            // the remote write before/without its local row.
            try {
                pendingStore.put(storedEntry, ready = false)
            } catch (e: Exception) {
                Log.w(TAG, "pending-write outbox enqueue failed: ${e.message}")
                return EnqueueOutcome.FAILED
            }
            try {
                localApply()
            } catch (e: Exception) {
                // Failed local application must not leave an eligible
                // remote write. Conditional cleanup: only our exact
                // entry is removed (a newer concurrent edit stays),
                // and the coalesced entry it replaced is restored.
                // If the removal commit itself fails, the stored
                // ready=false is the durable rejection: markRejected
                // makes the entry dead (hidden, never drained, purge
                // attempted) instead of replaying after a restart a
                // request the caller was told had failed.
                try {
                    if (pendingStore.removeIfEquals(storedEntry) && previous != null) {
                        pendingStore.put(
                            previous,
                            ready = previous.ready,
                            trackNotReady = false
                        )
                    }
                } catch (cleanup: Exception) {
                    Log.w(TAG, "pending-write cleanup failed: ${cleanup.message}")
                } finally {
                    pendingStore.markRejected(storedEntry)
                }
                if (e is CancellationException) throw e
                Log.w(TAG, "group local apply failed: ${e.message}")
                return EnqueueOutcome.FAILED
            }
            pendingStore.markReady(storedEntry)
            // First attempt inline, oldest-first, inside the wait
            // budget: online the ack lands before the caller returns
            // (the pre-local-first observable behaviour), offline the
            // budget expires with the entry still pending and the
            // background loop carries it to reconnect. A timeout
            // cancels only our wait on the gateway — a Firestore
            // mutation already queued in the SDK still lands, and the
            // entry's idempotent re-send can never duplicate it.
            withTimeoutOrNull(waitMs) {
                pendingDrainMutex.withLock { drainPass(stopAfterKey = entry.key) }
            }
            if (GroupPendingWriteStore.isInvalidated(job)) return EnqueueOutcome.PENDING
            // Raw presence, not flow visibility: an entry isolated
            // under another session owner is still pending work,
            // never an ack.
            val acked = !pendingStore.containsKey(entry.key)
            // Also when this ack releases a dependent that was
            // held behind this entry (creation acked, merge edit
            // waiting): the inline pass stopped at this key, so a
            // background pass must carry the dependent instead of
            // stranding it until the next trigger.
            if (!acked || pendingWrites().isNotEmpty()) launchDrainLoop()
            return if (acked) EnqueueOutcome.ACKED else EnqueueOutcome.PENDING
        } finally {
            GroupPendingWriteStore.unregisterInline(job)
        }
    }

    /** Manual retry (Groups banner): drain every pending write now. */
    suspend fun retryPendingGroupWrites() {
        withTimeoutOrNull(syncWaitMs) {
            pendingDrainMutex.withLock { drainPass(stopAfterKey = null) }
        }
        if (pendingWrites().isNotEmpty()) launchDrainLoop()
    }

    /** Fire-and-forget drain of everything pending (sync start, listener arrival). */
    private fun drainPendingInBackground() {
        if (pendingWrites().isNotEmpty()) launchDrainLoop()
    }

    // Drain coordination (mutex/job) lives in the companion: one
    // drain at a time process-wide, whichever instance triggers it.

    private fun launchDrainLoop() {
        synchronized(pendingDrainLock) {
            if (pendingDrainJob?.isActive == true) {
                // A pass is already running and may have marked the
                // entry failed-this-pass before this trigger arrived
                // (manual retry racing the background pass): queue
                // one more pass instead of dropping the trigger.
                pendingDrainAgain = true
                return
            }
            pendingDrainJob = repoScope.launch {
                while (true) {
                    pendingDrainMutex.withLock { drainPass(stopAfterKey = null) }
                    synchronized(pendingDrainLock) {
                        if (!pendingDrainAgain) {
                            pendingDrainJob = null
                            return@launch
                        }
                        pendingDrainAgain = false
                    }
                }
            }
        }
    }

    /**
     * Drains pending entries oldest-first until the outbox is empty,
     * [stopAfterKey] has been attempted, or every remaining entry
     * failed this pass. A failed entry stays pending and the pass
     * moves on (dependent writes fail on their own and stay pending
     * too); the next trigger retries. Caller holds [pendingDrainMutex].
     */
    private suspend fun drainPass(stopAfterKey: String?) {
        // No established session, no drain: retained entries must
        // never send under a signed-out (or not-yet-known) account.
        // The flow already hides other accounts' entries; this also
        // holds legacy owner-less entries until a session adopts.
        if (!pendingStore.hasActiveOwner()) return
        // Retry ready-promotions whose commit failed after local
        // application; purge dead rejected entries.
        pendingStore.prepareForDrain()
        val failedThisPass = mutableSetOf<String>()
        // Loop guard: a coalesced-newer return must make progress.
        // If the same entry comes back unchanged, treat it as failed
        // this pass instead of spinning on it forever.
        var lastCoalescedKey: String? = null
        while (true) {
            // A dependent entry must wait behind its doc's pending
            // creation (a non-merge write) until that creation is
            // acked or superseded — whether the creation failed
            // this pass, is still applying locally, or is accepted
            // but ready=false because its promotion commit failed.
            // The selector previously skipped an unready creation
            // without blocking dependents, so a ready merge edit
            // drained and acked first and the creation's later
            // full set overwrote it (CodeRabbit Major, PR #295
            // full review; failed-creation cases were PR #293/#294).
            // Draining a completion early would likewise read a
            // missing remote doc, mistake it for a remote delete
            // and ack the completion away. Deletes are exempt:
            // they supersede the queued creation instead of
            // depending on it. Unrelated entries still drain, and
            // the creation itself is never blocked by its own id,
            // so each pass makes progress creation-first.
            val pending = pendingWrites()
            val pendingCreateIds = pending
                .filter { !it.merge }
                .flatMap { entry ->
                    when (entry.op) {
                        GroupPendingOp.WRITE_ITEM,
                        GroupPendingOp.WRITE_LIST_ITEM ->
                            listOfNotNull(entry.itemId)
                        GroupPendingOp.WRITE_LIST ->
                            listOfNotNull(entry.listId)
                        else -> emptyList()
                    }
                }
                .toSet()
            val entry = pending.firstOrNull {
                it.key !in failedThisPass &&
                    it.ready &&
                    pendingStore.isReady(it.key) &&
                    !waitsBehindPendingCreate(it, pendingCreateIds)
            } ?: return
            var coalescedNewer = drainOne(entry)
            if (coalescedNewer && entry.key == lastCoalescedKey) {
                coalescedNewer = false
            }
            lastCoalescedKey = if (coalescedNewer) entry.key else null
            if (!coalescedNewer && pendingWrites().any { it.key == entry.key }) {
                failedThisPass += entry.key
            }
            if (entry.key == stopAfterKey && !coalescedNewer) return
        }
    }

    /**
     * True when [entry] depends on a doc whose creation is still
     * pending and must wait behind it (see [drainPass]): a merge
     * edit/rename/done/assign of the doc itself, a completion or
     * comment on it, or anything under a list whose creation is
     * pending. The creation entry itself never waits behind its
     * own id. Deletes never wait — they supersede the creation.
     */
    private fun waitsBehindPendingCreate(
        entry: GroupPendingWrite,
        pendingCreateIds: Set<String>
    ): Boolean {
        if (pendingCreateIds.isEmpty()) return false
        // Deletes never wait, child deletes included: deleting a
        // shared-list item/comment supersedes its queued writes
        // and Firestore authorizes it independently of whether the
        // parent list's creation entry has cleared yet (CodeRabbit
        // Minor, PR #295 — the list guard previously blocked
        // DELETE_LIST_ITEM/DELETE_COMMENT behind a failed list
        // creation, contrary to the stated delete exemption).
        if (entry.op == GroupPendingOp.DELETE_ITEM ||
            entry.op == GroupPendingOp.DELETE_LIST ||
            entry.op == GroupPendingOp.DELETE_LIST_ITEM ||
            entry.op == GroupPendingOp.DELETE_COMMENT
        ) {
            return false
        }
        val underPendingList = entry.listId != null &&
            entry.listId in pendingCreateIds &&
            !(entry.op == GroupPendingOp.WRITE_LIST && !entry.merge)
        if (underPendingList) return true
        if (entry.itemId == null || entry.itemId !in pendingCreateIds) return false
        return entry.merge ||
            entry.op == GroupPendingOp.COMPLETION ||
            entry.op == GroupPendingOp.WRITE_COMMENT
    }

    /** One drain attempt. True = acked, check for a coalesced newer entry. */
    private suspend fun drainOne(entry: GroupPendingWrite): Boolean {
        val key = entry.key
        try {
            when (entry.op) {
                GroupPendingOp.WRITE_ITEM -> remote.writeGroupItem(
                    entry.groupId, entry.itemId!!,
                    decodePendingFields(entry.fields), entry.merge
                )
                GroupPendingOp.DELETE_ITEM -> {
                    // A create/edit that failed earlier must not land
                    // after this delete and resurrect the doc.
                    dropPendingWritesForItem(entry.itemId!!)
                    remote.deleteGroupItem(entry.groupId, entry.itemId!!)
                }
                GroupPendingOp.COMPLETION -> {
                    val updated = remote.runCompletionToggle(
                        entry.groupId, entry.itemId!!, entry.uid!!,
                        entry.completed ?: false
                    )
                    if (updated != null) {
                        completionFlow.update { it + (entry.itemId to updated) }
                    }
                    // updated == null: the item doc is gone remotely
                    // (deleted by the creator while this toggle was
                    // queued). Nothing left to sync — drop the entry
                    // instead of retrying a dead doc forever.
                }
                GroupPendingOp.NOTICE -> remote.createNotice(
                    entry.groupId, entry.itemId!!,
                    decodePendingFields(entry.fields)
                )
                GroupPendingOp.ACTIVITY -> remote.addActivity(
                    entry.groupId, entry.itemId!!,
                    decodePendingFields(entry.fields)
                )
                GroupPendingOp.WRITE_LIST -> remote.writeSharedList(
                    entry.groupId, entry.listId!!,
                    decodePendingFields(entry.fields), entry.merge
                )
                GroupPendingOp.DELETE_LIST -> {
                    dropPendingWritesForList(entry.listId!!)
                    remote.deleteSharedListDocs(entry.groupId, entry.listId!!)
                }
                GroupPendingOp.WRITE_LIST_ITEM -> remote.writeSharedListItem(
                    entry.groupId, entry.listId!!, entry.itemId!!,
                    decodePendingFields(entry.fields), entry.merge
                )
                GroupPendingOp.DELETE_LIST_ITEM -> {
                    dropPendingWritesForItem(entry.itemId!!)
                    remote.deleteSharedListItemDocs(
                        entry.groupId, entry.listId!!, entry.itemId!!
                    )
                }
                GroupPendingOp.WRITE_COMMENT -> remote.writeSharedListComment(
                    entry.groupId, entry.listId!!, entry.itemId!!,
                    entry.commentId!!, decodePendingFields(entry.fields)
                )
                GroupPendingOp.DELETE_COMMENT -> {
                    pendingWrites()
                        .filter {
                            it.commentId == entry.commentId &&
                                it.op == GroupPendingOp.WRITE_COMMENT
                        }
                        .forEach { pendingStore.remove(it.key) }
                    remote.deleteSharedListComment(
                        entry.groupId, entry.listId!!, entry.itemId!!, entry.commentId!!
                    )
                }
            }
            // Ack: conditional compare-and-remove inside the store
            // lock. If a newer coalesced write replaced the entry
            // while this drain was in flight, the remove is refused
            // and that newer state drains for its own ack instead of
            // being deleted unsent (CodeRabbit Major, PR #293).
            if (pendingStore.removeIfEquals(entry)) return false
            val current = pendingWrites().firstOrNull { it.key == key }
            return current != null && current != entry
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "pending group write ${entry.op} ${entry.itemId} failed: ${e.message}")
            // Conditional compare-and-update inside the store lock:
            // the failure record can never overwrite a newer edit or
            // resurrect an entry a concurrent clear removed. When it
            // lands, this attempt is simply failed — the updated
            // entry is our own failure record, not a newer edit, so
            // it must not re-drain in this pass.
            val recorded = pendingStore.updateIfEquals(entry) {
                it.copy(attempts = it.attempts + 1, lastError = e.message)
            }
            if (recorded) return false
            // A newer coalesced entry arrived during the failed
            // attempt: drain that state now rather than waiting for
            // the next trigger.
            val current = pendingWrites().firstOrNull { it.key == key }
            return current != null && current != entry
        }
    }

    /**
     * Drops queued writes for one doc that a delete supersedes
     * (create/update/completion/notice for the same id). Without
     * this, a create retry landing after the delete ack would
     * resurrect the doc. The delete entry itself is enqueued after.
     */
    private fun dropPendingWritesForItem(itemId: String) {
        pendingWrites()
            .filter {
                it.itemId == itemId &&
                    it.op != GroupPendingOp.DELETE_ITEM &&
                    it.op != GroupPendingOp.DELETE_LIST_ITEM
            }
            .forEach { pendingStore.remove(it.key) }
    }

    /** Drops queued writes under one shared list that its delete supersedes. */
    private fun dropPendingWritesForList(listId: String) {
        pendingWrites()
            .filter { it.listId == listId && it.op != GroupPendingOp.DELETE_LIST }
            .forEach { pendingStore.remove(it.key) }
    }

    /**
     * Snapshot lists replace the flow wholesale; a notice still in
     * the outbox is not in the snapshot yet and must not vanish from
     * the author's screen until its ack lands it there.
     */
    private fun mergePendingNotices(
        groupId: String,
        snapshot: List<GroupNotice>
    ): List<GroupNotice> {
        val pending = pendingWrites()
            .filter { it.op == GroupPendingOp.NOTICE && it.groupId == groupId }
            .mapNotNull { entry ->
                noticeFromDoc(entry.itemId ?: return@mapNotNull null, groupId, entry.fields)
                    ?.copy(createdAtEpochMillis = entry.createdAtEpochMillis)
            }
            .filter { p -> snapshot.none { it.id == p.id } }
        return (pending + snapshot)
            .sortedByDescending { it.createdAtEpochMillis }
    }

    /** Same snapshot guard as [mergePendingNotices], for history entries. */
    private fun mergePendingActivity(
        groupId: String,
        snapshot: List<GroupActivityEntry>
    ): List<GroupActivityEntry> {
        val pending = pendingWrites()
            .filter { it.op == GroupPendingOp.ACTIVITY && it.groupId == groupId }
            .mapNotNull { entry ->
                activityFromDoc(entry.itemId ?: return@mapNotNull null, groupId, entry.fields)
                    ?.copy(createdAtEpochMillis = entry.createdAtEpochMillis)
            }
            .filter { p -> snapshot.none { it.id == p.id } }
        return (pending + snapshot)
            .sortedByDescending { it.createdAtEpochMillis }
    }

    /** Drops a group's pending writes (purge/delete/leave: the group is gone). */
    private fun clearPendingForGroup(groupId: String) {
        pendingStore.removeForGroup(groupId)
    }

    companion object {
        private const val TAG = "GroupRepository"

        // Process-wide drain coordination, shared with the outbox
        // owner: one drain at a time, oldest entry first — a delete
        // enqueued after a create for the same doc lands after it,
        // and a list item lands after its list. Whichever repository
        // instance triggers a drain, the others see the same job.
        private val pendingDrainMutex = Mutex()
        private val pendingDrainLock = Any()
        private var pendingDrainJob: Job? = null
        private var pendingDrainAgain = false
        // Reconnect drain trigger (CodeRabbit Minor, PR #295): a
        // cache-gated completion entry (WAIT_FOR_SERVER) ends its
        // drain attempt without a queued mutation, and nothing
        // restarted the drain when connectivity returned — the
        // NetworkCallback only updated the status pill, so the
        // entry/pending indicator could sit indefinitely. One
        // process-wide callback, registered at sync start, drains
        // through the latest started repository instance.
        private val connectivityLock = Any()
        private var connectivityManager: ConnectivityManager? = null
        private var connectivityDrainTrigger: (() -> Unit)? = null
        const val DEFAULT_SYNC_WAIT_MS = 3_000L
        // Activity entries are history, not user content: a shorter
        // wait so an offline content write does not pay two full
        // budgets back to back. The entry stays pending and drains
        // in the background either way.
        private const val ACTIVITY_SYNC_WAIT_MS = 500L
        private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private const val CODE_LENGTH = 6
        private const val MAX_CODE_ATTEMPTS = 5
        private const val RECONCILE_LIMIT = 500L
    }

    fun observeGroups(): Flow<List<GroupEntity>> = groupDao.getGroupsFlow()

    suspend fun getGroupById(groupId: String): GroupEntity? =
        withContext(Dispatchers.IO) { groupDao.getGroupById(groupId) }

    suspend fun isCreator(groupId: String, uid: String): Boolean =
        getGroupById(groupId)?.creatorUid == uid

    // ---------------------------------------------------------------- create / join

    private fun generateCode(): String {
        val random = SecureRandom()
        return (1..CODE_LENGTH)
            .map { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] }
            .joinToString("")
    }

    /**
     * Creates a group. Writes are sequential (group doc FIRST, then code doc, then
     * members + mirror in one batch) rather than a single transaction: Firestore
     * security rules evaluate get() against committed state, so the code doc's
     * creator check only passes once the group doc exists. Code uniqueness is
     * enforced by the pre-check + retry loop (1-in-1B code space).
     */
    suspend fun createGroup(userId: String, displayName: String, name: String): GroupResult<GroupEntity> =
        withContext(Dispatchers.IO) {
            if (userId == AuthManager.GUEST_USER_ID) {
                return@withContext GroupResult.Err(GroupError.SIGN_IN_CREATE_GROUP)
            }
            val trimmed = name.trim()
            if (trimmed.isEmpty()) {
                return@withContext GroupResult.Err(GroupError.ENTER_GROUP_NAME)
            }
            var lastError: Exception? = null
            repeat(MAX_CODE_ATTEMPTS) {
                val code = generateCode()
                try {
                    if (remote.getCodeGroupId(code) != null) {
                        return@repeat // collision: regenerate
                    }
                    val groupId = UUID.randomUUID().toString()
                    remote.createGroupDocs(
                        groupId = groupId,
                        groupFields = groupCreateFields(trimmed, code, userId, displayName),
                        code = code,
                        codeFields = codeDocFields(groupId),
                        memberFields = memberCreateFields(userId, displayName, code),
                        mirrorFields = mirrorFields(groupId, trimmed, code)
                    )
                    val entity = GroupEntity(
                        groupId = groupId,
                        name = trimmed,
                        code = code,
                        creatorUid = userId,
                        joinedAtEpochMillis = System.currentTimeMillis()
                    )
                    groupDao.insertGroup(entity)
                    // Sprint 5-5: the group itself is the first
                    // history entry.
                    recordActivity(
                        groupId, GroupActivityType.GROUP_CREATED, userId, displayName
                    )
                    startGroupSync(userId)
                    return@withContext GroupResult.Ok(entity)
                } catch (e: Exception) {
                    lastError = e
                    Log.w(TAG, "createGroup attempt failed: ${e.message}")
                }
            }
            GroupResult.Err(GroupError.CREATE_GROUP_FAILED)
        }

    suspend fun joinGroup(userId: String, displayName: String, rawCode: String): GroupResult<GroupEntity> =
        withContext(Dispatchers.IO) {
            if (userId == AuthManager.GUEST_USER_ID) {
                return@withContext GroupResult.Err(GroupError.SIGN_IN_JOIN_GROUP)
            }
            val code = rawCode.trim().uppercase()
            if (code.isEmpty()) {
                return@withContext GroupResult.Err(GroupError.ENTER_JOIN_CODE)
            }
            try {
                val groupId = remote.getCodeGroupId(code)
                    ?: return@withContext GroupResult.Err(GroupError.CODE_NO_MATCH)
                val existing = groupDao.getGroupById(groupId)
                if (existing != null) {
                    return@withContext GroupResult.Ok(existing) // re-join = no-op success
                }
                val groupFields = remote.getGroupFields(groupId)
                val name = groupFields?.get("name") as? String
                    ?: return@withContext GroupResult.Err(GroupError.GROUP_UNAVAILABLE)
                val creatorUid = groupFields["creatorUid"] as? String ?: ""
                // Sprint 5 fix round 3 — rejoin by an existing member
                // (device test on ci-798: after reinstall the admin
                // could not rejoin by code). A batch.set() on the
                // existing member doc is evaluated by the rules as an
                // UPDATE, and the members block has no allow update —
                // so joinMemberDocs is denied and the whole batch
                // (mirror included) fails. Check membership first: an
                // existing member restores locally instead (mirror +
                // local row + listeners), with no member-doc write and
                // no MEMBER_JOINED entry — this is a restore, not a
                // new join. (A single-doc get of the caller's own doc
                // is rules-safe even for a non-member, unlike the
                // members collection read.)
                val alreadyMember = remote.getMemberDoc(groupId, userId) != null
                if (alreadyMember) {
                    remote.writeMembershipMirror(
                        userId, groupId, mirrorFields(groupId, name, code)
                    )
                } else {
                    remote.joinMemberDocs(
                        groupId = groupId,
                        userId = userId,
                        memberFields = memberCreateFields(userId, displayName, code),
                        mirrorFields = mirrorFields(groupId, name, code)
                    )
                }
                val entity = GroupEntity(
                    groupId = groupId,
                    name = name,
                    code = code,
                    creatorUid = creatorUid,
                    joinedAtEpochMillis = System.currentTimeMillis()
                )
                groupDao.insertGroup(entity)
                if (!alreadyMember) {
                    // Sprint 5-5: joining is history (the re-join
                    // no-op above returns before this — no duplicate
                    // entry) — but a restore is not a join, so it
                    // records nothing.
                    recordActivity(
                        groupId, GroupActivityType.MEMBER_JOINED, userId, displayName
                    )
                }
                startGroupSync(userId)
                GroupResult.Ok(entity)
            } catch (e: Exception) {
                Log.w(TAG, "joinGroup failed: ${e.message}")
                GroupResult.Err(GroupError.JOIN_FAILED)
            }
        }

    // ---------------------------------------------------------------- creator writes

    /**
     * Sprint 5-2 (Q3=(b)): only the group's creator may write items.
     * Members can neither create nor edit — they only complete (the
     * completion-only update rule enforces it remotely too). The local
     * group row is the check; a missing row means "not a member here".
     */
    private suspend fun requireCreator(groupId: String, uid: String): GroupResult<Unit> {
        if (uid == AuthManager.GUEST_USER_ID) {
            return GroupResult.Err(GroupError.SIGN_IN_CHANGE_TASKS)
        }
        val local = groupDao.getGroupById(groupId)
            ?: return GroupResult.Err(GroupError.GROUP_NOT_FOUND)
        if (local.creatorUid != uid) {
            return GroupResult.Err(GroupError.ONLY_CREATOR_CHANGE_TASKS)
        }
        return GroupResult.Ok(Unit)
    }

    /**
     * Shared list (micro-task 2, Q1=(a)): any MEMBER may act on a
     * list — create, add, flip done, assign, comment. The local
     * group row is the check (same proxy as [requireCreator]: a
     * missing row means "not a member here"); the rules enforce
     * membership remotely too. Creator/admin-only actions (rename,
     * delete) check the list row + group row themselves.
     */
    private suspend fun requireMember(groupId: String, uid: String): GroupResult<Unit> {
        if (uid == AuthManager.GUEST_USER_ID) {
            return GroupResult.Err(GroupError.SIGN_IN_USE_LISTS)
        }
        groupDao.getGroupById(groupId)
            ?: return GroupResult.Err(GroupError.GROUP_NOT_FOUND)
        return GroupResult.Ok(Unit)
    }

    /**
     * Creator-only (Q3=(b)): creates a group task — the shared item doc
     * plus the creator's own local row. Members see it arrive through
     * the listener/poll path, with a group badge, in their own list.
     */
    suspend fun createGroupTask(
        groupId: String,
        creatorUid: String,
        title: String,
        description: String?,
        dueDateEpochMillis: Long,
        priority: Priority,
        category: TaskCategory,
        reminderSet: Boolean,
        // Fired once the local row + outbox entry are durable, before
        // the sync wait — a caller cancelled during the wait (chat
        // turn rollback) still learns the id and can compensate.
        onLocalCreated: (TaskEntity) -> Unit = {}
    ): GroupResult<TaskEntity> = withContext(Dispatchers.IO) {
        val creatorCheck = requireCreator(groupId, creatorUid)
        if (creatorCheck is GroupResult.Err) return@withContext creatorCheck
        if (title.trim().isEmpty()) {
            return@withContext GroupResult.Err(GroupError.ENTER_TASK_TITLE)
        }
        val itemId = UUID.randomUUID().toString()
        val payload = mutableMapOf<String, Any>(
            "kind" to "TASK",
            "title" to title,
            "dueDateEpochMillis" to dueDateEpochMillis,
            "priority" to priority.name,
            "category" to category.name,
            "reminderSet" to reminderSet,
            "createdBy" to creatorUid,
            "createdAt" to PendingServerTimestamp,
            "updatedAt" to PendingServerTimestamp
        )
        if (!description.isNullOrBlank()) payload["description"] = description
        if (reminderSet) payload["reminderEpochMillis"] = ReminderManager.dueReminderTriggerMillis(null, dueDateEpochMillis)
        val now = System.currentTimeMillis()
        // S1-4g: a new group row appends at the END of its column (TODO)
        // — a default boardOrder of 0 would collide with the column's
        // top card and break the dense 0..n-1 invariant.
        val boardOrder = (taskDao.getMaxBoardOrder(creatorUid, TaskStatus.TODO.name) ?: -1) + 1
        val task = TaskEntity(
            id = itemId,
            userId = creatorUid,
            title = title,
            description = description,
            dueDateEpochMillis = dueDateEpochMillis,
            priority = priority,
            category = category,
            isCompleted = false,
            reminderSet = reminderSet,
            reminderEpochMillis = if (reminderSet) ReminderManager.dueReminderTriggerMillis(null, dueDateEpochMillis) else null,
            isSyncedToCloud = true, // group rows must never enter the personal sync
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
            groupId = groupId,
            boardOrder = boardOrder
        )
        // Local-first: the creator sees the task in their own list
        // at once, online or not; the outbox entry carries the
        // remote write until the server acks it.
        if (enqueueLocalAndSync(
            GroupPendingWrite(
                key = GroupPendingWrite.keyFor(
                    GroupPendingOp.WRITE_ITEM, groupId, itemId = itemId
                ),
                op = GroupPendingOp.WRITE_ITEM,
                groupId = groupId,
                itemId = itemId,
                fields = encodePendingFields(payload)
            ), ownerUid = creatorUid
        ) {
            taskDao.insertTask(task)
            scheduleGroupTaskAlarm(task)
            onLocalCreated(task)
        } == EnqueueOutcome.FAILED) {
            return@withContext GroupResult.Err(GroupError.POST_TASK_FAILED)
        }
        recordActivity(
            groupId,
            GroupActivityType.TASK_CREATED,
            creatorUid,
            resolveMemberName(groupId, creatorUid),
            itemId = itemId,
            itemTitle = title
        )
        GroupResult.Ok(task)
    }

    /** Creator-only (Q3=(b)): creates a group schedule item (no completion count — Q4=(a)). */
    suspend fun createGroupSchedule(
        groupId: String,
        creatorUid: String,
        title: String,
        startEpochMillis: Long,
        endEpochMillis: Long,
        locationOrLink: String?,
        eventType: String
    ): GroupResult<CalendarEventEntity> = withContext(Dispatchers.IO) {
        val creatorCheck = requireCreator(groupId, creatorUid)
        if (creatorCheck is GroupResult.Err) return@withContext creatorCheck
        if (title.trim().isEmpty()) {
            return@withContext GroupResult.Err(GroupError.ENTER_SCHEDULE_TITLE)
        }
        val itemId = UUID.randomUUID().toString()
        val payload = mutableMapOf<String, Any>(
            "kind" to "SCHEDULE",
            "title" to title,
            "startEpochMillis" to startEpochMillis,
            "endEpochMillis" to endEpochMillis,
            "eventType" to eventType,
            "createdBy" to creatorUid,
            "createdAt" to PendingServerTimestamp,
            "updatedAt" to PendingServerTimestamp
        )
        if (!locationOrLink.isNullOrBlank()) payload["locationOrLink"] = locationOrLink
        val event = CalendarEventEntity(
            id = itemId,
            userId = creatorUid,
            title = title,
            startEpochMillis = startEpochMillis,
            endEpochMillis = endEpochMillis,
            locationOrLink = locationOrLink,
            eventType = eventType,
            isAllDay = false,
            googleCalendarEventId = null, // group schedules never touch Google Calendar
            isFromGoogleCalendar = false,
            groupId = groupId
        )
        if (enqueueLocalAndSync(
            GroupPendingWrite(
                key = GroupPendingWrite.keyFor(
                    GroupPendingOp.WRITE_ITEM, groupId, itemId = itemId
                ),
                op = GroupPendingOp.WRITE_ITEM,
                groupId = groupId,
                itemId = itemId,
                fields = encodePendingFields(payload)
            ), ownerUid = creatorUid
        ) {
            calendarDao.insertEvent(event)
        } == EnqueueOutcome.FAILED) {
            return@withContext GroupResult.Err(GroupError.POST_SCHEDULE_FAILED)
        }
        recordActivity(
            groupId,
            GroupActivityType.SCHEDULE_CREATED,
            creatorUid,
            resolveMemberName(groupId, creatorUid),
            itemId = itemId,
            itemTitle = title
        )
        GroupResult.Ok(event)
    }

    /**
     * Creator-only (Q3=(b)): edits a group task. The member-local
     * completion flag is preserved. [actorUid] is the signed-in user
     * making the edit (the local row's userId is the row owner, not
     * necessarily the actor — never use it for the creator check).
     */
    suspend fun updateGroupTask(
        groupId: String,
        actorUid: String,
        task: TaskEntity
    ): GroupResult<Unit> {
        return withContext(Dispatchers.IO) {
            if (task.groupId != groupId) {
                return@withContext GroupResult.Err(GroupError.TASK_NOT_IN_GROUP)
            }
            val creatorCheck = requireCreator(groupId, actorUid)
            if (creatorCheck is GroupResult.Err) return@withContext creatorCheck
            if (task.title.trim().isEmpty()) {
                return@withContext GroupResult.Err(GroupError.ENTER_TASK_TITLE)
            }
            val payload = mutableMapOf<String, Any>(
                "kind" to "TASK",
                "title" to task.title,
                "dueDateEpochMillis" to task.dueDateEpochMillis,
                "priority" to task.priority.name,
                "category" to task.category.name,
                "reminderSet" to task.reminderSet,
                "updatedAt" to PendingServerTimestamp
            )
            if (!task.description.isNullOrBlank()) payload["description"] = task.description!!
            else payload["description"] = PendingDelete
            if (task.reminderSet) payload["reminderEpochMillis"] = ReminderManager.dueReminderTriggerMillis(task.reminderEpochMillis, task.dueDateEpochMillis)
            else payload["reminderEpochMillis"] = PendingDelete
            val existing = taskDao.getTaskById(task.id)
            val merged = task.copy(
                isCompleted = existing?.isCompleted ?: task.isCompleted,
                completedAtEpochMillis = existing?.completedAtEpochMillis,
                // DONE ⇔ isCompleted: the status twin of the preserved
                // flag must follow it, or the row lands completed in
                // the TODO column (a stale edit passing status TODO
                // while the local row is DONE). When the local row is
                // not completed, the editor's status stands.
                status = if (existing?.isCompleted == true) TaskStatus.DONE
                else task.status,
                isSyncedToCloud = true,
                updatedAtEpochMillis = System.currentTimeMillis()
            )
            if (enqueueLocalAndSync(
                GroupPendingWrite(
                    key = GroupPendingWrite.keyFor(
                        GroupPendingOp.WRITE_ITEM, groupId,
                        itemId = task.id, merge = true, variant = "edit"
                    ),
                    op = GroupPendingOp.WRITE_ITEM,
                    groupId = groupId,
                    itemId = task.id,
                    merge = true,
                    fields = encodePendingFields(payload)
                ), ownerUid = actorUid
            ) {
                taskDao.insertTask(merged)
                scheduleGroupTaskAlarm(merged)
            } == EnqueueOutcome.FAILED) {
                return@withContext GroupResult.Err(GroupError.UPDATE_TASK_FAILED)
            }
            recordActivity(
                groupId,
                GroupActivityType.TASK_EDITED,
                actorUid,
                resolveMemberName(groupId, actorUid),
                itemId = task.id,
                itemTitle = task.title
            )
            GroupResult.Ok(Unit)
        }
    }

    /** Creator-only (Q3=(b)): deletes one group item, locally and remotely. */
    suspend fun deleteGroupItem(
        groupId: String,
        userId: String,
        itemId: String,
        isTask: Boolean
    ): GroupResult<Unit> {
        return withContext(Dispatchers.IO) {
            val creatorCheck = requireCreator(groupId, userId)
            if (creatorCheck is GroupResult.Err) return@withContext creatorCheck
            // The title is needed for the history entry — read it
            // before the local row is deleted below.
            val title = if (isTask) taskDao.getTaskById(itemId)?.title
            else calendarDao.getEventById(itemId)?.title
            if (enqueueLocalAndSync(
                GroupPendingWrite(
                    key = GroupPendingWrite.keyFor(
                        GroupPendingOp.DELETE_ITEM, groupId, itemId = itemId
                    ),
                    op = GroupPendingOp.DELETE_ITEM,
                    groupId = groupId,
                    itemId = itemId
                ), ownerUid = userId
            ) {
                if (isTask) {
                    taskDao.deleteTaskByIdForUser(userId, itemId)
                    reminderManager.cancelReminder(itemId)
                } else {
                    calendarDao.deleteEventByIdForUser(userId, itemId)
                }
                dropPendingWritesForItem(itemId)
            } == EnqueueOutcome.FAILED) {
                return@withContext GroupResult.Err(GroupError.DELETE_ITEM_FAILED)
            }
            recordActivity(
                groupId,
                if (isTask) GroupActivityType.TASK_DELETED else GroupActivityType.SCHEDULE_DELETED,
                userId,
                resolveMemberName(groupId, userId),
                itemId = itemId,
                itemTitle = title
            )
            GroupResult.Ok(Unit)
        }
    }

    // ---------------------------------------------------------------- Sprint 5-0: shared completion + notices

    /**
     * Toggles one member's completion on a group task (feature 31, spec §5).
     *
     * The shared state lives on the item doc (completedBy + completedCount,
     * updated atomically in a transaction — one member counted once, a
     * second tap changes nothing). The member's LOCAL isCompleted flag is
     * updated in the same call, so the local list and the shared count
     * never disagree on this device.
     */
    suspend fun setGroupTaskCompleted(
        groupId: String,
        itemId: String,
        userId: String,
        completed: Boolean,
        source: CompletionSource = CompletionSource.UI_LIST
    ): GroupResult<GroupCompletion> =
        withContext(Dispatchers.IO) {
            if (userId == AuthManager.GUEST_USER_ID) {
                return@withContext GroupResult.Err(GroupError.SIGN_IN_UPDATE_TASK)
            }
            // Local-first: the member's own row is the thing being
            // toggled, so a missing local row is the honest Err (the
            // UI only ever toggles rows it can see). The shared count
            // updates optimistically from the flow; the outbox drain
            // replaces it with the server truth on ack.
            val local = taskDao.getTaskById(itemId)
                ?.takeIf { it.groupId == groupId }
                ?: return@withContext GroupResult.Err(GroupError.TASK_UNAVAILABLE)
            // Ads placement — THIS member's pre-write state. Only a
            // real not-done → done transition emits.
            val wasCompleted = local.isCompleted
            val now = System.currentTimeMillis()
            val merged = local.copy(
                isCompleted = completed,
                completedAtEpochMillis = if (completed) now else null,
                // DONE ⇔ isCompleted; an IN_PROGRESS row that is
                // un-completed keeps IN_PROGRESS, it never drops
                // to TODO through a completion toggle.
                status = if (completed) TaskStatus.DONE
                else if (local.status == TaskStatus.DONE) TaskStatus.TODO
                else local.status,
                updatedAtEpochMillis = now
            )
            val optimistic = toggleCompletion(
                completionFlow.value[itemId] ?: GroupCompletion(),
                userId, completed
            )
            if (enqueueLocalAndSync(
                GroupPendingWrite(
                    key = GroupPendingWrite.keyFor(
                        GroupPendingOp.COMPLETION, groupId,
                        itemId = itemId, uid = userId
                    ),
                    op = GroupPendingOp.COMPLETION,
                    groupId = groupId,
                    itemId = itemId,
                    uid = userId,
                    completed = completed
                ), ownerUid = userId
            ) {
                taskDao.insertTask(merged)
                scheduleGroupTaskAlarm(merged)
                completionFlow.update { it + (itemId to optimistic) }
            } == EnqueueOutcome.FAILED) {
                return@withContext GroupResult.Err(GroupError.SAVE_TASK_FAILED)
            }
            // The drain may have landed the server truth in the flow
            // already; report whichever is current.
            val updated = completionFlow.value[itemId] ?: optimistic
            recordActivity(
                groupId,
                if (completed) GroupActivityType.TASK_COMPLETED
                else GroupActivityType.TASK_REOPENED,
                userId,
                resolveMemberName(groupId, userId),
                itemId = itemId,
                itemTitle = local.title
            )
            // Ads placement (D2 amended): group completions count
            // like personal ones — this member's transition only.
            // Un-complete emits nothing and never decrements.
            if (completed && !wasCompleted) {
                completionListener.onTaskCompleted(
                    CompletionEvent(source = source, groupId = groupId)
                )
            }
            GroupResult.Ok(updated)
        }

    /**
     * Sends a text-only admin notice (feature 32, spec §6). Creator-only:
     * the local group row is the check (the rules enforce it remotely too).
     */
    suspend fun createGroupNotice(
        groupId: String,
        authorUid: String,
        authorName: String,
        rawText: String
    ): GroupResult<GroupNotice> =
        withContext(Dispatchers.IO) {
            if (authorUid == AuthManager.GUEST_USER_ID) {
                return@withContext GroupResult.Err(GroupError.SIGN_IN_SEND_NOTICE)
            }
            val text = rawText.trim()
            if (text.isEmpty()) {
                return@withContext GroupResult.Err(GroupError.WRITE_NOTICE_FIRST)
            }
            if (text.length > MAX_NOTICE_TEXT_LENGTH) {
                return@withContext GroupResult.Err(GroupError.NOTICE_TOO_LONG)
            }
            val local = groupDao.getGroupById(groupId)
                ?: return@withContext GroupResult.Err(GroupError.GROUP_NOT_FOUND)
            if (local.creatorUid != authorUid) {
                return@withContext GroupResult.Err(GroupError.ONLY_CREATOR_SEND_NOTICE)
            }
            // Local-first with a client id: the notice shows at once
            // and a sync retry re-sends the same doc, never a copy.
            val id = UUID.randomUUID().toString()
            val notice = GroupNotice(
                id = id,
                groupId = groupId,
                authorUid = authorUid,
                authorName = authorName,
                text = text,
                createdAtEpochMillis = System.currentTimeMillis()
            )
            if (enqueueLocalAndSync(
                GroupPendingWrite(
                    key = GroupPendingWrite.keyFor(
                        GroupPendingOp.NOTICE, groupId, itemId = id
                    ),
                    op = GroupPendingOp.NOTICE,
                    groupId = groupId,
                    itemId = id,
                    fields = encodePendingFields(
                        noticeToFields(authorUid, authorName, text)
                    )
                ), ownerUid = authorUid
            ) {
                noticesFlow.update { current ->
                    val existing = current[groupId] ?: emptyList()
                    current + (groupId to listOf(notice) + existing.filter { it.id != id })
                }
            } == EnqueueOutcome.FAILED) {
                return@withContext GroupResult.Err(GroupError.SEND_NOTICE_FAILED)
            }
            recordActivity(
                groupId,
                GroupActivityType.NOTICE_SENT,
                authorUid,
                authorName,
                itemTitle = text
            )
            GroupResult.Ok(notice)
        }

    /** Notices of a group, newest first. A failed read returns empty — never throws. */
    suspend fun getGroupNotices(groupId: String): List<GroupNotice> =
        withContext(Dispatchers.IO) {
            try {
                remote.getNotices(groupId).mapNotNull { (id, fields) ->
                    noticeFromDoc(id, groupId, fields)
                }
            } catch (e: Exception) {
                Log.w(TAG, "getGroupNotices failed: ${e.message}")
                emptyList()
            }
        }

    /**
     * Sprint 5-3 — one-shot notices refresh for the detail: reads the
     * list and feeds the flow, so the detail shows notices even before
     * the listener's first snapshot. Returns the fresh list (empty on
     * failure — the previous list stays in the flow, never wiped).
     */
    suspend fun refreshNotices(groupId: String): List<GroupNotice> =
        withContext(Dispatchers.IO) {
            val fresh = getGroupNotices(groupId)
            if (fresh.isNotEmpty()) {
                noticesFlow.update {
                    it + (groupId to mergePendingNotices(groupId, fresh))
                }
            }
            fresh
        }

    /**
     * Sprint 5-3 — notices changed since [lastSeenMs] (the poll
     * query). The worker decides what is genuinely new (see
     * [filterNewNotices]) — notices are not stored locally, so the
     * dedup lives in the worker's seen set, not here.
     */
    suspend fun queryGroupNoticesSince(groupId: String, lastSeenMs: Long): List<GroupNotice> =
        withContext(Dispatchers.IO) { remote.queryNoticesSince(groupId, lastSeenMs) }

    // ---------------------------------------------------------------- Sprint 5-5: activity history + assign

    /** Activity history of a group, newest first. A failed read returns empty — never throws. */
    suspend fun getGroupActivity(groupId: String): List<GroupActivityEntry> =
        withContext(Dispatchers.IO) {
            try {
                remote.getActivity(groupId).mapNotNull { (id, fields) ->
                    activityFromDoc(id, groupId, fields)
                }
            } catch (e: Exception) {
                Log.w(TAG, "getGroupActivity failed: ${e.message}")
                emptyList()
            }
        }

    /**
     * Sprint 5-5 — one-shot activity refresh for the detail: reads the
     * list and feeds the flow, so the detail shows history even before
     * the listener's first snapshot. Returns the fresh list (empty on
     * failure — the previous list stays in the flow, never wiped).
     */
    suspend fun refreshActivity(groupId: String): List<GroupActivityEntry> =
        withContext(Dispatchers.IO) {
            val fresh = getGroupActivity(groupId)
            if (fresh.isNotEmpty()) {
                activityFlow.update {
                    it + (groupId to mergePendingActivity(groupId, fresh))
                }
            }
            fresh
        }

    /** A member's cached display name ("" when unknown — the UI reads blank as "Member"). */
    private suspend fun resolveMemberName(groupId: String, uid: String): String =
        try {
            groupMemberDao.getMembersOnce(groupId)
                .firstOrNull { it.uid == uid }?.displayName ?: ""
        } catch (e: Exception) {
            ""
        }

    /**
     * Sprint 5-5 — records one history entry. Best-effort by design:
     * history must never fail the action it records, so a failure is
     * logged, never thrown. Offline the write queues in Firestore's
     * local cache and syncs on reconnect; the listener re-fires the
     * full list on attach, so the optimistic prepend below is only
     * for instant feedback (the snapshot replaces the whole list,
     * never appends — idempotent).
     */
    private suspend fun recordActivity(
        groupId: String,
        type: String,
        actorUid: String,
        actorName: String,
        itemId: String? = null,
        itemTitle: String? = null,
        assigneeUid: String? = null,
        assigneeName: String? = null
    ) {
        // Best-effort, as the doc above promises: ANY failure here
        // (outbox commit, encoding, local flow) is logged, never
        // thrown — the recorded action already succeeded, and in
        // createGroup a throw would retry the whole creation and
        // duplicate the group (CodeRabbit Major, PR #294).
        try {
            // Local-first like every content write, but with the short
            // activity wait budget: history must never fail or stall the
            // action it records. The entry shows at once; the outbox
            // carries the remote copy until ack (client id, so a retry
            // never duplicates the history entry).
            val id = UUID.randomUUID().toString()
            val entry = GroupActivityEntry(
                id = id,
                groupId = groupId,
                actorUid = actorUid,
                actorName = actorName,
                type = type,
                itemId = itemId,
                itemTitle = itemTitle,
                assigneeUid = assigneeUid,
                assigneeName = assigneeName,
                createdAtEpochMillis = System.currentTimeMillis()
            )
            enqueueLocalAndSync(
                GroupPendingWrite(
                    key = GroupPendingWrite.keyFor(
                        GroupPendingOp.ACTIVITY, groupId, itemId = id
                    ),
                    op = GroupPendingOp.ACTIVITY,
                    groupId = groupId,
                    itemId = id,
                    fields = encodePendingFields(
                        activityToFields(
                            actorUid, actorName, type, itemId, itemTitle,
                            assigneeUid, assigneeName
                        )
                    )
                ), ownerUid = actorUid,
                waitMs = minOf(syncWaitMs, ACTIVITY_SYNC_WAIT_MS)
            ) {
                activityFlow.update { current ->
                    val existing = current[groupId] ?: emptyList()
                    current + (groupId to listOf(entry) + existing.filter { it.id != id })
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "recordActivity failed: ${e.message}")
        }
    }

    /**
     * Sprint 5-5 — creator-only assign (feature 36, Q3=(b): assigning
     * is an edit, so only the creator assigns). The assignee must be a
     * current member; null unassigns. Writes assigneeUid + the
     * denormalized assigneeName to the item doc (merge) and the local
     * row, so the name shows in the member's own list from the row
     * alone. No alarm change — the assignee does not change the
     * reminder. Records TASK_ASSIGNED / TASK_UNASSIGNED history.
     */
    suspend fun assignGroupTask(
        groupId: String,
        actorUid: String,
        itemId: String,
        assigneeUid: String?
    ): GroupResult<Unit> = withContext(Dispatchers.IO) {
        val creatorCheck = requireCreator(groupId, actorUid)
        if (creatorCheck is GroupResult.Err) return@withContext creatorCheck
        val local = taskDao.getTaskById(itemId)
            ?: return@withContext GroupResult.Err(GroupError.TASK_UNAVAILABLE)
        if (local.groupId != groupId) {
            return@withContext GroupResult.Err(GroupError.TASK_NOT_IN_GROUP)
        }
        val assigneeName: String? = if (assigneeUid == null) {
            null
        } else {
            var member = groupMemberDao.getMembersOnce(groupId)
                .firstOrNull { it.uid == assigneeUid }
            if (member == null) {
                // Stale cache (a member joined on another device): one
                // remote refresh before refusing.
                try {
                    refreshGroupMembers(groupId)
                } catch (e: Exception) {
                    Log.w(TAG, "assignGroupTask member refresh failed: ${e.message}")
                }
                member = groupMemberDao.getMembersOnce(groupId)
                    .firstOrNull { it.uid == assigneeUid }
            }
            member?.displayName
                ?: return@withContext GroupResult.Err(GroupError.MEMBER_NOT_IN_GROUP)
        }
        val payload = mutableMapOf<String, Any>(
            "updatedAt" to PendingServerTimestamp
        )
        if (assigneeUid == null) {
            payload["assigneeUid"] = PendingDelete
            payload["assigneeName"] = PendingDelete
        } else {
            payload["assigneeUid"] = assigneeUid
            payload["assigneeName"] = assigneeName ?: ""
        }
        if (enqueueLocalAndSync(
            GroupPendingWrite(
                key = GroupPendingWrite.keyFor(
                    GroupPendingOp.WRITE_ITEM, groupId,
                    itemId = itemId, merge = true, variant = "assign"
                ),
                op = GroupPendingOp.WRITE_ITEM,
                groupId = groupId,
                itemId = itemId,
                merge = true,
                fields = encodePendingFields(payload)
            ), ownerUid = actorUid
        ) {
            taskDao.insertTask(
                local.copy(
                    assigneeUid = assigneeUid,
                    assigneeName = assigneeName,
                    updatedAtEpochMillis = System.currentTimeMillis()
                )
            )
        } == EnqueueOutcome.FAILED) {
            return@withContext GroupResult.Err(GroupError.ASSIGN_TASK_FAILED)
        }
        recordActivity(
            groupId = groupId,
            type = if (assigneeUid == null) GroupActivityType.TASK_UNASSIGNED
            else GroupActivityType.TASK_ASSIGNED,
            actorUid = actorUid,
            actorName = resolveMemberName(groupId, actorUid),
            itemId = itemId,
            itemTitle = local.title,
            assigneeUid = assigneeUid,
            assigneeName = assigneeName
        )
        GroupResult.Ok(Unit)
    }

    // ---------------------------------------------------------------- Phase 3: members / leave / delete

    /**
     * Member list with a Room cache (minimization): the detail view reads
     * the cache instantly and refreshes in the background, instead of a
     * full one-shot members query on every open.
     */
    fun observeGroupMembers(groupId: String): Flow<List<GroupMember>> =
        groupMemberDao.getMembersFlow(groupId).map { rows ->
            rows.map { GroupMember(uid = it.uid, displayName = it.displayName) }
        }

    suspend fun getCachedGroupMembers(groupId: String): List<GroupMember> =
        withContext(Dispatchers.IO) {
            groupMemberDao.getMembersOnce(groupId)
                .map { GroupMember(uid = it.uid, displayName = it.displayName) }
        }

    /**
     * Step 2-2 — Profile Edit fan-out: carry a display-name edit
     * into every group the user belongs to.
     *
     * The membership mirror (users/{uid}/groupMemberships) lists
     * the groups; for each one the remote member doc's displayName
     * is updated (the live rules allow exactly this: own doc,
     * displayName key only) and the local cache row follows, so the
     * member list shows the new name without waiting for the next
     * poll. A per-group failure is logged and skipped — a stale
     * mirror (left on another device) must never block the others,
     * and a failed group simply keeps the old name until the next
     * edit retries it.
     *
     * Deliberately NOT renamed here: task assignee names and
     * activity history. Both snapshot the name at the time (the
     * assignee recorded when the task was assigned; the actor
     * recorded when the event happened) — rewriting them would
     * rewrite history.
     */
    suspend fun updateMemberDisplayName(userId: String, displayName: String) =
        withContext(Dispatchers.IO) {
            if (userId == AuthManager.GUEST_USER_ID) return@withContext
            val mirrors = try {
                remote.getMembershipMirrors(userId)
            } catch (e: Exception) {
                Log.w(TAG, "updateMemberDisplayName: mirror read failed: ${e.message}")
                return@withContext
            }
            for (mirror in mirrors) {
                val groupId = mirror["groupId"] as? String ?: continue
                if (groupId.isBlank()) continue
                try {
                    remote.updateMemberDisplayName(groupId, userId, displayName)
                    groupMemberDao.updateMemberDisplayName(groupId, userId, displayName)
                } catch (e: Exception) {
                    Log.w(TAG, "updateMemberDisplayName failed for group $groupId: ${e.message}")
                }
            }
        }

    /**
     * Remote refresh: fetch the member list, replace the cache, return
     * the fresh list. On failure the cache is left untouched and the
     * cached list is returned, so a failed refresh never wipes the
     * detail view.
     */
    suspend fun refreshGroupMembers(groupId: String): List<GroupMember> =
        withContext(Dispatchers.IO) {
            try {
                val fresh = remote.getMemberFields(groupId).map { (docId, fields) ->
                    // S5: trust the doc id, never the uid field — a forged
                    // field uid (another member's) must not create a row
                    // under that uid. The rules now pin data.uid to the
                    // writer too; this is the read-side half.
                    memberFromDoc(docId, fields)
                }.sortedBy { it.displayName.lowercase() }
                groupMemberDao.replaceMembers(
                    groupId,
                    fresh.map {
                        GroupMemberEntity(
                            groupId = groupId,
                            uid = it.uid,
                            displayName = it.displayName,
                            cachedAtEpochMillis = System.currentTimeMillis()
                        )
                    }
                )
                fresh
            } catch (e: Exception) {
                Log.w(TAG, "refreshGroupMembers failed: ${e.message}")
                getCachedGroupMembers(groupId)
            }
        }

    /**
     * One doc get serving both the worker's existence check and the
     * reconcile gate: whether the group still exists, and its
     * lastDeleteAt signal (epoch ms, or -1 when the field is absent —
     * pre-gating group docs — or the read failed). Callers must never
     * purge on a failed read.
     */
    suspend fun getGroupDeleteSignal(groupId: String): Pair<Boolean, Long> =
        withContext(Dispatchers.IO) { remote.getGroupDeleteSignal(groupId) }

    /**
     * Local purge for one group: cancel its alarms, delete its local
     * tasks/events and its group row, drop its listeners, and clear its
     * poll watermarks (so a later rejoin gets a fresh baseline tick
     * instead of a notification flood). Remote state is untouched —
     * callers delete remotely first where required.
     */
    suspend fun purgeLocalGroup(userId: String, groupId: String) {
        withContext(Dispatchers.IO) {
            // The group is gone (deleted/left/purged): its queued
            // writes are moot and must go first, or the reconcile
            // guard below would keep pending rows alive. (Leave's
            // MEMBER_LEFT activity entry is acked before this in the
            // online path; leave itself is server-first, so there is
            // no offline leave to lose it from.)
            clearPendingForGroup(groupId)
            // S5-2: drop this group's shared completions from the flow
            // before the rows go (a later rejoin re-fires the listener
            // snapshot and repopulates them — never a stale count).
            val taskIds = taskDao.getTaskIdsByGroupId(userId, groupId)
            completionFlow.update { current -> current - taskIds.toSet() }
            // S5-3: same for notices — a later rejoin re-fires the
            // notices snapshot and repopulates them.
            noticesFlow.update { current -> current - groupId }
            // S5-5: same for activity — a later rejoin re-fires the
            // activity snapshot and repopulates it.
            activityFlow.update { current -> current - groupId }
            try {
                reconcileGroupItems(userId, groupId, emptySet())
            } catch (e: Exception) {
                Log.w(TAG, "purgeLocalGroup reconcile failed: ${e.message}")
            }
            // Shared lists (micro-task 2): the group's lists go too —
            // Room CASCADE deletes their items + comments. Without
            // this a purged group's lists would linger locally with
            // no group row left to show them under.
            sharedListDao.deleteListsByGroupId(groupId)
            groupDao.deleteGroupById(groupId)
            groupMemberDao.deleteMembersByGroupId(groupId)
            stopGroupListener(groupId)
            GroupPollWorker.clearGroupState(context, groupId)
        }
    }

    /**
     * S1 (security fix): sign-out clear — removes ALL local group data so
     * the next account (or guest) on a shared device sees nothing of the
     * previous user: groups, member cache, group task/event rows (userId-
     * neutral — rows synced by the previous account carry its uid),
     * shared lists + items + comments, poll watermarks, and the in-memory
     * listener state. The periodic poll is cancelled (its doc comment
     * says "sign-out path only" — until now it had no caller).
     *
     * Listeners stop FIRST so no listener/poll tick can resurrect rows
     * mid-clear. Group task alarms are cancelled before their rows go
     * (same pattern as purgeLocalGroup via reconcileGroupItems) so no
     * reminder for a deleted group task can fire after sign-out.
     *
     * Safe to clear: Firestore's membership mirror is the source of
     * truth — re-sign-in restores the groups via
     * [restoreGroupsFromMirror] (proven by
     * GroupRepositoryTest.signOutClear_thenSignInRestoresFromMirror).
     * Called from [AuthManager.signOut] (both entry points flow through
     * it) and from AuthManager.purgeLocalData (account deletion).
     */
    suspend fun clearAllLocalGroupsForSignOut() {
        withContext(Dispatchers.IO) {
            stopGroupSync()
            val groupIds = groupDao.getGroupIdsOnce()
            for (groupId in groupIds) {
                GroupPollWorker.clearGroupState(context, groupId)
            }
            try {
                GroupPollWorker.cancel(context)
            } catch (e: Exception) {
                // Best effort only: WorkManager may be uninitialized in
                // unit tests — the DB clear below must never fail because
                // of it. In production the poll is scheduled on sign-in.
                Log.w(TAG, "clearAllLocalGroupsForSignOut: poll cancel failed: ${e.message}")
            }
            for (taskId in taskDao.getAllGroupTaskIds()) {
                reminderManager.cancelReminder(taskId)
            }
            taskDao.deleteAllGroupTaskRows()
            calendarDao.deleteAllGroupEventRows()
            sharedListDao.clearAllLists()
            sharedListItemDao.clearAllItems()
            sharedListCommentDao.clearAllComments()
            groupMemberDao.clearAllMembers()
            groupDao.clearAllGroups()
            completionFlow.update { emptyMap() }
            noticesFlow.update { emptyMap() }
            activityFlow.update { emptyMap() }
            // Sign-out: the next account must not inherit (or sync)
            // the previous account's queued writes. Invalidate
            // inline operations first so one resuming after this
            // clear cannot enqueue the old account's activity.
            GroupPendingWriteStore.invalidateInFlight()
            pendingStore.clear()
        }
    }

    /** Member leave: remote membership + mirror first, local purge second. */
    suspend fun leaveGroup(userId: String, groupId: String): GroupResult<Unit> =
        withContext(Dispatchers.IO) {
            if (userId == AuthManager.GUEST_USER_ID) {
                return@withContext GroupResult.Err(GroupError.SIGN_IN_LEAVE_GROUP)
            }
            val local = groupDao.getGroupById(groupId)
                ?: return@withContext GroupResult.Err(GroupError.GROUP_NOT_FOUND)
            if (local.creatorUid == userId) {
                return@withContext GroupResult.Err(GroupError.CREATOR_CANNOT_LEAVE)
            }
            try {
                remote.deleteMemberDocs(groupId, userId)
                // S5-2 (Q6=(a)): leaving removes the member from the
                // shared counts — best-effort sweep, never fails the
                // leave itself (the display filters to current members
                // too, so a partial sweep can never show a stale count;
                // a rejoin is fresh because the UID is gone from the
                // arrays). Bounded by the poll query limit (50 docs).
                try {
                    sweepLeaverCompletions(groupId, userId)
                } catch (e: Exception) {
                    Log.w(TAG, "leaveGroup completion sweep failed: ${e.message}")
                }
                // Sprint 5-5: the leave stays in history (the entry
                // keeps the leaver's name — it is denormalized at
                // write time, so it still reads after they go).
                recordActivity(
                    groupId,
                    GroupActivityType.MEMBER_LEFT,
                    userId,
                    resolveMemberName(groupId, userId)
                )
                purgeLocalGroup(userId, groupId)
                GroupResult.Ok(Unit)
            } catch (e: Exception) {
                Log.w(TAG, "leaveGroup failed: ${e.message}")
                GroupResult.Err(GroupError.LEAVE_GROUP_FAILED)
            }
        }

    /**
     * Removes [uid] from the completedBy array of every item doc they
     * had completed. Reads the current docs first (only completed
     * items need a toggle — the array ops in runCompletionToggle are
     * idempotent, but a blind toggle would also move the count).
     * queryItemsSince(0) returns every item doc (60s overlap window
     * is irrelevant at epoch 0), capped at the poll query limit.
     */
    private suspend fun sweepLeaverCompletions(groupId: String, uid: String) {
        val docs = remote.queryItemsSince(groupId, 0L)
        for (doc in docs) {
            if (uid in doc.completedBy) {
                remote.runCompletionToggle(groupId, doc.id, uid, false)
            }
        }
    }

    /**
     * Creator delete cascade. Order matters: the code-doc and mirror
     * delete rules read the group doc, so the group doc is deleted
     * LAST. D3: the creator's own member doc shares the final atomic
     * batch with the group doc — any earlier failure leaves the
     * creator still a member, so a retry works instead of dying on
     * the members query. Local purge runs only after the full remote
     * cascade succeeds, so a partial failure leaves local state
     * consistent.
     */
    suspend fun deleteGroup(userId: String, groupId: String): GroupResult<Unit> =
        withContext(Dispatchers.IO) {
            if (userId == AuthManager.GUEST_USER_ID) {
                return@withContext GroupResult.Err(GroupError.SIGN_IN_DELETE_GROUP)
            }
            val local = groupDao.getGroupById(groupId)
                ?: return@withContext GroupResult.Err(GroupError.GROUP_NOT_FOUND)
            if (local.creatorUid != userId) {
                return@withContext GroupResult.Err(GroupError.ONLY_CREATOR_DELETE_GROUP)
            }
            try {
                val code = remote.getGroupFields(groupId)?.get("code") as? String
                // D3: userId is the verified creator here (checked
                // above) — the cascade holds the creator's member doc
                // back for the final atomic batch with the group doc.
                remote.deleteGroupDocs(groupId, code, userId)
                purgeLocalGroup(userId, groupId)
                GroupResult.Ok(Unit)
            } catch (e: Exception) {
                Log.w(TAG, "deleteGroup failed: ${e.message}")
                GroupResult.Err(GroupError.DELETE_GROUP_FAILED)
            }
        }

    /**
     * S3 PR-1 — account-deletion cleanup, group part. Deletes every
     * group the user created (via [deleteGroup], the D3 cascade — now
     * including shared lists) and clears the user's traces in groups
     * they did not create (own comments, own lists/items, own
     * completedBy entries). Activity entries in other groups stay —
     * group history, by the PO's decision.
     *
     * Runs BEFORE AuthManager's membership purge: the cascade reads
     * and the trace cleanup both need the user to still be a member —
     * purging membership first would DENY the cascade's subcollection
     * reads (all require isGroupMember). Returns Err on the first
     * failure (B1: the account deletion aborts, the account stays
     * intact, retry is possible). GROUP_NOT_FOUND for one group means
     * "already deleted in an earlier attempt" — skip it and continue,
     * so a retry never sticks on a group that is already gone.
     *
     * Enumeration is the mirror UNION local rows: the mirror is the
     * only way to find groups the user never opened the Groups tab
     * for, and local rows are the only way to find a group whose
     * mirrors were already deleted by a failed D3 final batch
     * (restoreGroupsFromMirror would purge exactly those rows as
     * "left on another device", so it must NOT run here — a missing
     * local row is rebuilt from the group fields instead).
     */
    suspend fun deleteOwnedGroupsAndClearTraces(userId: String): GroupResult<Unit> =
        withContext(Dispatchers.IO) {
            if (userId == AuthManager.GUEST_USER_ID) {
                return@withContext GroupResult.Ok(Unit)
            }
            try {
                val mirrors = remote.getMembershipMirrors(userId)
                val mirrorByGroupId = mirrors.mapNotNull { mirror ->
                    val gid = mirror["groupId"] as? String ?: return@mapNotNull null
                    gid to mirror
                }.toMap()
                val candidateIds = mirrorByGroupId.keys + groupDao.getGroupIdsOnce()
                for (groupId in candidateIds) {
                    val fields = remote.getGroupFields(groupId)
                    if (fields == null) {
                        // Group doc gone (deleted in an earlier attempt,
                        // or a stale mirror): nothing to delete here.
                        // The membership purge that follows removes the
                        // stale mirror.
                        continue
                    }
                    if (fields["creatorUid"] as? String == userId) {
                        ensureLocalGroupRow(userId, groupId, fields, mirrorByGroupId[groupId])
                        when (val result = deleteGroup(userId, groupId)) {
                            is GroupResult.Ok -> Unit
                            is GroupResult.Err -> {
                                if (result.error == GroupError.GROUP_NOT_FOUND) {
                                    // Already deleted in an earlier
                                    // attempt — move on.
                                    continue
                                }
                                return@withContext result
                            }
                        }
                    } else {
                        clearTracesInOtherGroup(groupId, userId)
                    }
                }
                GroupResult.Ok(Unit)
            } catch (e: Exception) {
                Log.w(TAG, "deleteOwnedGroupsAndClearTraces failed: ${e.message}")
                GroupResult.Err(GroupError.DELETE_GROUP_FAILED)
            }
        }

    /**
     * S3 PR-1 — rebuilds the local row [deleteGroup] needs, from the
     * group doc's fields (mirror as fallback for name/code). Without
     * it, deleting from Settings — where the user may never have
     * opened the Groups tab — would fail every own group with
     * GROUP_NOT_FOUND. The row is transient: deleteGroup purges it
     * right after the cascade.
     */
    private suspend fun ensureLocalGroupRow(
        userId: String,
        groupId: String,
        fields: Map<String, Any?>,
        mirror: Map<String, Any?>?
    ) {
        if (groupDao.getGroupById(groupId) != null) return
        val name = mirror?.get("groupName") as? String
            ?: fields["name"] as? String ?: ""
        val code = mirror?.get("code") as? String
            ?: fields["code"] as? String ?: ""
        groupDao.insertGroup(
            GroupEntity(
                groupId = groupId,
                name = name,
                code = code,
                creatorUid = userId,
                joinedAtEpochMillis = System.currentTimeMillis()
            )
        )
    }

    /**
     * S3 PR-1 — clears the user's traces in a group they did not
     * create: their uid out of items' completedBy (reuses
     * [sweepLeaverCompletions], bounded by the poll query limit —
     * past 50 docs the remainder is PR-2's trigger job), whole lists
     * they created, items they added, and comments they wrote.
     * Activity entries stay (group history, PO decision). Throws on
     * failure — the caller aborts the deletion (B1).
     */
    private suspend fun clearTracesInOtherGroup(groupId: String, uid: String) {
        sweepLeaverCompletions(groupId, uid)
        for (list in remote.getSharedLists(groupId)) {
            if (list.createdByUid == uid) {
                remote.deleteSharedListDocs(groupId, list.id)
                continue
            }
            val items = remote.querySharedListItemsSince(groupId, list.id, 0L)
            for (item in items) {
                if (item.addedByUid == uid) {
                    remote.deleteSharedListItemDocs(groupId, list.id, item.id)
                    continue
                }
                val comments = remote.querySharedListCommentsSince(groupId, list.id, item.id, 0L)
                for (comment in comments) {
                    if (comment.authorUid == uid) {
                        remote.deleteSharedListComment(groupId, list.id, item.id, comment.id)
                    }
                }
            }
        }
    }

    /**
     * Restores groups from the membership mirror after a fresh install or a
     * new-device sign-in. Room is wiped on uninstall, and startGroupSync only
     * knows local group ids — without this, groups that still exist in
     * Firestore stay invisible. The mirror is the source of truth for
     * membership and already carries groupId + groupName + code, so no extra
     * reads are needed for the local rows (one group-doc get per group only
     * verifies the group still exists).
     *
     * Additive only and idempotent: existing local rows are never touched
     * (re-sign-in never duplicates). A mirror whose group doc is gone is
     * stale, so it is skipped locally and its mirror doc deleted, so it can
     * never resurrect the group. Empty mirror list = no-op. Guests = no-op.
     * Failures are logged, never thrown, so a restore failure can never
     * block the sync that follows.
     */
    suspend fun restoreGroupsFromMirror(userId: String) {
        if (userId == AuthManager.GUEST_USER_ID) return
        try {
            withContext(Dispatchers.IO) {
                val mirrors = remote.getMembershipMirrors(userId)
                // C12: the mirror is deleted atomically with membership —
                // leaveGroup and deleteGroup remove the member doc and the
                // mirror in one batch — so a local group with no mirror
                // entry means "left on another device". Purge it here
                // instead of letting it linger with frozen items. This runs
                // on every sign-in (MainActivity) and costs zero extra
                // reads (the mirror list is already fetched). A failed
                // mirror read throws before this point, so a transient
                // failure can never purge a healthy group.
                val mirrorIds = mirrors.map { it["groupId"] as? String ?: "" }.toSet()
                for (localId in groupDao.getGroupIdsOnce()) {
                    if (localId !in mirrorIds) {
                        Log.w(TAG, "restoreGroupsFromMirror: purging stale local group $localId (no mirror entry — left on another device)")
                        purgeLocalGroup(userId, localId)
                    }
                }
                for (mirror in mirrors) {
                    val groupId = mirror["groupId"] as? String ?: continue
                    if (groupDao.getGroupById(groupId) != null) continue
                    val groupFields = remote.getGroupFields(groupId)
                    if (groupFields == null) {
                        // Stale mirror: the group is gone, so drop the mirror too.
                        remote.deleteMembershipMirror(userId, groupId)
                        continue
                    }
                    val name = mirror["groupName"] as? String
                        ?: groupFields["name"] as? String ?: continue
                    val code = mirror["code"] as? String
                        ?: groupFields["code"] as? String ?: ""
                    groupDao.insertGroup(
                        GroupEntity(
                            groupId = groupId,
                            name = name,
                            code = code,
                            creatorUid = groupFields["creatorUid"] as? String ?: "",
                            joinedAtEpochMillis = System.currentTimeMillis()
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "restoreGroupsFromMirror failed: ${e.message}")
        }
    }

    // ---------------------------------------------------------------- listeners

    fun startGroupSync(userId: String) {
        if (userId == AuthManager.GUEST_USER_ID) return
        stopGroupSync()
        // Establish the session owner BEFORE draining: entries a
        // failed sign-out clear retained for another account are
        // purged best-effort and stay isolated either way.
        pendingStore.setActiveOwner(userId)
        synchronized(connectivityLock) {
            connectivityDrainTrigger = { drainPendingInBackground() }
        }
        registerConnectivityDrain()
        // Offline local-first: anything still pending from a previous
        // session (app killed offline, ack lost) drains now.
        drainPendingInBackground()
        repoScope.launch {
            val groupIds = groupDao.getGroupIdsOnce()
            for (groupId in groupIds) {
                attachGroupListener(userId, groupId)
                attachGroupDocListener(userId, groupId)
                attachNoticesListener(groupId)
                attachActivityListener(groupId)
            }
        }
    }

    /** Session generation to capture before reading the account uid. */
    fun pendingSessionGeneration(): Long = pendingStore.sessionGeneration()

    /**
     * Poll-worker session adoption, bound to the generation
     * captured before the worker read [userId]: the worker
     * constructs its own repository in a possibly fresh process,
     * where no sync start has established the outbox owner —
     * without this its pending guards would read an isolated
     * (empty) flow and reconcile could delete not-yet-acked
     * rows. False = the session changed since the capture
     * (sign-out / another account): owner and pending writes are
     * untouched and the worker must stop (CodeRabbit Major,
     * PR #295 full review).
     */
    fun adoptPendingOwner(userId: String, generation: Long): Boolean =
        pendingStore.adoptPendingOwner(userId, generation)

    /** True while the worker's captured session is still live. */
    fun isPendingSessionCurrent(userId: String, generation: Long): Boolean =
        pendingStore.isSessionCurrent(userId, generation)

    /** One process-wide reconnect callback (see companion). */
    private fun registerConnectivityDrain() {
        val manager = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE)
            as? ConnectivityManager ?: return
        synchronized(connectivityLock) {
            // One callback per manager instance (the production
            // manager is a process singleton).
            if (connectivityManager === manager) return
            connectivityManager = manager
        }
        try {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    onConnectivityRestored()
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    capabilities: NetworkCapabilities
                ) {
                    if (capabilities.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_INTERNET
                    )
                    ) {
                        onConnectivityRestored()
                    }
                }
            }
            manager.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build(),
                callback
            )
        } catch (e: Exception) {
            // Best-effort: sync start / listener / manual retry
            // drains still apply without the reconnect trigger.
            Log.w(TAG, "connectivity drain callback failed: ${e.message}")
            synchronized(connectivityLock) {
                if (connectivityManager === manager) connectivityManager = null
            }
        }
    }

    private fun onConnectivityRestored() {
        val trigger = synchronized(connectivityLock) { connectivityDrainTrigger }
        trigger?.invoke()
    }

    fun stopGroupSync() {
        // No reconnect drain while sync is stopped (sign-out): the
        // next startGroupSync re-arms the trigger for its session.
        synchronized(connectivityLock) { connectivityDrainTrigger = null }
        // In-flight drains stop with sync; their entries stay in the
        // outbox and re-drain on the next startGroupSync.
        synchronized(pendingDrainLock) {
            pendingDrainJob?.cancel()
            pendingDrainJob = null
        }
        groupListeners.values.forEach { it() }
        groupListeners.clear()
        groupDocListeners.values.forEach { it() }
        groupDocListeners.clear()
        noticeListeners.values.forEach { it() }
        noticeListeners.clear()
        activityListeners.values.forEach { it() }
        activityListeners.clear()
    }

    /** Drops all four listeners for one group (leave/delete/purge path). */
    private fun stopGroupListener(groupId: String) {
        groupListeners.remove(groupId)?.invoke()
        groupDocListeners.remove(groupId)?.invoke()
        noticeListeners.remove(groupId)?.invoke()
        activityListeners.remove(groupId)?.invoke()
    }

    /**
     * Sprint 5-3 — watches a group's notices: every snapshot replaces
     * the flow entry (newest first), so the detail list updates live
     * while the app is open (spec §6) and the poll worker's baseline
     * never needs a local copy.
     */
    private fun attachNoticesListener(groupId: String) {
        try {
            val remove = remote.addNoticesListener(groupId) { notices ->
                noticesFlow.update {
                    it + (groupId to mergePendingNotices(groupId, notices))
                }
            }
            noticeListeners[groupId] = remove
        } catch (e: Exception) {
            Log.w(TAG, "Failed to attach notices listener for $groupId: ${e.message}")
        }
    }

    /**
     * Sprint 5-5 — watches a group's activity history: every snapshot
     * replaces the flow entry (newest first), so the detail list
     * updates live while the app is open (spec §6) and the poll
     * worker's baseline never needs a local copy.
     */
    private fun attachActivityListener(groupId: String) {
        try {
            val remove = remote.addActivityListener(groupId) { entries ->
                activityFlow.update {
                    it + (groupId to mergePendingActivity(groupId, entries))
                }
            }
            activityListeners[groupId] = remove
        } catch (e: Exception) {
            Log.w(TAG, "Failed to attach activity listener for $groupId: ${e.message}")
        }
    }

    /**
     * Watches the group doc itself: when the creator deletes the group,
     * the doc vanishes (the items listener alone cannot see this, since
     * deleting a parent doc leaves its subcollections behind). Members
     * then purge locally; the creator's cascade already removed the
     * remote members/mirrors, so no remote cleanup is needed here.
     */
    private fun attachGroupDocListener(userId: String, groupId: String) {
        try {
            val remove = remote.addGroupDocListener(groupId) {
                repoScope.launch { purgeLocalGroup(userId, groupId) }
            }
            groupDocListeners[groupId] = remove
        } catch (e: Exception) {
            Log.w(TAG, "Failed to attach group-doc listener for $groupId: ${e.message}")
        }
    }

    // ---------------------------------------------------------------- listeners (items)

    private fun attachGroupListener(userId: String, groupId: String) {
        try {
            val remove = remote.addItemsListener(groupId) { changes ->
                repoScope.launch {
                    for (change in changes) {
                        when (change) {
                            is GroupItemChange.Upsert -> when (change.doc.kind) {
                                "TASK" -> applyGroupTaskDoc(userId, groupId, change.doc)
                                "SCHEDULE" -> applyGroupScheduleDoc(userId, groupId, change.doc)
                            }
                            is GroupItemChange.Removed -> {
                                val id = change.id
                                // Deleted remotely: a queued edit for
                                // this doc must not resurrect it on
                                // drain. (An offline-created doc has
                                // no remote copy, so it never gets a
                                // Removed event.)
                                dropPendingWritesForItem(id)
                                if (taskDao.getTaskById(id) != null) {
                                    taskDao.deleteTaskById(id)
                                    reminderManager.cancelReminder(id)
                                } else if (calendarDao.getEventById(id) != null) {
                                    calendarDao.deleteEventById(id)
                                }
                            }
                        }
                    }
                }
            }
            groupListeners[groupId] = remove
        } catch (e: Exception) {
            Log.w(TAG, "Failed to attach listener for $groupId: ${e.message}")
        }
    }

    private suspend fun applyGroupTaskDoc(userId: String, groupId: String, doc: GroupItemDoc) {
        // A pending local write is newer than this snapshot: applying
        // the stale doc would revert the user's offline edit (and
        // the optimistic completion count). Skip until ack; the
        // post-ack snapshot then applies cleanly.
        if (hasPendingForItem(doc.id)) {
            drainPendingInBackground()
            return
        }
        val priority = try {
            Priority.valueOf(doc.priority ?: "MEDIUM")
        } catch (e: Exception) {
            Priority.MEDIUM
        }
        val category = try {
            TaskCategory.valueOf(doc.category ?: "WORK")
        } catch (e: Exception) {
            TaskCategory.WORK
        }
        // S5-2: the shared completion rides on the doc — feed the flow
        // so the detail count updates on every listener/poll upsert.
        completionFlow.update {
            it + (doc.id to GroupCompletion(doc.completedBy, doc.completedCount))
        }
        val existing = taskDao.getTaskById(doc.id)
        val task = TaskEntity(
            id = doc.id,
            userId = userId,
            title = doc.title,
            description = doc.description,
            dueDateEpochMillis = doc.dueDateEpochMillis ?: System.currentTimeMillis(),
            priority = priority,
            category = category,
            isCompleted = existing?.isCompleted ?: false,
            completedAtEpochMillis = existing?.completedAtEpochMillis,
            reminderSet = doc.reminderSet,
            reminderEpochMillis = doc.reminderEpochMillis,
            recurrenceRule = null,
            isSyncedToCloud = true,
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: System.currentTimeMillis(),
            updatedAtEpochMillis = System.currentTimeMillis(),
            groupId = groupId,
            // Sprint 5-5: the assignee rides on the doc — feed the
            // local row so the member's own list shows the name from
            // the row alone (no member lookup exists there).
            assigneeUid = doc.assigneeUid,
            assigneeName = doc.assigneeName,
            // S1-4g: the doc carries no status and no order — both are
            // LOCAL state. A member's local completion (status DONE) and
            // local Board order must survive reconciliation, or every
            // snapshot would flip completed group rows back to TODO and
            // reset their boardOrder to 0. A row never seen before
            // appends at the END of TODO.
            status = existing?.status ?: TaskStatus.TODO,
            boardOrder = existing?.boardOrder
                ?: ((taskDao.getMaxBoardOrder(userId, TaskStatus.TODO.name) ?: -1) + 1),
            // Sprint 5 fix round 2 — the plan is LOCAL state too
            // (device test on ci-797: a group task planned in Plan
            // never reached Today). The doc carries no plannedDate,
            // plannedStart or carriedOverFromDate, and this upsert
            // rebuilds the row from the doc — without these, every
            // listener event and poll tick wiped the "Start my day"
            // stamp, so Today (plannedDate == today) never showed the
            // group task. Same pattern as status/boardOrder above.
            plannedDate = existing?.plannedDate,
            plannedStartEpochMillis = existing?.plannedStartEpochMillis,
            carriedOverFromDate = existing?.carriedOverFromDate
        )
        taskDao.insertTask(task)
        scheduleGroupTaskAlarm(task)
    }

    private suspend fun applyGroupScheduleDoc(userId: String, groupId: String, doc: GroupItemDoc) {
        if (hasPendingForItem(doc.id)) {
            drainPendingInBackground()
            return
        }
        val event = CalendarEventEntity(
            id = doc.id,
            userId = userId,
            title = doc.title,
            startEpochMillis = doc.startEpochMillis ?: System.currentTimeMillis(),
            endEpochMillis = doc.endEpochMillis
                ?: (System.currentTimeMillis() + 3_600_000L),
            locationOrLink = doc.locationOrLink,
            eventType = doc.eventType ?: "EVENT",
            isAllDay = false,
            googleCalendarEventId = null,
            isFromGoogleCalendar = false,
            groupId = groupId
        )
        calendarDao.insertEvent(event)
    }

    /**
     * Group-arrival alarm rule: exact alarm on arrival, never the M4 gap.
     * Sprint 5-4: a task whose reminder is OFF cancels any alarm armed
     * earlier — returning early here left a stale alarm that still fired
     * at the old trigger (the creator turning a reminder off, and the
     * same upsert arriving on a member's phone, both flow through here).
     */
    private fun scheduleGroupTaskAlarm(task: TaskEntity) {
        // Best-effort, never a write failure (CodeRabbit Minor,
        // PR #295): this runs inside localApply AFTER the Room row
        // committed. ReminderManager only catches SecurityException,
        // so an alarm-limit IllegalStateException escaped into the
        // enqueue cleanup, which removed the outbox entry — the
        // committed row then never reached the server and poll
        // reconciliation deleted it. Log and let the entry drain;
        // the reminder is re-armed on the next listener/poll upsert.
        // Cancellation still propagates.
        try {
            groupTaskAlarmScheduler?.let {
                it(task)
                return
            }
            if (!task.reminderSet) {
                reminderManager.cancelReminder(task.id)
                return
            }
            if (task.isCompleted) {
                reminderManager.cancelReminder(task.id)
                return
            }
            val trigger = ReminderManager.dueReminderTriggerMillis(task.reminderEpochMillis, task.dueDateEpochMillis)
            if (trigger > System.currentTimeMillis()) {
                reminderManager.scheduleReminder(task.id, task.title, trigger)
            } else {
                reminderManager.cancelReminder(task.id)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "group task alarm scheduling failed: ${e.message}")
        }
    }

    // ---------------------------------------------------------------- Shared lists (micro-task 2)

    /**
     * Any member may create a list (Q1=(a)). Local-first: the local
     * row lands at once and the outbox carries the remote write
     * until ack (offline local-first). The list doc carries no updatedAt (the rules
     * allow a list update to change only the name), so the local row
     * stamps its own createdAt.
     */
    suspend fun createSharedList(
        groupId: String,
        userId: String,
        displayName: String,
        rawName: String
    ): GroupResult<SharedListEntity> = withContext(Dispatchers.IO) {
        val memberCheck = requireMember(groupId, userId)
        if (memberCheck is GroupResult.Err) return@withContext memberCheck
        val name = rawName.trim()
        if (name.isEmpty()) {
            return@withContext GroupResult.Err(GroupError.ENTER_LIST_NAME)
        }
        val listId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val entity = SharedListEntity(
            id = listId,
            groupId = groupId,
            name = name,
            createdByUid = userId,
            createdByName = displayName,
            createdAtEpochMillis = now
        )
        if (enqueueLocalAndSync(
            GroupPendingWrite(
                key = GroupPendingWrite.keyFor(
                    GroupPendingOp.WRITE_LIST, groupId, listId = listId
                ),
                op = GroupPendingOp.WRITE_LIST,
                groupId = groupId,
                listId = listId,
                fields = encodePendingFields(
                    sharedListToFields(name, userId, displayName)
                )
            ), ownerUid = userId
        ) {
            sharedListDao.insertList(entity)
        } == EnqueueOutcome.FAILED) {
            return@withContext GroupResult.Err(GroupError.CREATE_LIST_FAILED)
        }
        recordActivity(
            groupId,
            GroupActivityType.LIST_CREATED,
            userId,
            displayName,
            itemId = listId,
            itemTitle = name
        )
        GroupResult.Ok(entity)
    }

    /**
     * Rename only — the list creator or the group creator (the local
     * list row + group row are the check; the rules enforce it
     * remotely too). The payload is the name alone: the rules reject
     * any other changed key, so updatedAt is never sent. No history
     * entry — the seven list activity types have no rename.
     */
    suspend fun renameSharedList(
        groupId: String,
        userId: String,
        listId: String,
        rawName: String
    ): GroupResult<Unit> = withContext(Dispatchers.IO) {
        val memberCheck = requireMember(groupId, userId)
        if (memberCheck is GroupResult.Err) return@withContext memberCheck
        val name = rawName.trim()
        if (name.isEmpty()) {
            return@withContext GroupResult.Err(GroupError.ENTER_LIST_NAME)
        }
        val local = sharedListDao.getListById(listId)
            ?: return@withContext GroupResult.Err(GroupError.LIST_NOT_FOUND)
        if (local.groupId != groupId) {
            return@withContext GroupResult.Err(GroupError.LIST_NOT_IN_GROUP)
        }
        val group = groupDao.getGroupById(groupId)
        if (local.createdByUid != userId && group?.creatorUid != userId) {
            return@withContext GroupResult.Err(GroupError.RENAME_LIST_NOT_ALLOWED)
        }
        // @Update, not insertList: REPLACE on the existing row would
        // delete it and CASCADE-wipe the list's items + comments.
        if (enqueueLocalAndSync(
            GroupPendingWrite(
                key = GroupPendingWrite.keyFor(
                    GroupPendingOp.WRITE_LIST, groupId,
                    listId = listId, merge = true, variant = "rename"
                ),
                op = GroupPendingOp.WRITE_LIST,
                groupId = groupId,
                listId = listId,
                merge = true,
                fields = encodePendingFields(mapOf("name" to name))
            ), ownerUid = userId
        ) {
            sharedListDao.updateList(local.copy(name = name))
        } == EnqueueOutcome.FAILED) {
            return@withContext GroupResult.Err(GroupError.RENAME_LIST_FAILED)
        }
        GroupResult.Ok(Unit)
    }

    /**
     * Deletes a whole list — the list creator or the group creator.
     * The rules do not cascade, so the remote cascade deletes every
     * comment, then every item, then the list doc; the local Room
     * CASCADE deletes the items + comments with the list row.
     */
    suspend fun deleteSharedList(
        groupId: String,
        userId: String,
        listId: String
    ): GroupResult<Unit> = withContext(Dispatchers.IO) {
        val memberCheck = requireMember(groupId, userId)
        if (memberCheck is GroupResult.Err) return@withContext memberCheck
        val local = sharedListDao.getListById(listId)
            ?: return@withContext GroupResult.Err(GroupError.LIST_NOT_FOUND)
        if (local.groupId != groupId) {
            return@withContext GroupResult.Err(GroupError.LIST_NOT_IN_GROUP)
        }
        val group = groupDao.getGroupById(groupId)
        if (local.createdByUid != userId && group?.creatorUid != userId) {
            return@withContext GroupResult.Err(GroupError.DELETE_LIST_NOT_ALLOWED)
        }
        // The name is needed for the history entry — read it before
        // the local row is deleted below.
        val title = local.name
        if (enqueueLocalAndSync(
            GroupPendingWrite(
                key = GroupPendingWrite.keyFor(
                    GroupPendingOp.DELETE_LIST, groupId, listId = listId
                ),
                op = GroupPendingOp.DELETE_LIST,
                groupId = groupId,
                listId = listId
            ), ownerUid = userId
        ) {
            sharedListDao.deleteListById(listId)
            dropPendingWritesForList(listId)
        } == EnqueueOutcome.FAILED) {
            return@withContext GroupResult.Err(GroupError.DELETE_LIST_FAILED)
        }
        recordActivity(
            groupId,
            GroupActivityType.LIST_DELETED,
            userId,
            resolveMemberName(groupId, userId),
            itemId = listId,
            itemTitle = title
        )
        GroupResult.Ok(Unit)
    }

    /** Any member may add an item (Q1=(a)). Text must not be blank. */
    suspend fun addSharedListItem(
        groupId: String,
        listId: String,
        userId: String,
        displayName: String,
        rawText: String
    ): GroupResult<SharedListItemEntity> = withContext(Dispatchers.IO) {
        val memberCheck = requireMember(groupId, userId)
        if (memberCheck is GroupResult.Err) return@withContext memberCheck
        val text = rawText.trim()
        if (text.isEmpty()) {
            return@withContext GroupResult.Err(GroupError.ENTER_ITEM_NAME)
        }
        val list = sharedListDao.getListById(listId)
            ?: return@withContext GroupResult.Err(GroupError.LIST_NOT_FOUND)
        if (list.groupId != groupId) {
            return@withContext GroupResult.Err(GroupError.LIST_NOT_IN_GROUP)
        }
        val itemId = UUID.randomUUID().toString()
        val payload = sharedListItemToFields(text, userId, displayName).toMutableMap()
        payload["createdAt"] = PendingServerTimestamp
        payload["updatedAt"] = PendingServerTimestamp
        val now = System.currentTimeMillis()
        val entity = SharedListItemEntity(
            id = itemId,
            listId = listId,
            groupId = groupId,
            text = text,
            addedByUid = userId,
            addedByName = displayName,
            done = false,
            doneByUid = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now
        )
        if (enqueueLocalAndSync(
            GroupPendingWrite(
                key = GroupPendingWrite.keyFor(
                    GroupPendingOp.WRITE_LIST_ITEM, groupId,
                    listId = listId, itemId = itemId
                ),
                op = GroupPendingOp.WRITE_LIST_ITEM,
                groupId = groupId,
                listId = listId,
                itemId = itemId,
                fields = encodePendingFields(payload)
            ), ownerUid = userId
        ) {
            sharedListItemDao.insertItem(entity)
        } == EnqueueOutcome.FAILED) {
            return@withContext GroupResult.Err(GroupError.ADD_ITEM_FAILED)
        }
        recordActivity(
            groupId,
            GroupActivityType.LIST_ITEM_ADDED,
            userId,
            displayName,
            itemId = itemId,
            itemTitle = text
        )
        GroupResult.Ok(entity)
    }

    /**
     * Any member may flip done (Q1=(a)). The remote write changes
     * ONLY done/doneByUid/updatedAt — the rules' hasOnly rejects
     * anything else from a non-adder member, so the text is never
     * in this payload.
     */
    suspend fun setSharedListItemDone(
        groupId: String,
        listId: String,
        userId: String,
        itemId: String,
        done: Boolean
    ): GroupResult<Unit> = withContext(Dispatchers.IO) {
        val memberCheck = requireMember(groupId, userId)
        if (memberCheck is GroupResult.Err) return@withContext memberCheck
        val local = sharedListItemDao.getItemById(itemId)
            ?: return@withContext GroupResult.Err(GroupError.ITEM_NOT_FOUND)
        if (local.listId != listId || local.groupId != groupId) {
            return@withContext GroupResult.Err(GroupError.ITEM_NOT_IN_LIST)
        }
        val payload = mutableMapOf<String, Any>(
            "done" to done,
            "updatedAt" to PendingServerTimestamp
        )
        if (done) payload["doneByUid"] = userId
        else payload["doneByUid"] = PendingDelete
        // @Update, not insertItem: REPLACE on the existing row would
        // delete it and CASCADE-wipe the item's comments.
        if (enqueueLocalAndSync(
            GroupPendingWrite(
                key = GroupPendingWrite.keyFor(
                    GroupPendingOp.WRITE_LIST_ITEM, groupId,
                    listId = listId, itemId = itemId,
                    merge = true, variant = "done"
                ),
                op = GroupPendingOp.WRITE_LIST_ITEM,
                groupId = groupId,
                listId = listId,
                itemId = itemId,
                merge = true,
                fields = encodePendingFields(payload)
            ), ownerUid = userId
        ) {
            sharedListItemDao.updateItem(
                local.copy(
                    done = done,
                    doneByUid = if (done) userId else null,
                    updatedAtEpochMillis = System.currentTimeMillis()
                )
            )
        } == EnqueueOutcome.FAILED) {
            return@withContext GroupResult.Err(GroupError.UPDATE_ITEM_FAILED)
        }
        recordActivity(
            groupId,
            if (done) GroupActivityType.LIST_ITEM_COMPLETED
            else GroupActivityType.LIST_ITEM_REOPENED,
            userId,
            resolveMemberName(groupId, userId),
            itemId = itemId,
            itemTitle = local.text
        )
        GroupResult.Ok(Unit)
    }

    /**
     * Any member may assign — to any member, or to themselves
     * (Q1=(a)). Null unassigns. The assignee must be a current
     * member (one remote refresh on a stale cache, same as
     * [assignGroupTask]). Unassign records no history entry — the
     * seven list activity types have no unassign.
     */
    suspend fun assignSharedListItem(
        groupId: String,
        listId: String,
        userId: String,
        itemId: String,
        assigneeUid: String?
    ): GroupResult<Unit> = withContext(Dispatchers.IO) {
        val memberCheck = requireMember(groupId, userId)
        if (memberCheck is GroupResult.Err) return@withContext memberCheck
        val local = sharedListItemDao.getItemById(itemId)
            ?: return@withContext GroupResult.Err(GroupError.ITEM_NOT_FOUND)
        if (local.listId != listId || local.groupId != groupId) {
            return@withContext GroupResult.Err(GroupError.ITEM_NOT_IN_LIST)
        }
        val assigneeName: String? = if (assigneeUid == null) {
            null
        } else {
            var member = groupMemberDao.getMembersOnce(groupId)
                .firstOrNull { it.uid == assigneeUid }
            if (member == null) {
                // Stale cache (a member joined on another device): one
                // remote refresh before refusing.
                try {
                    refreshGroupMembers(groupId)
                } catch (e: Exception) {
                    Log.w(TAG, "assignSharedListItem member refresh failed: ${e.message}")
                }
                member = groupMemberDao.getMembersOnce(groupId)
                    .firstOrNull { it.uid == assigneeUid }
            }
            member?.displayName
                ?: return@withContext GroupResult.Err(GroupError.MEMBER_NOT_IN_GROUP)
        }
        val payload = mutableMapOf<String, Any>(
            "updatedAt" to PendingServerTimestamp
        )
        if (assigneeUid == null) {
            payload["assigneeUid"] = PendingDelete
            payload["assigneeName"] = PendingDelete
        } else {
            payload["assigneeUid"] = assigneeUid
            payload["assigneeName"] = assigneeName ?: ""
        }
        // @Update, not insertItem: REPLACE on the existing row would
        // delete it and CASCADE-wipe the item's comments.
        if (enqueueLocalAndSync(
            GroupPendingWrite(
                key = GroupPendingWrite.keyFor(
                    GroupPendingOp.WRITE_LIST_ITEM, groupId,
                    listId = listId, itemId = itemId,
                    merge = true, variant = "assign"
                ),
                op = GroupPendingOp.WRITE_LIST_ITEM,
                groupId = groupId,
                listId = listId,
                itemId = itemId,
                merge = true,
                fields = encodePendingFields(payload)
            ), ownerUid = userId
        ) {
            sharedListItemDao.updateItem(
                local.copy(
                    assigneeUid = assigneeUid,
                    assigneeName = assigneeName,
                    updatedAtEpochMillis = System.currentTimeMillis()
                )
            )
        } == EnqueueOutcome.FAILED) {
            return@withContext GroupResult.Err(GroupError.ASSIGN_ITEM_FAILED)
        }
        if (assigneeUid != null) {
            recordActivity(
                groupId = groupId,
                type = GroupActivityType.LIST_ITEM_ASSIGNED,
                actorUid = userId,
                actorName = resolveMemberName(groupId, userId),
                itemId = itemId,
                itemTitle = local.text,
                assigneeUid = assigneeUid,
                assigneeName = assigneeName
            )
        }
        GroupResult.Ok(Unit)
    }

    /**
     * Deletes one item — only the adder or the group creator. The
     * remote cascade deletes the item's comments first; the local
     * Room CASCADE deletes them with the item row. No history entry
     * (the seven list activity types have no item delete).
     */
    suspend fun deleteSharedListItem(
        groupId: String,
        listId: String,
        userId: String,
        itemId: String
    ): GroupResult<Unit> = withContext(Dispatchers.IO) {
        val memberCheck = requireMember(groupId, userId)
        if (memberCheck is GroupResult.Err) return@withContext memberCheck
        val local = sharedListItemDao.getItemById(itemId)
            ?: return@withContext GroupResult.Err(GroupError.ITEM_NOT_FOUND)
        if (local.listId != listId || local.groupId != groupId) {
            return@withContext GroupResult.Err(GroupError.ITEM_NOT_IN_LIST)
        }
        val group = groupDao.getGroupById(groupId)
        if (local.addedByUid != userId && group?.creatorUid != userId) {
            return@withContext GroupResult.Err(GroupError.DELETE_ITEM_NOT_ALLOWED)
        }
        if (enqueueLocalAndSync(
            GroupPendingWrite(
                key = GroupPendingWrite.keyFor(
                    GroupPendingOp.DELETE_LIST_ITEM, groupId,
                    listId = listId, itemId = itemId
                ),
                op = GroupPendingOp.DELETE_LIST_ITEM,
                groupId = groupId,
                listId = listId,
                itemId = itemId
            ), ownerUid = userId
        ) {
            sharedListItemDao.deleteItemById(itemId)
            dropPendingWritesForItem(itemId)
        } == EnqueueOutcome.FAILED) {
            return@withContext GroupResult.Err(GroupError.DELETE_ITEM_FAILED)
        }
        GroupResult.Ok(Unit)
    }

    /** Any member may comment (Q1=(a)). Blank text is rejected. */
    suspend fun addSharedListComment(
        groupId: String,
        listId: String,
        itemId: String,
        userId: String,
        displayName: String,
        rawText: String
    ): GroupResult<SharedListCommentEntity> = withContext(Dispatchers.IO) {
        val memberCheck = requireMember(groupId, userId)
        if (memberCheck is GroupResult.Err) return@withContext memberCheck
        val text = rawText.trim()
        if (text.isEmpty()) {
            return@withContext GroupResult.Err(GroupError.ENTER_COMMENT)
        }
        val item = sharedListItemDao.getItemById(itemId)
            ?: return@withContext GroupResult.Err(GroupError.ITEM_NOT_FOUND)
        if (item.listId != listId || item.groupId != groupId) {
            return@withContext GroupResult.Err(GroupError.ITEM_NOT_IN_LIST)
        }
        val commentId = UUID.randomUUID().toString()
        val entity = SharedListCommentEntity(
            id = commentId,
            itemId = itemId,
            listId = listId,
            groupId = groupId,
            authorUid = userId,
            authorName = displayName,
            text = text,
            createdAtEpochMillis = System.currentTimeMillis()
        )
        if (enqueueLocalAndSync(
            GroupPendingWrite(
                key = GroupPendingWrite.keyFor(
                    GroupPendingOp.WRITE_COMMENT, groupId,
                    listId = listId, itemId = itemId, commentId = commentId
                ),
                op = GroupPendingOp.WRITE_COMMENT,
                groupId = groupId,
                listId = listId,
                itemId = itemId,
                commentId = commentId,
                fields = encodePendingFields(
                    sharedListCommentToFields(userId, displayName, text)
                )
            ), ownerUid = userId
        ) {
            sharedListCommentDao.insertComment(entity)
        } == EnqueueOutcome.FAILED) {
            return@withContext GroupResult.Err(GroupError.SEND_COMMENT_FAILED)
        }
        recordActivity(
            groupId,
            GroupActivityType.LIST_ITEM_COMMENTED,
            userId,
            displayName,
            itemId = itemId,
            itemTitle = item.text
        )
        GroupResult.Ok(entity)
    }

    /**
     * Deletes one comment — only the author or the group creator.
     * Comments are never edited (the rules allow no update), only
     * deleted. No history entry.
     */
    suspend fun deleteSharedListComment(
        groupId: String,
        listId: String,
        itemId: String,
        userId: String,
        commentId: String
    ): GroupResult<Unit> = withContext(Dispatchers.IO) {
        val memberCheck = requireMember(groupId, userId)
        if (memberCheck is GroupResult.Err) return@withContext memberCheck
        val local = sharedListCommentDao.getCommentById(commentId)
            ?: return@withContext GroupResult.Err(GroupError.COMMENT_NOT_FOUND)
        if (local.itemId != itemId || local.listId != listId || local.groupId != groupId) {
            return@withContext GroupResult.Err(GroupError.COMMENT_NOT_IN_ITEM)
        }
        val group = groupDao.getGroupById(groupId)
        if (local.authorUid != userId && group?.creatorUid != userId) {
            return@withContext GroupResult.Err(GroupError.DELETE_COMMENT_NOT_ALLOWED)
        }
        if (enqueueLocalAndSync(
            GroupPendingWrite(
                key = GroupPendingWrite.keyFor(
                    GroupPendingOp.DELETE_COMMENT, groupId,
                    listId = listId, itemId = itemId, commentId = commentId
                ),
                op = GroupPendingOp.DELETE_COMMENT,
                groupId = groupId,
                listId = listId,
                itemId = itemId,
                commentId = commentId
            ), ownerUid = userId
        ) {
            sharedListCommentDao.deleteCommentById(commentId)
            pendingWrites()
                .filter { it.commentId == commentId && it.op == GroupPendingOp.WRITE_COMMENT }
                .forEach { pendingStore.remove(it.key) }
        } == EnqueueOutcome.FAILED) {
            return@withContext GroupResult.Err(GroupError.DELETE_COMMENT_FAILED)
        }
        GroupResult.Ok(Unit)
    }

    // ---- shared-list observes (the UI reads these; micro-tasks 3–5) ----

    /** The lists of a group, oldest first. */
    fun observeSharedLists(groupId: String): Flow<List<SharedListEntity>> =
        sharedListDao.getListsFlow(groupId)

    /** The items of one list, oldest first. */
    fun observeSharedListItems(listId: String): Flow<List<SharedListItemEntity>> =
        sharedListItemDao.getItemsFlow(listId)

    /** The comments of one item, oldest first. */
    fun observeSharedListComments(itemId: String): Flow<List<SharedListCommentEntity>> =
        sharedListCommentDao.getCommentsFlow(itemId)

    /**
     * Design Batch 3 (D5): live per-item comment counts for one list,
     * keyed by item id — the shared-list row chip. Items with no
     * comments are absent from the map (the row reads 0).
     */
    fun observeSharedListCommentCounts(listId: String): Flow<Map<String, Int>> =
        sharedListCommentDao.getCommentCountsFlow(listId)
            .map { rows -> rows.associate { it.itemId to it.count } }

    /** "N items" for a list row (group detail). */
    suspend fun getSharedListItemCount(listId: String): Int =
        withContext(Dispatchers.IO) { sharedListItemDao.getItemCount(listId) }

    /** "M done" for a list row (group detail). */
    suspend fun getSharedListDoneCount(listId: String): Int =
        withContext(Dispatchers.IO) { sharedListItemDao.getDoneCount(listId) }

    // ---- shared-list polling (GroupPollWorker) ----

    /** Every shared list of a group — a FULL fetch (list docs carry no updatedAt). */
    suspend fun querySharedLists(groupId: String): List<SharedListDoc> =
        withContext(Dispatchers.IO) { remote.getSharedLists(groupId) }

    /** Items of one list changed since [lastSeenMs] (60s overlap window in the gateway). */
    suspend fun querySharedListItemsSince(
        groupId: String,
        listId: String,
        lastSeenMs: Long
    ): List<SharedListItemDoc> =
        withContext(Dispatchers.IO) { remote.querySharedListItemsSince(groupId, listId, lastSeenMs) }

    /** Comments of one item created since [lastSeenMs] (60s overlap window in the gateway). */
    suspend fun querySharedListCommentsSince(
        groupId: String,
        listId: String,
        itemId: String,
        lastSeenMs: Long
    ): List<SharedListCommentDoc> =
        withContext(Dispatchers.IO) {
            remote.querySharedListCommentsSince(groupId, listId, itemId, lastSeenMs)
        }

    /** All item ids of one list, bounded (reconciliation input). */
    suspend fun querySharedListItemIds(groupId: String, listId: String): List<String> =
        withContext(Dispatchers.IO) { remote.getSharedListItemIds(groupId, listId, RECONCILE_LIMIT) }

    /** All comment ids of one item, bounded (reconciliation input). */
    suspend fun querySharedListCommentIds(
        groupId: String,
        listId: String,
        itemId: String
    ): List<String> =
        withContext(Dispatchers.IO) {
            remote.getSharedListCommentIds(groupId, listId, itemId, RECONCILE_LIMIT)
        }

    /** The local items of one list (the worker iterates them for the comments since-query). */
    suspend fun getSharedListItemsOnce(listId: String): List<SharedListItemEntity> =
        withContext(Dispatchers.IO) { sharedListItemDao.getItemsOnce(listId) }

    /**
     * Applies polled shared-list docs through REPLACE upserts (the
     * same convention as the group items poll). Shared-list rows
     * carry no local-only state (no status, no board order —
     * everything on the row is remote-driven), so a plain upsert is
     * safe. Lists apply first, then items, then comments — the Room
     * foreign keys demand that order (an item whose list row is
     * missing is skipped and retried on the next tick, never
     * crashed). Returns the count of genuinely NEW item ids — ids
     * already in Room are updates, not new arrivals, so the overlap
     * window can never re-notify.
     */
    suspend fun applyPolledSharedListDocs(
        groupId: String,
        lists: List<SharedListDoc>,
        items: List<SharedListItemDoc>,
        comments: List<SharedListCommentDoc>
    ): Int = withContext(Dispatchers.IO) {
        for (doc in lists) {
            // Pending local write is newer than the polled doc.
            if (pendingWrites().any { it.listId == doc.id && it.itemId == null }) continue
            val existing = sharedListDao.getListById(doc.id)
            val entity = SharedListEntity(
                id = doc.id,
                groupId = groupId,
                name = doc.name,
                createdByUid = doc.createdByUid,
                createdByName = doc.createdByName,
                createdAtEpochMillis = if (doc.createdAtEpochMillis > 0) doc.createdAtEpochMillis
                else existing?.createdAtEpochMillis ?: System.currentTimeMillis()
            )
            // Insert-or-update, never REPLACE: re-inserting an existing
            // list row deletes it and CASCADE-wipes its items +
            // comments (run 1077: the second apply re-inserted the list,
            // the item vanished, and the apply counted it "new" again).
            if (existing == null) sharedListDao.insertList(entity)
            else sharedListDao.updateList(entity)
        }
        var newCount = 0
        for (doc in items) {
            // Only item-level writes make the polled doc stale; a
            // pending comment carries the same itemId but does not
            // change the item doc, and skipping on it dropped the
            // remote update past the poll watermark for good.
            if (pendingWrites().any {
                    it.itemId == doc.id &&
                        (it.op == GroupPendingOp.WRITE_LIST_ITEM ||
                            it.op == GroupPendingOp.DELETE_LIST_ITEM)
                }
            ) continue
            if (sharedListDao.getListById(doc.listId) == null) {
                // Cross-call race (the list doc vanished between the
                // lists fetch and this items fetch): skip, never
                // crash on the foreign key — the next tick retries.
                Log.w(TAG, "applyPolledSharedListDocs: skipping item ${doc.id} — list ${doc.listId} missing locally")
                continue
            }
            // Count ONLY items that are really inserted: a skipped item
            // is not a new arrival, and an already-present item is an
            // update. (Run 1077: the count ran before this list check.)
            val entity = SharedListItemEntity(
                id = doc.id,
                listId = doc.listId,
                groupId = groupId,
                text = doc.text,
                addedByUid = doc.addedByUid,
                addedByName = doc.addedByName,
                done = doc.done,
                doneByUid = doc.doneByUid,
                assigneeUid = doc.assigneeUid,
                assigneeName = doc.assigneeName,
                createdAtEpochMillis = if (doc.createdAtEpochMillis > 0) doc.createdAtEpochMillis else System.currentTimeMillis(),
                updatedAtEpochMillis = if (doc.updatedAtEpochMillis > 0) doc.updatedAtEpochMillis else System.currentTimeMillis()
            )
            // Insert-or-update, never REPLACE: re-inserting an existing
            // item row deletes it and CASCADE-wipes its comments.
            if (sharedListItemDao.getItemById(doc.id) == null) {
                newCount++
                sharedListItemDao.insertItem(entity)
            } else {
                sharedListItemDao.updateItem(entity)
            }
        }
        for (doc in comments) {
            if (pendingWrites().any { it.commentId == doc.id }) continue
            if (sharedListItemDao.getItemById(doc.itemId) == null) {
                Log.w(TAG, "applyPolledSharedListDocs: skipping comment ${doc.id} — item ${doc.itemId} missing locally")
                continue
            }
            sharedListCommentDao.insertComment(
                SharedListCommentEntity(
                    id = doc.id,
                    itemId = doc.itemId,
                    listId = doc.listId,
                    groupId = groupId,
                    authorUid = doc.authorUid,
                    authorName = doc.authorName,
                    text = doc.text,
                    createdAtEpochMillis = if (doc.createdAtEpochMillis > 0) doc.createdAtEpochMillis else System.currentTimeMillis()
                )
            )
        }
        newCount
    }

    /**
     * Deletes local lists no longer present remotely. Only ever
     * called with a fresh full fetch — never with a partial set.
     * Room CASCADE deletes each list's items + comments.
     */
    suspend fun reconcileSharedLists(groupId: String, remoteIds: Set<String>) {
        withContext(Dispatchers.IO) {
            for (list in sharedListDao.getListsOnce(groupId)) {
                if (list.id in remoteIds) continue
                // Offline-created list not yet acked: keep it. A
                // pending rename of a list missing remotely means it
                // was deleted elsewhere — drop the queue + row.
                val pending = pendingWrites().filter { it.listId == list.id }
                if (pending.any { it.op == GroupPendingOp.WRITE_LIST && !it.merge }) {
                    continue
                }
                pending.forEach { pendingStore.remove(it.key) }
                sharedListDao.deleteListById(list.id)
            }
        }
    }

    /** Deletes local items of one list no longer present remotely. Room CASCADE deletes each item's comments. */
    suspend fun reconcileSharedListItems(listId: String, remoteIds: Set<String>) {
        withContext(Dispatchers.IO) {
            for (item in sharedListItemDao.getItemsOnce(listId)) {
                if (item.id in remoteIds) continue
                val pending = pendingWrites().filter { it.itemId == item.id }
                if (pending.any { it.op == GroupPendingOp.WRITE_LIST_ITEM && !it.merge }) {
                    continue
                }
                pending.forEach { pendingStore.remove(it.key) }
                sharedListItemDao.deleteItemById(item.id)
            }
        }
    }

    /** Deletes local comments of one item no longer present remotely. */
    suspend fun reconcileSharedListComments(itemId: String, remoteIds: Set<String>) {
        withContext(Dispatchers.IO) {
            for (comment in sharedListCommentDao.getCommentsOnce(itemId)) {
                if (comment.id in remoteIds) continue
                // A pending comment create is not remotely visible yet.
                if (pendingWrites().any { it.commentId == comment.id }) continue
                sharedListCommentDao.deleteCommentById(comment.id)
            }
        }
    }

    // ---------------------------------------------------------------- polling (GroupPollWorker)

    suspend fun getJoinedGroupIds(): List<String> =
        withContext(Dispatchers.IO) { groupDao.getGroupIdsOnce() }

    /**
     * Items changed since [lastSeenMs], with the 60s overlap window
     * applied in the gateway (never in the caller) so every poll tick shares it.
     * Single-field range on updatedAt — automatic index, no composite
     * index needed.
     */
    suspend fun queryGroupItemsSince(groupId: String, lastSeenMs: Long): List<GroupItemDoc> =
        withContext(Dispatchers.IO) { remote.queryItemsSince(groupId, lastSeenMs) }

    /** All item ids of a group, bounded (reconciliation input). */
    suspend fun queryGroupItemIds(groupId: String): List<String> =
        withContext(Dispatchers.IO) { remote.getGroupItemIds(groupId, RECONCILE_LIMIT) }

    /**
     * Applies polled docs through the same upsert path as the listeners
     * (completion preserved, alarms scheduled on arrival). Returns the
     * count of genuinely NEW item ids — ids already in Room are updates,
     * not new arrivals, so the overlap window can never re-notify.
     */
    suspend fun applyPolledDocs(
        userId: String,
        groupId: String,
        docs: List<GroupItemDoc>
    ): Int = withContext(Dispatchers.IO) {
        var newCount = 0
        for (doc in docs) {
            when (doc.kind) {
                "TASK" -> {
                    if (taskDao.getTaskById(doc.id) == null) newCount++
                    applyGroupTaskDoc(userId, groupId, doc)
                }
                "SCHEDULE" -> {
                    if (calendarDao.getEventById(doc.id) == null) newCount++
                    applyGroupScheduleDoc(userId, groupId, doc)
                }
            }
        }
        newCount
    }

    /**
     * Deletes local group rows (and cancels their alarms) for ids no
     * longer present remotely. Only ever called with a fresh remote id
     * set from queryGroupItemIds — never with a partial or stale set.
     */
    suspend fun reconcileGroupItems(
        userId: String,
        groupId: String,
        remoteIds: Set<String>
    ) {
        withContext(Dispatchers.IO) {
            // Offline-created items (pending non-merge write) are not
            // remotely visible yet — reconcile must not wipe them.
            // A pending edit/completion on a doc missing remotely
            // means it was deleted elsewhere: drop queue + row so
            // the drain cannot resurrect it.
            fun keepPending(id: String): Boolean {
                val pending = pendingWrites().filter { it.itemId == id }
                if (pending.any { it.op == GroupPendingOp.WRITE_ITEM && !it.merge }) {
                    return true
                }
                pending.forEach { pendingStore.remove(it.key) }
                return false
            }
            for (id in taskDao.getTaskIdsByGroupId(userId, groupId)) {
                if (id !in remoteIds && !keepPending(id)) {
                    taskDao.deleteTaskById(id)
                    reminderManager.cancelReminder(id)
                }
            }
            for (id in calendarDao.getEventIdsByGroupId(userId, groupId)) {
                if (id !in remoteIds && !keepPending(id)) {
                    calendarDao.deleteEventById(id)
                }
            }
        }
    }
}
