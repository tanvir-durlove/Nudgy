package com.nextgentool.nudgy.data.repository

import android.content.Context
import com.nextgentool.nudgy.R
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID

import kotlinx.coroutines.flow.combine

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
                    isVoice = entity.isVoice
                )
            }
        }
    }

    suspend fun addMessage(userId: String, message: ChatMessage) = withContext(Dispatchers.IO) {
        val entity = ChatMessageEntity(
            id = message.id,
            userId = userId,
            senderIsUser = message.senderIsUser,
            text = message.text,
            timestampMillis = message.timestampMillis,
            actionType = message.actionType.name,
            associatedTaskId = message.associatedTask?.id,
            associatedTaskTitle = message.associatedTask?.title,
            associatedTaskDueMillis = message.associatedTask?.dueDateEpochMillis,
            associatedEventId = message.associatedEvent?.id,
            associatedEventTitle = message.associatedEvent?.title,
            associatedEventStartMillis = message.associatedEvent?.startEpochMillis,
            associatedEventEndMillis = message.associatedEvent?.endEpochMillis,
            focusStartMillis = message.focusStartMillis,
            focusEndMillis = message.focusEndMillis,
            focusDurationMinutes = message.focusDurationMinutes,
            focusActionCompleted = message.focusActionCompleted,
            quickSuggestionsRaw = message.quickSuggestions.joinToString("||"),
            isVoice = message.isVoice
        )
        chatDao.insertMessage(entity)
    }

    suspend fun markFocusActionCompleted(messageId: String) = withContext(Dispatchers.IO) {
        chatDao.markFocusActionCompleted(messageId)
    }

    suspend fun checkAndSeedWelcomeMessage(userId: String, displayName: String) = withContext(Dispatchers.IO) {
        val existing = chatDao.getMessagesFlow(userId).first()
        if (existing.isEmpty()) {
            // Sprint 3-0 — no hardcoded default name: a blank name (or
            // the generic "Guest User" placeholder) greets neutrally.
            // The old fallback ("Arif") greeted every new user by a
            // stranger's name.
            val firstName = displayName.trim().split(" ").firstOrNull()
                ?.takeIf { it.isNotBlank() && !it.equals("Guest", ignoreCase = true) }
            // i18n follow-up PR-2 (D-8) — seed in the current app
            // locale: the greeting + chips are persisted to Room, so
            // a later language switch never re-translates them
            // (accepted limit, same as user content). The 4 seeded
            // chips are the hero pills' subset — they share the same
            // keys, so the seed adds no new strings.
            val localeContext = AppLocale.wrap(context, AppLocale.storedCode(context))
            val welcomeText = if (firstName != null) {
                localeContext.getString(R.string.chat_welcome_named, firstName)
            } else {
                localeContext.getString(R.string.chat_welcome)
            }
            val welcome = ChatMessage(
                id = "welcome_msg_${UUID.randomUUID()}",
                senderIsUser = false,
                text = welcomeText,
                quickSuggestions = listOf(
                    localeContext.getString(R.string.today_plan_my_day),
                    localeContext.getString(R.string.chat_chip_show_tasks),
                    localeContext.getString(R.string.chat_chip_free_time),
                    localeContext.getString(R.string.chat_chip_remember)
                )
            )
            addMessage(userId, welcome)
        }
    }

    suspend fun clearChat(userId: String) = withContext(Dispatchers.IO) {
        chatDao.clearMessages(userId)
    }
}
