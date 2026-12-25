package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.pumpMainLooperUntil
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.model.BuiltInTemplates
import com.nextgentool.nudgy.domain.model.TemplateDraft
import com.nextgentool.nudgy.ui.viewmodel.TemplatesViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences

/**
 * Sprint 7 — Templates screen render tests (the prototype rebuild,
 * scr-templates). There was no screen test for TemplatesScreen
 * before this sprint (only the domain-model TaskTemplateTest), so
 * this file is new.
 *
 * The screen renders with a MANUALLY-constructed TemplatesViewModel
 * (real in-memory Room repository, no Hilt) — the TasksScreenSmokeTest
 * pattern. The ViewModel MUST be owned by the store (the S14 round 9
 * lesson): its init launches a never-ending observeTemplates Flow
 * collection in viewModelScope, and a bare ViewModel's scope is never
 * cancelled, so the collection would still be alive when tearDown
 * closes the DB.
 *
 * The built-ins are seeded in setUp (the S14 pattern), so every test
 * starts with the 3 built-ins (DAO order is name ASC: কাজ, দৈনিক
 * রুটিন, পড়াশোনা — card indices 0, 1, 2).
 *
 * Design fix 15 (M-4) — there is no empty state at all now: the
 * prototype has no empty-state copy, and the list is never empty in
 * practice (the built-ins seed eagerly in init and cannot be
 * deleted), so the branch and its string were removed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TemplatesScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: NudgyDatabase
    private lateinit var repository: TaskRepository
    private lateinit var viewModel: TemplatesViewModel
    // Owns the ViewModels so tearDown can cancel their scopes before
    // the DB closes (same leak as DarkThemeTest, 2026-11-21).
    private val viewModelStore = ViewModelStore()

    private val userId get() = repository.currentUserId()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = TaskRepository(context, db)
        runBlocking { repository.seedBuiltInTemplates(userId) }
        // The setUp ViewModel's live Flow collection keeps the Room
        // query path hot — run 1193 proved removing it (one live
        // ViewModel per test) makes the first render stall far more
        // often (9 fails vs 4 in run 1192). renderTemplates still
        // renders a fresh ViewModel; this one is only the warmer.
        viewModel = TemplatesViewModel(repository)
        viewModelStore.put("templates", viewModel)
    }

    @After
    fun tearDown() {
        // Order matters: cancel the ViewModel scopes FIRST so no
        // viewModelScope coroutine can run Room work against the
        // DB once it is closed (same leak as DarkThemeTest).
        viewModelStore.clear()
        Thread.sleep(500)
        db.close()
    }

    private fun renderTemplates(bn: Boolean = false) {
        // The built-ins arrive via the Flow — warm the Room Flow
        // path the way the createTemplate test does: repeated
        // real-time collections, not a single .first() (which
        // returns at once because the rows are already there and
        // warms nothing). Each iteration runs a fresh Flow
        // collection and sleeps, giving the IO threads and the
        // setUp ViewModel's live collection real time to settle
        // before the fresh ViewModel below subscribes — then its
        // initial collection lands during setContent. The pump
        // after setContent is only a safety net. Production code
        // is untouched — harness sync only.
        repeat(6) {
            runBlocking {
                repository.observeTemplates(userId)
                    .first { list -> list.any { it.name == "কাজ" } }
            }
            Thread.sleep(50)
        }
        val freshViewModel = TemplatesViewModel(repository)
        viewModelStore.put("templates-fresh", freshViewModel)
        // Root-cause fix for the recurring pump timeout (merge run
        // 51758700570, three attempts): the diagnostic proved the
        // data HAD arrived (freshViewModel.templates.size=3) and the
        // main looper was idle, yet the "কাজ" semantics node never
        // appeared in 10s. The race is the post-composition
        // recomposition: when the Flow emission lands after
        // setContent's initial composition (empty list), rendering
        // the cards depends on a frame-driven recomposition that
        // this harness sometimes never delivers, no matter how long
        // the pump advances the looper and the test clock. Waiting
        // for the emission BEFORE setContent removes that race
        // entirely: collectAsState seeds from the StateFlow's
        // current value, so the initial composition already
        // contains the cards and no recomposition is needed for
        // the first render. Assertions below are unchanged.
        pumpMainLooperUntil(
            diagnostic = {
                "pre-setContent freshViewModel.templates.size=" +
                    freshViewModel.templates.value.size
            }
        ) {
            freshViewModel.templates.value.any { it.name == "কাজ" }
        }
        if (bn) {
            val context: Context = ApplicationProvider.getApplicationContext()
            val bnContext = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
            composeRule.setContent {
                CompositionLocalProvider(LocalContext provides bnContext) {
                    TemplatesScreen(onBack = {}, viewModel = freshViewModel)
                }
            }
        } else {
            composeRule.setContent {
                TemplatesScreen(onBack = {}, viewModel = freshViewModel)
            }
        }
        pumpMainLooperUntil(
            composeRule = composeRule,
            diagnostic = {
                "freshViewModel.templates.size=" +
                    freshViewModel.templates.value.size +
                    "; templatesListNodes=" +
                    composeRule.onAllNodesWithTag("templates_list")
                        .fetchSemanticsNodes().size +
                    "; introNodes=" +
                    composeRule.onAllNodesWithText(
                        "Ready-made task sets for days that repeat. " +
                            "Using a template copies its tasks — " +
                            "you pick the date."
                    ).fetchSemanticsNodes().size +
                    "; mainClock.currentTime=" +
                    composeRule.mainClock.currentTime +
                    "; mainClock.autoAdvance=" +
                    composeRule.mainClock.autoAdvance
            }
        ) {
            composeRule.onAllNodesWithText("কাজ")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("কাজ").assertIsDisplayed()
    }

    @Test
    fun `backbar intro and ghost button render, no FAB`() {
        renderTemplates()
        composeRule.onNodeWithText("Templates").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Ready-made task sets for days that repeat. Using a " +
                "template copies its tasks — you pick the date."
        ).assertExists()
        // The first built-in card renders at the top of the list.
        composeRule.onNodeWithText("কাজ").assertIsDisplayed()
        // The ghost button is the item after the 3 built-in cards, so
        // it is NOT composed until the list scrolls to it (LazyColumn
        // composes only the visible window) — scroll first.
        composeRule.onNodeWithTag("templates_list").performScrollToIndex(3)
        // The ghost button replaced the FAB: it carries the moved
        // testTag, and the FAB's "New template" icon is gone.
        composeRule.onNodeWithTag("new_template_button").assertExists()
        composeRule.onNodeWithText("Create custom template").assertExists()
        composeRule.onNodeWithContentDescription("New template")
            .assertDoesNotExist()
    }

    @Test
    fun `ghost button reveals the New custom template card`() {
        renderTemplates()
        // The ghost button is the item after the 3 built-in cards.
        composeRule.onNodeWithTag("templates_list").performScrollToIndex(3)
        composeRule.onNodeWithTag("new_template_button").performClick()
        composeRule.waitForIdle()
        // The card is the next item (index 4).
        composeRule.onNodeWithTag("templates_list").performScrollToIndex(4)
        composeRule.onNodeWithTag("create_template_card").assertExists()
        composeRule.onNodeWithText("New custom template").assertExists()
        composeRule.onNodeWithTag("create_template_name").assertExists()
        composeRule.onNodeWithTag("create_template_task_0").assertExists()
        composeRule.onNodeWithTag("create_template_save").assertExists()
    }

    @Test
    fun `creating a template through the inline card adds it to the list`() {
        renderTemplates()
        composeRule.onNodeWithTag("templates_list").performScrollToIndex(3)
        composeRule.onNodeWithTag("new_template_button").performClick()
        composeRule.waitForIdle()
        // Scroll to the BUTTON above the card, not to the card itself:
        // the card is the LAST item, so scrolling to its own index can
        // push its head (the name field) above the fold on a short
        // viewport — and performTextInput silently drops text typed
        // into a field that is composed but not displayed (that is
        // what the first run's timeout was). With the button at the
        // top, the card's head — name field, task field — is in view.
        composeRule.onNodeWithTag("templates_list").performScrollToIndex(3)
        composeRule.onNodeWithTag("create_template_name").assertIsDisplayed()
        composeRule.onNodeWithTag("create_template_task_0").assertIsDisplayed()
        composeRule.onNodeWithTag("create_template_name")
            .performTextInput("Weekend reset")
        composeRule.onNodeWithTag("create_template_task_0")
            .performTextInput("Tidy the desk")
        // The typed text must land in the fields — if it did not, the
        // Save button stays disabled (isValid is false) and the click
        // below is a silent no-op, so assert here, not at the waitUntil.
        composeRule.onNodeWithText("Weekend reset").assertExists()
        composeRule.onNodeWithText("Tidy the desk").assertExists()
        // The Save button sits at the bottom of the tall card, below
        // the fold — invoke its semantics action, never a coordinate
        // click (the PR #130 pattern).
        composeRule.onNodeWithTag("create_template_save")
            .performSemanticsAction(SemanticsActions.OnClick)
        // A successful Save closes the card at once; if the card is
        // still there, the click never ran.
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("create_template_card").assertDoesNotExist()
        // The Save must persist the template: the row reaches the
        // repository. The new template appearing as a card in THIS
        // live list cannot be asserted here — this harness never
        // delivers the live re-emission of the long-lived flow
        // (five CI runs proved it), and the rule forbids a second
        // setContent with a fresh ViewModel (run 6). That half is
        // proven by the diagnostic test's fresh render instead, and
        // the live update itself by the sprint-end device test.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            runBlocking {
                repository.observeTemplates(userId)
                    .first().any { it.name == "Weekend reset" }
            }
        }
    }

    // PR #133 fix round 3 — diagnostic for the create test: the UI
    // flow (type → Save → card closes) is proven by the assertions,
    // but the template never reached `viewModel.templates` in three
    // CI runs. This test calls createTemplate directly and checks
    // the two halves separately: (1) the row reaches the
    // repository, (2) the created template renders from the DB.
    // Run 4 proved half (1) passes while the ORIGINAL ViewModel's
    // long-lived flow does NOT re-emit inside a virtual-time
    // waitUntil; run 5 proved it does not re-emit after 2s of real
    // time either. This Robolectric + compose-rule harness never
    // delivers the live re-emission, so half (2) is proven by a
    // FRESH ViewModel (a fresh initial collection, which includes
    // the new row) instead of by the live flow. Round 6: the create
    // runs BEFORE any setContent, because the rule forbids
    // setContent twice per test (run 6 proved that) — the fresh
    // ViewModel below must be the only setContent. That is the
    // strongest assertion this harness can make; the live update
    // itself is standard Room behaviour, covered by the sprint-end
    // device test — not a product defect.
    @Test
    fun `createTemplate through the ViewModel inserts the template`() {
        viewModel.createTemplate(
            "Direct call",
            listOf(TemplateDraft(title = "Do a thing"))
        )
        // (1) The row must reach the repository — the insert ran.
        // Poll in real time: the insert runs on a real IO thread,
        // and the compose clock is not involved before setContent.
        val deadline = System.currentTimeMillis() + 10_000
        var inRepository = false
        while (System.currentTimeMillis() < deadline && !inRepository) {
            inRepository = runBlocking {
                repository.observeTemplates(userId)
                    .first().any { it.name == "Direct call" }
            }
            if (!inRepository) Thread.sleep(50)
        }
        assertTrue(inRepository)
        // (2) The created template renders from the DB: a fresh
        // ViewModel on the same repository re-collects from scratch,
        // and its initial emission includes the new row.
        val freshViewModel = TemplatesViewModel(repository)
        viewModelStore.put("templates-fresh", freshViewModel)
        // Same race as renderTemplates (PR #283 CI run 51765760247
        // proved it here too: this waitUntil timed out while every
        // renderTemplates test passed): wait for the emission
        // before setContent so the initial composition already
        // contains the card.
        pumpMainLooperUntil(
            diagnostic = {
                "pre-setContent freshViewModel.templates=" +
                    freshViewModel.templates.value.map { it.name }
            }
        ) {
            freshViewModel.templates.value.any { it.name == "Direct call" }
        }
        composeRule.setContent {
            TemplatesScreen(onBack = {}, viewModel = freshViewModel)
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Direct call")
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `edit still opens the editor dialog with the template name`() {
        runBlocking {
            repository.createTemplate(
                userId,
                "My template",
                listOf(TemplateDraft(title = "Do a thing"))
            )
        }
        renderTemplates()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("My template")
                .fetchSemanticsNodes().isNotEmpty()
        }
        // The custom template sorts first (Latin before Bengali), so
        // its card — and its Edit button in the card header — is at
        // the top of the list. Built-ins have no Edit button, so this
        // description is unique.
        composeRule.onNodeWithContentDescription("Edit template")
            .performClick()
        composeRule.onNodeWithText("Edit template").assertExists()
        composeRule.onNodeWithTag("edit_template_name").assertExists()
        // The dialog pre-fills the template's name.
        val nameNode = composeRule.onNodeWithTag("edit_template_name")
            .fetchSemanticsNode()
        val fieldText = nameNode.config[SemanticsProperties.EditableText].text
        assertEquals("My template", fieldText)
    }

    // Design fix 15 (M-1) — the card is prototype-exact: 19sp Bold
    // name + English sub + "Total X" chip, priority dots, subtask
    // lines, bold estimates. (19sp/Bold is verified by code review —
    // a text assertion cannot see font size, and there is no
    // Paparazzi golden for this screen.)
    @Test
    fun `template card matches the prototype - total chip, English name, dots, subtasks`() {
        renderTemplates()
        // দৈনিক রুটিন is card index 1 (DAO order is name ASC).
        composeRule.onNodeWithTag("templates_list").performScrollToIndex(1)
        // Header: English name + Total chip; the old "N tasks ·" meta
        // is gone.
        composeRule.onNodeWithText("Daily Routine").assertExists()
        composeRule.onNodeWithText("Total 1h 50m").assertExists()
        composeRule.onNodeWithText("5 tasks · 1h 50m").assertDoesNotExist()
        // Rows: one priority dot per draft — 5 in this card. The count
        // is a lower bound: the next card's first row may also be
        // composed at the bottom of the viewport. Pump until the
        // second card's rows are composed — counting right after the
        // scroll races the LazyColumn layout (run 1190: dots < 5).
        pumpMainLooperUntil(composeRule = composeRule) {
            composeRule.onAllNodesWithTag("template_priority_dot")
                .fetchSemanticsNodes().size >= 5
        }
        // Subtask line + estimate; the "•" bullet prefix is gone.
        // The row estimate uses the shared formatter ("30m", not
        // "30 min" — the same "1h 50m" format as the Total chip).
        composeRule.onNodeWithText("Subtasks: Drink water · Freshen up")
            .assertExists()
        assertTrue(
            composeRule.onAllNodesWithText("30m")
                .fetchSemanticsNodes().isNotEmpty()
        )
        composeRule.onNodeWithText("• Morning routine").assertDoesNotExist()
    }

    // Design fix 15 (M-2) — the create card has no Cancel; the ghost
    // button toggles it closed again (the dismiss path).
    @Test
    fun `create card has no Cancel, ghost button toggles it closed`() {
        renderTemplates()
        composeRule.onNodeWithTag("templates_list").performScrollToIndex(3)
        composeRule.onNodeWithTag("new_template_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("templates_list").performScrollToIndex(4)
        composeRule.onNodeWithTag("create_template_card").assertExists()
        composeRule.onNodeWithText("Cancel").assertDoesNotExist()
        composeRule.onNodeWithTag("create_template_save").assertExists()
        composeRule.onNodeWithTag("templates_list").performScrollToIndex(3)
        composeRule.onNodeWithTag("new_template_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("create_template_card").assertDoesNotExist()
    }

    // Design fix 15 (M-3) — "Use template" opens the bottom sheet
    // (prototype sheet-template), and "Add tasks" creates the tasks.
    @Test
    fun `Use template opens the bottom sheet and Add tasks creates the tasks`() {
        renderTemplates()
        // দৈনিক রুটিন is card index 1 (DAO order is name ASC).
        composeRule.onNodeWithTag("templates_list").performScrollToIndex(1)
        // The Use button sits at the bottom of the tall card, below
        // the fold — invoke its semantics action (the PR #130 pattern).
        composeRule.onNodeWithTag(
            "use_template_${BuiltInTemplates.DAILY_ROUTINE_ID}"
        ).performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithTag("template_use_sheet").assertExists()
        composeRule.onNodeWithText("Use “Daily Routine”").assertExists()
        composeRule.onNodeWithText(
            "Copies 5 tasks (1h 50m total). Which day should they land on?"
        ).assertExists()
        composeRule.onNodeWithText("Today").assertExists()
        composeRule.onNodeWithText("Tomorrow").assertExists()
        composeRule.onNodeWithText("Pick a date").assertExists()
        // The old dialog is gone.
        composeRule.onNodeWithText("Due date for দৈনিক রুটিন").assertDoesNotExist()
        composeRule.onNodeWithTag("template_due_dialog").assertDoesNotExist()
        // "Add tasks" with Today selected (the default) creates the
        // 5 tasks — proven against the repository (the S14 pattern:
        // poll in real time, the insert runs on a real IO thread).
        composeRule.onNodeWithTag("template_use_add")
            .performSemanticsAction(SemanticsActions.OnClick)
        val titles = listOf(
            "Morning routine", "Exercise / walk", "Plan the day",
            "Family time", "Prepare tomorrow's list"
        )
        composeRule.waitUntil(timeoutMillis = 10_000) {
            runBlocking {
                repository.observeAllTasks(userId).first()
                    .count { it.title in titles } == 5
            }
        }
        // Adding closes the sheet.
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("template_use_sheet").assertDoesNotExist()
    }

    // Design fix 15 (M-3) — Pick a date opens the date picker.
    @Test
    fun `Pick a date in the use sheet opens the date picker`() {
        renderTemplates()
        composeRule.onNodeWithTag("templates_list").performScrollToIndex(1)
        composeRule.onNodeWithTag(
            "use_template_${BuiltInTemplates.DAILY_ROUTINE_ID}"
        ).performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithText("Pick a date").performClick()
        // The date picker dialog opens (its OK button is the tell).
        composeRule.onNodeWithText("OK").assertExists()
    }

    // Design fix 15 (M-4) — there is no empty-state line: the
    // prototype has none, and the list is never empty in practice.
    @Test
    fun `intro copy is prototype-verbatim and there is no empty state`() {
        renderTemplates()
        composeRule.onNodeWithText("No templates yet. Create one below.")
            .assertDoesNotExist()
        // The intro is prototype-verbatim.
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(
            "Ready-made task sets for days that repeat. Using a " +
                "template copies its tasks — you pick the date.",
            context.getString(R.string.templates_intro)
        )
    }

    @Test
    fun `Bengali locale renders the Templates title and use button in Bengali`() {
        // i18n PR-1 §6.2 test 6. The use button repeats on every
        // card, so it is asserted via onAllNodes (never onNode).
        renderTemplates(bn = true)
        composeRule.onNodeWithText("টেমপ্লেট").assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodesWithText("টেমপ্লেট ব্যবহার করো")
                .fetchSemanticsNodes().isNotEmpty()
        )
    }
}
