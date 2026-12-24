package com.nextgentool.nudgy.ai

import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskAttachmentEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * Batch 3 PR-3 — the ONE turn state machine (spec §2). The new
 * router path keeps exactly one of these at a time; a new message
 * clears pills/Undo, sign-out resets it. In-memory only: process
 * death loses pills/Undo, the work itself stays in Room (the same
 * accepted loss as the old pending states).
 *
 * [AwaitingPill] may also carry an [UndoAction]: a turn that created
 * something AND offers a suggestion (conflict/time) must offer both —
 * one state, both affordances, never two competing states.
 */
sealed interface ChatTurnState {
    data object Idle : ChatTurnState
    data object Thinking : ChatTurnState
    data class AwaitingPill(
        val messageId: String,
        val options: List<PillOption>,
        val turnItems: List<TurnItem> = emptyList(),
        val undo: UndoAction? = null
    ) : ChatTurnState

    data class Undoable(
        val messageId: String,
        val undo: UndoAction,
        val turnItems: List<TurnItem> = emptyList()
    ) : ChatTurnState
}

/** One tappable pill. [suggestionKind] feeds the B4 ignore counter. */
data class ChatPill(
    val id: String,
    val label: String,
    val suggestionKind: String? = null
)

data class PillOption(val pill: ChatPill, val context: PillContext)

/**
 * What a pill tap does (spec §2.3/§2.4). The label is for the human;
 * the work is decided by the context + known ids — a suggestion label
 * is never parsed.
 */
sealed interface PillContext {
    /** Clarify answer: the label goes back as a new proxy turn (§2.3 A). */
    data class ClarifyAnswer(val label: String) : PillContext

    /** Recurring-cancel scope: executed locally, no cap (§2.3 exception). */
    data class RecurringScope(val targetTaskId: String, val cancelAll: Boolean) : PillContext

    /** Bulk-delete confirm (D12): ids re-read at tap time, Undo snapshots taken then. */
    data class BulkDeleteConfirm(val taskIds: List<String>) : PillContext

    /** Duplicate suggestion: create anyway from the original action. */
    data class DuplicateCreate(val action: ProxyAction) : PillContext

    /** Conflict: move the just-created task to the next free slot. */
    data class ConflictMoveCreated(val taskId: String, val durationMinutes: Int) : PillContext

    /** Conflict: move the pre-existing item to the next free slot. */
    data class ConflictMoveExisting(val existingId: String, val isEvent: Boolean, val durationMinutes: Int) : PillContext

    /** Reschedule suggestion: bound work — today 19:00, label not parsed. */
    data class RescheduleEvening(val taskId: String) : PillContext

    /** TIME suggestion (B5): open the time picker for this task. */
    data class PickTime(val taskId: String) : PillContext

    /** Error/offline fallback: keep the message text as today's task. */
    data class KeepAsTask(val text: String) : PillContext

    /** Guest / 401: start sign-in. */
    data object SignIn : PillContext

    /** Cap exhausted: watch the rewarded ad (claim path, §4.3). */
    data object Rewarded : PillContext

    /** CREATE_SUBTASK (B9): open the parent task. */
    data class OpenTask(val taskId: String) : PillContext

    /** Template name did not match: show the template list. */
    data object ShowTemplates : PillContext

    /**
     * Batch 4 — Quick Add refused a non-create request (create-only
     * mode): open Chat, where the full engine can do it. The screen
     * owns navigation; the engine never executes this.
     */
    data object OpenChat : PillContext
}

/**
 * Batch 4 — which surface a turn came from. [QUICK_ADD] is
 * create-only (spec §6.1, Q1): CREATE_TASK / CREATE_SCHEDULE /
 * CLARIFY / NONE execute, everything else is refused with a
 * "say it in Chat" note, and every failure outcome keeps a
 * keep-as-task pill so capture never loses the text (§6.4).
 * [CHAT] behaviour is exactly the Batch 3 engine.
 */
enum class ChatEngineMode { CHAT, QUICK_ADD }

/** A group item created by a turn, for Undo (admin delete). */
data class GroupItemRef(val groupId: String, val itemId: String, val isTask: Boolean)

