package com.nextgentool.nudgy.data.repository

import com.nextgentool.nudgy.auth.AccountDeleteRemote
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred

/**
 * Sprint 5-0 — in-memory fake for [GroupRemoteGateway] (same placement
 * convention as CalendarSyncTestFakes.kt: test sources, same package as
 * the repository).
 *
 * Stores docs in maps keyed exactly like Firestore collections, so
 * repository tests exercise the real orchestration (validation, code
 * retry, Room writes, error mapping) with no FirebaseApp and no live
 * project. Timestamps the real gateway stamps with
 * FieldValue.serverTimestamp() are stored here as epoch millis.
 *
 * Failure injection: set [failNextWith] to make the next gateway call
 * throw (the repository must map it to Err / cached data, never crash).
 * Code-collision injection: set [collideFirstCodeCheck] to make the
 * first getCodeGroupId call report a collision, forcing the repository's
 * retry loop to run once.
 */
class FakeGroupRemoteGateway : GroupRemoteGateway {

    val groups = mutableMapOf<String, MutableMap<String, Any?>>()
    val codes = mutableMapOf<String, MutableMap<String, Any?>>()
    val members = mutableMapOf<String, MutableMap<String, MutableMap<String, Any?>>>()
    val mirrors = mutableMapOf<String, MutableMap<String, MutableMap<String, Any?>>>()
    val items = mutableMapOf<String, MutableMap<String, MutableMap<String, Any?>>>()
    val notices = mutableMapOf<String, MutableMap<String, MutableMap<String, Any?>>>()
    val activity = mutableMapOf<String, MutableMap<String, MutableMap<String, Any?>>>()
    // Shared lists (micro-task 2): same map shape as the Firestore
    // collections — lists keyed by group, items by (group, list),
    // comments by item id (item ids are UUIDs, unique across lists).
    val sharedLists = mutableMapOf<String, MutableMap<String, MutableMap<String, Any?>>>()
    val sharedItems =
        mutableMapOf<String, MutableMap<String, MutableMap<String, MutableMap<String, Any?>>>>()
    val sharedComments = mutableMapOf<String, MutableMap<String, MutableMap<String, Any?>>>()

    private val itemListeners =
        mutableMapOf<String, MutableList<(List<GroupItemChange>) -> Unit>>()
    private val groupDocListeners = mutableMapOf<String, MutableList<() -> Unit>>()
    private val noticeListeners =
        mutableMapOf<String, MutableList<(List<GroupNotice>) -> Unit>>()
    private val activityListeners =
        mutableMapOf<String, MutableList<(List<GroupActivityEntry>) -> Unit>>()

    var failNextWith: Exception? = null
    // Offline local-first: when set, every content WRITE suspends on
    // this gate before applying — modelling Firestore offline, where
    // the mutation queues and the ack never arrives until reconnect.
    // Reads are unaffected. Complete the gate to simulate reconnect.
    var writeGate: CompletableDeferred<Unit>? = null
    // Fail every content write with this (once per call, until cleared)
    // — the server-rejection / still-offline retry path.
    var failWritesWith: Exception? = null
    // Fail only shared-list CREATION writes (merge=false) — models a
    // list doc that exists remotely but whose creation entry cannot
    // clear, while child writes/deletes would be authorized.
    var failListCreateWith: Exception? = null
    var collideFirstCodeCheck = false
    var createGroupDocsCalls = 0
    var joinMemberDocsCalls = 0
    var writeMembershipMirrorCalls = 0
    // D3 — delete-cascade observability + failure injection. The fake
    // mirrors the production cascade's step order (items, notices,
    // activity, shared lists, other members, mirrors, code doc, final
    // batch: creator member doc + group doc) and records every batch
    // it "commits" in [deleteBatches] as doc paths, so tests can assert
    // the order and the final batch. [failDeleteGroupAfterSteps]
    // throws after N steps have run (once), building the half-deleted
    // state a mid-cascade failure leaves behind. Pages are 500 ids,
    // chunks 400 — same as production.
    val deleteBatches = mutableListOf<List<String>>()
    var failDeleteGroupAfterSteps: Int? = null
    // S3 PR-1 — fail the NEXT deleteGroupDocs call for one group id
    // (once), so a partial-failure test can let the first group
    // succeed and the second fail. [failDeleteGroupAfterSteps] cannot
    // do that: it fires on the first cascade it sees.
    var failDeleteGroupOnceForGroup: String? = null
    // S3 PR-1 — shared call log (set by the test): the fake appends
    // "deleteGroupDocs:<gid>" here, and FakeAccountDeleteRemote
    // appends its membership purges to the same list, so the
    // account-deletion order test can prove the cascade ran before
    // the membership purge.
    var callLog: MutableList<String>? = null

