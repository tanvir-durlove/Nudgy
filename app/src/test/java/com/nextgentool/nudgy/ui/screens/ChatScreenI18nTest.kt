package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ads.ChatCapState
import com.nextgentool.nudgy.ai.ChatDraft
import com.nextgentool.nudgy.ai.DraftKind
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * i18n follow-up PR-2 (Chat) — the Chat screen re-renders in Bengali
 * when the locale context is Bengali (the TodayScreenI18nTest
 * pattern: [AppLocale.wrap] + bnContext via LocalContext). The screen
 * is rendered directly with hand-built messages (no ViewModel), so
 * the test pins the resources, not the seed flow. Expected formatted
 * strings come from bnContext.getString — %d renders Bengali digits
 * in the bn locale, so hardcoded digits would be wrong.
 *
 * The isBengali pair tests run in the EN locale on purpose: the
 * split header and the conflict warning render in the DRAFT's
 * language, not the app locale, so a Bengali draft must show Bengali
 * strings even when the app locale is English.
 */
@RunWith(RobolectricTestRunner::class)
// i18n follow-up PR-2 — the 1000dp-tall viewport (the established
// w360dp-h1000dp pattern): the bn-locale fixture renders backbar +
// a long Bengali intro + five messages + draft card + rewarded card
// + input bar + footer, which does not fit the default viewport —
// the task-preview card fell below the fold (run 1335: "View Task"
// existed but was not displayed) while the earlier items passed.
@Config(sdk = [36], qualifiers = "w360dp-h1000dp")
class ChatScreenI18nTest {

    @get:Rule
    val composeRule = createComposeRule()

