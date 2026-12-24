package com.nextgentool.nudgy.ai

import android.content.Context
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskCategory
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.DeletedTaskSnapshot
import com.nextgentool.nudgy.data.repository.GroupRepository
import com.nextgentool.nudgy.data.repository.GroupResult
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.nextFreeSlot
import com.nextgentool.nudgy.settings.AppLocale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Batch 3 PR-3 — the chat router + execution engine (spec §1–§4).
 * Screen-independent on purpose: input text + context in,
 * [ChatEngineOutcome] out, so Quick Add (Batch 4) can call the same
 * engine and unit tests can drive it with a fake proxy transport +
 * real Room. The ViewModel owns only the [ChatTurnState].
 *
 * Order inside one turn (guardrail already ran in the ViewModel,
 * before the user message was even stored):
 * exact command (local, no cap) → guest stop → offline stop → proxy.
 * Proxy actions execute in Room BEFORE the reply is shown; a turn is
 * all-or-nothing as far as the repositories allow — an unexpected
 * failure rolls back what this turn already wrote and answers
 * honestly with a "keep as task" pill (B3). Expected refusals
 * (missing target, non-admin group, unknown template) skip that one
 * action and are accounted on the card, never hidden.
 *
 * [onTurnCompleted] is the §4.3 hook: signalled after every
 * successful proxy turn with whether it was the day's first. Nobody
 * listens yet (no-op default) — the interstitial batch will.
 */