    private var codeCheckCount = 0

    fun itemListenerCount(groupId: String): Int = itemListeners[groupId]?.size ?: 0
    fun groupDocListenerCount(groupId: String): Int = groupDocListeners[groupId]?.size ?: 0
    fun noticeListenerCount(groupId: String): Int = noticeListeners[groupId]?.size ?: 0
    fun activityListenerCount(groupId: String): Int = activityListeners[groupId]?.size ?: 0

    /** Delivers listener changes to every registered items listener for the group. */
    fun emitItemChanges(groupId: String, changes: List<GroupItemChange>) {
        itemListeners[groupId]?.toList()?.forEach { it(changes) }
    }

    /** Delivers a group-doc deletion to every registered group-doc listener. */
    fun emitGroupDeleted(groupId: String) {
        groupDocListeners[groupId]?.toList()?.forEach { it() }
    }

    /** Delivers a notices snapshot to every registered notices listener for the group. */
    fun emitNotices(groupId: String, notices: List<GroupNotice>) {
        noticeListeners[groupId]?.toList()?.forEach { it(notices) }
    }

    /** Delivers an activity snapshot to every registered activity listener for the group. */
    fun emitActivity(groupId: String, entries: List<GroupActivityEntry>) {
        activityListeners[groupId]?.toList()?.forEach { it(entries) }
    }

    /** Seeds one notice doc (as the real gateway would have stored it). */
    fun seedNotice(groupId: String, noticeId: String, fields: Map<String, Any?>) {
        notices.getOrPut(groupId) { mutableMapOf() }[noticeId] = fields.toMutableMap()
    }

    /** Seeds one item doc (as the real gateway would have stored it). */
    fun seedItem(groupId: String, itemId: String, fields: Map<String, Any?>) {
        items.getOrPut(groupId) { mutableMapOf() }[itemId] = fields.toMutableMap()
    }

    /** Seeds one shared-list item doc (as the real gateway would have stored it). */
    fun seedSharedListItem(
        groupId: String,
        listId: String,
        itemId: String,
        fields: Map<String, Any?>
    ) {
        sharedItems.getOrPut(groupId) { mutableMapOf() }
            .getOrPut(listId) { mutableMapOf() }[itemId] = fields.toMutableMap()
    }

    /** Seeds one shared-list comment doc (as the real gateway would have stored it). */
    fun seedSharedListComment(
        itemId: String,
        commentId: String,
        fields: Map<String, Any?>
    ) {
        sharedComments.getOrPut(itemId) { mutableMapOf() }[commentId] =
            fields.toMutableMap()
    }

    /** Seeds one shared list doc (as the real gateway would have stored it). */
    fun seedSharedList(groupId: String, listId: String, fields: Map<String, Any?>) {
        sharedLists.getOrPut(groupId) { mutableMapOf() }[listId] = fields.toMutableMap()
    }

    /** Seeds one group doc (as the real gateway would have stored it). */
    fun seedGroup(groupId: String, fields: Map<String, Any?>) {
        groups[groupId] = fields.toMutableMap()
    }

    private suspend fun maybeHangOrFailWrite() {
        writeGate?.await()
        failWritesWith?.let { throw it }
    }

    private fun maybeThrow() {
        failNextWith?.let {
            failNextWith = null
            throw it
        }
    }

    override suspend fun getCodeGroupId(code: String): String? {
        maybeThrow()
        if (collideFirstCodeCheck && codeCheckCount == 0) {
            codeCheckCount++
            return "g-collision"
        }
        codeCheckCount++
        return codes[code]?.get("groupId") as? String
    }

    override suspend fun getGroupFields(groupId: String): Map<String, Any?>? {
        maybeThrow()
        return groups[groupId]?.toMap()
    }