    // i18n follow-up PR-2 — a no-op ActivityResultRegistryOwner for the
    // composition below. ChatInputBar's mic permission launcher
    // (rememberLauncherForActivityResult) resolves its owner via
    // findOwner(LocalContext.current): this test overrides LocalContext
    // with AppLocale.wrap of the APPLICATION context, whose wrapper
    // chain holds no owner, so composition crashes without one
    // (SmokeTest never overrides LocalContext, so it gets the
    // ComponentActivity implicitly). The launcher is only REGISTERED at
    // composition time and never launched in these tests, so onLaunch
    // is a no-op. (composeRule.activity does not exist in Compose 1.7,
    // so the real activity cannot be supplied this way.)
    private val noOpRegistryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry =
            object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    // Never launched in these tests.
                }
            }
    }

    private val testUser = NudgyUser(uid = "test-user-1", displayName = "Test", email = "test@example.com")

    private fun bnContext(): Context {
        val context: Context = ApplicationProvider.getApplicationContext()
        return AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
    }

    private fun setChatContent(
        messages: List<ChatMessage>,
        pendingDraft: ChatDraft? = null,
        pendingDraftMessageId: String? = null,
        chatCapState: ChatCapState? = null,
        inBengaliLocale: Boolean = true
    ) {
        val base: Context = ApplicationProvider.getApplicationContext()
        val localeContext = if (inBengaliLocale) AppLocale.wrap(base, SettingsPreferences.LANGUAGE_BENGALI) else base
        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides localeContext,
                // i18n follow-up PR-2 — see noOpRegistryOwner above.
                LocalActivityResultRegistryOwner provides noOpRegistryOwner
            ) {
                ChatScreen(
                    user = testUser,
                    messages = messages,
                    isListening = false,
                    isSpeaking = false,
                    isThinking = false,
                    onSendMessage = {},
                    onStartVoice = {},
                    onStopVoice = {},
                    pendingDraft = pendingDraft,
                    pendingDraftMessageId = pendingDraftMessageId,
                    chatCapState = chatCapState
                )
            }
        }
    }

    @Test
    fun `chat screen renders Bengali strings in the Bengali locale`() {
        val bn = bnContext()
        val now = System.currentTimeMillis()
        val start = now + 2 * 60 * 60 * 1000L
        val messages = listOf(
            ChatMessage(
                id = "welcome",
                senderIsUser = false,
                text = "Hi! What can I help you get done today?",
                quickSuggestions = listOf("Plan my day", "Show today's tasks", "Find free time", "What do you remember?")
            ),
            ChatMessage(id = "u1", senderIsUser = true, text = "call tasnim at 5pm"),
            ChatMessage(id = "u2", senderIsUser = true, text = "বাজার করতে হবে", isVoice = true),
            ChatMessage(
                id = "t1",
                senderIsUser = false,
                text = "Task created",
                actionType = ChatActionType.TASK_PREVIEW,
                associatedTask = TaskEntity(
                    userId = "test-user-1",
                    title = "Call Tasnim",
                    dueDateEpochMillis = start,
                    priority = Priority.MEDIUM
                )
            ),
            ChatMessage(
                id = "draft-msg",
                senderIsUser = false,
                text = "Draft ready",
                actionType = ChatActionType.DRAFT_PREVIEW
            )
        )
        val draft = ChatDraft(
            kind = DraftKind.TASK,
            title = "Call Tasnim",
            startEpochMillis = start,
            priority = Priority.HIGH,
            reminderEpochMillis = start - 2 * 60 * 60 * 1000L
        )
        val capped = ChatCapState(
            freeTurnsUsed = 5,
            freeTurnsPerDay = 5,
            bonusTurns = 0,
            rewardedTurnsGrantedToday = 1,
            maxRewardedTurnsPerDay = 3
        )
        setChatContent(messages, pendingDraft = draft, pendingDraftMessageId = "draft-msg", chatCapState = capped)

        // Backbar + intro + input bar (above the fold).
        composeRule.onNodeWithText(bn.getString(R.string.nav_chat)).assertIsDisplayed()
        composeRule.onNodeWithText(bn.getString(R.string.chat_intro)).assertIsDisplayed()
        composeRule.onNodeWithText(bn.getString(R.string.chat_input_hint)).assertIsDisplayed()
        composeRule.onNodeWithText(bn.getString(R.string.chat_footer_note)).assertIsDisplayed()
        // WHO labels (D-9): typed "তুমি", voice "তুমি · ভয়েস".
        composeRule.onNodeWithText(bn.getString(R.string.chat_sender_you)).assertIsDisplayed()
        composeRule.onNodeWithText(bn.getString(R.string.chat_sender_you_voice)).assertIsDisplayed()
        // Task preview receipt: View Task button + priority meta.
        composeRule.onNodeWithText(bn.getString(R.string.chat_view_task)).assertIsDisplayed()
        composeRule.onNodeWithText("অগ্রাধিকার: মাঝারি", substring = true).assertIsDisplayed()
        // Draft card buttons + the 2h reminder lead (same formatter).
        composeRule.onNodeWithText(bn.getString(R.string.common_save)).assertIsDisplayed()
        // TEMPORARY DIAGNOSTIC — Discard exists but assertIsDisplayed
        // fails deterministically in runs 1335-1338 despite the FlowRow
        // + 12dp padding fix. Report the exact bounds, then fail, so the
        // geometry comes back in the test XML. REMOVE after diagnosing.
        run {
            val discardText = composeRule.onNodeWithText(bn.getString(R.string.chat_discard)).fetchSemanticsNode()
            val discardTag = composeRule.onNodeWithTag("draft_discard_button").fetchSemanticsNode()
            val saveText = composeRule.onNodeWithText(bn.getString(R.string.common_save)).fetchSemanticsNode()
            val card = composeRule.onNodeWithTag("draft_preview_card").fetchSemanticsNode()
            val root = composeRule.onRoot().fetchSemanticsNode()
            error(
                "DIAG discardText root=${discardText.boundsInRoot} win=${discardText.boundsInWindow} " +
                    "| discardTag root=${discardTag.boundsInRoot} win=${discardTag.boundsInWindow} " +
                    "| saveText root=${saveText.boundsInRoot} win=${saveText.boundsInWindow} " +
                    "| card root=${card.boundsInRoot} win=${card.boundsInWindow} " +
                    "| rootWin=${root.boundsInWindow}"
            )
        }
        composeRule.onNodeWithText(bn.getString(R.string.chat_discard)).assertIsDisplayed()
        composeRule.onNodeWithText(bn.getString(R.string.common_edit)).assertIsDisplayed()
        composeRule.onNodeWithText(bn.getString(R.string.chat_reminder_hours_before, 2), substring = true).assertIsDisplayed()
        // Rewarded card: title + body (same formatter) + loading button.
        composeRule.onNodeWithText(bn.getString(R.string.chat_rewarded_title)).assertIsDisplayed()
        composeRule.onNodeWithText(bn.getString(R.string.chat_rewarded_body, 1, 3)).assertIsDisplayed()
        composeRule.onNodeWithText(bn.getString(R.string.chat_rewarded_loading)).assertIsDisplayed()
        // Hero pills (far end of the reversed list): wait for the node
        // to exist, do not demand it be displayed (see the smoke
        // test's hero note).
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(bn.getString(R.string.chat_chip_show_tasks))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(bn.getString(R.string.chat_chip_show_tasks_bn)).assertExists()
    }

    @Test
    fun `bengali split draft shows the Bengali header in the English locale`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bn = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
        val messages = listOf(
            ChatMessage(
                id = "split-msg",
                senderIsUser = false,
                text = "Split ready",
                actionType = ChatActionType.DRAFT_PREVIEW
            )
        )
        val draft = ChatDraft(
            kind = DraftKind.SUBTASK_SPLIT,
            title = "Big task",
            startEpochMillis = System.currentTimeMillis(),
            isBengali = true,
            subtaskTitles = listOf("এক", "দুই")
        )
        setChatContent(
            messages,
            pendingDraft = draft,
            pendingDraftMessageId = "split-msg",
            inBengaliLocale = false
        )
        // The header renders in the DRAFT's language (bn), even though
        // the app locale is English — the isBengali pair rule.
        composeRule.onNodeWithText(bn.getString(R.string.chat_split_header, 2)).assertIsDisplayed()
    }

    @Test
    fun `bengali schedule draft shows the Bengali conflict warning in the English locale`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bn = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
        val now = System.currentTimeMillis()
        val messages = listOf(
            ChatMessage(
                id = "sched-msg",
                senderIsUser = false,
                text = "Schedule ready",
                actionType = ChatActionType.DRAFT_PREVIEW
            )
        )
        val draft = ChatDraft(
            kind = DraftKind.SCHEDULE,
            title = "Team meeting",
            startEpochMillis = now + 60 * 60 * 1000L,
            endEpochMillis = now + 2 * 60 * 60 * 1000L,
            isBengali = true,
            conflictingTitle = "ডেন্টিস্ট"
        )
        setChatContent(
            messages,
            pendingDraft = draft,
            pendingDraftMessageId = "sched-msg",
            inBengaliLocale = false
        )
        composeRule.onNodeWithText(
            bn.getString(R.string.chat_conflict_warning, "ডেন্টিস্ট")
        ).assertIsDisplayed()
    }
}
