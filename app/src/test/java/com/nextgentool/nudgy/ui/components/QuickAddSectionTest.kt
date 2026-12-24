package com.nextgentool.nudgy.ui.components

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.ai.ChatPill
import com.nextgentool.nudgy.ai.PillContext
import com.nextgentool.nudgy.ai.PillOption
import com.nextgentool.nudgy.ai.TurnItem
import com.nextgentool.nudgy.ai.TurnItemKind
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences
import com.nextgentool.nudgy.ui.viewmodel.QuickAddPhase
import com.nextgentool.nudgy.ui.viewmodel.QuickAddUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Batch 4 PR-2 — Quick Add UI wiring (spec §6.2/§7, Q1–Q9).
 *
 * Renders the stateless [QuickAddContent] with fabricated
 * [QuickAddUiState]s — the ViewModel state machine itself is
 * pinned by QuickAddViewModelTest (PR-1); here the card states
 * are: thinking (field free, Save no-op), created with a
 * conflict pill + cap count, cap done, guest, guardrail inline,
 * simple refinement row, flag-off Saved card verbatim, and the
 * Bengali locale. No Paparazzi golden: goldens can only be
 * recorded with an Android SDK, which this harness does not
 * have — these semantics pins are the CI gate instead.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class QuickAddSectionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun pill(id: String, label: String, context: PillContext) =
        PillOption(ChatPill(id, label), context)

    @Test
    fun `thinking shows understanding and the line, Save no-ops, typing works`() {
        var text by mutableStateOf("")
        var submits = 0
        composeRule.setContent {
            QuickAddContent(
                state = QuickAddUiState(
                    phase = QuickAddPhase.THINKING,
                    thinkingText = "কাল সকাল ৯টায় মাকে কল",
                    engineV2 = true
                ),
                text = text,
                onTextChange = { text = it },
                onSubmit = { submits++; true },
                placeholder = "Add a task for today…"
            )
        }
        composeRule.onNodeWithTag("quick_add_thinking_card")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Understanding…").assertIsDisplayed()
        composeRule.onNodeWithText("কাল সকাল ৯টায় মাকে কল")
            .assertIsDisplayed()
        // Q9: the next line can be typed while thinking…
        composeRule.onNodeWithTag("quick_add_field")
            .performTextInput("বাজার")
        assertEquals("বাজার", text)
        // …but Save no-ops: no double submit, the line stays.
        composeRule.onNodeWithTag("quick_add_save_button").performClick()
        assertEquals(0, submits)
        assertEquals("বাজার", text)
    }

    @Test
    fun `created card shows reply row conflict pill undo and cap`() {
        var pillTaps = 0
        var undoTaps = 0
        var dismissTaps = 0
        var openedTaskId: String? = null
        composeRule.setContent {
            QuickAddContent(
                state = QuickAddUiState(
                    phase = QuickAddPhase.RESULT,
                    replyText = "যোগ করেছি।",
                    turnItems = listOf(
                        TurnItem(
                            TurnItemKind.TASK, "t9", "মাকে কল",
                            // Fri, Dec 25 2026, 9:00 AM local.
                            java.util.Calendar.getInstance().apply {
                                set(2026, 11, 25, 9, 0, 0)
                                set(java.util.Calendar.MILLISECOND, 0)
                            }.timeInMillis
                        )
                    ),
                    pills = listOf(
                        pill(
                            "move",
                            "Move to 9:30 AM",
                            PillContext.KeepAsTask("x")
                        )
                    ),
                    hasUndo = true,
                    capRemaining = 4,
                    engineV2 = true
                ),
                text = "",
                onTextChange = {},
                onSubmit = { true },
                placeholder = "Add a task for today…",
                onPillTap = { _, _ -> pillTaps++ },
                onUndoTap = { undoTaps++ },
                onDismiss = { dismissTaps++ },
                onOpenTask = { openedTaskId = it }
            )
        }
        composeRule.onNodeWithText("যোগ করেছি।").assertIsDisplayed()
        // Chat UX PR-2: thin row — title, muted time, chevron,
        // teal bar; tapping the row opens the task.
        composeRule.onNodeWithText("মাকে কল").assertIsDisplayed()
        // Inside the row's merged clickable semantics: unmerged.
        composeRule.onNodeWithTag(
            "chat_turn_item_time", useUnmergedTree = true
        ).assertExists()
        composeRule.onNodeWithTag(
            "chat_turn_item_chevron", useUnmergedTree = true
        ).assertExists()
        composeRule.onNodeWithTag("chat_engine_card_teal_bar")
            .assertExists()
        composeRule.onNodeWithTag("chat_turn_item_row").performClick()
        assertEquals("t9", openedTaskId)
        composeRule.onNodeWithText("4 chat answers left today")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Move to 9:30 AM").performClick()
        assertEquals(1, pillTaps)
        composeRule.onNodeWithTag("chat_engine_undo_button").performClick()
        assertEquals(1, undoTaps)
        composeRule.onNodeWithTag("chat_engine_dismiss_button")
            .performClick()
        assertEquals(1, dismissTaps)
    }

    @Test
    fun `cap done card keeps keep-as-task and rewarded pills`() {
        composeRule.setContent {
            QuickAddContent(
                state = QuickAddUiState(
                    phase = QuickAddPhase.RESULT,
                    replyText = "Today's free answers are done",
                    pills = listOf(
                        pill(
                            "keep",
                            "Keep as task",
                            PillContext.KeepAsTask("কাল মাকে কল")
                        ),
                        pill("rewarded", "+1 answer", PillContext.Rewarded)
                    ),
                    capRemaining = 0,
                    engineV2 = true
                ),
                text = "",
                onTextChange = {},
                onSubmit = { true },
                placeholder = "Task title…"
            )
        }
        composeRule.onNodeWithText("Keep as task").assertIsDisplayed()
        composeRule.onNodeWithText("+1 answer").assertIsDisplayed()
        composeRule.onNodeWithText("0 chat answers left today")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("chat_engine_undo_button")
            .assertDoesNotExist()
    }

    @Test
    fun `guest card shows sign-in and keep-as-task, no cap line`() {
        composeRule.setContent {
            QuickAddContent(
                state = QuickAddUiState(
                    phase = QuickAddPhase.RESULT,
                    replyText = "Sign in to add this with the time understood",
                    pills = listOf(
                        pill("signin", "Sign in", PillContext.SignIn),
                        pill(
                            "keep",
                            "Keep as task",
                            PillContext.KeepAsTask("কাল মাকে কল")
                        )
                    ),
                    engineV2 = true
                ),
                text = "",
                onTextChange = {},
                onSubmit = { true },
                placeholder = "Task title…"
            )
        }
        composeRule.onNodeWithText("Sign in").assertIsDisplayed()
        composeRule.onNodeWithText("Keep as task").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_engine_cap_remaining")
            .assertDoesNotExist()
    }

    @Test
    fun `guardrail refusal answers inline flag off, no saved card`() {
        composeRule.setContent {
            QuickAddContent(
                state = QuickAddUiState(
                    phase = QuickAddPhase.RESULT,
                    replyText = "Kaan Pete Roi 09612-119911 · 999 · US 988",
                    engineV2 = false
                ),
                text = "",
                onTextChange = {},
                onSubmit = { true },
                placeholder = "Add a task for today…"
            )
        }
        composeRule.onNodeWithText(
            "09612-119911",
            substring = true
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("quick_add_saved_card")
            .assertDoesNotExist()
        composeRule.onNodeWithTag("chat_engine_undo_button")
            .assertDoesNotExist()
    }

    @Test
    fun `flag off result is todays Saved card verbatim`() {
        var dismissTaps = 0
        composeRule.setContent {
            QuickAddContent(
                state = QuickAddUiState(
                    phase = QuickAddPhase.RESULT,
                    createdTask = TaskEntity(
                        id = "t1",
                        userId = "u1",
                        title = "বাজার",
                        dueDateEpochMillis = TaskRepository.NO_DUE_DATE
                    ),
                    engineV2 = false
                ),
                text = "",
                onTextChange = {},
                onSubmit = { true },
                placeholder = "Task title…",
                onDismiss = { dismissTaps++ }
            )
        }
        composeRule.onNodeWithTag("quick_add_saved_card")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Saved: বাজার").assertIsDisplayed()
        composeRule.onNodeWithText("Set due date").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_engine_card").assertDoesNotExist()
        composeRule.onNodeWithTag("chat_engine_cap_remaining")
            .assertDoesNotExist()
        composeRule.onNodeWithText("Done").performClick()
        assertEquals(1, dismissTaps)
    }

    @Test
    fun `simple result keeps refinement row and undo, no cap line`() {
        composeRule.setContent {
            QuickAddContent(
                state = QuickAddUiState(
                    phase = QuickAddPhase.RESULT,
                    replyText = "Added.",
                    turnItems = listOf(
                        TurnItem(TurnItemKind.TASK, "t1", "বাজার", null)
                    ),
                    hasUndo = true,
                    createdTask = TaskEntity(
                        id = "t1",
                        userId = "u1",
                        title = "বাজার",
                        dueDateEpochMillis = TaskRepository.NO_DUE_DATE
                    ),
                    engineV2 = true
                ),
                text = "",
                onTextChange = {},
                onSubmit = { true },
                placeholder = "Task title…"
            )
        }
        composeRule.onNodeWithText("Added.").assertIsDisplayed()
        composeRule.onNodeWithText("বাজার").assertIsDisplayed()
        // Q6: date/priority refinement stays for simple creates.
        composeRule.onNodeWithText("Set due date").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_engine_undo_button")
            .assertIsDisplayed()
        // Simple turns never mention cap (§6.2).
        composeRule.onNodeWithTag("chat_engine_cap_remaining")
            .assertDoesNotExist()
        composeRule.onNodeWithTag("quick_add_saved_card")
            .assertDoesNotExist()
    }

    @Test
    fun `accepted submit clears the field, empty submit hints`() {
        var text by mutableStateOf("বাজার")
        var submits = 0
        var emptyHints = 0
        composeRule.setContent {
            QuickAddContent(
                state = QuickAddUiState(engineV2 = true),
                text = text,
                onTextChange = { text = it },
                onSubmit = { submits++; true },
                placeholder = "Task title…",
                onEmptySubmit = { emptyHints++ }
            )
        }
        composeRule.onNodeWithTag("quick_add_save_button").performClick()
        assertEquals(1, submits)
        assertEquals("", text)
        // Empty Save: hint swap, no submit (D5, always-teal Save).
        composeRule.onNodeWithTag("quick_add_save_button").performClick()
        assertEquals(1, submits)
        assertEquals(1, emptyHints)
    }

    @Test
    fun `bengali locale renders thinking and cap in Bengali`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(
            context,
            SettingsPreferences.LANGUAGE_BENGALI
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides bnContext) {
                QuickAddContent(
                    state = QuickAddUiState(
                        phase = QuickAddPhase.RESULT,
                        replyText = "যোগ করেছি।",
                        turnItems = listOf(
                            TurnItem(
                                TurnItemKind.TASK, "t1", "মাকে কল", null
                            )
                        ),
                        hasUndo = true,
                        capRemaining = 4,
                        engineV2 = true
                    ),
                    text = "",
                    onTextChange = {},
                    onSubmit = { true },
                    placeholder = "টাস্কের শিরোনাম…"
                )
            }
        }
        // Digit shape follows the locale formatter; pin the words.
        composeRule.onNodeWithText("উত্তর বাকি", substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun `bengali locale thinking card says bujhchhi`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(
            context,
            SettingsPreferences.LANGUAGE_BENGALI
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides bnContext) {
                QuickAddContent(
                    state = QuickAddUiState(
                        phase = QuickAddPhase.THINKING,
                        thinkingText = "কাল সকাল ৯টায় মাকে কল",
                        engineV2 = true
                    ),
                    text = "",
                    onTextChange = {},
                    onSubmit = { true },
                    placeholder = "আজকের জন্য একটি টাস্ক যোগ করো…"
                )
            }
        }
        composeRule.onNodeWithText("বুঝছি…").assertIsDisplayed()
        composeRule.onNodeWithText("কাল সকাল ৯টায় মাকে কল")
            .assertIsDisplayed()
    }
}