    override suspend fun createGroupDocs(
        groupId: String,
        groupFields: Map<String, Any>,
        code: String,
        codeFields: Map<String, Any>,
        memberFields: Map<String, Any>,
        mirrorFields: Map<String, Any>
    ) {
        maybeThrow()
        createGroupDocsCalls++
        val now = System.currentTimeMillis()
        groups[groupId] = (groupFields + mapOf(
            "createdAt" to now, "lastUpdatedAt" to now, "lastDeleteAt" to now
        )).toMutableMap()
        codes[code] = (codeFields + mapOf("createdAt" to now)).toMutableMap()
        val uid = memberFields["uid"] as String
        members.getOrPut(groupId) { mutableMapOf() }[uid] =
            (memberFields + mapOf("joinedAt" to now)).toMutableMap()
        mirrors.getOrPut(uid) { mutableMapOf() }[groupId] =
            (mirrorFields + mapOf("joinedAt" to now)).toMutableMap()
    }

    override suspend fun joinMemberDocs(
        groupId: String,
        userId: String,
        memberFields: Map<String, Any>,
        mirrorFields: Map<String, Any>
    ) {
        maybeThrow()
        // Sprint 5 fix round 3 — models the live Firestore rules: the
        // members block has `allow create` + `allow delete` but NO
        // `allow update`, and a batch.set() on an EXISTING member doc
        // is evaluated as an update. So a rejoin that reaches this
        // write is denied (the whole batch, mirror included, fails).
        // The repository must check membership first and never call
        // this for an existing member.
        if (members[groupId]?.containsKey(userId) == true) {
            throw IllegalStateException(
                "PERMISSION_DENIED: member doc already exists (no allow update)"
            )
        }
        joinMemberDocsCalls++
        val now = System.currentTimeMillis()
        members.getOrPut(groupId) { mutableMapOf() }[userId] =
            (memberFields + mapOf("joinedAt" to now)).toMutableMap()
        mirrors.getOrPut(userId) { mutableMapOf() }[groupId] =
            (mirrorFields + mapOf("joinedAt" to now)).toMutableMap()
    }

    override suspend fun getMemberFields(groupId: String): List<Pair<String, Map<String, Any?>>> {
        maybeThrow()
        return members[groupId]?.map { (uid, fields) -> uid to fields.toMap() } ?: emptyList()
    }

    override suspend fun getMemberDoc(groupId: String, userId: String): Map<String, Any?>? {
        maybeThrow()
        return members[groupId]?.get(userId)?.toMap()
    }

    override suspend fun writeMembershipMirror(
        userId: String,
        groupId: String,
        mirrorFields: Map<String, Any>
    ) {
        maybeThrow()
        writeMembershipMirrorCalls++
        mirrors.getOrPut(userId) { mutableMapOf() }[groupId] =
            (mirrorFields + mapOf("joinedAt" to System.currentTimeMillis())).toMutableMap()
    }

    override suspend fun deleteMemberDocs(groupId: String, userId: String) {
        maybeThrow()
        members[groupId]?.remove(userId)
        mirrors[userId]?.remove(groupId)
    }

    override suspend fun getGroupDeleteSignal(groupId: String): Pair<Boolean, Long> {
        maybeThrow()
        val fields = groups[groupId] ?: return false to -1L
        return true to ((fields["lastDeleteAt"] as? Number)?.toLong() ?: -1L)
    }

    override suspend fun getMembershipMirrors(userId: String): List<Map<String, Any?>> {
        maybeThrow()
        return mirrors[userId]?.values?.map { it.toMap() } ?: emptyList()
    }

    override suspend fun deleteMembershipMirror(userId: String, groupId: String) {
        maybeThrow()
        mirrors[userId]?.remove(groupId)
    }

    // Step 2-2 — Profile Edit fan-out: renames the member doc in
    // one group. Throws when the doc is missing (the real gateway's
    // Firestore update() does the same), so the repository's
    // per-group catch — skip one stale group, rename the rest —
    // is exercised instead of hidden.
    override suspend fun updateMemberDisplayName(
        groupId: String,
        userId: String,
        displayName: String
    ) {
        maybeThrow()
        members[groupId]?.get(userId)?.set("displayName", displayName)
            ?: throw IllegalStateException("no member doc for $userId in $groupId")
    }

