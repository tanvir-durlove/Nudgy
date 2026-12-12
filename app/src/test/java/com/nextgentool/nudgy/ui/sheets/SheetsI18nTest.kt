package com.nextgentool.nudgy.ui.sheets

import android.content.Context
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * i18n follow-up PR-5 (Sheets) — sheet content re-renders in
 * Bengali when the locale context is Bengali (the
 * CalendarScreenI18nTest pattern: [AppLocale.wrap] + bnContext via
 * LocalContext). Expected strings come from bnContext.getString,
 * never hardcoded.
 *
 * The sheets themselves are ModalBottomSheets — their Dialog window
 * does not inherit the test's LocalContext override (PR-4 finding;
 * production is unaffected: AppLocale wraps the activity context),
 * so the Notifications and Quick Chat areas render through their
 * extracted content composables directly. The remaining sheets
 * (Create/Edit task, GroupSchedule, SharedListItem, YourNudgy,
 * GroupTaskDetail) have no extracted content sections, so their
 * Bengali strings are covered by I18nCoverageTest instead — same
 * as the task detail sheet in PR-4. Dialog-free by design:
 * opening an AlertDialog under the Bengali wrapped context never
 * lets Compose go idle (PR-3 lesson).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h1600dp")
class SheetsI18nTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ChatInputBar registers a permission launcher; overriding
    // LocalContext breaks the implicit registry-owner lookup, so
    // supply a no-op owner (the TasksI18nTest pattern). The
    // launcher is never launched in these tests.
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

    private fun bnContext(): Context {
        val context: Context = ApplicationProvider.getApplicationContext()
        return AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
    }

    @Test
    fun `notifications sheet content renders Bengali strings in the Bengali locale`() {
        val bn = bnContext()
        val due = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 15)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val task = TaskEntity(
            userId = "test-user-1",
            title = "Submit report",
            dueDateEpochMillis = due
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides bn) {
                NotificationsSheetContent(
                    pendingTasks = listOf(task),
                    onToggleTask = {},
                    onSnoozeTask = {},
                    onDismiss = {}
                )
            }
        }
        // Header + count line (expected text built from bn
        // resources — %d renders Bengali digits in the bn locale).
        composeRule.onNodeWithText(
            bn.getString(R.string.notifications_active_nudges)
        ).assertIsDisplayed()
        composeRule.onNodeWithText(
            bn.getString(R.string.notifications_reminders_today, 1)
        ).assertExists()
        composeRule.onNodeWithContentDescription(
            bn.getString(R.string.common_close)
        ).assertExists()
        // Snooze chip composes the format key + compact plural;
        // Mark done is the D-12 unified key.
        composeRule.onNodeWithText(
            bn.getString(
                R.string.notifications_snooze,
                bn.resources.getQuantityString(R.plurals.duration_minutes_compact, 30, 30)
            )
        ).assertExists()
        composeRule.onNodeWithText(
            bn.getString(R.string.task_detail_mark_done)
        ).assertExists()
    }

    @Test
    fun `quick chat sheet content renders Bengali strings in the Bengali locale`() {
        val bn = bnContext()
        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides bn,
                LocalActivityResultRegistryOwner provides noOpRegistryOwner
            ) {
                QuickChatSheetContent(
                    messages = emptyList(),
                    isThinking = false,
                    isListening = false,
                    onSendMessage = {},
                    onExpandToFullChat = {},
                    onDismiss = {},
                    onStartVoice = {},
                    onStopVoice = {}
                )
            }
        }
        composeRule.onNodeWithText(
            bn.getString(R.string.quick_chat_title)
        ).assertIsDisplayed()
        // Batch 6: labelled expand pill + subtitle + sheet
        // placeholder + close CD (common_close reuse), all bn.
        composeRule.onNodeWithText(
            bn.getString(R.string.quick_chat_expand)
        ).assertExists()
        composeRule.onNodeWithText(
            bn.getString(R.string.quick_chat_subtitle)
        ).assertExists()
        composeRule.onNodeWithText(
            bn.getString(R.string.quick_chat_input_hint)
        ).assertExists()
        composeRule.onNodeWithContentDescription(
            bn.getString(R.string.common_close)
        ).assertExists()
        // Empty-history greeting (now inside the ai bubble).
        composeRule.onNodeWithText(
            bn.getString(R.string.quick_chat_greeting)
        ).assertExists()
    }
}
