package com.nextgentool.nudgy.ai

import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity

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
        val cardLines: List<String> = emptyList(),
        val undo: UndoAction? = null
    ) : ChatTurnState

    data class Undoable(
        val messageId: String,
        val undo: UndoAction,
        val cardLines: List<String> = emptyList()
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
}

/** A group item created by a turn, for Undo (admin delete). */
data class GroupItemRef(val groupId: String, val itemId: String, val isTask: Boolean)

/**
 * Everything needed to reverse one turn (spec §2.1): created rows are
 * deleted, edited/completed rows return to their snapshot, cancelled
 * rows are restored from their snapshot. Snapshots live in memory
 * only. [nextOccurrenceIds] are recurring occurrences spawned by a
 * completion in this turn — Undo deletes them too, so undoing a
 * completion does not leave a duplicate next occurrence behind.
 */
data class UndoAction(
    val createdTaskIds: List<String> = emptyList(),
    val createdEventIds: List<String> = emptyList(),
    val nextOccurrenceIds: List<String> = emptyList(),
    val restoreTasks: List<TaskEntity> = emptyList(),
    val restoreEvents: List<CalendarEventEntity> = emptyList(),
    val editedTaskSnapshots: List<TaskEntity> = emptyList(),
    val editedEventSnapshots: List<CalendarEventEntity> = emptyList(),
    val groupItems: List<GroupItemRef> = emptyList()
) {
    val isEmpty: Boolean
        get() = createdTaskIds.isEmpty() && createdEventIds.isEmpty() &&
            nextOccurrenceIds.isEmpty() && restoreTasks.isEmpty() &&
            restoreEvents.isEmpty() && editedTaskSnapshots.isEmpty() &&
            editedEventSnapshots.isEmpty() && groupItems.isEmpty()
}

/** Reply language for app-side messages (spec §3.3, B8). */
enum class ChatReplyLanguage { BN, EN, BANGLISH }

/**
 * What one engine turn produced. The ViewModel posts [replyText] as
 * the assistant message and folds the rest into [ChatTurnState].
 * [planRequested] routes to the existing day-plan flow (apply card);
 * [cap] is the server snapshot when the turn touched the proxy.
 */
data class ChatEngineOutcome(
    val replyText: String,
    val cardLines: List<String> = emptyList(),
    val pills: List<PillOption> = emptyList(),
    val undo: UndoAction? = null,
    val cap: ProxyCap? = null,
    val planRequested: Boolean = false,
    /** True when the proxy answered successfully (turn-completed hook). */
    val proxyTurnCompleted: Boolean = false
)