    override suspend fun writeGroupItem(
        groupId: String,
        itemId: String,
        fields: Map<String, Any>,
        merge: Boolean
    ) {
        maybeHangOrFailWrite()
        maybeThrow()
        val groupItems = items.getOrPut(groupId) { mutableMapOf() }
        val existing = groupItems[itemId]
        groupItems[itemId] = if (merge && existing != null) {
            (existing + fields).toMutableMap()
        } else {
            fields.toMutableMap()
        }
    }

    override suspend fun deleteGroupItem(groupId: String, itemId: String) {
        maybeHangOrFailWrite()
        maybeThrow()
        items[groupId]?.remove(itemId)
        groups[groupId]?.set("lastDeleteAt", System.currentTimeMillis())
    }

    override suspend fun getGroupItemIds(groupId: String, limit: Long): List<String> {
        maybeThrow()
        return items[groupId]?.keys?.take(limit.toInt()) ?: emptyList()
    }

    override suspend fun deleteGroupDocs(groupId: String, code: String?, creatorUid: String) {
        maybeThrow()
        // S3 PR-1 — per-group one-shot failure (see
        // failDeleteGroupOnceForGroup): the partial-failure test lets
        // the first group succeed and fails the second.
        if (failDeleteGroupOnceForGroup == groupId) {
            failDeleteGroupOnceForGroup = null
            throw RuntimeException(
                "S3 test injection: fail deleteGroupDocs for $groupId"
            )
        }
        callLog?.add("deleteGroupDocs:$groupId")
        // D3: step-based mirror of the production cascade. The failure
        // point is checked BEFORE each step runs, so "fail after N
        // steps" means steps 1..N committed and step N+1 never ran —
        // including the final batch: failing there commits nothing,
        // because a batch is atomic.
        var completedSteps = 0
        fun checkFailPoint() {
            if (failDeleteGroupAfterSteps == completedSteps) {
                failDeleteGroupAfterSteps = null
                throw RuntimeException(
                    "D3 test injection: fail after $completedSteps delete steps"
                )
            }
        }
        // 1. items — paginated like production (500/page, 400-chunks).
        deletePagedDocs(groupId, "items", items[groupId]?.keys?.toList() ?: emptyList()) { id ->
            items[groupId]?.remove(id)
        }
        completedSteps++
        checkFailPoint()
        // 2. notices.
        deletePagedDocs(groupId, "notices", notices[groupId]?.keys?.toList() ?: emptyList()) { id ->
            notices[groupId]?.remove(id)
        }
        completedSteps++
        checkFailPoint()
        // 3. activity history.
        deletePagedDocs(
            groupId, "activity", activity[groupId]?.keys?.toList() ?: emptyList()
        ) { id ->
            activity[groupId]?.remove(id)
        }
        completedSteps++
        checkFailPoint()
        // 4. shared lists (S3 step 0) — every list, its items, their
        // comments. One batch per list doc (the fake's
        // deleteSharedListDocs deletes the whole subtree, like the
        // paginated production version at these sizes).
        val listIds = sharedLists[groupId]?.keys?.toList() ?: emptyList()
        for (listId in listIds) {
            deleteBatches.add(listOf("groups/$groupId/sharedLists/$listId"))
            deleteSharedListDocs(groupId, listId)
        }
        completedSteps++
        checkFailPoint()
        // 5. other members — the creator's own doc is held back for
        // the final batch, exactly like production.
        val memberIds = members[groupId]?.keys?.toList() ?: emptyList()
        deletePagedDocs(groupId, "members", memberIds.filter { it != creatorUid }) { uid ->
            members[groupId]?.remove(uid)
        }
        completedSteps++
        checkFailPoint()
        // 6. mirrors (every member, including the creator — the group
        // doc still exists, so the mirror delete rule passes).
        for (chunk in memberIds.chunked(400)) {
            deleteBatches.add(chunk.map { "users/$it/groupMemberships/$groupId" })
            chunk.forEach { mirrors[it]?.remove(groupId) }
        }
        completedSteps++
        checkFailPoint()
        // 7. code doc.
        if (code != null) {
            deleteBatches.add(listOf("groupCodes/$code"))
            codes.remove(code)
        }
        completedSteps++
        checkFailPoint()
        // 8. final batch: creator's member doc + group doc together.
        // Atomic — either both go or neither does. No fail-point
        // check after this step: failing the final batch means it
        // never ran (the check before it throws first).
        deleteBatches.add(
            listOf("groups/$groupId/members/$creatorUid", "groups/$groupId")
        )
        members[groupId]?.remove(creatorUid)
        groups.remove(groupId)
        completedSteps++
    }

