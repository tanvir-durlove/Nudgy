package com.nextgentool.nudgy.data.repository

import android.content.Context
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ai.TurnItemCodec
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.ChatMessageEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskCategory
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.ui.screens.ChatActionType
import com.nextgentool.nudgy.ui.screens.ChatMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class ChatRepository(
    private val context: Context,
    private val database: NudgyDatabase = NudgyDatabase.getInstance(context)
) {
    private val chatDao = database.chatDao()

    fun observeMessages(userId: String): Flow<List<ChatMessage>> {
        return combine(
            chatDao.getMessagesFlow(userId),
            database.taskDao().getAllTasksFlow(userId),
            database.calendarDao().getAllEventsFlow(userId)
        ) { entities, tasks, events ->
            val taskMap = tasks.associateBy { it.id }
            val eventMap = events.associateBy { it.id }

            entities.map { entity ->
                val actionType = try {
                    ChatActionType.valueOf(entity.actionType)
                } catch (e: Exception) {
                    ChatActionType.NONE
                }

                val task = entity.associatedTaskId?.let { taskMap[it] } ?: run {
                    if (!entity.associatedTaskId.isNullOrBlank() && !entity.associatedTaskTitle.isNullOrBlank()) {
                        TaskEntity(
                            id = entity.associatedTaskId,
                            userId = userId,
                            title = entity.associatedTaskTitle,
                            dueDateEpochMillis = entity.associatedTaskDueMillis ?: entity.timestampMillis,
                            priority = Priority.MEDIUM,
                            category = TaskCategory.WORK
                        )
                    } else null
                }

                val event = entity.associatedEventId?.let { eventMap[it] } ?: run {
                    if (!entity.associatedEventId.isNullOrBlank() && !entity.associatedEventTitle.isNullOrBlank()) {
                        CalendarEventEntity(
                            id = entity.associatedEventId,
                            userId = userId,
                            title = entity.associatedEventTitle,
                            startEpochMillis = entity.associatedEventStartMillis ?: entity.timestampMillis,
                            endEpochMillis = entity.associatedEventEndMillis ?: (entity.timestampMillis + 45 * 60 * 1000L),
                            locationOrLink = "Google Meet",
                            eventType = "MEETING"
                        )
                    } else null
                }

                val suggestions = if (entity.quickSuggestionsRaw.isNotBlank()) {
                    entity.quickSuggestionsRaw.split("||").filter { it.isNotBlank() }
                } else emptyList()

                ChatMessage(
                    id = entity.id,
                    senderIsUser = entity.senderIsUser,
                    text = entity.text,
                    timestampMillis = entity.timestampMillis,
                    actionType = actionType,
                    associatedTask = task,
                    associatedEvent = event,
                    focusStartMillis = entity.focusStartMillis,
                    focusEndMillis = entity.focusEndMillis,
                    focusDurationMinutes = entity.focusDurationMinutes,
                    focusActionCompleted = entity.focusActionCompleted,
                    quickSuggestions = suggestions,
                    isVoice = entity.isVoice,
                    // Chat UX PR-3 (U5): the stored result rows
                    // ("" on every pre-v19 / flag-off row decodes
                    // to none — no history menu there).
                    turnItems = TurnItemCodec.decode(entity.turnItemsRaw)
                )
            }
        }
    }

    private fun ChatMessage.toEntity(userId: String) = ChatMessageEntity(
        id = id,
        userId = userId,
        senderIsUser = senderIsUser,
        text = text,
        timestampMillis = timestampMillis,
        actionType = actionType.name,
        associatedTaskId = associatedTask?.id,
        associatedTaskTitle = associatedTask?.title,
        associatedTaskDueMillis = associatedTask?.dueDateEpochMillis,
        associatedEventId = associatedEvent?.id,
        associatedEventTitle = associatedEvent?.title,
        associatedEventStartMillis = associatedEvent?.startEpochMillis,
        associatedEventEndMillis = associatedEvent?.endEpochMillis,
        focusStartMillis = focusStartMillis,
        focusEndMillis = focusEndMillis,
        focusDurationMinutes = focusDurationMinutes,
        focusActionCompleted = focusActionCompleted,
        quickSuggestionsRaw = quickSuggestions.joinToString("||"),
        isVoice = isVoice,
        turnItemsRaw = TurnItemCodec.encode(turnItems)
    )

    suspend fun addMessage(userId: String, message: ChatMessage) = withContext(Dispatchers.IO) {
        chatDao.insertMessage(message.toEntity(userId))
    }

    suspend fun markFocusActionCompleted(messageId: String) = withContext(Dispatchers.IO) {
        chatDao.markFocusActionCompleted(messageId)
    }

    /**
     * Chat UX PR-1 (U4) — seed + one-time duplicate cleanup.
     *
     * The seed id is deterministic (`welcome_msg_<uid>`) and the
     * insert is IGNORE, so concurrent seed calls (the old init
     * race: auth collector + direct launch, both seeing an empty
     * history) can never write two welcome rows.
     *
     * Devices that already carry duplicates from that race are
     * cleaned here: when several rows are exact welcome duplicates
     * (welcome id pattern + the exact seeded greeting text in
     * either app locale + assistant-sent), the oldest stays and
     * the rest are deleted. A user message is never touched, and
     * neither is an assistant message that merely shares the text
     * or the id pattern alone. Idempotent — once cleaned, every
     * later call is a no-op.
     */
    suspend fun checkAndSeedWelcomeMessage(userId: String, displayName: String) = withContext(Dispatchers.IO) {
        val existing = chatDao.getMessagesFlow(userId).first()
        cleanupDuplicateWelcomeMessages(existing)
        if (existing.isEmpty()) {
            // Sprint 3-0 — no hardcoded default name: a blank name (or
            // the generic "Guest User" placeholder) greets neutrally.
            // The old fallback ("Arif") greeted every new user by a
            // stranger's name.
            val firstName = displayName.trim().split(" ").firstOrNull()
                ?.takeIf { it.isNotBlank() && !it.equals("Guest", ignoreCase = true) }
            // i18n follow-up PR-2 (D-8) — seed in the current app
            // locale: the greeting is persisted to Room, so a later
            // language switch never re-translates it (accepted
            // limit, same as user content). Chat UX PR-2 (U3): the
            // seed stores no quickSuggestions — the hero quick
            // prompts are the first screen's one pill row.
            val localeContext = AppLocale.wrap(context, AppLocale.storedCode(context))
            val welcomeText = if (firstName != null) {
                localeContext.getString(R.string.chat_welcome_named, firstName)
            } else {
                localeContext.getString(R.string.chat_welcome)
            }
            // Deterministic per user (U4): the IGNORE insert drops
            // any racing second seed. One collision is not a race:
            // guest sign-in migrates the guest welcome row to the
            // account (reassignUser keeps its id), so a later
            // return to guest finds `welcome_msg_<guest>` taken by
            // the migrated row while the guest history is empty —
            // the seed would be silently ignored forever
            // (CodeRabbit PR #274). Walk deterministic suffixes
            // until one inserts, re-reading after each ignore: a
            // racing seed that won shows up in the re-read and
            // stops the walk, so this still writes exactly one.
            var suffix = 0
            while (true) {
                val id = if (suffix == 0) {
                    welcomeMessageId(userId)
                } else {
                    "${welcomeMessageId(userId)}_reseed$suffix"
                }
                val welcome = ChatMessage(
                    id = id,
                    senderIsUser = false,
                    text = welcomeText
                )
                if (chatDao.insertMessageIgnore(
                        welcome.toEntity(userId)
                    ) != -1L
                ) {
                    break
                }
                if (chatDao.getMessagesFlow(userId).first()
                        .isNotEmpty()
                ) {
                    break
                }
                suffix++
            }
        }
    }

    /**
     * Deletes exact welcome duplicates beyond the oldest one (U4).
     * [existing] is already ordered oldest-first by the DAO query.
     * Only assistant rows whose id carries the welcome pattern AND
     * whose text is exactly the seeded greeting (English or
     * Bengali — the seed persists in whichever locale was active)
     * count; everything else, user messages above all, is kept.
     */
    private suspend fun cleanupDuplicateWelcomeMessages(
        existing: List<ChatMessageEntity>
    ) {
        if (existing.size < 2) return
        val greetingTexts = setOf(
            AppLocale.wrap(context, "en").getString(R.string.chat_welcome),
            AppLocale.wrap(context, "bn").getString(R.string.chat_welcome)
        )
        val duplicates = existing.filter { entity ->
            !entity.senderIsUser &&
                entity.id.startsWith(WELCOME_ID_PREFIX) &&
                entity.text in greetingTexts
        }
        if (duplicates.size < 2) return
        // Oldest survives; the racing copies go.
        chatDao.deleteMessagesByIds(duplicates.drop(1).map { it.id })
    }

    companion object {
        /**
         * The seeded welcome row's id prefix. Public so the chat
         * UI can recognise the welcome message (Chat UX PR-2 U3:
         * its suggestion row is not rendered) without duplicating
         * the string.
         */
        const val WELCOME_ID_PREFIX = "welcome_msg_"

        /** The one deterministic welcome row id for [userId] (U4). */
        fun welcomeMessageId(userId: String): String =
            WELCOME_ID_PREFIX + userId
    }

    suspend fun clearChat(userId: String) = withContext(Dispatchers.IO) {
        chatDao.clearMessages(userId)
    }
}
