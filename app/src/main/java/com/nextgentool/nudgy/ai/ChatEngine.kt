package com.nextgentool.nudgy.ai

import android.content.Context
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskCategory
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.GroupRepository
import com.nextgentool.nudgy.data.repository.GroupResult
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.endOfDayMillis
import com.nextgentool.nudgy.domain.nextFreeSlot
import com.nextgentool.nudgy.domain.startOfDayMillis
import com.nextgentool.nudgy.settings.AppLocale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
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
        adsEnabled: Boolean
    ): ChatEngineOutcome {
        val lang = detectLanguage(message, appLanguage)
        ExactCommandMatcher.match(message)?.let { command ->
            return handleExact(uid, command, lang)
        }
        if (isGuest) {
            // D2: a guest never reaches the proxy — no token, no call.
            return ChatEngineOutcome(
                replyText = text(lang, R.string.chat_engine_guest),
                pills = listOf(signInPill(lang))
            )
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
                lang = lang, adsEnabled = adsEnabled, notice = notice
            )
            is ProxyChatResult.Success -> {
                val response = result.response
                signalTurnCompleted()
                val outcome = executeResponse(uid, message, response, lang)
                outcome.copy(
                    replyText = listOfNotNull(notice, outcome.replyText)
                        .joinToString("\n"),
                    cap = response.cap,
                    proxyTurnCompleted = true
                )
            }
        }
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
        val dayStart = startOfDayMillis(nowProvider()) + daysAhead * DAY_MS
        val lines = dayLines(uid, dayStart)
        val title = text(
            lang,
            if (daysAhead == 0) R.string.chat_engine_today_title
            else R.string.chat_engine_tomorrow_title
        )
        return ChatEngineOutcome(
            replyText = title,
            cardLines = lines.ifEmpty { listOf(text(lang, R.string.chat_engine_no_tasks)) }
        )
    }

    /** One day's active tasks + timed schedule as card lines (own DB only). */
    private suspend fun dayLines(uid: String, dayStart: Long): List<String> {
        val dayEnd = endOfDayMillis(dayStart)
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
        val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())
        val taskLines = tasks.map { task ->
            val at = task.plannedStartEpochMillis ?: task.dueDateEpochMillis
            "• ${task.title} — ${timeFormat.format(Date(at))}"
        }
        val eventLines = events.map { event ->
            if (event.isAllDay) "• ${event.title}"
            else "• ${event.title} — ${timeFormat.format(Date(event.startEpochMillis))}"
        }
        return taskLines + eventLines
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
            cardLines = if (templates.isEmpty()) {
                listOf(text(lang, R.string.chat_engine_no_templates))
            } else {
                templates.map { "• ${it.name}" }
            }
        )
    }

    private suspend fun startFocus(
        uid: String,
        title: String,
        durationMinutes: Int,
        startMillis: Long?,
        lang: ChatReplyLanguage
    ): ChatEngineOutcome {
        val start = startMillis ?: nowProvider()
        val event = calendarRepository.blockFocusTime(
            uid, start, start + durationMinutes * 60_000L, title
        )
        return ChatEngineOutcome(
            replyText = text(lang, R.string.chat_engine_focus_started, durationMinutes),
            cardLines = listOf(cardLine(title, start)),
            undo = UndoAction(createdEventIds = listOf(event.id))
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
        val todayStart = startOfDayMillis(now)
        val allTasks = runCatching { taskRepository.getAllTasksOnce(uid) }
            .getOrDefault(emptyList())
            .filter { !it.isCompleted && it.groupId == null }

        suspend fun dayContext(dayStart: Long): List<ProxyTaskContext> {
            val dayEnd = endOfDayMillis(dayStart)
            val date = LocalDate.ofInstant(
                Instant.ofEpochMilli(dayStart), ZoneId.systemDefault()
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
                Instant.ofEpochMilli(now), ZoneId.systemDefault()
            ).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
            timezone = ZoneId.systemDefault().id,
            language = if (appLanguage == "bn") "bn" else "en",
            todayTasks = dayContext(todayStart),
            tomorrowTasks = dayContext(todayStart + DAY_MS),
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
        notice: String?
    ): ChatEngineOutcome {
        val keep = listOf(keepAsTaskPill(lang, message))
        val (replyRes, pills) = when (kind) {
            ProxyErrorKind.NO_TOKEN, ProxyErrorKind.UNAUTHORIZED ->
                R.string.chat_engine_sign_in_again to listOf(signInPill(lang))
            ProxyErrorKind.INVALID_REQUEST, ProxyErrorKind.PAYLOAD_TOO_LARGE,
            ProxyErrorKind.INVALID_RESPONSE ->
                R.string.chat_engine_not_understood to keep
            ProxyErrorKind.DUPLICATE ->
                R.string.chat_engine_answer_lost to emptyList()
            ProxyErrorKind.CAP_EXCEEDED -> R.string.chat_engine_cap_done to
                // Rewarded pill only while ads are on (§4.3); the cap
                // snapshot must also say a grant is still possible.
                if (adsEnabled && cap?.rewardedAvailable == true) {
                    listOf(
                        PillOption(
                            ChatPill("rewarded", text(lang, R.string.chat_rewarded_watch)),
                            PillContext.Rewarded
                        )
                    )
                } else {
                    emptyList()
                }
            ProxyErrorKind.RATE_LIMITED,
            ProxyErrorKind.REWARDED_LIMIT, ProxyErrorKind.REWARDED_TOO_SOON ->
                R.string.chat_engine_rate_limited to emptyList()
            ProxyErrorKind.MODEL_FAILED ->
                R.string.chat_engine_model_failed to keep
            ProxyErrorKind.CHAT_UNAVAILABLE, ProxyErrorKind.BUDGET_EXHAUSTED ->
                R.string.chat_engine_unavailable to keep
            ProxyErrorKind.NETWORK ->
                R.string.chat_engine_network to keep
        }
        return ChatEngineOutcome(
            replyText = listOfNotNull(notice, text(lang, replyRes)).joinToString("\n"),
            pills = pills,
            cap = cap
        )
    }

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

    /** Mutable per-turn accumulator; folded into one [UndoAction]. */
    private class Accum {
        val createdTaskIds = mutableListOf<String>()
        val createdEventIds = mutableListOf<String>()
        val nextOccurrenceIds = mutableListOf<String>()
        val restoreTasks = mutableListOf<TaskEntity>()
        val restoreEvents = mutableListOf<CalendarEventEntity>()
        val editedTasks = mutableListOf<TaskEntity>()
        val editedEvents = mutableListOf<CalendarEventEntity>()
        val groupItems = mutableListOf<GroupItemRef>()
        val cardLines = mutableListOf<String>()
        val notes = mutableListOf<String>()
        val pills = mutableListOf<PillOption>()
        var planRequested = false
        var lastCreatedTask: TaskEntity? = null
        var lastCreatedAction: ProxyAction? = null
        var conflictPillsAdded = false

        fun undo(): UndoAction? = UndoAction(
            createdTaskIds = createdTaskIds.toList(),
            createdEventIds = createdEventIds.toList(),
            nextOccurrenceIds = nextOccurrenceIds.toList(),
            restoreTasks = restoreTasks.toList(),
            restoreEvents = restoreEvents.toList(),
            editedTaskSnapshots = editedTasks.toList(),
            editedEventSnapshots = editedEvents.toList(),
            groupItems = groupItems.toList()
        ).takeIf { !it.isEmpty }
    }

    private suspend fun executeResponse(
        uid: String,
        message: String,
        response: ProxyChatResponse,
        lang: ChatReplyLanguage
    ): ChatEngineOutcome {
        val accum = Accum()
        val actions = response.actions
        val cancels = actions.filter { it.type == "CANCEL_TASK" }
        val bulkCancel = cancels.size > 1
        val duplicateSuggested = response.suggestions.any { it.kind == "DUPLICATE" }
        try {
            for (action in actions) {
                when {
                    // D12: bulk delete never executes without the
                    // confirm pill — the ids ride in its context.
                    bulkCancel && action.type == "CANCEL_TASK" -> Unit
                    // UC-20: a duplicate the model flagged is not
                    // created; "add anyway" is the user's call.
                    duplicateSuggested && action.type == "CREATE_TASK" &&
                        accum.lastCreatedTask == null -> {
                        val label = response.suggestions
                            .firstOrNull { it.kind == "DUPLICATE" }?.label
                            ?: text(lang, R.string.chat_engine_duplicate_pill)
                        accum.pills += PillOption(
                            ChatPill("duplicate", label, "DUPLICATE"),
                            PillContext.DuplicateCreate(action)
                        )
                    }
                    else -> executeAction(uid, action, accum, lang)
                }
            }
            if (bulkCancel) {
                val ids = cancels.mapNotNull { it.targetTaskId }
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
            // exception; every other option answers via a new turn.
            response.clarify?.let { clarify ->
                val target = clarify.targetTaskId?.let {
                    runCatching { taskRepository.getTaskById(it) }.getOrNull()
                }
                if (target != null && target.recurrenceRule != null &&
                    target.userId == uid && target.groupId == null
                ) {
                    accum.pills += recurringScopePills(target.id, lang)
                } else {
                    clarify.options.take(3).forEachIndexed { index, option ->
                        accum.pills += PillOption(
                            ChatPill("clarify-$index", option.label),
                            PillContext.ClarifyAnswer(option.label)
                        )
                    }
                }
            }
            addSuggestionPills(response, accum, lang)
        } catch (e: CancellationException) {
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
        val reply = response.clarify?.question ?: response.reply
        val cardLines = accum.cardLines + accum.notes
        return ChatEngineOutcome(
            replyText = reply,
            cardLines = cardLines,
            pills = accum.pills.take(3),
            undo = accum.undo(),
            planRequested = accum.planRequested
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
                    action.durationMinutes ?: DEFAULT_FOCUS_MINUTES, start, lang
                )
                outcome.undo?.createdEventIds?.let { accum.createdEventIds += it }
                accum.cardLines += outcome.cardLines
            }
            "EDIT_TASK", "SET_PRIORITY" -> editTaskAction(uid, action, accum, lang)
            "CANCEL_TASK" -> cancelTaskAction(uid, action, accum, lang)
            "COMPLETE_TASK" -> completeTaskAction(uid, action, accum, lang)
            "QUERY" -> {
                val date = parseDate(action.date) ?: LocalDate.now()
                val dayStart = date.atStartOfDay(ZoneId.systemDefault())
                    .toInstant().toEpochMilli()
                val lines = dayLines(uid, dayStart)
                accum.cardLines += lines.ifEmpty {
                    listOf(text(lang, R.string.chat_engine_no_tasks))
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
            accum.notes += text(lang, R.string.chat_engine_target_missing, action.title)
            return null
        }
        return task
    }

    private suspend fun createTaskAction(
        uid: String,
        action: ProxyAction,
        accum: Accum,
        lang: ChatReplyLanguage
    ): TaskEntity {
        val task = createTaskFromAction(uid, action, accum)
        accum.createdTaskIds += task.id
        accum.lastCreatedTask = task
        accum.lastCreatedAction = action
        accum.cardLines += cardLine(
            task.title, task.plannedStartEpochMillis ?: task.dueDateEpochMillis
        )
        // §2.6 app-side conflict check: a stated time that clashes is
        // created anyway (D7) but never silently.
        if (action.time != null) {
            val start = task.dueDateEpochMillis
            val duration = action.durationMinutes ?: DEFAULT_TASK_MINUTES
            val clash = busyIntervals(uid, startOfDayMillis(start), excludeTaskId = task.id)
                .firstOrNull { it.first < start + duration * 60_000L && it.second > start }
            if (clash != null) {
                accum.notes += text(
                    lang, R.string.chat_engine_conflict_note, clash.third
                )
                if (!accum.conflictPillsAdded) {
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
                                existing.first, existing.second, duration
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
     */
    private suspend fun createTaskFromAction(
        uid: String,
        action: ProxyAction,
        accum: Accum? = null
    ): TaskEntity {
        val date = parseDate(action.date) ?: LocalDate.now()
        val time = parseTime(action.time)
        val duration = action.durationMinutes ?: DEFAULT_TASK_MINUTES
        val due: Long
        var plannedStart: Long? = null
        if (time != null) {
            due = date.atTime(time).atZone(ZoneId.systemDefault())
                .toInstant().toEpochMilli()
            plannedStart = due
        } else {
            due = date.atTime(9, 0).atZone(ZoneId.systemDefault())
                .toInstant().toEpochMilli()
            val dayStart = startOfDayMillis(due)
            val busy = busyIntervals(uid, dayStart, excludeTaskId = null)
                .map { it.first to it.second }
            val candidate = if (date == LocalDate.now()) {
                maxOf(nowProvider(), dayStart + 9 * 3_600_000L)
            } else {
                dayStart + 9 * 3_600_000L
            }
            plannedStart = nextFreeSlot(
                candidate, duration, busy, dayStart + DAY_MS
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
        val date = parseDate(action.date) ?: LocalDate.now()
        val time = parseTime(action.time) ?: LocalTime.of(9, 0)
        val start = date.atTime(time).atZone(ZoneId.systemDefault())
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
            eventType = "EVENT"
        )
        accum.createdEventIds += event.id
        accum.cardLines += cardLine(event.title, start)
        val clash = busyIntervals(uid, startOfDayMillis(start), excludeEventId = event.id)
            .firstOrNull { it.first < event.endEpochMillis && it.second > start }
        if (clash != null) {
            accum.notes += text(lang, R.string.chat_engine_conflict_note, clash.third)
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
            accum.notes += text(lang, R.string.chat_engine_target_missing, action.title)
            return
        }
        accum.cardLines += text(lang, R.string.chat_engine_subtask_note, parent.title)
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
        accum.editedTasks += task
        val date = parseDate(action.date)
        val time = parseTime(action.time)
        var due = task.dueDateEpochMillis
        if (date != null || time != null) {
            val existing = Instant.ofEpochMilli(
                if (due == TaskRepository.NO_DUE_DATE) nowProvider() else due
            ).atZone(ZoneId.systemDefault())
            val newDate = date ?: existing.toLocalDate()
            val newTime = time ?: existing.toLocalTime()
            due = newDate.atTime(newTime).atZone(ZoneId.systemDefault())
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
                Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault())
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
        accum.cardLines += cardLine(edited.title, due)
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
        accum.restoreTasks += task
        taskRepository.deleteTask(uid, task.id)
        accum.cardLines += cardLine(task.title, task.dueDateEpochMillis)
    }

    private suspend fun completeTaskAction(
        uid: String,
        action: ProxyAction,
        accum: Accum,
        lang: ChatReplyLanguage
    ) {
        val task = targetTask(uid, action, accum, lang) ?: return
        if (task.isCompleted) {
            accum.cardLines += cardLine(task.title, task.dueDateEpochMillis)
            return
        }
        accum.editedTasks += task
        // Capture the recurring next occurrence the completion spawns,
        // so Undo can remove it instead of leaving a duplicate.
        val beforeIds = if (task.recurrenceRule != null) {
            runCatching { taskRepository.getAllTasksOnce(uid) }
                .getOrDefault(emptyList()).map { it.id }.toSet()
        } else {
            emptySet()
        }
        // status is the truth (updateTask derives isCompleted).
        taskRepository.updateTask(
            task.copy(status = TaskStatus.DONE, isCompleted = true)
        )
        if (task.recurrenceRule != null) {
            val after = runCatching { taskRepository.getAllTasksOnce(uid) }
                .getOrDefault(emptyList())
            accum.nextOccurrenceIds += after
                .filter { it.id !in beforeIds && it.id != task.id }
                .map { it.id }
        }
        accum.cardLines += cardLine(task.title, task.dueDateEpochMillis)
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
        val date = parseDate(action.date) ?: LocalDate.now()
        val due = date.atTime(9, 0).atZone(ZoneId.systemDefault())
            .toInstant().toEpochMilli()
        val created = taskRepository.createTasksFromTemplate(uid, template, due)
        // Spread planned starts into free slots (§2.6) — the template
        // path stamps one shared due time; chat must not stack them.
        val dayStart = startOfDayMillis(due)
        for (task in created) {
            accum.createdTaskIds += task.id
            val duration = task.estimatedMinutes ?: DEFAULT_TASK_MINUTES
            val busy = busyIntervals(uid, dayStart, excludeTaskId = task.id)
                .map { it.first to it.second }
            val candidate = if (date == LocalDate.now()) {
                maxOf(nowProvider(), dayStart + 9 * 3_600_000L)
            } else {
                dayStart + 9 * 3_600_000L
            }
            val slot = nextFreeSlot(candidate, duration, busy, dayStart + DAY_MS)
            if (slot != null) {
                taskRepository.updateTask(
                    task.copy(
                        plannedStartEpochMillis = slot,
                        plannedDate = date.toString()
                    )
                )
                accum.cardLines += cardLine(task.title, slot)
            } else {
                accum.cardLines += cardLine(task.title, due)
            }
        }
        // Subtasks the template created ride the same Undo.
        val all = runCatching { taskRepository.getAllTasksOnce(uid) }
            .getOrDefault(emptyList())
        val parentIds = created.map { it.id }.toSet()
        accum.createdTaskIds += all
            .filter { it.parentTaskId in parentIds }
            .map { it.id }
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
        val date = parseDate(action.date) ?: LocalDate.now()
        val time = parseTime(action.time) ?: LocalTime.of(9, 0)
        val due = date.atTime(time).atZone(ZoneId.systemDefault())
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
                accum.cardLines += cardLine(action.title, due)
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
    suspend fun executePill(
        uid: String,
        context: PillContext,
        appLanguage: String,
        messageForLanguage: String
    ): ChatEngineOutcome? {
        val lang = detectLanguage(messageForLanguage, appLanguage)
        return when (context) {
            is PillContext.KeepAsTask -> {
                val action = ProxyAction(
                    type = "CREATE_TASK",
                    title = context.text.trim().take(200),
                    date = LocalDate.now().toString()
                )
                val task = createTaskFromAction(uid, action)
                ChatEngineOutcome(
                    replyText = text(lang, R.string.chat_engine_kept_as_task),
                    cardLines = listOf(
                        cardLine(
                            task.title,
                            task.plannedStartEpochMillis ?: task.dueDateEpochMillis
                        )
                    ),
                    undo = UndoAction(createdTaskIds = listOf(task.id))
                )
            }
            is PillContext.DuplicateCreate -> {
                val accum = Accum()
                val task = createTaskAction(uid, context.action, accum, lang)
                ChatEngineOutcome(
                    replyText = text(lang, R.string.chat_engine_kept_as_task),
                    cardLines = accum.cardLines + accum.notes,
                    pills = accum.pills.take(3),
                    undo = accum.undo() ?: UndoAction(createdTaskIds = listOf(task.id))
                )
            }
            is PillContext.BulkDeleteConfirm -> {
                val snapshots = context.taskIds.mapNotNull { id ->
                    runCatching { taskRepository.getTaskById(id) }.getOrNull()
                        ?.takeIf { it.userId == uid && it.groupId == null }
                }
                snapshots.forEach { taskRepository.deleteTask(uid, it.id) }
                ChatEngineOutcome(
                    replyText = text(
                        lang, R.string.chat_engine_bulk_done, snapshots.size
                    ),
                    cardLines = snapshots.map {
                        cardLine(it.title, it.dueDateEpochMillis)
                    },
                    undo = UndoAction(restoreTasks = snapshots)
                        .takeIf { snapshots.isNotEmpty() }
                )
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
                val evening = LocalDate.now().atTime(19, 0)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                taskRepository.updateTask(
                    task.copy(
                        dueDateEpochMillis = evening,
                        plannedStartEpochMillis = evening,
                        plannedDate = LocalDate.now().toString()
                    )
                )
                ChatEngineOutcome(
                    replyText = text(
                        lang, R.string.chat_engine_moved, timeLabel(evening)
                    ),
                    cardLines = listOf(cardLine(task.title, evening)),
                    undo = UndoAction(editedTaskSnapshots = listOf(task))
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
        ).atZone(ZoneId.systemDefault()).toLocalDate()
        val due = base.atTime(hour, minute).atZone(ZoneId.systemDefault())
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
            cardLines = listOf(cardLine(task.title, due)),
            undo = UndoAction(editedTaskSnapshots = listOf(task))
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
            taskRepository.deleteTask(uid, task.id)
            ChatEngineOutcome(
                replyText = text(lang, R.string.chat_engine_recurring_all_done),
                cardLines = listOf(cardLine(task.title, task.dueDateEpochMillis)),
                undo = UndoAction(restoreTasks = listOf(task))
            )
        } else {
            // Only this occurrence: completing it spawns the next one
            // (the series survives). Undo restores this row and
            // removes the spawned occurrence.
            val beforeIds = runCatching { taskRepository.getAllTasksOnce(uid) }
                .getOrDefault(emptyList()).map { it.id }.toSet()
            taskRepository.updateTask(
                task.copy(status = TaskStatus.DONE, isCompleted = true)
            )
            val spawned = runCatching { taskRepository.getAllTasksOnce(uid) }
                .getOrDefault(emptyList())
                .filter { it.id !in beforeIds && it.id != task.id }
                .map { it.id }
            ChatEngineOutcome(
                replyText = text(lang, R.string.chat_engine_recurring_today_done),
                cardLines = listOf(cardLine(task.title, task.dueDateEpochMillis)),
                undo = UndoAction(
                    editedTaskSnapshots = listOf(task),
                    nextOccurrenceIds = spawned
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
        val dayStart = startOfDayMillis(task.dueDateEpochMillis)
        val busy = busyIntervals(uid, dayStart, excludeTaskId = task.id)
            .map { it.first to it.second }
        // Next free slot at/after where the task already sits.
        val candidate = maxOf(nowProvider(), task.dueDateEpochMillis)
        val slot = nextFreeSlot(candidate, durationMinutes, busy, dayStart + DAY_MS)
            ?: return ChatEngineOutcome(
                replyText = text(lang, R.string.chat_engine_move_failed)
            )
        taskRepository.updateTask(
            task.copy(
                dueDateEpochMillis = slot,
                plannedStartEpochMillis = slot,
                plannedDate = Instant.ofEpochMilli(slot)
                    .atZone(ZoneId.systemDefault()).toLocalDate().toString()
            )
        )
        return ChatEngineOutcome(
            replyText = text(lang, R.string.chat_engine_moved, timeLabel(slot)),
            cardLines = listOf(cardLine(task.title, slot)),
            undo = UndoAction(editedTaskSnapshots = listOf(task))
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
        val dayStart = startOfDayMillis(event.startEpochMillis)
        val busy = busyIntervals(uid, dayStart, excludeEventId = event.id)
            .map { it.first to it.second }
        val slot = nextFreeSlot(
            maxOf(nowProvider(), event.startEpochMillis), duration, busy, dayStart + DAY_MS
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
        if (!moved) {
            return ChatEngineOutcome(
                replyText = text(lang, R.string.chat_engine_move_failed)
            )
        }
        return ChatEngineOutcome(
            replyText = text(lang, R.string.chat_engine_moved, timeLabel(slot)),
            cardLines = listOf(cardLine(event.title, slot)),
            undo = UndoAction(editedEventSnapshots = listOf(event))
        )
    }

    // ------------------------------------------------------------------
    // Undo (§2.1)
    // ------------------------------------------------------------------

    /** Reverses one turn. True only when every piece went back. */
    suspend fun undo(uid: String, undo: UndoAction): Boolean {
        var allOk = true
        for (id in undo.createdTaskIds + undo.nextOccurrenceIds) {
            allOk = runCatching { taskRepository.deleteTask(uid, id) }
                .isSuccess && allOk
        }
        for (id in undo.createdEventIds) {
            allOk = runCatching { calendarRepository.deleteEvent(id, uid) }
                .isSuccess && allOk
        }
        if (undo.restoreTasks.isNotEmpty()) {
            allOk = runCatching { taskRepository.restoreTasks(undo.restoreTasks) }
                .isSuccess && allOk
        }
        if (undo.restoreEvents.isNotEmpty()) {
            // Local restore only — a cancelled event's cloud copy is
            // tombstoned on delete and does not come back (known gap,
            // CalendarRepository.restoreEvents contract).
            allOk = runCatching { calendarRepository.restoreEvents(undo.restoreEvents) }
                .isSuccess && allOk
        }
        for (snapshot in undo.editedTaskSnapshots) {
            // Only restore rows that still exist; a row deleted since
            // (by the user) must not be resurrected by an old Undo.
            val exists = runCatching {
                taskRepository.getTaskById(snapshot.id)
            }.getOrNull() != null
            if (exists) {
                allOk = runCatching { taskRepository.updateTask(snapshot) }
                    .isSuccess && allOk
            }
        }
        for (snapshot in undo.editedEventSnapshots) {
            allOk = runCatching {
                calendarRepository.updateEvent(
                    userId = uid,
                    eventId = snapshot.id,
                    title = snapshot.title,
                    startEpochMillis = snapshot.startEpochMillis,
                    endEpochMillis = snapshot.endEpochMillis,
                    locationOrLink = snapshot.locationOrLink,
                    eventType = snapshot.eventType
                )
            }.getOrDefault(false) && allOk
        }
        for (item in undo.groupItems) {
            val repo = groupRepository
            allOk = if (repo == null) {
                false
            } else {
                runCatching {
                    repo.deleteGroupItem(item.groupId, uid, item.itemId, item.isTask)
                }.getOrNull() is GroupResult.Ok && allOk
            }
        }
        return allOk
    }

    // ------------------------------------------------------------------
    // Busy timeline + parsing helpers
    // ------------------------------------------------------------------

    private data class Busy(
        val first: Long,
        val second: Long,
        val third: String,
        /** (id, isEvent) of the busy item, for the conflict pill. */
        val fourth: Pair<String, Boolean>?
    )

    /**
     * The day's busy intervals: timed events + placed tasks (planned
     * start, else a stated due time). All-day events never block.
     */
    private suspend fun busyIntervals(
        uid: String,
        dayStart: Long,
        excludeTaskId: String? = null,
        excludeEventId: String? = null
    ): List<Busy> {
        val dayEnd = endOfDayMillis(dayStart)
        val events = runCatching {
            calendarRepository.observeEventsForDay(uid, dayStart).first()
        }.getOrDefault(emptyList())
            .filter { !it.isAllDay && it.groupId == null && it.id != excludeEventId }
            .map {
                Busy(it.startEpochMillis, it.endEpochMillis, it.title, it.id to true)
            }
        val tasks = runCatching { taskRepository.getAllTasksOnce(uid) }
            .getOrDefault(emptyList())
            .filter {
                !it.isCompleted && it.groupId == null && it.parentTaskId == null &&
                    it.id != excludeTaskId
            }
            .mapNotNull { task ->
                val start = task.plannedStartEpochMillis
                    ?.takeIf { it in dayStart..dayEnd }
                    ?: task.dueDateEpochMillis.takeIf {
                        it in dayStart..dayEnd && it != TaskRepository.NO_DUE_DATE
                    }
                    ?: return@mapNotNull null
                val duration = task.estimatedMinutes ?: DEFAULT_TASK_MINUTES
                Busy(start, start + duration * 60_000L, task.title, task.id to false)
            }
        return (events + tasks).sortedBy { it.first }
    }

    private fun actionDateTime(action: ProxyAction): Long? {
        val date = parseDate(action.date) ?: return null
        val time = parseTime(action.time) ?: LocalTime.of(9, 0)
        return date.atTime(time).atZone(ZoneId.systemDefault())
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
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
            .toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))

    private fun timeLabel(millis: Long): String =
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(millis))

    private fun cardLine(title: String, millis: Long): String {
        val date = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
            .format(Date(millis))
        return "• $title — $date · ${timeLabel(millis)}"
    }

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
                "Ekta kotha: tomar message bujhte message-er lekha ar aj-kalker kajer naam chat service-e jay. Ar kichu app theke ber hoy na."
            R.string.chat_engine_guest ->
                "Amar sathe chat korte sign in koro — guest hishebeo “ajker kaj dekhao”-er moto nirdishto command cholbe."
            R.string.chat_engine_sign_in_pill -> "Sign in koro"
            R.string.chat_engine_offline -> "Internet nei — eta task hishebe rakhbo?"
            R.string.chat_engine_keep_as_task_pill -> "Task hishebe rakho"
            R.string.chat_engine_kept_as_task -> "Ajker task hishebe rekhechi."
            R.string.chat_engine_not_understood -> "Bujhte parlam na — task hishebe rakhbo?"
            R.string.chat_engine_sign_in_again -> "Sign-in abar lagbe."
            R.string.chat_engine_answer_lost -> "Uttorta pouchayni — abar pathao."
            R.string.chat_engine_cap_done ->
                "Ajker free chat shesh. “Ajker kaj dekhao” ar “din sajao”-er moto nirdishto command ekhono cholbe."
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
                "Kheyal koro: oi shomoye “%1\$s”-er sathe dhakka lagche."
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
        val today = LocalDate.now().toString()
        val firstToday = prefs.getString(KEY_LAST_PROXY_TURN_DATE, null) != today
        prefs.edit().putString(KEY_LAST_PROXY_TURN_DATE, today).apply()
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
    }
}