    /**
     * Deletes [ids] in 500-id pages, each page in 400-chunks,
     * recording each chunk as one batch of doc paths in
     * [deleteBatches] — the same shape as the production cascade, so
     * the 500-cap fix is exercised (501 docs take two pages) and the
     * batch order is observable.
     */
    private fun deletePagedDocs(
        groupId: String,
        collection: String,
        ids: List<String>,
        deleteOne: (String) -> Unit
    ) {
        var remaining = ids
        while (remaining.isNotEmpty()) {
            val page = remaining.take(500)
            remaining = remaining.drop(500)
            for (chunk in page.chunked(400)) {
                deleteBatches.add(chunk.map { "groups/$groupId/$collection/$it" })
                chunk.forEach(deleteOne)
            }
        }
    }

    override suspend fun queryItemsSince(groupId: String, lastSeenMs: Long): List<GroupItemDoc> {
        maybeThrow()
        val cutoff = lastSeenMs - 60_000L
        return items[groupId]?.mapNotNull { (itemId, fields) ->
            val updatedAt = (fields["updatedAt"] as? Number)?.toLong()
                ?: System.currentTimeMillis()
            if (updatedAt <= cutoff) return@mapNotNull null
            groupItemDocFromFields(itemId, fields)
        } ?: emptyList()
    }

    override suspend fun runCompletionToggle(
        groupId: String,
        itemId: String,
        uid: String,
        completed: Boolean
    ): GroupCompletion? {
        maybeHangOrFailWrite()
        maybeThrow()
        val fields = items[groupId]?.get(itemId) ?: return null
        val updated = toggleCompletion(completionFromFields(fields), uid, completed)
        fields.putAll(completionToFields(updated))
        return updated
    }

    override suspend fun createNotice(groupId: String, noticeId: String, fields: Map<String, Any>) {
        maybeHangOrFailWrite()
        maybeThrow()
        notices.getOrPut(groupId) { mutableMapOf() }[noticeId] =
            (fields + mapOf("createdAt" to System.currentTimeMillis())).toMutableMap()
    }

    override suspend fun getNotices(groupId: String): List<Pair<String, Map<String, Any?>>> {
        maybeThrow()
        return notices[groupId]?.map { (id, fields) -> id to fields.toMap() }
            ?.sortedByDescending { (_, fields) ->
                (fields["createdAt"] as? Number)?.toLong() ?: 0L
            } ?: emptyList()
    }

    override suspend fun queryNoticesSince(groupId: String, lastSeenMs: Long): List<GroupNotice> {
        maybeThrow()
        val cutoff = lastSeenMs - 60_000L
        return notices[groupId]?.mapNotNull { (noticeId, fields) ->
            val createdAt = (fields["createdAt"] as? Number)?.toLong() ?: 0L
            if (createdAt <= cutoff) return@mapNotNull null
            noticeFromDoc(noticeId, groupId, fields)
        }?.sortedBy { it.createdAtEpochMillis } ?: emptyList()
    }

    override suspend fun addActivity(groupId: String, activityId: String, fields: Map<String, Any>) {
        maybeHangOrFailWrite()
        maybeThrow()
        activity.getOrPut(groupId) { mutableMapOf() }[activityId] =
            (fields + mapOf("createdAt" to System.currentTimeMillis())).toMutableMap()
    }

    override suspend fun getActivity(groupId: String): List<Pair<String, Map<String, Any?>>> {
        maybeThrow()
        return activity[groupId]?.map { (id, fields) -> id to fields.toMap() }
            ?.sortedByDescending { (_, fields) ->
                (fields["createdAt"] as? Number)?.toLong() ?: 0L
            } ?: emptyList()
    }

    // ---- shared lists (micro-task 2) ----