class ChatEngine(
    private val context: Context,
    private val taskRepository: TaskRepository,
    private val calendarRepository: CalendarRepository,
    private val groupRepository: GroupRepository? = null,
    private val proxyClient: ProxyChatClient? = null,
    private val connectivity: LlmConnectivity? = null,
    private val onTurnCompleted: (firstToday: Boolean) -> Unit = {},
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {

    // ------------------------------------------------------------------
    // Entry: one user message
    // ------------------------------------------------------------------

    suspend fun handle(
        uid: String,
        isGuest: Boolean,
        message: String,
        historyBefore: List<Pair<String, Boolean>>,
        appLanguage: String,
        adsEnabled: Boolean,
        mode: ChatEngineMode = ChatEngineMode.CHAT
    ): ChatEngineOutcome {
        val lang = detectLanguage(message, appLanguage)
        ExactCommandMatcher.match(message)?.let { command ->
            // Batch 4 §6.1: Quick Add is capture, not conversation —
            // an exact command gets the same honest note as any
            // other non-create request, never the list/plan/focus.
            // (The detector already routes these away; this is the
            // second layer.)
            if (mode == ChatEngineMode.QUICK_ADD) return sayInChatOutcome(lang)
            return handleExact(uid, command, lang)
        }
        if (isGuest) {
            // D2: a guest never reaches the proxy — no token, no call.
            // Quick Add (§6.4): capture must not lose the text, so
            // keep-as-task rides along — first, sign-in after it.
            return if (mode == ChatEngineMode.QUICK_ADD) {
                ChatEngineOutcome(
                    replyText = text(lang, R.string.quick_add_guest),
                    pills = listOf(keepAsTaskPill(lang, message), signInPill(lang))
                )
            } else {
                ChatEngineOutcome(
                    replyText = text(lang, R.string.chat_engine_guest),
                    pills = listOf(signInPill(lang))
                )
            }
        }
        if (connectivity?.isOnline() == false) {
            return ChatEngineOutcome(
                replyText = text(lang, R.string.chat_engine_offline),
                pills = listOf(keepAsTaskPill(lang, message))
            )
        }
        val client = proxyClient ?: return ChatEngineOutcome(
            replyText = text(lang, R.string.chat_engine_unavailable),
            pills = listOf(keepAsTaskPill(lang, message))
        )
        val request = buildRequest(uid, message, historyBefore, appLanguage)
        val notice = consumePrivacyNotice(lang)
        return when (val result = client.chat(request)) {
            is ProxyChatResult.Failure -> errorOutcome(
                kind = result.kind, cap = result.cap, message = message,
                lang = lang, adsEnabled = adsEnabled, notice = notice,
                mode = mode
            )
            is ProxyChatResult.Success -> {
                val response = result.response
                signalTurnCompleted()
                val outcome = executeResponse(
                    uid, message, response, lang,
                    contextTasks = request.todayTasks + request.tomorrowTasks,
                    mode = mode
                )
                // Brain-dump cap (D11/B6, spec §2.5): the proxy cuts
                // a dump to the first 10 actions — the app says so
                // itself instead of trusting the reply to mention
                // it. Only when the message really split into more
                // than 10 pieces AND 10 rows were actually created,
                // so an exactly-10 list, a held duplicate, or a
                // rolled-back failure never gets a false "first 10
                // taken" claim.
                val createdCount =
                    (outcome.undo?.createdTaskIds?.size ?: 0) +
                        (outcome.undo?.createdEventIds?.size ?: 0) +
                        // Successful GROUP_ASSIGN creations live in
                        // groupItems, not createdTaskIds — a dump of
                        // 10 group tasks is still a capped dump.
                        (outcome.undo?.groupItems?.size ?: 0)
                val cappedNote = if (
                    createdCount >= MAX_ACTIONS_PER_TURN &&
                    BrainDumpSplitter.split(message).size > MAX_ACTIONS_PER_TURN
                ) {
                    text(lang, R.string.chat_engine_braindump_capped)
                } else {
                    null
                }
                outcome.copy(
                    replyText = listOfNotNull(notice, outcome.replyText, cappedNote)
                        .joinToString("\n"),
                    cap = response.cap,
                    proxyTurnCompleted = true
                )
            }
        }
    }

    /**
     * Batch 4 §5 — the free slot a simple Today quick-add lands in:
     * the engine's own rule (candidate max(now, 09:00), 30 minutes,
     * [nextFreeSlot] over the same busy timeline creates use), so
     * simple and complex tasks spread by one definition. Null when
     * today has no slot left — creation is never blocked by that.
     */
    suspend fun nextSlotToday(uid: String): Long? {
        val date = today()
        val dayStart = dayStartMillis(date)
        val busy = busyIntervals(uid, dayStart)
            .map { it.first to it.second }
        val nineAm = date.atTime(9, 0).atZone(zoneId())
            .toInstant().toEpochMilli()
        return nextFreeSlot(
            maxOf(nowProvider(), nineAm), DEFAULT_TASK_MINUTES,
            busy, nextDayStartMillis(dayStart)
        )
    }

    /** Fresh server cap snapshot (§4.1); null when no client / failure. */
    suspend fun fetchServerCap(): ProxyCap? =
        (proxyClient?.fetchCap() as? ProxyCapResult.Success)?.cap

    /** Rewarded claim (§4.3); null when there is no client at all. */
    suspend fun claimRewarded(): ProxyCapResult? = proxyClient?.claimRewarded()

    // ------------------------------------------------------------------
    // Exact commands (local, offline, no cap)
    // ------------------------------------------------------------------

    private suspend fun handleExact(
        uid: String,
        command: ExactCommand,
        lang: ChatReplyLanguage
    ): ChatEngineOutcome = when (command) {
        ExactCommand.TODAY_TASKS -> dayListOutcome(uid, 0, lang)
        ExactCommand.TOMORROW_TASKS -> dayListOutcome(uid, 1, lang)
        ExactCommand.PLAN_DAY -> ChatEngineOutcome(
            replyText = "", planRequested = true
        )
        ExactCommand.START_FOCUS -> startFocus(uid, "Focus", DEFAULT_FOCUS_MINUTES, null, lang)
        ExactCommand.SHOW_TEMPLATES -> templatesOutcome(uid, lang)
    }

    private suspend fun dayListOutcome(
        uid: String,
        daysAhead: Int,
        lang: ChatReplyLanguage
    ): ChatEngineOutcome {
        // Local-date arithmetic, never fixed 24h steps: on a DST
        // transition day midnight + DAY_MS is 23:00 / 01:00, not the
        // next midnight.
        val dayStart = dayStartMillis(today().plusDays(daysAhead.toLong()))
        val items = dayItems(uid, dayStart)
        val title = text(
            lang,
            if (daysAhead == 0) R.string.chat_engine_today_title
            else R.string.chat_engine_tomorrow_title
        )
        return ChatEngineOutcome(
            replyText = title,
            turnItems = items.ifEmpty {
                listOf(noteItem(text(lang, R.string.chat_engine_no_tasks)))
            }
        )
    }

    /** One day's active tasks + timed schedule as card rows (own DB only). */
    private suspend fun dayItems(uid: String, dayStart: Long): List<TurnItem> {
        val dayEnd = dayEndMillis(dayStart)
        val tasks = runCatching { taskRepository.getAllTasksOnce(uid) }
            .getOrDefault(emptyList())
            .filter {
                !it.isCompleted && it.groupId == null && it.parentTaskId == null &&
                    it.dueDateEpochMillis in dayStart..dayEnd
            }
            .sortedBy { it.plannedStartEpochMillis ?: it.dueDateEpochMillis }
        val events = runCatching {
            calendarRepository.observeEventsForDay(uid, dayStart).first()
        }.getOrDefault(emptyList())
            .filter { it.groupId == null }
            .sortedBy { it.startEpochMillis }
        val taskItems = tasks.map { task ->
            taskItem(
                task,
                task.plannedStartEpochMillis ?: task.dueDateEpochMillis
            )
        }
        val eventItems = events.map { event ->
            // All-day: no clock time to show on the row.
            eventItem(
                event,
                if (event.isAllDay) null else event.startEpochMillis
            )
        }
        return taskItems + eventItems
    }

    private suspend fun templatesOutcome(
        uid: String,
        lang: ChatReplyLanguage
    ): ChatEngineOutcome {
        val templates = runCatching {
            taskRepository.observeTemplates(uid).first()
        }.getOrDefault(emptyList())
        return ChatEngineOutcome(
            replyText = text(lang, R.string.chat_engine_templates_title),
            turnItems = if (templates.isEmpty()) {
                listOf(noteItem(text(lang, R.string.chat_engine_no_templates)))
            } else {
                templates.map { noteItem(it.name) }
            }
        )
    }

    private suspend fun startFocus(
        uid: String,
        title: String,
        durationMinutes: Int,
        startMillis: Long?,
        lang: ChatReplyLanguage,
        accum: Accum? = null
    ): ChatEngineOutcome {
        val start = startMillis ?: nowProvider()
        val event = calendarRepository.blockFocusTime(
            uid, start, start + durationMinutes * 60_000L, title,
            onInserted = { accum?.journalCreatedEvent(it.id) }
        )
        return ChatEngineOutcome(
            replyText = text(lang, R.string.chat_engine_focus_started, durationMinutes),
            turnItems = listOf(eventItem(event, start)),
            undo = UndoAction(
                createdEventIds = listOf(event.id),
                expectedCreatedEvents = listOf(event)
            )
        )
    }

    // ------------------------------------------------------------------
    // Proxy request context (§3.1)
    // ------------------------------------------------------------------

    private suspend fun buildRequest(
        uid: String,
        message: String,
        historyBefore: List<Pair<String, Boolean>>,
        appLanguage: String
    ): ProxyChatRequest {
        val now = nowProvider()
        val todayDate = Instant.ofEpochMilli(now).atZone(zoneId()).toLocalDate()
        val todayStart = dayStartMillis(todayDate)
        val allTasks = runCatching { taskRepository.getAllTasksOnce(uid) }
            .getOrDefault(emptyList())
            .filter { !it.isCompleted && it.groupId == null }

        suspend fun dayContext(dayStart: Long): List<ProxyTaskContext> {
            val dayEnd = dayEndMillis(dayStart)
            val date = LocalDate.ofInstant(
                Instant.ofEpochMilli(dayStart), zoneId()
            ).toString()
            val tasks = allTasks
                .filter { it.dueDateEpochMillis in dayStart..dayEnd }
                .sortedBy { it.plannedStartEpochMillis ?: it.dueDateEpochMillis }
                .map { task ->
                    ProxyTaskContext(
                        id = task.id,
                        title = task.title,
                        date = date,
                        time = timeString(task.plannedStartEpochMillis ?: task.dueDateEpochMillis),
                        kind = "task",
                        recurrenceRule = task.recurrenceRule
                    )
                }
            val events = runCatching {
                calendarRepository.observeEventsForDay(uid, dayStart).first()
            }.getOrDefault(emptyList())
                .filter { it.groupId == null && !it.isAllDay }
                .sortedBy { it.startEpochMillis }
                .map { event ->
                    ProxyTaskContext(
                        id = event.id,
                        title = event.title,
                        date = date,
                        time = timeString(event.startEpochMillis),
                        kind = "schedule"
                    )
                }
            return (tasks + events).sortedBy { it.time ?: "99:99" }
        }

        val groups = groupRepository?.let { repo ->
            runCatching { repo.observeGroups().first() }.getOrDefault(emptyList())
                .map { group ->
                    ProxyGroupContext(
                        name = group.name,
                        role = if (group.creatorUid == uid) "admin" else "member"
                    )
                }
        } ?: emptyList()
        val templates = runCatching {
            taskRepository.observeTemplates(uid).first()
        }.getOrDefault(emptyList()).map { it.name }

        return ProxyChatRequest(
            message = message,
            now = OffsetDateTime.ofInstant(
                Instant.ofEpochMilli(now), zoneId()
            ).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
            timezone = zoneId().id,
            language = if (appLanguage == "bn") "bn" else "en",
            todayTasks = dayContext(todayStart),
            tomorrowTasks = dayContext(dayStartMillis(todayDate.plusDays(1))),
            history = historyBefore.takeLast(4).map { (text, isUser) ->
                ProxyHistoryEntry(if (isUser) "user" else "assistant", text)
            },
            groups = groups,
            templates = templates,
            appVersion = appVersion(),
            requestId = UUID.randomUUID().toString()
        )
    }

    private fun appVersion(): String? = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull()

    // ------------------------------------------------------------------
    // Error outcomes (§3.3 table)
    // ------------------------------------------------------------------

    private fun errorOutcome(
        kind: ProxyErrorKind,
        cap: ProxyCap?,
        message: String,
        lang: ChatReplyLanguage,
        adsEnabled: Boolean,
        notice: String?,
        mode: ChatEngineMode = ChatEngineMode.CHAT
    ): ChatEngineOutcome {
        val quickAdd = mode == ChatEngineMode.QUICK_ADD
        val keep = listOf(keepAsTaskPill(lang, message))
        // Batch 4 §6.4: in Quick Add the text is never lost — keep
        // rides every failure outcome, first; sign-in/rewarded after
        // it, three pills at most. The one exception is DUPLICATE:
        // the turn may already have executed server-side, so a keep
        // pill could double-create what the lost answer made.
        val (replyRes, pills) = when (kind) {
            ProxyErrorKind.NO_TOKEN, ProxyErrorKind.UNAUTHORIZED ->
                R.string.chat_engine_sign_in_again to (
                    if (quickAdd) keep + signInPill(lang)
                    else listOf(signInPill(lang))
                    )
            ProxyErrorKind.INVALID_REQUEST, ProxyErrorKind.PAYLOAD_TOO_LARGE,
            ProxyErrorKind.INVALID_RESPONSE ->
                R.string.chat_engine_not_understood to keep
            ProxyErrorKind.DUPLICATE ->
                R.string.chat_engine_answer_lost to emptyList()
            ProxyErrorKind.CAP_EXCEEDED ->
                // Quick Add gets its own cap text: the chat text
                // promises exact commands, which Quick Add refuses.
                (if (quickAdd) R.string.quick_add_cap_done
                else R.string.chat_engine_cap_done) to (
                    // Rewarded pill only while ads are on (§4.3); the
                    // cap snapshot must also say a grant is possible.
                    if (adsEnabled && cap?.rewardedAvailable == true) {
                        val rewarded = PillOption(
                            ChatPill(
                                "rewarded",
                                text(lang, R.string.chat_rewarded_watch)
                            ),
                            PillContext.Rewarded
                        )
                        if (quickAdd) keep + rewarded else listOf(rewarded)
                    } else if (quickAdd) {
                        keep
                    } else {
                        emptyList()
                    }
                    )
            ProxyErrorKind.RATE_LIMITED,
            ProxyErrorKind.REWARDED_LIMIT, ProxyErrorKind.REWARDED_TOO_SOON ->
                R.string.chat_engine_rate_limited to (
                    if (quickAdd) keep else emptyList()
                    )
            ProxyErrorKind.MODEL_FAILED ->
                R.string.chat_engine_model_failed to keep
            ProxyErrorKind.CHAT_UNAVAILABLE, ProxyErrorKind.BUDGET_EXHAUSTED ->
                R.string.chat_engine_unavailable to keep
            ProxyErrorKind.NETWORK ->
                R.string.chat_engine_network to keep
        }
        return ChatEngineOutcome(
            replyText = listOfNotNull(notice, text(lang, replyRes)).joinToString("\n"),
            pills = pills.take(3),
            cap = cap
        )
    }

    /** Batch 4 §6.1/§4.2: the create-only refusal, with its Chat pill. */
    private fun sayInChatOutcome(lang: ChatReplyLanguage) = ChatEngineOutcome(
        replyText = text(lang, R.string.chat_engine_say_in_chat),
        pills = listOf(openChatPill(lang))
    )

    private fun openChatPill(lang: ChatReplyLanguage) = PillOption(
        ChatPill("open-chat", text(lang, R.string.chat_engine_open_chat_pill)),
        PillContext.OpenChat
    )

    private fun signInPill(lang: ChatReplyLanguage) = PillOption(
        ChatPill("sign-in", text(lang, R.string.chat_engine_sign_in_pill)),
        PillContext.SignIn
    )

    private fun keepAsTaskPill(lang: ChatReplyLanguage, message: String) = PillOption(
        ChatPill("keep-as-task", text(lang, R.string.chat_engine_keep_as_task_pill)),
        PillContext.KeepAsTask(message)
    )

    // ------------------------------------------------------------------
    // Action execution (§2.5)
    // ------------------------------------------------------------------

    /** The turn's first clash, for the one conflict note (U9). */
    private data class ConflictInfo(
        val newTitle: String,
        val newStart: Long,
        val clashTitle: String,
        val clashStart: Long
    )

    /**
     * Mutable per-turn accumulator; folded into one [UndoAction].
     * Every committed write is journaled the moment it lands (insert
     * callbacks, snapshots taken before destructive writes), so a
     * failure or cancellation later in the turn can compensate
     * exactly what this turn wrote — nothing unrecorded, nothing
     * inferred. Edited/restore snapshots keep the EARLIEST pre-turn
     * state per row; expected-* keeps the LATEST state the turn left.
     */
    private class Accum {
        val createdTaskIds = mutableListOf<String>()
        val createdEventIds = mutableListOf<String>()
        val nextOccurrenceIds = mutableListOf<String>()
        val restoreTasks = LinkedHashMap<String, TaskEntity>()
        val restoreAttachments =
            mutableListOf<com.nextgentool.nudgy.data.local.entity.TaskAttachmentEntity>()
        val restoreEvents = LinkedHashMap<String, CalendarEventEntity>()
        val editedTasks = LinkedHashMap<String, TaskEntity>()
        val editedEvents = LinkedHashMap<String, CalendarEventEntity>()
        val expectedCreatedTasks = LinkedHashMap<String, TaskEntity>()
        val expectedEditedTasks = LinkedHashMap<String, TaskEntity>()
        val expectedCreatedEvents = LinkedHashMap<String, CalendarEventEntity>()
        val expectedEditedEvents = LinkedHashMap<String, CalendarEventEntity>()
        val groupItems = mutableListOf<GroupItemRef>()
        val turnItems = mutableListOf<TurnItem>()
        val notes = mutableListOf<String>()
        val pills = mutableListOf<PillOption>()
        var planRequested = false
        var lastCreatedTask: TaskEntity? = null
        var lastCreatedAction: ProxyAction? = null
        var conflictPillsAdded = false
        // Chat UX PR-1 (U9) — multi-create spread bookkeeping:
        // how many CREATE_TASK actions the turn carries, how many
        // have executed, how many later creates actually spread
        // to a free slot, and how many later creates still clash
        // at their final time (no slot / unreadable timeline).
        var createTaskActionCount = 0
        var executedCreateCount = 0
        var spreadCreateCount = 0
        var unspreadLaterClashCount = 0
        // U9: at most ONE conflict note per turn — the first
        // clash is recorded here and flushed as a single line
        // (summary wording when later creates spread) at the end
        // of the turn, instead of one note per clashing create.
        var firstConflict: ConflictInfo? = null
        // Whether that clash was recorded before any spread — the
        // summary wording ("so I placed the rest…") is only true
        // when the clash came first.
        var firstConflictBeforeSpread = false

        fun journalCreatedTask(id: String) {
            if (id !in createdTaskIds) createdTaskIds += id
        }

        fun journalCreatedEvent(id: String) {
            if (id !in createdEventIds) createdEventIds += id
        }

        /** Earliest pre-turn snapshot wins (EDIT then SET_PRIORITY). */
        fun recordEditedTask(before: TaskEntity) {
            editedTasks.putIfAbsent(before.id, before)
        }

        fun recordEditedEvent(before: CalendarEventEntity) {
            editedEvents.putIfAbsent(before.id, before)
        }

        fun recordRestore(snapshot: DeletedTaskSnapshot) {
            restoreTasks.putIfAbsent(snapshot.task.id, snapshot.task)
            snapshot.attachments.forEach { attachment ->
                if (restoreAttachments.none { it.id == attachment.id }) {
                    restoreAttachments += attachment
                }
            }
        }

        fun undo(): UndoAction? = UndoAction(
            createdTaskIds = createdTaskIds.toList(),
            createdEventIds = createdEventIds.toList(),
            nextOccurrenceIds = nextOccurrenceIds.toList(),
            restoreTasks = restoreTasks.values.toList(),
            restoreAttachments = restoreAttachments.toList(),
            restoreEvents = restoreEvents.values.toList(),
            editedTaskSnapshots = editedTasks.values.toList(),
            editedEventSnapshots = editedEvents.values.toList(),
            groupItems = groupItems.toList(),
            expectedCreatedTasks = expectedCreatedTasks.values.toList(),
            expectedEditedTasks = expectedEditedTasks.values.toList(),
            expectedCreatedEvents = expectedCreatedEvents.values.toList(),
            expectedEditedEvents = expectedEditedEvents.values.toList()
        ).takeIf { !it.isEmpty }
    }

    /** Records the post-write state Undo will be conditioned on. */
    private suspend fun markExpectedEditedTask(accum: Accum, taskId: String) {
        runCatching { taskRepository.getTaskById(taskId) }.getOrNull()
            ?.let { accum.expectedEditedTasks[it.id] = it }
    }

    private suspend fun markExpectedCreatedTask(accum: Accum, taskId: String) {
        runCatching { taskRepository.getTaskById(taskId) }.getOrNull()
            ?.let { accum.expectedCreatedTasks[it.id] = it }
    }

    private suspend fun executeResponse(
        uid: String,
        message: String,
        response: ProxyChatResponse,
        lang: ChatReplyLanguage,
        contextTasks: List<ProxyTaskContext> = emptyList(),
        mode: ChatEngineMode = ChatEngineMode.CHAT
    ): ChatEngineOutcome {
        val accum = Accum()
        val quickAdd = mode == ChatEngineMode.QUICK_ADD
        // Batch 4 §6.1 create-only: whatever the model says, Quick
        // Add executes creates (and clarify/none) only. Refused
        // actions are counted, never executed, and answered with
        // one honest note — the prompt is unchanged, this is the
        // app-layer guard, like the schema.
        val refusedCount = if (quickAdd) {
            response.actions.count { it.type !in QUICK_ADD_ACTION_TYPES }
        } else {
            0
        }
        val actions = if (quickAdd) {
            response.actions.filter { it.type in QUICK_ADD_ACTION_TYPES }
        } else {
            response.actions
        }
        val cancels = actions.filter { it.type == "CANCEL_TASK" }
        val bulkCancel = cancels.size > 1
        // D12 prompted shape: bulk delete arrives as CLARIFY (the
        // prompt forbids direct execution), so the confirm pill is
        // built from the requested scope — the context tasks the
        // model's count referred to — not only from several
        // CANCEL_TASK actions (the model-disobeyed shape, kept as a
        // second guard below).
        val bulkScopeIds = contextTasks
            .filter { it.kind == "task" }
            .map { it.id }
            .distinct()
        val bulkClarify = !quickAdd && !bulkCancel &&
            response.clarify != null &&
            bulkScopeIds.isNotEmpty() &&
            isBulkDeleteClarify(message, response.clarify)
        val duplicateSuggestion = response.suggestions
            .firstOrNull { it.kind == "DUPLICATE" }
            ?.takeIf { suggestionAllowed("DUPLICATE") }
        // Which single CREATE_TASK the DUPLICATE suggestion refers
        // to: the one whose title matches an existing context task,
        // else the only create, else the first create. Unrelated
        // creates in the same response execute normally.
        val creates = actions.filter { it.type == "CREATE_TASK" }
        // U9: the spread rule keys on the turn being multi-create.
        accum.createTaskActionCount = creates.size
        val duplicateCreate = if (duplicateSuggestion == null) {
            null
        } else {
            creates.firstOrNull { create ->
                contextTasks.any {
                    it.kind == "task" &&
                        it.title.equals(create.title, ignoreCase = true)
                }
            } ?: creates.singleOrNull() ?: creates.firstOrNull()
        }
        var duplicateHandled = false
        // Quick Add: a clarify that is really a delete/cancel in
        // disguise (bulk scope, recurring scope) is refused like a
        // refused action — note + Chat pill, no answer pills.
        var clarifyRefused = false
        try {
            for (action in actions) {
                when {
                    // D12: bulk delete never executes without the
                    // confirm pill — the ids ride in its context.
                    bulkCancel && action.type == "CANCEL_TASK" -> Unit
                    // UC-20: a duplicate the model flagged is not
                    // created; "add anyway" is the user's call. Only
                    // the identified create is held.
                    duplicateSuggestion != null && !duplicateHandled &&
                        action === duplicateCreate -> {
                        duplicateHandled = true
                        accum.pills += PillOption(
                            ChatPill(
                                "duplicate",
                                duplicateSuggestion.label,
                                "DUPLICATE"
                            ),
                            PillContext.DuplicateCreate(action)
                        )
                    }
                    // Prompted duplicate shape: NONE carrying the
                    // existing task's exact title + DUPLICATE
                    // suggestion. The add-anyway payload is rebuilt
                    // from the existing row (same job, same
                    // date/time) — the NONE action alone has no
                    // date/time to create from.
                    duplicateSuggestion != null && !duplicateHandled &&
                        action.type == "NONE" -> {
                        val existing = contextTasks.firstOrNull {
                            it.kind == "task" &&
                                it.title.equals(action.title, ignoreCase = true)
                        }?.let { contextTask ->
                            runCatching {
                                taskRepository.getTaskById(contextTask.id)
                            }.getOrNull()
                        }?.takeIf { it.userId == uid && it.groupId == null }
                        if (existing != null) {
                            duplicateHandled = true
                            accum.pills += PillOption(
                                ChatPill(
                                    "duplicate",
                                    duplicateSuggestion.label,
                                    "DUPLICATE"
                                ),
                                PillContext.DuplicateCreate(
                                    duplicateActionFrom(existing)
                                )
                            )
                        }
                    }
                    else -> executeAction(uid, action, accum, lang)
                }
            }
            if (bulkCancel || bulkClarify) {
                val ids = if (bulkCancel) {
                    cancels.mapNotNull { it.targetTaskId }.distinct()
                } else {
                    bulkScopeIds
                }
                accum.pills.add(
                    0,
                    PillOption(
                        ChatPill(
                            "bulk-delete",
                            text(lang, R.string.chat_engine_bulk_confirm_pill, ids.size)
                        ),
                        PillContext.BulkDeleteConfirm(ids)
                    )
                )
            }
            // Clarify pills (§2.3): recurring scope is the local
            // exception; bulk-delete confirm replaces the model's
            // options (answering them would loop back to CLARIFY);
            // every other option answers via a new turn.
            response.clarify?.let { clarify ->
                val target = clarify.targetTaskId?.let {
                    runCatching { taskRepository.getTaskById(it) }.getOrNull()
                }
                when {
                    // Quick Add: a recurring-scope clarify is a
                    // cancel in disguise — no scope pills here; the
                    // refused note below covers it.
                    quickAdd && target != null &&
                        target.recurrenceRule != null &&
                        target.userId == uid && target.groupId == null -> {
                        clarifyRefused = true
                        accum.notes += text(
                            lang, R.string.chat_engine_say_in_chat
                        )
                    }
                    target != null && target.recurrenceRule != null &&
                        target.userId == uid && target.groupId == null ->
                        accum.pills += recurringScopePills(target.id, lang)
                    bulkClarify -> Unit
                    // Quick Add: a bulk-delete clarify gets no
                    // answer pills either — answering would only
                    // loop back to a refused delete. The note
                    // below is the whole answer.
                    quickAdd && bulkScopeIds.isNotEmpty() &&
                        isBulkDeleteClarify(message, clarify) -> {
                        clarifyRefused = true
                        accum.notes += text(
                            lang, R.string.chat_engine_say_in_chat
                        )
                    }
                    else -> clarify.options.take(3).forEachIndexed { index, option ->
                        accum.pills += PillOption(
                            ChatPill("clarify-$index", option.label),
                            PillContext.ClarifyAnswer(option.label)
                        )
                    }
                }
            }
            addSuggestionPills(response, accum, lang)
        } catch (e: CancellationException) {
            // Compensate what this turn already wrote BEFORE the
            // cancellation propagates — NonCancellable so the
            // rollback itself cannot be cancelled halfway.
            withContext(NonCancellable) {
                accum.undo()?.let { undo(uid, it) }
            }
            throw e
        } catch (e: Exception) {
            // B3: all-or-nothing as far as the repositories allow.
            val rolledBack = accum.undo()?.let { undo(uid, it) } ?: true
            val reply = if (rolledBack) {
                text(lang, R.string.chat_engine_model_failed)
            } else {
                text(lang, R.string.chat_engine_undo_failed)
            }
            return ChatEngineOutcome(
                replyText = reply,
                pills = listOf(keepAsTaskPill(lang, message))
            )
        }
        // U9: the turn's single conflict note lands here, once
        // the spread outcome is known (summary vs plain wording).
        flushConflictNote(accum, lang)
        // Batch 4 §6.1: refused actions get one note. When nothing
        // at all executed, the note IS the reply — the model's own
        // text may claim the delete/edit happened, and Quick Add
        // must not repeat a claim it refused to carry out. A
        // clarify question still stands (it asks, it does not
        // claim), with the note under it.
        val sayInChat = text(lang, R.string.chat_engine_say_in_chat)
        val refused = refusedCount > 0 || clarifyRefused
        // Completed work decides, not pill presence: a held
        // duplicate pill executed nothing (CodeRabbit PR #271).
        val nothingExecuted = accum.turnItems.isEmpty() &&
            accum.undo() == null && !accum.planRequested &&
            accum.pills.none { it.context is PillContext.ClarifyAnswer }
        val reply = when {
            refused && nothingExecuted &&
                response.clarify == null -> sayInChat
            else -> response.clarify?.question ?: response.reply
        }
        val notes = if (
            refused && sayInChat !in accum.notes && reply != sayInChat
        ) {
            accum.notes + sayInChat
        } else {
            accum.notes
        }
        val pills = if (refused && accum.pills.isEmpty()) {
            listOf(openChatPill(lang))
        } else {
            accum.pills
        }
        val turnItems = accum.turnItems + notes.map { noteItem(it) }
        return ChatEngineOutcome(
            replyText = reply,
            turnItems = turnItems,
            pills = pills.take(3),
            undo = accum.undo(),
            planRequested = accum.planRequested
        )
    }

    /**
     * Is this CLARIFY the prompt's bulk-delete confirmation? The
     * clarify object carries no machine-readable scope, so the
     * destructive guard keys on delete-all wording in the user's
     * message or the model's question. A false positive only offers
     * an explicit confirm pill (nothing deletes without the tap);
     * a false negative would loop CLARIFY answers forever.
     */
    private fun isBulkDeleteClarify(
        message: String,
        clarify: ProxyClarify
    ): Boolean {
        fun hasDeleteVerb(text: String): Boolean {
            val lower = text.lowercase()
            return listOf("মুছ", "বাতিল", "delete", "remove", "clear", "erase")
                .any { it in lower }
        }
        fun hasAllWord(text: String): Boolean {
            val lower = text.lowercase()
            if ("সব" in lower || "সমস্ত" in lower) return true
            return Regex("""\b(all|every|everything)\b""").containsMatchIn(lower)
        }
        if (hasDeleteVerb(message) && hasAllWord(message)) return true
        val question = clarify.question
        val statesCount = question.any { it.isDigit() || it in '০'..'৯' }
        return hasDeleteVerb(question) && (hasAllWord(question) || statesCount)
    }

    /** Add-anyway payload for a NONE+DUPLICATE: copy the existing row. */
    private fun duplicateActionFrom(existing: TaskEntity): ProxyAction {
        val start = existing.plannedStartEpochMillis
            ?: existing.dueDateEpochMillis
        val reminderBefore = if (
            existing.reminderSet && existing.reminderEpochMillis != null &&
            existing.dueDateEpochMillis != TaskRepository.NO_DUE_DATE
        ) {
            ((existing.dueDateEpochMillis - existing.reminderEpochMillis) / 60_000L)
                .toInt().coerceAtLeast(0)
        } else {
            null
        }
        return ProxyAction(
            type = "CREATE_TASK",
            title = existing.title,
            date = dateOf(existing.dueDateEpochMillis).toString(),
            time = timeString(start),
            durationMinutes = existing.estimatedMinutes,
            priority = existing.priority.name,
            category = existing.category.name,
            recurrence = existing.recurrenceRule,
            reminderMinutesBefore = reminderBefore
        )
    }

    private fun recurringScopePills(
        targetTaskId: String,
        lang: ChatReplyLanguage
    ): List<PillOption> = listOf(
        PillOption(
            ChatPill("recurring-today", text(lang, R.string.chat_engine_recurring_today_pill)),
            PillContext.RecurringScope(targetTaskId, cancelAll = false)
        ),
        PillOption(
            ChatPill("recurring-all", text(lang, R.string.chat_engine_recurring_all_pill)),
            PillContext.RecurringScope(targetTaskId, cancelAll = true)
        )
    )

    /** Suggestion pills (§2.4): label shown, work bound by kind. */
    private fun addSuggestionPills(
        response: ProxyChatResponse,
        accum: Accum,
        lang: ChatReplyLanguage
    ) {
        val created = accum.lastCreatedTask ?: return
        for (suggestion in response.suggestions) {
            if (!suggestionAllowed(suggestion.kind)) continue
            if (suggestion.label.isBlank()) continue
            // Device test 2026-12-22: a "সকাল ৯টা?" pill appeared on
            // a task already placed at 09:00. The prompt says TIME
            // only when no time was given, but the model still emits
            // it when it filled a vague daypart (সকাল → 09:00)
            // itself. The app knows the created action carried a
            // time — a time-picker pill then asks a settled
            // question, so it is dropped here, prompt or no prompt.
            if (suggestion.kind == "TIME" &&
                accum.lastCreatedAction?.time != null
            ) continue
            when (suggestion.kind) {
                "TIME" -> accum.pills += PillOption(
                    ChatPill("suggest-time", suggestion.label, "TIME"),
                    PillContext.PickTime(created.id)
                )
                "RESCHEDULE" -> accum.pills += PillOption(
                    ChatPill("suggest-reschedule", suggestion.label, "RESCHEDULE"),
                    PillContext.RescheduleEvening(created.id)
                )
                // CONFLICT pills come from the app-side check at
                // execute time (§2.6); DUPLICATE was handled above.
                else -> Unit
            }
        }
    }

    private suspend fun executeAction(
        uid: String,
        action: ProxyAction,
        accum: Accum,
        lang: ChatReplyLanguage
    ) {
        when (action.type) {
            "CREATE_TASK" -> createTaskAction(uid, action, accum, lang)
            "CREATE_SCHEDULE" -> createScheduleAction(uid, action, accum, lang)
            "CREATE_SUBTASK" -> subtaskAction(uid, action, accum, lang)
            "FOCUS" -> {
                val start = actionDateTime(action)
                val outcome = startFocus(
                    uid, action.title,
                    action.durationMinutes ?: DEFAULT_FOCUS_MINUTES, start, lang,
                    accum = accum
                )
                outcome.undo?.createdEventIds?.forEach { accum.journalCreatedEvent(it) }
                outcome.undo?.expectedCreatedEvents?.forEach {
                    accum.expectedCreatedEvents[it.id] = it
                }
                accum.turnItems += outcome.turnItems
            }
            "EDIT_TASK", "SET_PRIORITY" -> editTaskAction(uid, action, accum, lang)
            "CANCEL_TASK" -> cancelTaskAction(uid, action, accum, lang)
            "COMPLETE_TASK" -> completeTaskAction(uid, action, accum, lang)
            "QUERY" -> {
                val date = parseDate(action.date) ?: today()
                val dayStart = date.atStartOfDay(zoneId())
                    .toInstant().toEpochMilli()
                val items = dayItems(uid, dayStart)
                accum.turnItems += items.ifEmpty {
                    listOf(noteItem(text(lang, R.string.chat_engine_no_tasks)))
                }
            }
            "PLAN_DAY" -> accum.planRequested = true
            "APPLY_TEMPLATE" -> applyTemplateAction(uid, action, accum, lang)
            "GROUP_ASSIGN" -> groupAssignAction(uid, action, accum, lang)
            // CLARIFY / NONE: no write; pills/reply handled by caller.
            else -> Unit
        }
    }

    /** Second-layer target check (§2.5): own, personal, existing row. */
    private suspend fun targetTask(
        uid: String,
        action: ProxyAction,
        accum: Accum,
        lang: ChatReplyLanguage
    ): TaskEntity? {
        val id = action.targetTaskId
        val task = id?.let {
            runCatching { taskRepository.getTaskById(it) }.getOrNull()
        }
        if (task == null || task.userId != uid || task.groupId != null) {
            // Schedule ids ride the same context as task ids, so the
            // model can name an event here. That event exists — say
            // honestly that this action cannot change a schedule,
            // instead of claiming it was not found.
            val isSchedule = id != null && runCatching {
                calendarRepository.observeAllEvents(uid).first()
            }.getOrDefault(emptyList()).any { it.id == id && it.groupId == null }
            accum.notes += if (isSchedule) {
                text(lang, R.string.chat_engine_schedule_target_unsupported, action.title)
            } else {
                text(lang, R.string.chat_engine_target_missing, action.title)
            }
            return null
        }
        return task
    }

    /**
     * Records the turn's first clash (U9). Later clashes in the
     * same turn add no further note — the device test that
     * prompted this showed three conflict notes for one breath
     * of three creates.
     */
    /** Returns true when this clash became the recorded first one. */
    private fun recordConflict(
        accum: Accum,
        newTitle: String,
        newStart: Long,
        clash: Busy
    ): Boolean {
        if (accum.firstConflict != null) return false
        accum.firstConflictBeforeSpread = accum.spreadCreateCount == 0
        accum.firstConflict = ConflictInfo(
            newTitle = newTitle,
            newStart = newStart,
            clashTitle = clash.third,
            clashStart = clash.first
        )
        return true
    }

    /**
     * Flushes the turn's ONE conflict note (U9), once the spread
     * outcome is known. Multi-create turn where the later creates
     * all spread to free slots: one summary line naming the
     * existing job at the stated time. Anything else (single
     * create, a later create still clashing, a schedule clash):
     * the plain note naming both jobs with their times, in plain
     * words (device test 2026-12-22 — never "ধাক্কা").
     */
    private fun flushConflictNote(accum: Accum, lang: ChatReplyLanguage) {
        val conflict = accum.firstConflict ?: return
        accum.firstConflict = null
        accum.notes += if (
            accum.executedCreateCount >= 2 &&
            accum.spreadCreateCount > 0 &&
            accum.unspreadLaterClashCount == 0 &&
            accum.firstConflictBeforeSpread
        ) {
            text(
                lang, R.string.chat_engine_conflict_spread_note,
                timeLabel(conflict.clashStart), conflict.clashTitle
            )
        } else {
            text(
                lang, R.string.chat_engine_conflict_note,
                conflict.newTitle, timeLabel(conflict.newStart),
                conflict.clashTitle, timeLabel(conflict.clashStart)
            )
        }
    }

    private suspend fun createTaskAction(
        uid: String,
        action: ProxyAction,
        accum: Accum,
        lang: ChatReplyLanguage
    ): TaskEntity {
        // U9: in a multi-create turn the first executed create
        // keeps its stated time (D7 note+pill on a pre-existing
        // clash); every later create spreads past any clash.
        val createOrdinal = accum.executedCreateCount++
        val multiCreateLater =
            accum.createTaskActionCount >= 2 && createOrdinal >= 1
        val task = createTaskFromAction(
            uid, action, accum, spreadOnAnyClash = multiCreateLater
        )
        // An untimed later create that found no free slot was
        // not placed either — it blocks the summary wording the
        // same way a still-clashing timed create does
        // (CodeRabbit PR #274).
        if (action.time == null && multiCreateLater &&
            task.plannedStartEpochMillis == null
        ) {
            accum.unspreadLaterClashCount++
        }
        accum.journalCreatedTask(task.id)
        markExpectedCreatedTask(accum, task.id)
        accum.lastCreatedTask = task
        accum.lastCreatedAction = action
        accum.turnItems += taskItem(
            task, task.plannedStartEpochMillis ?: task.dueDateEpochMillis
        )
        // §2.6 app-side conflict check: a stated time that clashes is
        // created anyway (D7) but never silently.
        if (action.time != null) {
            val start = task.dueDateEpochMillis
            val duration = action.durationMinutes ?: DEFAULT_TASK_MINUTES
            val clash = busyIntervals(uid, dayStartMillis(dateOf(start)), excludeTaskId = task.id)
                .firstOrNull { it.first < start + duration * 60_000L && it.second > start }
            if (clash != null) {
                // The move pills bind to the recorded first clash
                // (the one the note names) — a schedule clash
                // recorded earlier means this task clash gets
                // neither note nor pills (CodeRabbit PR #274).
                val recorded = recordConflict(accum, task.title, start, clash)
                // A later create still clashing at its final time
                // (no free slot, unreadable timeline) blocks the
                // summary wording — it would claim a spread that
                // did not fully happen.
                if (multiCreateLater) accum.unspreadLaterClashCount++
                if (recorded && !accum.conflictPillsAdded) {
                    accum.conflictPillsAdded = true
                    accum.pills += PillOption(
                        ChatPill(
                            "conflict-move",
                            text(lang, R.string.chat_engine_conflict_move_pill),
                            "CONFLICT"
                        ),
                        PillContext.ConflictMoveCreated(task.id, duration)
                    )
                    clash.fourth?.let { existing ->
                        accum.pills += PillOption(
                            ChatPill(
                                "conflict-move-other",
                                text(lang, R.string.chat_engine_conflict_move_other_pill),
                                "CONFLICT"
                            ),
                            PillContext.ConflictMoveExisting(
                                existing.first, existing.second,
                                // The EXISTING item's duration decides
                                // its slot, not the new task's.
                                clash.durationMinutes
                            )
                        )
                    }
                }
            }
        }
        return task
    }

    /**
     * CREATE_TASK write (§2.6): stated time → due + planned start;
     * no time → due that date, planned start in the next free slot
     * (spread across a multi-create turn via the busy timeline, which
     * already includes this turn's earlier creations). No slot → no
     * planned start; creation is never blocked.
     *
     * Same-turn spread (device test 2026-12-22): "আগামীকাল সকালে
     * মাকে, রাহুলকে আর তাসনিমকে আলাদা আলাদা ফোন" landed all three
     * at 09:00, because the prompt fills a vague daypart (সকাল) as
     * 09:00 and a stated time was always honoured exactly. The app
     * cannot tell a model-filled daypart from an explicit "সকাল
     * ৯টায়", so the boundary is WHO it clashes with: a clash only
     * with tasks created earlier in THIS turn spreads to the next
     * free slot (separate jobs in one breath are sequential work,
     * and the card shows each real time); a clash with anything
     * that existed before the turn keeps the stated time exactly
     * (D7 — created anyway, conflict note + move pills). Schedules
     * never spread: a meeting time is fixed by other people.
     *
     * Chat UX PR-1 (U9) refines the boundary for multi-create
     * turns: when a pre-existing job sat at the stated time, the
     * only-same-turn condition failed for EVERY create, so three
     * creates stacked at 09:00 with three conflict notes. Now
     * [spreadOnAnyClash] (a later create in a ≥2-create turn)
     * spreads past any clash, pre-existing included; the first
     * create keeps the stated time with the note + pill (D7), and
     * a single create is unchanged.
     */
    private suspend fun createTaskFromAction(
        uid: String,
        action: ProxyAction,
        accum: Accum? = null,
        spreadOnAnyClash: Boolean = false
    ): TaskEntity {
        val date = parseDate(action.date) ?: today()
        val time = parseTime(action.time)
        val duration = action.durationMinutes ?: DEFAULT_TASK_MINUTES
        var due: Long
        var plannedStart: Long? = null
        if (time != null) {
            due = date.atTime(time).atZone(zoneId())
                .toInstant().toEpochMilli()
            plannedStart = due
            val sameTurnIds = accum?.createdTaskIds.orEmpty()
            if (sameTurnIds.isNotEmpty() || spreadOnAnyClash) {
                val dayStart = dayStartMillis(date)
                // Null = a read failed; never rewrite a stated time
                // on a partial timeline (see busyIntervalsOrNull).
                val busy = busyIntervalsOrNull(uid, dayStart, excludeTaskId = null)
                    ?: emptyList()
                val end = due + duration * 60_000L
                val clashes = busy.filter { it.first < end && it.second > due }
                val onlySameTurn = clashes.isNotEmpty() && clashes.all {
                    it.fourth?.second == false && it.fourth?.first in sameTurnIds
                }
                if (clashes.isNotEmpty() && (onlySameTurn || spreadOnAnyClash)) {
                    val slot = nextFreeSlot(
                        due, duration,
                        busy.map { it.first to it.second },
                        nextDayStartMillis(dayStart)
                    )
                    if (slot != null && slot != due) {
                        due = slot
                        plannedStart = slot
                        accum?.let { it.spreadCreateCount++ }
                    }
                }
            }
        } else {
            due = date.atTime(9, 0).atZone(zoneId())
                .toInstant().toEpochMilli()
            val dayStart = dayStartMillis(date)
            val busy = busyIntervals(uid, dayStart, excludeTaskId = null)
                .map { it.first to it.second }
            val nineAm = date.atTime(9, 0).atZone(zoneId())
                .toInstant().toEpochMilli()
            val candidate = if (date == today()) {
                maxOf(nowProvider(), nineAm)
            } else {
                nineAm
            }
            plannedStart = nextFreeSlot(
                candidate, duration, busy, nextDayStartMillis(dayStart)
            )
        }
        val reminderBefore = action.reminderMinutesBefore
        val created = taskRepository.createTask(
            userId = uid,
            title = action.title,
            dueEpochMillis = due,
            priority = parsePriority(action.priority),
            category = parseCategory(action.category),
            reminderSet = reminderBefore != null,
            recurrenceRule = action.recurrence,
            reminderEpochMillis = reminderBefore?.let { due - it * 60_000L },
            estimatedMinutes = action.durationMinutes
        )
        // Journal BEFORE placement: if updateTask below fails, the
        // inserted row is already in the rollback record.
        accum?.journalCreatedTask(created.id)
        if (plannedStart == null) return created
        val placed = created.copy(
            plannedStartEpochMillis = plannedStart,
            plannedDate = date.toString()
        )
        taskRepository.updateTask(placed)
        return placed
    }

    private suspend fun createScheduleAction(
        uid: String,
        action: ProxyAction,
        accum: Accum,
        lang: ChatReplyLanguage
    ) {
        val date = parseDate(action.date) ?: today()
        val time = parseTime(action.time) ?: LocalTime.of(9, 0)
        val start = date.atTime(time).atZone(zoneId())
            .toInstant().toEpochMilli()
        val duration = action.durationMinutes ?: DEFAULT_SCHEDULE_MINUTES
        val event = calendarRepository.addEvent(
            userId = uid,
            title = action.title,
            startEpochMillis = start,
            endEpochMillis = start + duration * 60_000L,
            // Explicit null: the repository default would stamp
            // "Personal" as a location the user never said.
            locationOrLink = action.location,
            eventType = "EVENT",
            onInserted = { accum.journalCreatedEvent(it.id) }
        )
        accum.journalCreatedEvent(event.id)
        accum.expectedCreatedEvents[event.id] = event
        accum.turnItems += eventItem(event, start)
        val clash = busyIntervals(uid, dayStartMillis(dateOf(start)), excludeEventId = event.id)
            .firstOrNull { it.first < event.endEpochMillis && it.second > start }
        if (clash != null) {
            recordConflict(accum, event.title, start, clash)
        }
    }

    private suspend fun subtaskAction(
        uid: String,
        action: ProxyAction,
        accum: Accum,
        lang: ChatReplyLanguage
    ) {
        // B9: no fake split in v1 — card + the parent-open path.
        val parent = action.targetTaskId?.let {
            runCatching { taskRepository.getTaskById(it) }.getOrNull()
        }?.takeIf { it.userId == uid && it.groupId == null }
            ?: runCatching { taskRepository.getAllTasksOnce(uid) }
                .getOrDefault(emptyList())
                .firstOrNull {
                    it.groupId == null && it.parentTaskId == null &&
                        it.title.equals(action.title, ignoreCase = true)
                }
        if (parent == null) {
            val isSchedule = action.targetTaskId != null && runCatching {
                calendarRepository.observeAllEvents(uid).first()
            }.getOrDefault(emptyList())
                .any { it.id == action.targetTaskId && it.groupId == null }
            accum.notes += if (isSchedule) {
                text(lang, R.string.chat_engine_schedule_target_unsupported, action.title)
            } else {
                text(lang, R.string.chat_engine_target_missing, action.title)
            }
            return
        }
        accum.turnItems += noteItem(
            text(lang, R.string.chat_engine_subtask_note, parent.title)
        )
        accum.pills += PillOption(
            ChatPill("open-parent", text(lang, R.string.chat_engine_open_task_pill)),
            PillContext.OpenTask(parent.id)
        )
    }

    private suspend fun editTaskAction(
        uid: String,
        action: ProxyAction,
        accum: Accum,
        lang: ChatReplyLanguage
    ) {
        val task = targetTask(uid, action, accum, lang) ?: return
        accum.recordEditedTask(task)
        val date = parseDate(action.date)
        val time = parseTime(action.time)
        var due = task.dueDateEpochMillis
        if (date != null || time != null) {
            val existing = Instant.ofEpochMilli(
                if (due == TaskRepository.NO_DUE_DATE) nowProvider() else due
            ).atZone(zoneId())
            val newDate = date ?: existing.toLocalDate()
            val newTime = time ?: existing.toLocalTime()
            due = newDate.atTime(newTime).atZone(zoneId())
                .toInstant().toEpochMilli()
        }
        val edited = task.copy(
            title = if (action.type == "EDIT_TASK" && action.title.isNotBlank()) {
                action.title
            } else {
                task.title
            },
            dueDateEpochMillis = due,
            plannedStartEpochMillis = if (date != null || time != null) {
                due
            } else {
                task.plannedStartEpochMillis
            },
            plannedDate = if (date != null || time != null) {
                Instant.ofEpochMilli(due).atZone(zoneId())
                    .toLocalDate().toString()
            } else {
                task.plannedDate
            },
            priority = action.priority?.let { parsePriority(it) } ?: task.priority,
            category = action.category?.let { parseCategory(it) } ?: task.category,
            recurrenceRule = action.recurrence ?: task.recurrenceRule,
            reminderSet = if (action.reminderMinutesBefore != null) true else task.reminderSet,
            reminderEpochMillis = action.reminderMinutesBefore?.let {
                due - it * 60_000L
            } ?: task.reminderEpochMillis,
            estimatedMinutes = action.durationMinutes ?: task.estimatedMinutes
        )
        taskRepository.updateTask(edited)
        markExpectedEditedTask(accum, task.id)
        accum.turnItems += taskItem(edited, due)
    }

    private suspend fun cancelTaskAction(
        uid: String,
        action: ProxyAction,
        accum: Accum,
        lang: ChatReplyLanguage
    ) {
        val task = targetTask(uid, action, accum, lang) ?: return
        if (task.recurrenceRule != null) {
            // Scope first (§2.3): never silently kill the series.
            accum.pills += recurringScopePills(task.id, lang)
            return
        }
        // Reversible delete: attachment files survive until Undo is
        // taken or discarded. The restore snapshot is the EARLIEST
        // pre-turn state when this turn already edited the task.
        val snapshot = taskRepository.deleteTaskReversibly(uid, task.id)
        if (snapshot == null) {
            accum.notes += text(lang, R.string.chat_engine_target_missing, action.title)
            return
        }
        if (task.id in accum.createdTaskIds) {
            // Created and cancelled in one turn: net nothing to undo.
            accum.createdTaskIds.remove(task.id)
            accum.expectedCreatedTasks.remove(task.id)
            discardUndo(
                UndoAction(restoreAttachments = snapshot.attachments)
            )
        } else {
            val earliest = accum.editedTasks.remove(task.id)
            accum.expectedEditedTasks.remove(task.id)
            accum.recordRestore(
                if (earliest != null) snapshot.copy(task = earliest) else snapshot
            )
        }
        // Deleted by this turn: snapshot row, nothing to open.
        // An earlier row for the same task in this turn (a QUERY
        // or CREATE before the CANCEL) loses its id too — its
        // chevron would promise a task this turn deleted
        // (CodeRabbit PR #275).
        for (index in accum.turnItems.indices) {
            val item = accum.turnItems[index]
            if (item.kind == TurnItemKind.TASK && item.id == task.id) {
                accum.turnItems[index] = item.copy(id = null)
            }
        }
        accum.turnItems += taskItem(task, task.dueDateEpochMillis, openable = false)
    }

    private suspend fun completeTaskAction(
        uid: String,
        action: ProxyAction,
        accum: Accum,
        lang: ChatReplyLanguage
    ) {
        val task = targetTask(uid, action, accum, lang) ?: return
        if (task.isCompleted) {
            accum.turnItems += taskItem(task, task.dueDateEpochMillis)
            return
        }
        accum.recordEditedTask(task)
        // status is the truth (updateTask derives isCompleted). The
        // repository reports the exact next occurrence it spawned —
        // Undo compensates that row only, never an id-diff guess
        // that could claim an independently created task.
        val spawned = taskRepository.updateTask(
            task.copy(status = TaskStatus.DONE, isCompleted = true)
        )
        markExpectedEditedTask(accum, task.id)
        if (spawned != null) {
            if (spawned.id !in accum.nextOccurrenceIds) {
                accum.nextOccurrenceIds += spawned.id
            }
            accum.expectedCreatedTasks[spawned.id] = spawned
        }
        accum.turnItems += taskItem(task, task.dueDateEpochMillis)
    }

    private suspend fun applyTemplateAction(
        uid: String,
        action: ProxyAction,
        accum: Accum,
        lang: ChatReplyLanguage
    ) {
        val templates = runCatching {
            taskRepository.observeTemplates(uid).first()
        }.getOrDefault(emptyList())
        val template = templates.firstOrNull {
            it.name.equals(action.title, ignoreCase = true)
        }
        if (template == null) {
            accum.notes += text(lang, R.string.chat_engine_template_not_found)
            accum.pills += PillOption(
                ChatPill(
                    "show-templates",
                    text(lang, R.string.chat_engine_show_templates_pill)
                ),
                PillContext.ShowTemplates
            )
            return
        }
        val date = parseDate(action.date) ?: today()
        val due = date.atTime(9, 0).atZone(zoneId())
            .toInstant().toEpochMilli()
        // Journal every inserted row (parents + subtasks) the moment
        // it lands: a placement failure below rolls back all of it.
        val created = taskRepository.createTasksFromTemplate(
            uid, template, due,
            onCreated = { accum.journalCreatedTask(it.id) }
        )
        // Spread planned starts into free slots (§2.6) — the template
        // path stamps one shared due time; chat must not stack them.
        val dayStart = dayStartMillis(date)
        for (task in created) {
            accum.journalCreatedTask(task.id)
            val duration = task.estimatedMinutes ?: DEFAULT_TASK_MINUTES
            val busy = busyIntervals(uid, dayStart, excludeTaskId = task.id)
                .map { it.first to it.second }
            val nineAm = date.atTime(9, 0).atZone(zoneId())
                .toInstant().toEpochMilli()
            val candidate = if (date == today()) {
                maxOf(nowProvider(), nineAm)
            } else {
                nineAm
            }
            val slot = nextFreeSlot(candidate, duration, busy, nextDayStartMillis(dayStart))
            if (slot != null) {
                taskRepository.updateTask(
                    task.copy(
                        plannedStartEpochMillis = slot,
                        plannedDate = date.toString()
                    )
                )
                accum.turnItems += taskItem(task, slot)
            } else {
                accum.turnItems += taskItem(task, due)
            }
        }
        // Expected state for every journaled row (parents + subtasks).
        accum.createdTaskIds.toList().forEach { markExpectedCreatedTask(accum, it) }
    }

    private suspend fun groupAssignAction(
        uid: String,
        action: ProxyAction,
        accum: Accum,
        lang: ChatReplyLanguage
    ) {
        val repo = groupRepository
        val groupName = action.groupName
        val groups = repo?.let {
            runCatching { it.observeGroups().first() }.getOrDefault(emptyList())
        } ?: emptyList()
        val group = groups.firstOrNull {
            groupName != null && it.name.equals(groupName, ignoreCase = true)
        }
        if (repo == null || group == null) {
            accum.notes += text(lang, R.string.chat_engine_group_not_found)
            return
        }
        // Admin re-verified in the app, never on the model's word
        // (spec §6.2 / PR #262 banked condition).
        if (!repo.isCreator(group.groupId, uid)) {
            accum.notes += text(
                lang, R.string.chat_engine_group_not_admin, group.name
            )
            return
        }
        val date = parseDate(action.date) ?: today()
        val time = parseTime(action.time) ?: LocalTime.of(9, 0)
        val due = date.atTime(time).atZone(zoneId())
            .toInstant().toEpochMilli()
        when (
            val result = repo.createGroupTask(
                groupId = group.groupId,
                creatorUid = uid,
                title = action.title,
                description = null,
                dueDateEpochMillis = due,
                priority = parsePriority(action.priority),
                category = parseCategory(action.category),
                reminderSet = false
            )
        ) {
            is GroupResult.Ok -> {
                accum.groupItems += GroupItemRef(group.groupId, result.value.id, true)
                // Group task: no personal detail path, so the
                // row carries no id and takes no tap.
                accum.turnItems += TurnItem(
                    TurnItemKind.TASK, null, action.title, due
                )
            }
            is GroupResult.Err ->
                accum.notes += text(lang, R.string.chat_engine_group_failed)
        }
    }

    // ------------------------------------------------------------------
    // Pill taps that execute locally (no cap, no proxy)
    // ------------------------------------------------------------------

    /**
     * Executes a local pill context. Returns null for contexts the
     * ViewModel/screen owns (clarify answer = new send, sign-in,
     * rewarded, open-task, time picker).
     */
    /** Undo for a single local task edit, conditioned on the state left. */
    private suspend fun editedTaskUndo(before: TaskEntity): UndoAction {
        val after = runCatching { taskRepository.getTaskById(before.id) }
            .getOrNull()
        return UndoAction(
            editedTaskSnapshots = listOf(before),
            expectedEditedTasks = listOfNotNull(after)
        )
    }

    suspend fun executePill(
        uid: String,
        context: PillContext,
        appLanguage: String,
        messageForLanguage: String,
        mode: ChatEngineMode = ChatEngineMode.CHAT
    ): ChatEngineOutcome? {
        val lang = detectLanguage(messageForLanguage, appLanguage)
        // Batch 4 §6.1 second layer: the destructive/conversational
        // pill contexts never execute from Quick Add, even if a
        // stale pill somehow reaches here.
        if (mode == ChatEngineMode.QUICK_ADD && (
                context is PillContext.BulkDeleteConfirm ||
                    context is PillContext.RecurringScope ||
                    context is PillContext.ShowTemplates ||
                    context is PillContext.OpenTask
                )
        ) {
            return sayInChatOutcome(lang)
        }
        return when (context) {
            is PillContext.KeepAsTask -> {
                val action = ProxyAction(
                    type = "CREATE_TASK",
                    title = context.text.trim().take(200),
                    date = today().toString()
                )
                val accum = Accum()
                try {
                    val task = createTaskFromAction(uid, action, accum)
                    accum.journalCreatedTask(task.id)
                    markExpectedCreatedTask(accum, task.id)
                    ChatEngineOutcome(
                        replyText = text(lang, R.string.chat_engine_kept_as_task),
                        turnItems = listOf(
                            taskItem(
                                task,
                                task.plannedStartEpochMillis
                                    ?: task.dueDateEpochMillis
                            )
                        ),
                        undo = accum.undo()
                    )
                } catch (e: CancellationException) {
                    withContext(NonCancellable) {
                        accum.undo()?.let { undo(uid, it) }
                    }
                    throw e
                } catch (e: Exception) {
                    // Placement failed after insert: roll the row back
                    // and offer the pill again — never strand it.
                    accum.undo()?.let { undo(uid, it) }
                    ChatEngineOutcome(
                        replyText = text(
                            lang, R.string.chat_engine_action_failed, action.title
                        ),
                        pills = listOf(keepAsTaskPill(lang, context.text))
                    )
                }
            }
            is PillContext.DuplicateCreate -> {
                val accum = Accum()
                try {
                    val task = createTaskAction(uid, context.action, accum, lang)
                    flushConflictNote(accum, lang)
                    ChatEngineOutcome(
                        replyText = text(lang, R.string.chat_engine_duplicate_added),
                        turnItems = accum.turnItems +
                            accum.notes.map { noteItem(it) },
                        pills = accum.pills.take(3),
                        undo = accum.undo()
                            ?: UndoAction(createdTaskIds = listOf(task.id))
                    )
                } catch (e: CancellationException) {
                    withContext(NonCancellable) {
                        accum.undo()?.let { undo(uid, it) }
                    }
                    throw e
                } catch (e: Exception) {
                    accum.undo()?.let { undo(uid, it) }
                    ChatEngineOutcome(
                        replyText = text(
                            lang, R.string.chat_engine_action_failed,
                            context.action.title
                        ),
                        pills = listOf(
                            PillOption(
                                ChatPill(
                                    "duplicate",
                                    text(lang, R.string.chat_engine_duplicate_pill),
                                    "DUPLICATE"
                                ),
                                context
                            )
                        )
                    )
                }
            }
            is PillContext.BulkDeleteConfirm -> {
                // Reversible deletes, journaled one by one: a failure
                // partway returns an honest partial outcome whose
                // Undo restores exactly what was deleted (attachments
                // included) instead of stranding the deleted half.
                val deleted = mutableListOf<DeletedTaskSnapshot>()
                try {
                    for (id in context.taskIds.distinct()) {
                        val task = runCatching {
                            taskRepository.getTaskById(id)
                        }.getOrNull()
                            ?.takeIf { it.userId == uid && it.groupId == null }
                            ?: continue
                        taskRepository.deleteTaskReversibly(uid, task.id)
                            ?.let { deleted += it }
                    }
                    ChatEngineOutcome(
                        replyText = text(
                            lang, R.string.chat_engine_bulk_done, deleted.size
                        ),
                        turnItems = deleted.map {
                            taskItem(
                                it.task, it.task.dueDateEpochMillis,
                                openable = false
                            )
                        },
                        undo = UndoAction(
                            restoreTasks = deleted.map { it.task },
                            restoreAttachments = deleted.flatMap { it.attachments }
                        ).takeIf { deleted.isNotEmpty() }
                    )
                } catch (e: CancellationException) {
                    withContext(NonCancellable) {
                        taskRepository.restoreDeletedTasks(deleted)
                    }
                    throw e
                } catch (e: Exception) {
                    ChatEngineOutcome(
                        replyText = text(lang, R.string.chat_engine_bulk_partial),
                        turnItems = deleted.map {
                            taskItem(
                                it.task, it.task.dueDateEpochMillis,
                                openable = false
                            )
                        },
                        undo = UndoAction(
                            restoreTasks = deleted.map { it.task },
                            restoreAttachments = deleted.flatMap { it.attachments }
                        ).takeIf { deleted.isNotEmpty() }
                    )
                }
            }
            is PillContext.RecurringScope -> recurringScopeOutcome(uid, context, lang)
            is PillContext.ConflictMoveCreated ->
                moveTaskToFreeSlot(uid, context.taskId, context.durationMinutes, lang)
            is PillContext.ConflictMoveExisting -> if (context.isEvent) {
                moveEventToFreeSlot(uid, context.existingId, context.durationMinutes, lang)
            } else {
                moveTaskToFreeSlot(uid, context.existingId, context.durationMinutes, lang)
            }
            is PillContext.RescheduleEvening -> {
                val task = runCatching {
                    taskRepository.getTaskById(context.taskId)
                }.getOrNull()?.takeIf { it.userId == uid }
                    ?: return ChatEngineOutcome(
                        replyText = text(lang, R.string.chat_engine_move_failed)
                    )
                val evening = today().atTime(19, 0)
                    .atZone(zoneId()).toInstant().toEpochMilli()
                taskRepository.updateTask(
                    task.copy(
                        dueDateEpochMillis = evening,
                        plannedStartEpochMillis = evening,
                        plannedDate = today().toString()
                    )
                )
                ChatEngineOutcome(
                    replyText = text(
                        lang, R.string.chat_engine_moved, timeLabel(evening)
                    ),
                    turnItems = listOf(taskItem(task, evening)),
                    undo = editedTaskUndo(task)
                )
            }
            PillContext.ShowTemplates -> templatesOutcome(uid, lang)
            else -> null
        }
    }

    /** TIME pill result: the picker chose [hour]:[minute] for the task. */
    suspend fun applyPickedTime(
        uid: String,
        taskId: String,
        hour: Int,
        minute: Int,
        appLanguage: String,
        messageForLanguage: String
    ): ChatEngineOutcome {
        val lang = detectLanguage(messageForLanguage, appLanguage)
        val task = runCatching { taskRepository.getTaskById(taskId) }.getOrNull()
            ?.takeIf { it.userId == uid }
            ?: return ChatEngineOutcome(
                replyText = text(lang, R.string.chat_engine_move_failed)
            )
        val base = Instant.ofEpochMilli(
            if (task.dueDateEpochMillis == TaskRepository.NO_DUE_DATE) {
                nowProvider()
            } else {
                task.dueDateEpochMillis
            }
        ).atZone(zoneId()).toLocalDate()
        val due = base.atTime(hour, minute).atZone(zoneId())
            .toInstant().toEpochMilli()
        taskRepository.updateTask(
            task.copy(
                dueDateEpochMillis = due,
                plannedStartEpochMillis = due,
                plannedDate = base.toString()
            )
        )
        return ChatEngineOutcome(
            replyText = text(lang, R.string.chat_engine_time_set, timeLabel(due)),
            turnItems = listOf(taskItem(task, due)),
            undo = editedTaskUndo(task)
        )
    }

    private suspend fun recurringScopeOutcome(
        uid: String,
        context: PillContext.RecurringScope,
        lang: ChatReplyLanguage
    ): ChatEngineOutcome {
        val task = runCatching {
            taskRepository.getTaskById(context.targetTaskId)
        }.getOrNull()?.takeIf { it.userId == uid && it.groupId == null }
            ?: return ChatEngineOutcome(
                replyText = text(lang, R.string.chat_engine_move_failed)
            )
        return if (context.cancelAll) {
            val snapshot = taskRepository.deleteTaskReversibly(uid, task.id)
                ?: return ChatEngineOutcome(
                    replyText = text(lang, R.string.chat_engine_move_failed)
                )
            ChatEngineOutcome(
                replyText = text(lang, R.string.chat_engine_recurring_all_done),
                turnItems = listOf(
                    taskItem(task, task.dueDateEpochMillis, openable = false)
                ),
                undo = UndoAction(
                    restoreTasks = listOf(snapshot.task),
                    restoreAttachments = snapshot.attachments
                )
            )
        } else {
            // Only this occurrence: completing it spawns the next one
            // (the series survives). Undo restores this row and
            // removes the exact spawned occurrence the repository
            // reports — never an id-diff guess.
            val spawned = taskRepository.updateTask(
                task.copy(status = TaskStatus.DONE, isCompleted = true)
            )
            val after = runCatching { taskRepository.getTaskById(task.id) }
                .getOrNull()
            ChatEngineOutcome(
                replyText = text(lang, R.string.chat_engine_recurring_today_done),
                turnItems = listOf(taskItem(task, task.dueDateEpochMillis)),
                undo = UndoAction(
                    editedTaskSnapshots = listOf(task),
                    nextOccurrenceIds = listOfNotNull(spawned?.id),
                    expectedEditedTasks = listOfNotNull(after),
                    expectedCreatedTasks = listOfNotNull(spawned)
                )
            )
        }
    }

    private suspend fun moveTaskToFreeSlot(
        uid: String,
        taskId: String,
        durationMinutes: Int,
        lang: ChatReplyLanguage
    ): ChatEngineOutcome {
        val task = runCatching { taskRepository.getTaskById(taskId) }.getOrNull()
            ?.takeIf { it.userId == uid }
            ?: return ChatEngineOutcome(
                replyText = text(lang, R.string.chat_engine_move_failed)
            )
        val dayStart = dayStartMillis(dateOf(task.dueDateEpochMillis))
        val busy = busyIntervals(uid, dayStart, excludeTaskId = task.id)
            .map { it.first to it.second }
        // Next free slot at/after where the task already sits.
        val candidate = maxOf(nowProvider(), task.dueDateEpochMillis)
        // The moved task's own duration decides the slot.
        val duration = task.estimatedMinutes ?: durationMinutes
        val slot = nextFreeSlot(candidate, duration, busy, nextDayStartMillis(dayStart))
            ?: return ChatEngineOutcome(
                replyText = text(lang, R.string.chat_engine_move_failed)
            )
        taskRepository.updateTask(
            task.copy(
                dueDateEpochMillis = slot,
                plannedStartEpochMillis = slot,
                plannedDate = Instant.ofEpochMilli(slot)
                    .atZone(zoneId()).toLocalDate().toString()
            )
        )
        return ChatEngineOutcome(
            replyText = text(lang, R.string.chat_engine_moved, timeLabel(slot)),
            turnItems = listOf(taskItem(task, slot)),
            undo = editedTaskUndo(task)
        )
    }

    private suspend fun moveEventToFreeSlot(
        uid: String,
        eventId: String,
        durationMinutes: Int,
        lang: ChatReplyLanguage
    ): ChatEngineOutcome {
        val event = runCatching {
            calendarRepository.observeAllEvents(uid).first()
        }.getOrDefault(emptyList()).firstOrNull { it.id == eventId }
            ?: return ChatEngineOutcome(
                replyText = text(lang, R.string.chat_engine_move_failed)
            )
        val duration = ((event.endEpochMillis - event.startEpochMillis) / 60_000L)
            .toInt().coerceAtLeast(1)
        val dayStart = dayStartMillis(dateOf(event.startEpochMillis))
        val busy = busyIntervals(uid, dayStart, excludeEventId = event.id)
            .map { it.first to it.second }
        val slot = nextFreeSlot(
            maxOf(nowProvider(), event.startEpochMillis), duration, busy, nextDayStartMillis(dayStart)
        ) ?: return ChatEngineOutcome(
            replyText = text(lang, R.string.chat_engine_move_failed)
        )
        val moved = calendarRepository.updateEvent(
            userId = uid,
            eventId = event.id,
            title = event.title,
            startEpochMillis = slot,
            endEpochMillis = slot + duration * 60_000L,
            locationOrLink = event.locationOrLink,
            eventType = event.eventType
        )
        // updateEvent writes locally first: false means the move
        // stands on this device and the Google update is queued as
        // pending. Report that honestly and KEEP the Undo snapshot —
        // discarding it would strand a moved event with no way back.
        val movedEvent = event.copy(
            startEpochMillis = slot,
            endEpochMillis = slot + duration * 60_000L
        )
        return ChatEngineOutcome(
            replyText = if (moved) {
                text(lang, R.string.chat_engine_moved, timeLabel(slot))
            } else {
                text(lang, R.string.chat_engine_move_pending_sync, timeLabel(slot))
            },
            turnItems = listOf(eventItem(event, slot)),
            undo = UndoAction(
                editedEventSnapshots = listOf(event),
                expectedEditedEvents = listOf(movedEvent)
            )
        )
    }

    // ------------------------------------------------------------------
    // Undo (§2.1)
    // ------------------------------------------------------------------

    /** Reverses one turn. True only when every piece went back. */
    suspend fun undo(uid: String, undo: UndoAction): Boolean =
        undoDetailed(uid, undo).success

    /**
     * Reverses one turn piece by piece and reports what remains.
     * A piece is NOT reversed when the row no longer matches the
     * state this turn left behind (the user edited/completed it
     * elsewhere, or added an attachment/subtask to a created task):
     * an old Undo must never silently overwrite a later decision.
     * Unreversed pieces ride [UndoResult.remaining] so the caller
     * keeps offering Undo for exactly those.
     */
    suspend fun undoDetailed(uid: String, undo: UndoAction): UndoResult {
        val remainingCreatedTasks = mutableListOf<String>()
        val remainingCreatedEvents = mutableListOf<String>()
        val remainingNextOccurrences = mutableListOf<String>()
        val remainingRestoreTasks = mutableListOf<TaskEntity>()
        val remainingRestoreAttachments =
            mutableListOf<com.nextgentool.nudgy.data.local.entity.TaskAttachmentEntity>()
        val remainingRestoreEvents = mutableListOf<CalendarEventEntity>()
        val remainingEditedTasks = mutableListOf<TaskEntity>()
        val remainingEditedEvents = mutableListOf<CalendarEventEntity>()
        val remainingGroupItems = mutableListOf<GroupItemRef>()

        val expectedCreatedTasks = undo.expectedCreatedTasks.associateBy { it.id }
        val expectedEditedTasks = undo.expectedEditedTasks.associateBy { it.id }
        val expectedCreatedEvents = undo.expectedCreatedEvents.associateBy { it.id }
        val expectedEditedEvents = undo.expectedEditedEvents.associateBy { it.id }

        // Created tasks + spawned occurrences: delete only rows this
        // turn left untouched since.
        val deleteTaskIds = (undo.createdTaskIds + undo.nextOccurrenceIds).toSet()
        val allCurrentTasks = if (deleteTaskIds.isEmpty()) {
            emptyList()
        } else {
            runCatching { taskRepository.getAllTasksOnce(uid) }
                .getOrDefault(emptyList())
        }
        // Subtasks this same Undo deletes do not block their parent;
        // a subtask added later by the user does.
        val subtaskParentIds = allCurrentTasks
            .filter { it.id !in deleteTaskIds }
            .mapNotNull { it.parentTaskId }
            .toSet()
        val currentById = allCurrentTasks.associateBy { it.id }
        suspend fun deleteCreatedTask(id: String): Boolean {
            val current = runCatching { taskRepository.getTaskById(id) }
                .getOrNull() ?: return true // already gone: piece done
            if (current.userId != uid) return false
            val expected = expectedCreatedTasks[id]
            if (expected != null && !taskMatches(current, expected)) return false
            val attachments = runCatching {
                taskRepository.getAttachmentsOnce(id)
            }.getOrDefault(emptyList())
            if (attachments.isNotEmpty()) return false
            if (id in subtaskParentIds) return false
            val deleted = runCatching { taskRepository.deleteTask(uid, id) }
                .isSuccess
            return deleted && runCatching { taskRepository.getTaskById(id) }
                .getOrNull() == null
        }
        // Children before parents, so a template's subtasks go
        // before the parent they would otherwise block.
        val createdOrder = undo.createdTaskIds.distinct()
            .sortedBy { if (currentById[it]?.parentTaskId != null) 0 else 1 }
        for (id in createdOrder) {
            if (!deleteCreatedTask(id)) remainingCreatedTasks += id
        }
        for (id in undo.nextOccurrenceIds.distinct()) {
            if (id in undo.createdTaskIds) continue
            if (!deleteCreatedTask(id)) remainingNextOccurrences += id
        }

        // Created events: provider delete failure is a remaining
        // piece, never reported as full success.
        val currentEvents = runCatching {
            calendarRepository.observeAllEvents(uid).first()
        }.getOrDefault(emptyList()).associateBy { it.id }
        for (id in undo.createdEventIds.distinct()) {
            val current = currentEvents[id]
            if (current == null) continue
            if (current.userId != uid) {
                remainingCreatedEvents += id
                continue
            }
            val expected = expectedCreatedEvents[id]
            if (expected != null && !eventMatches(current, expected)) {
                remainingCreatedEvents += id
                continue
            }
            val ok = runCatching { calendarRepository.deleteEvent(id, uid) }
                .getOrDefault(false)
            if (!ok) remainingCreatedEvents += id
        }

        // Cancelled tasks: restore task + attachments together. A
        // row recreated under the same id with different content is
        // a later decision — do not overwrite it or attach files to it.
        val restoreById = LinkedHashMap<String, TaskEntity>()
        undo.restoreTasks.forEach { restoreById.putIfAbsent(it.id, it) }
        val attachmentsByTask = undo.restoreAttachments.groupBy { it.taskId }
        val restorable = mutableListOf<DeletedTaskSnapshot>()
        for ((id, snapshotTask) in restoreById) {
            if (snapshotTask.userId != uid) {
                remainingRestoreTasks += snapshotTask
                remainingRestoreAttachments += attachmentsByTask[id].orEmpty()
                continue
            }
            val existing = runCatching { taskRepository.getTaskById(id) }
                .getOrNull()
            if (existing != null && !taskMatches(existing, snapshotTask)) {
                remainingRestoreTasks += snapshotTask
                remainingRestoreAttachments += attachmentsByTask[id].orEmpty()
            } else {
                restorable += DeletedTaskSnapshot(
                    snapshotTask, attachmentsByTask[id].orEmpty()
                )
            }
        }
        if (restorable.isNotEmpty()) {
            runCatching { taskRepository.restoreDeletedTasks(restorable) }
            for (snapshot in restorable) {
                val restoredTask = runCatching {
                    taskRepository.getTaskById(snapshot.task.id)
                }.getOrNull()
                val restoredAttachmentIds = runCatching {
                    taskRepository.getAttachmentsOnce(snapshot.task.id)
                }.getOrDefault(emptyList()).map { it.id }.toSet()
                val missingAttachments = snapshot.attachments
                    .filter { it.id !in restoredAttachmentIds }
                if (restoredTask == null) {
                    remainingRestoreTasks += snapshot.task
                    remainingRestoreAttachments += snapshot.attachments
                } else if (missingAttachments.isNotEmpty()) {
                    remainingRestoreTasks += snapshot.task
                    remainingRestoreAttachments += missingAttachments
                }
            }
        }
        // Attachments whose task is not in the restore list cannot
        // be re-linked (FK): remaining, files kept for discard.
        undo.restoreAttachments
            .filter { it.taskId !in restoreById }
            .forEach { remainingRestoreAttachments += it }

        // Cancelled events (local restore; cloud tombstone gap is
        // documented on CalendarRepository.restoreEvents).
        val restoreEventsById = LinkedHashMap<String, CalendarEventEntity>()
        undo.restoreEvents.forEach { restoreEventsById.putIfAbsent(it.id, it) }
        if (restoreEventsById.isNotEmpty()) {
            runCatching {
                calendarRepository.restoreEvents(restoreEventsById.values.toList())
            }
            val after = runCatching {
                calendarRepository.observeAllEvents(uid).first()
            }.getOrDefault(emptyList()).map { it.id }.toSet()
            restoreEventsById.values
                .filter { it.id !in after }
                .forEach { remainingRestoreEvents += it }
        }

        // Edited tasks: earliest snapshot per row; skip pieces the
        // created/restore handling already settled.
        val editedById = LinkedHashMap<String, TaskEntity>()
        undo.editedTaskSnapshots.forEach { editedById.putIfAbsent(it.id, it) }
        for ((id, snapshot) in editedById) {
            if (id in undo.createdTaskIds || id in restoreById) continue
            val current = runCatching { taskRepository.getTaskById(id) }
                .getOrNull() ?: continue // deleted since: user's call, moot
            if (current.userId != uid) {
                remainingEditedTasks += snapshot
                continue
            }
            if (taskMatches(current, snapshot)) continue
            val expected = expectedEditedTasks[id]
            if (expected != null && !taskMatches(current, expected)) {
                remainingEditedTasks += snapshot
                continue
            }
            val spawned = runCatching { taskRepository.updateTask(snapshot) }
                .getOrNull()
            // A spawn created by the Undo write itself is an artifact,
            // not user work: remove it so the net state is the snapshot.
            if (spawned != null) {
                runCatching { taskRepository.deleteTask(uid, spawned.id) }
            }
            val after = runCatching { taskRepository.getTaskById(id) }
                .getOrNull()
            if (after == null || !taskMatches(after, snapshot)) {
                remainingEditedTasks += snapshot
            }
        }

        // Edited events: provider failure keeps the piece remaining.
        val editedEventsById = LinkedHashMap<String, CalendarEventEntity>()
        undo.editedEventSnapshots.forEach {
            editedEventsById.putIfAbsent(it.id, it)
        }
        val eventsNow = runCatching {
            calendarRepository.observeAllEvents(uid).first()
        }.getOrDefault(emptyList()).associateBy { it.id }
        for ((id, snapshot) in editedEventsById) {
            if (id in undo.createdEventIds) continue
            val current = eventsNow[id] ?: continue
            if (current.userId != uid) {
                remainingEditedEvents += snapshot
                continue
            }
            if (eventMatches(current, snapshot)) continue
            val expected = expectedEditedEvents[id]
            if (expected != null && !eventMatches(current, expected)) {
                remainingEditedEvents += snapshot
                continue
            }
            val ok = runCatching {
                calendarRepository.updateEvent(
                    userId = uid,
                    eventId = snapshot.id,
                    title = snapshot.title,
                    startEpochMillis = snapshot.startEpochMillis,
                    endEpochMillis = snapshot.endEpochMillis,
                    locationOrLink = snapshot.locationOrLink,
                    eventType = snapshot.eventType
                )
            }.getOrDefault(false)
            if (!ok) remainingEditedEvents += snapshot
        }

        for (item in undo.groupItems.distinct()) {
            val repo = groupRepository
            val ok = repo != null && runCatching {
                repo.deleteGroupItem(item.groupId, uid, item.itemId, item.isTask)
            }.getOrNull() is GroupResult.Ok
            if (!ok) remainingGroupItems += item
        }

        val remaining = UndoAction(
            createdTaskIds = remainingCreatedTasks,
            createdEventIds = remainingCreatedEvents,
            nextOccurrenceIds = remainingNextOccurrences,
            restoreTasks = remainingRestoreTasks,
            restoreAttachments = remainingRestoreAttachments.distinctBy { it.id },
            restoreEvents = remainingRestoreEvents,
            editedTaskSnapshots = remainingEditedTasks,
            editedEventSnapshots = remainingEditedEvents,
            groupItems = remainingGroupItems,
            expectedCreatedTasks = undo.expectedCreatedTasks.filter {
                it.id in remainingCreatedTasks || it.id in remainingNextOccurrences
            },
            expectedEditedTasks = undo.expectedEditedTasks.filter {
                it.id in remainingEditedTasks.map { task -> task.id }
            },
            expectedCreatedEvents = undo.expectedCreatedEvents.filter {
                it.id in remainingCreatedEvents
            },
            expectedEditedEvents = undo.expectedEditedEvents.filter {
                it.id in remainingEditedEvents.map { event -> event.id }
            }
        )
        return UndoResult(
            success = remaining.isEmpty &&
                remaining.restoreAttachments.isEmpty(),
            remaining = remaining.takeIf {
                !it.isEmpty || it.restoreAttachments.isNotEmpty()
            }
        )
    }

    /**
     * The Undo is being discarded (next message, account flip, flag
     * off): permanently delete the attachment files a reversible
     * delete was holding. Rows are already gone; without this the
     * files would orphan on disk.
     */
    suspend fun discardUndo(undo: UndoAction?) {
        if (undo == null || undo.restoreAttachments.isEmpty()) return
        runCatching { taskRepository.deleteAttachmentFiles(undo.restoreAttachments) }
    }

    /** User-visible task state equality (sync/board bookkeeping ignored). */
    private fun taskMatches(a: TaskEntity, b: TaskEntity): Boolean =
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

    private fun eventMatches(
        a: CalendarEventEntity,
        b: CalendarEventEntity
    ): Boolean =
        a.userId == b.userId && a.title == b.title &&
            a.startEpochMillis == b.startEpochMillis &&
            a.endEpochMillis == b.endEpochMillis &&
            a.locationOrLink == b.locationOrLink &&
            a.eventType == b.eventType && a.groupId == b.groupId &&
            a.isAllDay == b.isAllDay

    // ------------------------------------------------------------------
    // Busy timeline + parsing helpers
    // ------------------------------------------------------------------

    private data class Busy(
        val first: Long,
        val second: Long,
        val third: String,
        /** (id, isEvent) of the busy item, for the conflict pill. */
        val fourth: Pair<String, Boolean>?,
        /** The busy item's own duration, for moving IT to a slot. */
        val durationMinutes: Int
    )

    /**
     * The day's busy intervals: timed events + placed tasks (planned
     * start, else a stated due time). All-day events never block.
     * A task counts when its interval OVERLAPS the day, not only
     * when it starts inside it (CodeRabbit PR #267: a long task
     * from the previous evening running into the morning was
     * invisible to the spread/conflict checks).
     */
    private suspend fun busyIntervals(
        uid: String,
        dayStart: Long,
        excludeTaskId: String? = null,
        excludeEventId: String? = null
    ): List<Busy> = busyIntervalsOrNull(uid, dayStart, excludeTaskId, excludeEventId)
        ?: emptyList()

    /**
     * Same timeline, but null when either read failed. The
     * same-turn spread rewrites a stated time, so it must never
     * act on a partial timeline: a failed calendar read hiding a
     * real appointment would move the task away from a clash the
     * user was never told about (CodeRabbit PR #267). Warning-only
     * callers keep the empty-on-failure behaviour above.
     */
    private suspend fun busyIntervalsOrNull(
        uid: String,
        dayStart: Long,
        excludeTaskId: String? = null,
        excludeEventId: String? = null
    ): List<Busy>? {
        val dayEnd = dayEndMillis(dayStart)
        val events = runCatching {
            calendarRepository.observeEventsForDay(uid, dayStart).first()
        }.getOrNull() ?: return null
        val busyEvents = events
            .filter { !it.isAllDay && it.groupId == null && it.id != excludeEventId }
            .map {
                Busy(
                    it.startEpochMillis, it.endEpochMillis, it.title,
                    it.id to true,
                    ((it.endEpochMillis - it.startEpochMillis) / 60_000L)
                        .toInt().coerceAtLeast(1)
                )
            }
        val allTasks = runCatching { taskRepository.getAllTasksOnce(uid) }
            .getOrNull() ?: return null
        val busyTasks = allTasks
            .filter {
                !it.isCompleted && it.groupId == null && it.parentTaskId == null &&
                    it.id != excludeTaskId
            }
            .mapNotNull { task ->
                val duration = task.estimatedMinutes ?: DEFAULT_TASK_MINUTES
                val durationMs = duration * 60_000L
                // Planned start first, due as the fallback — either
                // counts when its interval overlaps the day.
                val start = listOfNotNull(
                    task.plannedStartEpochMillis,
                    task.dueDateEpochMillis
                        .takeIf { it != TaskRepository.NO_DUE_DATE }
                ).firstOrNull { it <= dayEnd && it + durationMs > dayStart }
                    ?: return@mapNotNull null
                Busy(
                    start, start + durationMs, task.title,
                    task.id to false, duration
                )
            }
        return (busyEvents + busyTasks).sortedBy { it.first }
    }

    // Local-date helpers: DST-safe day boundaries. A fixed 24h step
    // from midnight lands at 23:00/01:00 on transition days, so every
    // day boundary in this engine goes through LocalDate.plusDays.
    private fun zoneId(): ZoneId = ZoneId.systemDefault()

    private fun today(): LocalDate =
        Instant.ofEpochMilli(nowProvider()).atZone(zoneId()).toLocalDate()

    private fun dateOf(millis: Long): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zoneId()).toLocalDate()

    private fun dayStartMillis(date: LocalDate): Long =
        date.atStartOfDay(zoneId()).toInstant().toEpochMilli()

    private fun nextDayStartMillis(dayStart: Long): Long =
        dayStartMillis(dateOf(dayStart).plusDays(1))

    private fun dayEndMillis(dayStart: Long): Long =
        nextDayStartMillis(dayStart) - 1

    private fun actionDateTime(action: ProxyAction): Long? {
        val date = parseDate(action.date) ?: return null
        val time = parseTime(action.time) ?: LocalTime.of(9, 0)
        return date.atTime(time).atZone(zoneId())
            .toInstant().toEpochMilli()
    }

    private fun parseDate(value: String?): LocalDate? =
        value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    private fun parseTime(value: String?): LocalTime? =
        value?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

    private fun parsePriority(value: String?): Priority = when (value?.uppercase()) {
        "HIGH" -> Priority.HIGH
        "LOW" -> Priority.LOW
        else -> Priority.MEDIUM
    }

    private fun parseCategory(value: String?): TaskCategory =
        when (value?.uppercase()) {
            "PERSONAL" -> TaskCategory.PERSONAL
            "HABIT" -> TaskCategory.HABIT
            "STUDY" -> TaskCategory.STUDY
            else -> TaskCategory.WORK
        }

    private fun timeString(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(zoneId())
            .toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))

    private fun timeLabel(millis: Long): String =
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(millis))

    /**
     * Chat UX PR-2 — snapshot row for a task. A [startMillis] of
     * [TaskRepository.NO_DUE_DATE] (0) means no date: the row shows
     * no time rather than a 1970 clock. [openable] false drops the
     * id (this turn deleted the task — nothing left to open).
     */
    private fun taskItem(
        task: TaskEntity,
        startMillis: Long?,
        openable: Boolean = true
    ): TurnItem = TurnItem(
        kind = TurnItemKind.TASK,
        id = if (openable) task.id else null,
        title = task.title,
        startMillis = startMillis?.takeIf {
            it != TaskRepository.NO_DUE_DATE
        }
    )

    /** Snapshot row for a schedule/focus event (no open path yet). */
    private fun eventItem(
        event: CalendarEventEntity,
        startMillis: Long?
    ): TurnItem = TurnItem(
        kind = TurnItemKind.EVENT,
        id = event.id,
        title = event.title,
        startMillis = startMillis
    )

    /** A muted note line on the card, never a tappable row. */
    private fun noteItem(text: String): TurnItem = TurnItem(
        kind = TurnItemKind.NOTE,
        id = null,
        title = text,
        startMillis = null
    )

    // ------------------------------------------------------------------
    // Language mirror (§3.3/B8) + Banglish constants
    // ------------------------------------------------------------------

    fun detectLanguage(message: String, appLanguage: String): ChatReplyLanguage =
        when {
            message.any { it in 'ঀ'..'৿' } -> ChatReplyLanguage.BN
            // Roman script: app preference decides (B8) — a Bengali-app
            // user typing Roman is writing Banglish.
            appLanguage == "bn" -> ChatReplyLanguage.BANGLISH
            else -> ChatReplyLanguage.EN
        }

    fun text(lang: ChatReplyLanguage, resId: Int, vararg args: Any): String =
        if (lang == ChatReplyLanguage.BANGLISH) {
            banglish(resId, args)
        } else {
            AppLocale.wrap(
                context,
                if (lang == ChatReplyLanguage.BN) "bn" else "en"
            ).getString(resId, *args)
        }

    /** Banglish is not a resource locale — constants in code (§3.3). */
    private fun banglish(resId: Int, args: Array<out Any>): String {
        val template = when (resId) {
            R.string.chat_engine_privacy_notice ->
                "Ekta kotha: tomar message bujhte chat service-e jay message-er lekha, aj-kalker kaj ar schedule-er naam o shomoy, recent chat history, tomar group-er naam o role, ar template-er naam."
            R.string.chat_engine_guest ->
                "Amar sathe chat korte sign in koro — guest hishebeo “আজকের কাজ দেখাও”-er moto nirdishto command cholbe."
            R.string.chat_engine_sign_in_pill -> "Sign in koro"
            R.string.chat_engine_offline -> "Internet nei — eta task hishebe rakhbo?"
            R.string.chat_engine_keep_as_task_pill -> "Task hishebe rakho"
            R.string.chat_engine_kept_as_task -> "Ajker task hishebe rekhechi."
            R.string.chat_engine_not_understood -> "Bujhte parlam na — task hishebe rakhbo?"
            R.string.chat_engine_sign_in_again -> "Sign-in abar lagbe."
            R.string.chat_engine_answer_lost -> "Uttorta pouchayni — abar pathao."
            R.string.chat_engine_cap_done ->
                "Ajker free chat shesh. “আজকের কাজ দেখাও” ar “দিন সাজাও”-er moto nirdishto command ekhono cholbe."
            R.string.chat_engine_rate_limited ->
                "Eksathe onek message — ektu opekkha kore abar chesta koro."
            R.string.chat_engine_model_failed ->
                "Ekhon bujhte parchi na — task hishebe rakhbo?"
            R.string.chat_engine_unavailable ->
                "Chat ekhon paoa jacche na — task hishebe rakhbo? Nirdishto command cholbe."
            R.string.chat_engine_network -> "Internet-e somossa — abar chesta koro."
            R.string.chat_engine_claim_limit -> "Aj ar bonus uttor nei."
            R.string.chat_engine_claim_too_soon ->
                "Arekta bonus uttorer age ek minute opekkha koro."
            R.string.chat_engine_claim_failed ->
                "Bonus uttorta jog kora jayni — ektu pore abar dekho."
            R.string.chat_engine_claim_done -> "Arekta uttor jog hoyeche."
            R.string.chat_engine_undo -> "Undo"
            R.string.chat_engine_undone -> "Ferot neoa hoyeche."
            R.string.chat_engine_undo_failed ->
                "Shobta ferot neoa jayni — kajgulo ekbar dekhe nao."
            R.string.chat_engine_remaining -> "Aj chat-er ar %1\$dta uttor baki"
            R.string.chat_engine_today_title -> "Ajker kaj"
            R.string.chat_engine_tomorrow_title -> "Kalker kaj"
            R.string.chat_engine_no_tasks -> "Ekhane kichu nei — kono kaj ba schedule nei."
            R.string.chat_engine_templates_title -> "Template"
            R.string.chat_engine_no_templates -> "Ekhono kono template nei."
            R.string.chat_engine_focus_started -> "%1\$d minuter focus block boshiyechi."
            R.string.chat_engine_bulk_confirm_pill -> "%1\$dta kaj muchho"
            R.string.chat_engine_bulk_done -> "%1\$dta kaj muchechi."
            R.string.chat_engine_recurring_today_pill -> "Shudhu ajkerta"
            R.string.chat_engine_recurring_all_pill -> "Shobgulo"
            R.string.chat_engine_recurring_today_done ->
                "Ajkerta batil korechi; repeat thaklo."
            R.string.chat_engine_recurring_all_done ->
                "Repeat hoa kajta batil korechi."
            R.string.chat_engine_duplicate_pill -> "Tobu jog koro"
            R.string.chat_engine_conflict_move_pill -> "Porer faka slot-e shorao"
            R.string.chat_engine_conflict_move_other_pill -> "Ager ta shorao"
            R.string.chat_engine_conflict_note ->
                "Kheyal koro: “%1\$s” %2\$s-e boshiyechi, kintu oi shomoye “%3\$s”o (%4\$s) ache."
            R.string.chat_engine_conflict_spread_note ->
                "Kheyal koro: %1\$s-e “%2\$s”o ache, tai bakigulo porer faka shomoye boshiyechi."
            R.string.chat_engine_moved -> "%1\$s-e shoriyechi."
            R.string.chat_engine_move_failed -> "Aj ar faka slot nei."
            R.string.chat_engine_time_set -> "Shomoy %1\$s boshiyechi."
            R.string.chat_engine_subtask_note ->
                "“%1\$s” — khule dhape dhape subtask jog koro."
            R.string.chat_engine_open_task_pill -> "Kajta kholo"
            R.string.chat_engine_group_not_admin ->
                "“%1\$s”-e shudhu group admin kaj jog korte pare."
            R.string.chat_engine_group_not_found -> "Oi groupta paini."
            R.string.chat_engine_group_failed ->
                "Group-e jog kora jayni — abar chesta koro."
            R.string.chat_engine_template_not_found -> "Oi templateta paini."
            R.string.chat_engine_show_templates_pill -> "Template dekhao"
            R.string.chat_engine_partial_note -> "Kichuta kora jayni: %1\$s"
            R.string.chat_engine_target_missing -> "“%1\$s” paini, tai baad diyechi."
            R.string.chat_engine_action_failed -> "“%1\$s” kora jayni."
            R.string.chat_engine_schedule_target_unsupported ->
                "“%1\$s” ekta schedule — chat theke schedule bodlate pari na ekhono, tai baad diyechi."
            R.string.chat_engine_move_pending_sync ->
                "Ei device-e %1\$s-e shoriyechi — Google Calendar sync ekhono baki."
            R.string.chat_engine_claim_unknown ->
                "Bonus uttorta ekhono nishchit korte parini — ektu pore baki shongkhata dekhe nao."
            R.string.chat_engine_duplicate_added -> "Tobu arekta jog korechi."
            R.string.chat_engine_bulk_partial ->
                "Kichu kaj mocha jayni — kajgulo ekbar dekhe nao. Jegulo mucheche, Undo diye ferot ana jabe."
            R.string.chat_engine_braindump_capped ->
                "Prothom 10ta kaj niyechi — baki gulo arekbare bolo."
            R.string.chat_engine_say_in_chat ->
                "Eta Quick Add theke kora jabe na — Chat-e bolo."
            R.string.chat_engine_open_chat_pill -> "Chat kholo"
            R.string.quick_add_guest ->
                "Shomoy-tarikh bujhe jog korte sign in koro — noyto lekha ta task hishebe rekhe dao."
            R.string.quick_add_cap_done ->
                "Ajker free uttor shesh — lekha ta task hishebe rekhe dao, noyto kal abar chesta koro."
            R.string.quick_add_added -> "Jog korechi."
            R.string.chat_rewarded_watch -> "+1 uttorer jonno biggapon dekho"
            else -> AppLocale.wrap(context, "en").getString(resId, *args)
        }
        return if (args.isEmpty()) template else String.format(template, *args)
    }

    // ------------------------------------------------------------------
    // Local prefs: privacy notice (B11), suggestion ignore (B4),
    // first-turn-of-day for the §4.3 hook
    // ------------------------------------------------------------------

    private val prefs
        get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun consumePrivacyNotice(lang: ChatReplyLanguage): String? {
        if (prefs.getBoolean(KEY_PRIVACY_NOTICE_SHOWN, false)) return null
        prefs.edit().putBoolean(KEY_PRIVACY_NOTICE_SHOWN, true).apply()
        return text(lang, R.string.chat_engine_privacy_notice)
    }

    private fun signalTurnCompleted() {
        val todayKey = today().toString()
        val firstToday = prefs.getString(KEY_LAST_PROXY_TURN_DATE, null) != todayKey
        prefs.edit().putString(KEY_LAST_PROXY_TURN_DATE, todayKey).apply()
        runCatching { onTurnCompleted(firstToday) }
    }

    /** B4: a suggestion kind ignored 3 times is muted for 7 days. */
    fun noteSuggestionIgnored(kind: String) {
        val mutedUntil = prefs.getLong(KEY_SUGGESTION_MUTED_UNTIL + kind, 0L)
        if (nowProvider() < mutedUntil) return
        val count = prefs.getInt(KEY_SUGGESTION_IGNORE_COUNT + kind, 0) + 1
        val editor = prefs.edit()
        if (count >= 3) {
            editor.putLong(
                KEY_SUGGESTION_MUTED_UNTIL + kind,
                nowProvider() + 7 * DAY_MS
            )
            editor.putInt(KEY_SUGGESTION_IGNORE_COUNT + kind, 0)
        } else {
            editor.putInt(KEY_SUGGESTION_IGNORE_COUNT + kind, count)
        }
        editor.apply()
    }

    fun suggestionAllowed(kind: String): Boolean =
        nowProvider() >= prefs.getLong(KEY_SUGGESTION_MUTED_UNTIL + kind, 0L)

    companion object {
        private const val PREFS = "nudgy_chat_engine"
        private const val KEY_PRIVACY_NOTICE_SHOWN = "privacy_notice_shown"
        private const val KEY_LAST_PROXY_TURN_DATE = "last_proxy_turn_date"
        private const val KEY_SUGGESTION_IGNORE_COUNT = "suggestion_ignores_"
        private const val KEY_SUGGESTION_MUTED_UNTIL = "suggestion_muted_until_"
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private const val DEFAULT_TASK_MINUTES = 30
        private const val DEFAULT_SCHEDULE_MINUTES = 45
        private const val DEFAULT_FOCUS_MINUTES = 45
        private const val MAX_ACTIONS_PER_TURN = 10

        /** Batch 4 §6.1: the only actions Quick Add executes. */
        private val QUICK_ADD_ACTION_TYPES = setOf(
            "CREATE_TASK", "CREATE_SCHEDULE", "CLARIFY", "NONE"
        )
    }
}