/**
 * Everything needed to reverse one turn (spec §2.1): created rows are
 * deleted, edited/completed rows return to their snapshot, cancelled
 * rows are restored from their snapshot. Snapshots live in memory
 * only. [nextOccurrenceIds] are recurring occurrences spawned by a
 * completion in this turn — the exact rows the repository reported,
 * never inferred by diffing ids. Undo deletes them too, so undoing a
 * completion does not leave a duplicate next occurrence behind.
 *
 * [restoreAttachments] are the attachment rows of cancelled tasks;
 * their files stay on disk while this Undo is offered, so Undo
 * restores task + attachments together (discarding the Undo deletes
 * the files — see ChatEngine.discardUndo).
 *
 * The expected-* lists are the state this turn LEFT BEHIND. Undo is
 * conditioned on the row still matching it: a later user edit (or an
 * attachment/subtask added to a created task) is never silently
 * overwritten by an old Undo — that piece stays in the remaining
 * Undo and the failure is reported honestly.
 */
data class UndoAction(
    val createdTaskIds: List<String> = emptyList(),
    val createdEventIds: List<String> = emptyList(),
    val nextOccurrenceIds: List<String> = emptyList(),
    val restoreTasks: List<TaskEntity> = emptyList(),
    val restoreAttachments: List<TaskAttachmentEntity> = emptyList(),
    val restoreEvents: List<CalendarEventEntity> = emptyList(),
    val editedTaskSnapshots: List<TaskEntity> = emptyList(),
    val editedEventSnapshots: List<CalendarEventEntity> = emptyList(),
    val groupItems: List<GroupItemRef> = emptyList(),
    val expectedCreatedTasks: List<TaskEntity> = emptyList(),
    val expectedEditedTasks: List<TaskEntity> = emptyList(),
    val expectedCreatedEvents: List<CalendarEventEntity> = emptyList(),
    val expectedEditedEvents: List<CalendarEventEntity> = emptyList()
) {
    val isEmpty: Boolean
        get() = createdTaskIds.isEmpty() && createdEventIds.isEmpty() &&
            nextOccurrenceIds.isEmpty() && restoreTasks.isEmpty() &&
            restoreEvents.isEmpty() && editedTaskSnapshots.isEmpty() &&
            editedEventSnapshots.isEmpty() && groupItems.isEmpty()

    /**
     * Folds a follow-up local edit (suggestion pill, time pick) into
     * the originating turn's Undo, so one Undo still reverses the
     * whole turn plus the pill edit. Earliest pre-turn snapshot wins
     * per task/event; the latest expected state wins — but only when
     * the pill edit began from the state this turn left behind.
     * Chat UX PR-2 made the receipt row a door into Tasks: a rename
     * saved there is independent work, and a later pill tap must not
     * absorb it into this turn's expected state, or Undo would
     * delete/restore over it and report success (CodeRabbit PR
     * #275). A mismatched pill edit keeps the turn's own expected
     * state, so Undo refuses that piece honestly instead.
     */
    fun mergedWith(other: UndoAction?): UndoAction {
        if (other == null || other.isEmpty) return this
        if (isEmpty) return other
        fun <T> earliestFirst(a: List<T>, b: List<T>, id: (T) -> String): List<T> {
            val seen = mutableSetOf<String>()
            return (a + b).filter { seen.add(id(it)) }
        }
        fun <T> latestLast(a: List<T>, b: List<T>, id: (T) -> String): List<T> {
            val byId = LinkedHashMap<String, T>()
            (a + b).forEach { byId[id(it)] = it }
            return byId.values.toList()
        }
        // A task this turn edited and the pill then deleted: the
        // restore snapshot must be the pre-turn state, not the
        // post-edit row the pill captured, and the edit piece is
        // subsumed by the restore.
        val editedById = editedTaskSnapshots.associateBy { it.id }
        // The pill's expected state is adoptable only when its
        // pre-edit snapshot matches what this turn left behind
        // (created or edited). No snapshot / first touch: adopt.
        val ownedTaskById =
            (expectedEditedTasks + expectedCreatedTasks)
                .associateBy { it.id }
        val pillTaskBeforeById =
            other.editedTaskSnapshots.associateBy { it.id }
        val adoptableTaskExpected = other.expectedEditedTasks.filter {
            val before = pillTaskBeforeById[it.id]
            val owned = ownedTaskById[it.id]
            before == null || owned == null ||
                sameVisibleTask(before, owned)
        }
        val ownedEventById =
            (expectedEditedEvents + expectedCreatedEvents)
                .associateBy { it.id }
        val pillEventBeforeById =
            other.editedEventSnapshots.associateBy { it.id }
        val adoptableEventExpected = other.expectedEditedEvents.filter {
            val before = pillEventBeforeById[it.id]
            val owned = ownedEventById[it.id]
            before == null || owned == null ||
                sameVisibleEvent(before, owned)
        }
        val restoredIds = other.restoreTasks.map { it.id }.toSet()
        val mergedRestoreTasks = earliestFirst(
            restoreTasks,
            other.restoreTasks.map { editedById[it.id] ?: it }
        ) { it.id }
        val merged = UndoAction(
            createdTaskIds = (createdTaskIds + other.createdTaskIds).distinct(),
            createdEventIds = (createdEventIds + other.createdEventIds).distinct(),
            nextOccurrenceIds = (nextOccurrenceIds + other.nextOccurrenceIds).distinct(),
            restoreTasks = mergedRestoreTasks,
            restoreAttachments = earliestFirst(
                restoreAttachments, other.restoreAttachments
            ) { it.id },
            restoreEvents = earliestFirst(restoreEvents, other.restoreEvents) { it.id },
            editedTaskSnapshots = earliestFirst(
                editedTaskSnapshots, other.editedTaskSnapshots
            ) { it.id }.filter { it.id !in restoredIds },
            editedEventSnapshots = earliestFirst(
                editedEventSnapshots, other.editedEventSnapshots
            ) { it.id },
            groupItems = (groupItems + other.groupItems).distinct(),
            // A pill edit of a just-created task updates the state
            // Undo expects that created row to be in — when it
            // started from that state (see above).
            expectedCreatedTasks = latestLast(
                expectedCreatedTasks,
                adoptableTaskExpected.filter {
                    it.id in createdTaskIds || it.id in other.createdTaskIds
                } + other.expectedCreatedTasks
            ) { it.id },
            expectedEditedTasks = latestLast(
                expectedEditedTasks, adoptableTaskExpected
            ) { it.id }.filter { it.id !in restoredIds },
            expectedCreatedEvents = latestLast(
                expectedCreatedEvents, other.expectedCreatedEvents
            ) { it.id },
            expectedEditedEvents = latestLast(
                expectedEditedEvents, adoptableEventExpected
            ) { it.id }
        )
        // Create-then-delete inside one combined Undo scope (a
        // queued voice "delete X" landing on the task the typed
        // turn just created): the pair cancels out. Keeping both
        // records would make Undo resurrect a task that did not
        // exist before either turn. Ordinary deletions of
        // pre-existing tasks keep their restore record untouched.
        val createThenDeleted = merged.createdTaskIds.toSet() intersect
            merged.restoreTasks.map { it.id }.toSet()
        if (createThenDeleted.isEmpty()) return merged
        return merged.copy(
            createdTaskIds = merged.createdTaskIds.filter {
                it !in createThenDeleted
            },
            restoreTasks = merged.restoreTasks.filter {
                it.id !in createThenDeleted
            },
            restoreAttachments = merged.restoreAttachments.filter {
                it.taskId !in createThenDeleted
            },
            editedTaskSnapshots = merged.editedTaskSnapshots.filter {
                it.id !in createThenDeleted
            },
            expectedCreatedTasks = merged.expectedCreatedTasks.filter {
                it.id !in createThenDeleted
            },
            expectedEditedTasks = merged.expectedEditedTasks.filter {
                it.id !in createThenDeleted
            }
        )
    }

    /** User-visible equality, mirroring the engine's Undo check. */
    private fun sameVisibleTask(a: TaskEntity, b: TaskEntity): Boolean =
        a.userId == b.userId && a.title == b.title &&
            a.description == b.description &&
            a.dueDateEpochMillis == b.dueDateEpochMillis &&
            a.priority == b.priority && a.category == b.category &&
            a.status == b.status && a.isCompleted == b.isCompleted &&
            a.reminderSet == b.reminderSet &&
            a.reminderEpochMillis == b.reminderEpochMillis &&
            a.recurrenceRule == b.recurrenceRule &&
            a.parentTaskId == b.parentTaskId && a.groupId == b.groupId &&
            a.templateId == b.templateId &&
            a.estimatedMinutes == b.estimatedMinutes &&
            a.plannedStartEpochMillis == b.plannedStartEpochMillis &&
            a.plannedDate == b.plannedDate && a.isSample == b.isSample

    private fun sameVisibleEvent(
        a: CalendarEventEntity,
        b: CalendarEventEntity
    ): Boolean =
        a.userId == b.userId && a.title == b.title &&
            a.startEpochMillis == b.startEpochMillis &&
            a.endEpochMillis == b.endEpochMillis &&
            a.locationOrLink == b.locationOrLink &&
            a.eventType == b.eventType && a.groupId == b.groupId &&
            a.isAllDay == b.isAllDay
}