    override suspend fun writeSharedList(
        groupId: String,
        listId: String,
        fields: Map<String, Any>,
        merge: Boolean
    ) {
        if (!merge) failListCreateWith?.let { throw it }
        maybeHangOrFailWrite()
        maybeThrow()
        val groupLists = sharedLists.getOrPut(groupId) { mutableMapOf() }
        val existing = groupLists[listId]
        groupLists[listId] = if (merge && existing != null) {
            (existing + fields).toMutableMap()
        } else {
            (fields + mapOf("createdAt" to System.currentTimeMillis())).toMutableMap()
        }
    }

    override suspend fun deleteSharedListDocs(groupId: String, listId: String) {
        maybeHangOrFailWrite()
        maybeThrow()
        // The rules do not cascade — the real gateway deletes the
        // comments, then the items, then the list doc.
        val listItems = sharedItems[groupId]?.remove(listId)
        for (itemId in listItems?.keys ?: emptySet()) {
            sharedComments.remove(itemId)
        }
        sharedLists[groupId]?.remove(listId)
    }

    override suspend fun getSharedLists(groupId: String): List<SharedListDoc> {
        maybeThrow()
        return sharedLists[groupId]?.mapNotNull { (listId, fields) ->
            sharedListDocFromFields(listId, groupId, fields)
        }?.sortedBy { it.createdAtEpochMillis } ?: emptyList()
    }

    override suspend fun writeSharedListItem(
        groupId: String,
        listId: String,
        itemId: String,
        fields: Map<String, Any>,
        merge: Boolean
    ) {
        maybeHangOrFailWrite()
        maybeThrow()
        val listItems = sharedItems.getOrPut(groupId) { mutableMapOf() }
            .getOrPut(listId) { mutableMapOf() }
        val existing = listItems[itemId]
        listItems[itemId] = if (merge && existing != null) {
            (existing + fields).toMutableMap()
        } else {
            fields.toMutableMap()
        }
    }

    override suspend fun deleteSharedListItemDocs(
        groupId: String,
        listId: String,
        itemId: String
    ) {
        maybeHangOrFailWrite()
        maybeThrow()
        sharedComments.remove(itemId)
        sharedItems[groupId]?.get(listId)?.remove(itemId)
    }

    override suspend fun getSharedListItemIds(
        groupId: String,
        listId: String,
        limit: Long
    ): List<String> {
        maybeThrow()
        return sharedItems[groupId]?.get(listId)?.keys?.take(limit.toInt()) ?: emptyList()
    }

    override suspend fun querySharedListItemsSince(
        groupId: String,
        listId: String,
        lastSeenMs: Long
    ): List<SharedListItemDoc> {
        maybeThrow()
        val cutoff = lastSeenMs - 60_000L
        return sharedItems[groupId]?.get(listId)?.mapNotNull { (itemId, fields) ->
            val updatedAt = (fields["updatedAt"] as? Number)?.toLong()
                ?: System.currentTimeMillis()
            if (updatedAt <= cutoff) return@mapNotNull null
            sharedListItemDocFromFields(itemId, listId, groupId, fields)
        } ?: emptyList()
    }

    override suspend fun writeSharedListComment(
        groupId: String,
        listId: String,
        itemId: String,
        commentId: String,
        fields: Map<String, Any>
    ) {
        maybeHangOrFailWrite()
        maybeThrow()
        sharedComments.getOrPut(itemId) { mutableMapOf() }[commentId] =
            (fields + mapOf("createdAt" to System.currentTimeMillis())).toMutableMap()
    }

    override suspend fun deleteSharedListComment(
        groupId: String,
        listId: String,
        itemId: String,
        commentId: String
    ) {
        maybeHangOrFailWrite()
        maybeThrow()
        sharedComments[itemId]?.remove(commentId)
    }

    override suspend fun getSharedListCommentIds(
        groupId: String,
        listId: String,
        itemId: String,
        limit: Long
    ): List<String> {
        maybeThrow()
        return sharedComments[itemId]?.keys?.take(limit.toInt()) ?: emptyList()
    }

    override suspend fun querySharedListCommentsSince(
        groupId: String,
        listId: String,
        itemId: String,
        lastSeenMs: Long
    ): List<SharedListCommentDoc> {
        maybeThrow()
        val cutoff = lastSeenMs - 60_000L
        return sharedComments[itemId]?.mapNotNull { (commentId, fields) ->
            val createdAt = (fields["createdAt"] as? Number)?.toLong() ?: 0L
            if (createdAt <= cutoff) return@mapNotNull null
            sharedListCommentDocFromFields(commentId, itemId, listId, groupId, fields)
        }?.sortedBy { it.createdAtEpochMillis } ?: emptyList()
    }

    override fun addItemsListener(
        groupId: String,
        onChanges: (List<GroupItemChange>) -> Unit
    ): () -> Unit {
        val list = itemListeners.getOrPut(groupId) { mutableListOf() }
        list.add(onChanges)
        return { list.remove(onChanges) }
    }

    override fun addGroupDocListener(groupId: String, onDeleted: () -> Unit): () -> Unit {
        val list = groupDocListeners.getOrPut(groupId) { mutableListOf() }
        list.add(onDeleted)
        return { list.remove(onDeleted) }
    }

    override fun addActivityListener(
        groupId: String,
        onActivity: (List<GroupActivityEntry>) -> Unit
    ): () -> Unit {
        val list = activityListeners.getOrPut(groupId) { mutableListOf() }
        list.add(onActivity)
        // The real listener fires its initial snapshot on attach.
        onActivity(
            activity[groupId]?.mapNotNull { (id, fields) -> activityFromDoc(id, groupId, fields) }
                ?.sortedByDescending { it.createdAtEpochMillis } ?: emptyList()
        )
        return { list.remove(onActivity) }
    }

    override fun addNoticesListener(
        groupId: String,
        onNotices: (List<GroupNotice>) -> Unit
    ): () -> Unit {
        val list = noticeListeners.getOrPut(groupId) { mutableListOf() }
        list.add(onNotices)
        // The real listener fires its initial snapshot on attach.
        onNotices(
            notices[groupId]?.mapNotNull { (id, fields) -> noticeFromDoc(id, groupId, fields) }
                ?.sortedByDescending { it.createdAtEpochMillis } ?: emptyList()
        )
        return { list.remove(onNotices) }
    }
}

/**
 * S3 PR-1 — fake [AccountDeleteRemote] for AuthManagerTest. Wraps a
 * [FakeGroupRemoteGateway] (the group side) and keeps the user doc +
 * subcollection purges in plain maps, so deleteAccount can run end to
 * end with no FirebaseApp. [userDocs] starts with the deleting user's
 * doc present (deleteUserDoc removes it); [purgedSubcollections]
 * records every "uid/collection" purge in call order. [callLog], when
 * set, is the shared log with the gateway's deleteGroupDocs entries —
 * the order test proves the cascade ran before the membership purge.
 * [failDeleteUserDoc] makes deleteUserDoc throw once (B1 abort-path
 * material for a future test).
 */
class FakeAccountDeleteRemote(
    val fakeGroups: FakeGroupRemoteGateway = FakeGroupRemoteGateway(),
    var callLog: MutableList<String>? = null
) : AccountDeleteRemote {

    val userDocs = mutableMapOf<String, MutableMap<String, Any?>>(
        "user-1" to mutableMapOf("displayName" to "Creator", "email" to "user-1@example.com")
    )
    val purgedSubcollections = mutableListOf<String>()
    var failDeleteUserDoc: Boolean = false

    override suspend fun purgeUserSubcollection(uid: String, collection: String) {
        purgedSubcollections.add("$uid/$collection")
    }

    override suspend fun listMembershipGroupIds(uid: String): List<String> =
        fakeGroups.getMembershipMirrors(uid).mapNotNull { it["groupId"] as? String }

    override suspend fun deleteMembership(uid: String, groupId: String) {
        callLog?.add("purge:$groupId")
        // deleteMemberDocs removes the member doc AND the mirror —
        // exactly the purge AuthManager performs.
        fakeGroups.deleteMemberDocs(groupId, uid)
    }

    override suspend fun deleteUserDoc(uid: String) {
        if (failDeleteUserDoc) {
            failDeleteUserDoc = false
            throw RuntimeException("S3 test injection: fail deleteUserDoc for $uid")
        }
        userDocs.remove(uid)
    }
}