/**
 * Result of an Undo attempt: [remaining] holds the pieces that could
 * NOT be reversed (later user edit, provider failure, missing
 * attachment file), so the caller keeps offering Undo for exactly
 * those instead of dropping the only recovery handle.
 */
data class UndoResult(val success: Boolean, val remaining: UndoAction?)

/** Reply language for app-side messages (spec §3.3, B8). */
enum class ChatReplyLanguage { BN, EN, BANGLISH }

/** What one row of a turn's result card is (Chat UX PR-2, U1–U3). */
enum class TurnItemKind { TASK, EVENT, NOTE }

/**
 * Chat UX PR-2 — one structured result of a turn, replacing the old
 * pre-formatted card-line strings. [title] and [startMillis] are a
 * snapshot of the moment the turn ran: the card is the receipt, so
 * a later edit does not rewrite it — tapping the row opens the
 * live task. [id] is the task/event id when there is a row to open;
 * it is null for a NOTE, for a row whose task this same turn
 * deleted (nothing left to open), and for a group task (no personal
 * detail path) — those rows render without a chevron and do not
 * take taps. A NOTE carries its text in [title] and renders as a
 * muted line, never a row. [note] is an optional muted line under
 * a TASK/EVENT row.
 */
data class TurnItem(
    val kind: TurnItemKind,
    val id: String?,
    val title: String,
    val startMillis: Long?,
    val note: String? = null
) {
    /** True when tapping this row can open a live task. */
    val openable: Boolean
        get() = kind == TurnItemKind.TASK && id != null
}

/**
 * What one engine turn produced. The ViewModel posts [replyText] as
 * the assistant message and folds the rest into [ChatTurnState].
 * [planRequested] routes to the existing day-plan flow (apply card);
 * [cap] is the server snapshot when the turn touched the proxy.
 */
data class ChatEngineOutcome(
    val replyText: String,
    val turnItems: List<TurnItem> = emptyList(),
    val pills: List<PillOption> = emptyList(),
    val undo: UndoAction? = null,
    val cap: ProxyCap? = null,
    val planRequested: Boolean = false,
    /** True when the proxy answered successfully (turn-completed hook). */
    val proxyTurnCompleted: Boolean = false
)

/**
 * Chat UX PR-3 (U5) — [TurnItem] list <-> the JSON stored in
 * `chat_messages.turnItemsRaw` (the quickSuggestionsRaw pattern: one
 * raw column on the message row, no extra table). Null fields are
 * omitted, not stored as JSON null, so a NOTE row stays tiny.
 *
 * Decoding never throws: a blank column (every pre-v19 row, every
 * flag-off write) and any corrupt/foreign value read as "no stored
 * rows" — the message simply shows no history menu instead of
 * breaking the whole history flow. An entry with an unknown kind
 * or no title is skipped; the rest still decode.
 */
object TurnItemCodec {

    fun encode(items: List<TurnItem>): String {
        if (items.isEmpty()) return ""
        val array = JSONArray()
        for (item in items) {
            val obj = JSONObject()
            obj.put("kind", item.kind.name)
            item.id?.takeIf { it.isNotBlank() }?.let { obj.put("id", it) }
            obj.put("title", item.title)
            item.startMillis?.let { obj.put("startMillis", it) }
            item.note?.takeIf { it.isNotBlank() }?.let { obj.put("note", it) }
            array.put(obj)
        }
        return array.toString()
    }

    fun decode(raw: String): List<TurnItem> {
        if (raw.isBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull()
            ?: return emptyList()
        val items = mutableListOf<TurnItem>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val kind = runCatching {
                TurnItemKind.valueOf(obj.optString("kind"))
            }.getOrNull() ?: continue
            val title = obj.optString("title")
            if (title.isBlank()) continue
            items += TurnItem(
                kind = kind,
                id = obj.optString("id").takeIf { it.isNotBlank() },
                title = title,
                startMillis = if (obj.has("startMillis") &&
                    !obj.isNull("startMillis")
                ) {
                    obj.optLong("startMillis")
                } else {
                    null
                },
                note = obj.optString("note").takeIf { it.isNotBlank() }
            )
        }
        return items
    }
}
