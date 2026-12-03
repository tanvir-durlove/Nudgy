package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.GroupEntity
import com.nextgentool.nudgy.data.local.entity.GroupMemberEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.GroupRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.ui.navigation.NudgyRoute
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.ui.viewmodel.SearchViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Step 2a — the global search screen shell (S6-4): the query field
 * plus the four grouped sections from the prototype (Tasks /
 * Schedules / Notes / Groups), each with an honest empty state.
 *
 * Step 2b — the Tasks section is wired to the real SearchViewModel
 * (Room LIKE results). The screen takes an explicit ViewModel here —
 * the default hiltViewModel() has no Hilt in a unit test. The
 * ViewModel is built inside each test (never in setUp — the init
 * coroutines need the test Main), lives in a ViewModelStore cleared
 * BEFORE the database closes, and in-flight Room IO is drained first
 * (S4-1 round 7). groupAuth is null, so the init launches nothing.
 * Seeding uses runBlocking on the repository (the S6-3-proven shape:
 * test thread + Dispatchers.IO, no viewModelScope, no Main pump).
 *
 * Harness rules, all proven in this repo — do NOT "fix" them:
 * - NO performScrollTo(): it hangs the test worker on this harness
 *   (OnboardingScreenTest KDoc, runs 851/852). The screen is a plain
 *   Column with verticalScroll, so every section composes and
 *   assertExists works without scrolling.
 * - Text is read the PlanScreenTest way: fetchSemanticsNode() is a
 *   rule MEMBER (not a top-level import) and the text is matched by
 *   containment on SemanticsProperties.Text.
 * - Result rows are awaited with waitUntil (see waitForRow), NOT
 *   waitForIdle(): the Room LIKE results stream in on Dispatchers.IO
 *   and waitForIdle does not wait for background IO, so a row can
 *   still be missing when it returns — the step-2c PR run lost three
 *   row assertions that way (schedule, note, task). The waitUntil
 *   condition touches the Compose tree itself (the PlanScreenTest
 *   rule: a waitUntil whose condition never touches the tree does
 *   not pump the looper).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SearchScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var repository: TaskRepository
    private val store = ViewModelStore()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = TaskRepository(context, db)
    }

    @After
    fun tearDown() {
        store.clear()
        Thread.sleep(500)
        db.close()
    }

    private fun setSearchContent() {
        val viewModel = SearchViewModel(repository).also { store.put("search", it) }
        composeRule.setContent {
            NudgyTheme {
                SearchScreen(viewModel = viewModel, onBackClick = {})
            }
        }
    }

    /**
     * Step 2c — the fully wired ViewModel (schedules + notes +
     * groups). The step-2b tests keep the task-only build above,
     * which still passes unchanged.
     */
    private fun setWiredSearchContent() {
        val viewModel = SearchViewModel(
            repository,
            calendarRepository = CalendarRepository(context, db),
            groupRepository = GroupRepository(context, db)
        ).also { store.put("search-wired", it) }
        composeRule.setContent {
            NudgyTheme {
                SearchScreen(viewModel = viewModel, onBackClick = {})
            }
        }
    }

    /**
     * Design fix 26 (NV-5 lock-in) — same wired build, but with an
     * onScheduleClick callback so the tap can be observed. The
     * ViewModel is built inside the test (never in setUp — the init
     * coroutines need the test Main).
     */
    private fun setWiredSearchContentWithScheduleClick(
        onScheduleClick: (CalendarEventEntity) -> Unit
    ) {
        val viewModel = SearchViewModel(
            repository,
            calendarRepository = CalendarRepository(context, db),
            groupRepository = GroupRepository(context, db)
        ).also { store.put("search-wired-schedule", it) }
        composeRule.setContent {
            NudgyTheme {
                SearchScreen(
                    viewModel = viewModel,
                    onBackClick = {},
                    onScheduleClick = onScheduleClick
                )
            }
        }
    }

    /** The PlanScreenTest text-reading pattern (member call). */
    private fun nodeText(tag: String): String {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        return node.config[SemanticsProperties.Text].toString()
    }

    /**
     * Step 2c fix round — wait for a result row to appear instead of
     * waitForIdle(): the Room LIKE results stream in on
     * Dispatchers.IO and waitForIdle does not wait for background IO,
     * so a row can still be missing when it returns (the step-2c PR
     * run lost three row assertions that way). The condition polls the
     * tree itself, so the looper pumps (PlanScreenTest rule).
     */
    private fun waitForRow(tag: String) {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `search screen shows all four grouped sections with type-to-search empty states`() {
        setSearchContent()

        // assertExists (not assertIsDisplayed): the last section can
        // sit below the fold in the test viewport, and assertIsDisplayed
        // fails for below-fold items on this harness.
        composeRule.onNodeWithTag("search_screen").assertExists()
        composeRule.onNodeWithTag("search_field").assertExists()
        listOf("tasks", "schedules", "notes", "groups").forEach { group ->
            composeRule.onNodeWithTag("search_section_$group").assertExists()
            assertTrue(
                "empty state for $group should invite typing, was: " +
                    nodeText("search_empty_$group"),
                nodeText("search_empty_$group").contains("Type to search")
            )
        }
    }

    /**
     * Sprint 7 — the backbar ("Search") + the field with the
     * prototype's placeholder verbatim + all four section headers.
     */
    @Test
    fun `backbar and field match the prototype`() {
        setSearchContent()

        composeRule.onNodeWithTag("search_backbar").assertExists()
        composeRule.onNodeWithText("Search").assertExists()
        composeRule.onNodeWithText("Search tasks, schedules, notes, groups…").assertExists()
        listOf("tasks", "schedules", "notes", "groups").forEach { group ->
            composeRule.onNodeWithTag("search_section_$group").assertExists()
        }
    }

    /**
     * Sprint 7 — when a non-blank query matches NOTHING anywhere, the
     * prototype's single centered sentence replaces the four
     * per-section "No results" (the sections hide).
     */
    @Test
    fun `typing a query with no matches anywhere shows the prototype empty sentence`() {
        setSearchContent()

        composeRule.onNodeWithTag("search_field").performTextInput("buy")
        // The database is empty — so the global empty state appears
        // and no invented row appears.
        waitForRow("search_empty_all")
        composeRule.onNodeWithTag("search_empty_all").assertExists()
        assertTrue(
            "global empty state should use the prototype sentence, was: " +
                nodeText("search_empty_all"),
            nodeText("search_empty_all").contains("Nothing matches")
        )
        listOf("tasks", "schedules", "notes", "groups").forEach { group ->
            composeRule.onNodeWithTag("search_section_$group").assertDoesNotExist()
            composeRule.onNodeWithTag("search_empty_$group").assertDoesNotExist()
        }
    }

    @Test
    fun `typing a matching query renders the task result row`() {
        val task = runBlocking {
            repository.createTask(
                userId = repository.currentUserId(),
                title = "Buy groceries",
                description = "Weekly shop at the market"
            )
        }
        setSearchContent()

        composeRule.onNodeWithTag("search_field").performTextInput("buy")
        waitForRow("search_result_task_${task.id}")

        composeRule.onNodeWithTag("search_result_task_${task.id}").assertExists()
        assertTrue(
            "result row should show the task title, was: " +
                nodeText("search_result_task_${task.id}"),
            nodeText("search_result_task_${task.id}").contains("Buy groceries")
        )
        // A real result replaces the Tasks empty state; the other
        // three sections still report no results.
        composeRule.onNodeWithTag("search_empty_tasks").assertDoesNotExist()
        assertTrue(
            "schedules empty state should report no results, was: " +
                nodeText("search_empty_schedules"),
            nodeText("search_empty_schedules").contains("No results")
        )
    }

    /**
     * Sprint 7 — a task row shows the due meta ("Today · …"): the
     * seeded task is due now, so the meta names today.
     */
    @Test
    fun `task result row shows the due meta`() {
        val task = runBlocking {
            repository.createTask(
                userId = repository.currentUserId(),
                title = "Buy groceries",
                description = "Weekly shop at the market"
            )
        }
        setSearchContent()

        composeRule.onNodeWithTag("search_field").performTextInput("buy")
        waitForRow("search_result_task_${task.id}")

        assertTrue(
            "task row meta should name today, was: " +
                nodeText("search_result_task_${task.id}"),
            nodeText("search_result_task_${task.id}").contains("Today")
        )
    }

    // ---- Design fix 18: task meta "Project:" (S3) ----

    /**
     * Design fix 18 (S3) — a due task in a project shows the
     * prototype's meta verbatim: "Today · 10:30 AM · Project: Home".
     * The row renders first with the bare due meta; the project name
     * streams in from the ViewModel (the group-meta waitUntil
     * pattern), so the assertion waits for the segment.
     */
    @Test
    fun `task result row shows the project segment with a due date`() {
        val task = runBlocking {
            val project = repository.createProject(
                repository.currentUserId(),
                "Home",
                "#0F766E"
            )
            repository.createTask(
                userId = repository.currentUserId(),
                title = "Buy groceries",
                description = "Weekly shop at the market",
                projectId = project.id
            )
        }
        setSearchContent()

        composeRule.onNodeWithTag("search_field").performTextInput("buy")
        waitForRow("search_result_task_${task.id}")
        composeRule.waitUntil(timeoutMillis = 10_000) {
            nodeText("search_result_task_${task.id}").contains("Project: Home")
        }

        assertTrue(
            "task row meta should name the project, was: " +
                nodeText("search_result_task_${task.id}"),
            nodeText("search_result_task_${task.id}").contains("Project: Home")
        )
        assertTrue(
            "task row meta should keep the due shape, was: " +
                nodeText("search_result_task_${task.id}"),
            nodeText("search_result_task_${task.id}").contains("Today ·")
        )
    }

    /**
     * Design fix 18 (S3) — a task with no due date but a project
     * shows just the "Project: Home" segment (the project wins over
     * the description fallback).
     */
    @Test
    fun `task result row shows only the project segment without a due date`() {
        val task = runBlocking {
            val project = repository.createProject(
                repository.currentUserId(),
                "Home",
                "#0F766E"
            )
            repository.createTask(
                userId = repository.currentUserId(),
                title = "Buy groceries",
                description = "Weekly shop at the market",
                dueEpochMillis = TaskRepository.NO_DUE_DATE,
                projectId = project.id
            )
        }
        setSearchContent()

        composeRule.onNodeWithTag("search_field").performTextInput("buy")
        waitForRow("search_result_task_${task.id}")
        composeRule.waitUntil(timeoutMillis = 10_000) {
            nodeText("search_result_task_${task.id}").contains("Project: Home")
        }

        assertTrue(
            "task row meta should be the project segment, was: " +
                nodeText("search_result_task_${task.id}"),
            nodeText("search_result_task_${task.id}").contains("Project: Home")
        )
        assertFalse(
            "task row meta should not fall back to the description, was: " +
                nodeText("search_result_task_${task.id}"),
            nodeText("search_result_task_${task.id}").contains("Weekly shop")
        )
    }

    /**
     * Design fix 18 (S3) — a task whose projectId names no project
     * shows no "Project:" segment at all (never an invented name).
     */
    @Test
    fun `task result row shows no project segment for an orphaned project id`() {
        val task = runBlocking {
            repository.createTask(
                userId = repository.currentUserId(),
                title = "Buy groceries",
                description = "Weekly shop at the market",
                projectId = "no-such-project"
            )
        }
        setSearchContent()

        composeRule.onNodeWithTag("search_field").performTextInput("buy")
        waitForRow("search_result_task_${task.id}")

        assertFalse(
            "orphaned project id should show no Project segment, was: " +
                nodeText("search_result_task_${task.id}"),
            nodeText("search_result_task_${task.id}").contains("Project:")
        )
        assertTrue(
            "task row meta should keep the due shape, was: " +
                nodeText("search_result_task_${task.id}"),
            nodeText("search_result_task_${task.id}").contains("Today")
        )
    }

    @Test
    fun `search route resolves from its string`() {
        assertEquals(NudgyRoute.Search, NudgyRoute.fromRoute("search"))
        assertTrue(NudgyRoute.all.contains(NudgyRoute.Search))
    }

    // ---- Sprint 6-4, step 2c: schedules, notes, groups ----

    @Test
    fun `typing a matching query renders the schedule result row`() {
        runBlocking {
            db.calendarDao().insertEvent(
                CalendarEventEntity(
                    id = "event-1",
                    userId = repository.currentUserId(),
                    title = "Dentist appointment",
                    startEpochMillis = 1_700_000_000_000,
                    endEpochMillis = 1_700_000_600_000,
                    locationOrLink = "City Dental Clinic"
                )
            )
        }
        setWiredSearchContent()

        composeRule.onNodeWithTag("search_field").performTextInput("dentist")
        waitForRow("search_result_schedule_event-1")

        composeRule.onNodeWithTag("search_result_schedule_event-1").assertExists()
        assertTrue(
            "result row should show the event title, was: " +
                nodeText("search_result_schedule_event-1"),
            nodeText("search_result_schedule_event-1").contains("Dentist appointment")
        )
        // Design fix 18 (S6 lock-in) — the location is in the meta,
        // not just stored on the entity.
        assertTrue(
            "schedule row meta should show the location, was: " +
                nodeText("search_result_schedule_event-1"),
            nodeText("search_result_schedule_event-1").contains("City Dental Clinic")
        )
        // A real result replaces the Schedules empty state.
        composeRule.onNodeWithTag("search_empty_schedules").assertDoesNotExist()
    }

    /**
     * Design fix 26 (NV-5 lock-in) — tapping a schedule result fires
     * onScheduleClick with the event (S6-4 step 2f: the NavHost opens
     * that event's edit dialog on Calendar). No production change.
     * The row tag lives on the clickable itself (SearchResultCard
     * KDoc), so the tag node carries the OnClick action — no merged
     * node to hunt (the fix-24 case, in reverse).
     */
    @Test
    fun `tapping a schedule result fires onScheduleClick with the event`() {
        runBlocking {
            db.calendarDao().insertEvent(
                CalendarEventEntity(
                    id = "event-1",
                    userId = repository.currentUserId(),
                    title = "Dentist appointment",
                    startEpochMillis = 1_700_000_000_000,
                    endEpochMillis = 1_700_000_600_000,
                    locationOrLink = "City Dental Clinic"
                )
            )
        }
        var clicked: CalendarEventEntity? = null
        setWiredSearchContentWithScheduleClick(onScheduleClick = { clicked = it })

        composeRule.onNodeWithTag("search_field").performTextInput("dentist")
        waitForRow("search_result_schedule_event-1")

        composeRule.onNodeWithTag("search_result_schedule_event-1")
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals("event-1", clicked?.id)
    }

    /**
     * Design fix 18 (S6 lock-in) — a Google event with no location
     * shows "Google Calendar" in the meta (the searchScheduleMeta
     * fallback, verified — not a new production change).
     */
    @Test
    fun `google event without a location shows Google Calendar in the meta`() {
        runBlocking {
            db.calendarDao().insertEvent(
                CalendarEventEntity(
                    id = "event-google",
                    userId = repository.currentUserId(),
                    title = "Team standup",
                    startEpochMillis = 1_700_000_000_000,
                    endEpochMillis = 1_700_000_600_000,
                    locationOrLink = null,
                    isFromGoogleCalendar = true
                )
            )
        }
        setWiredSearchContent()

        composeRule.onNodeWithTag("search_field").performTextInput("standup")
        waitForRow("search_result_schedule_event-google")

        composeRule.onNodeWithTag("search_result_schedule_event-google").assertExists()
        assertTrue(
            "google event meta should name Google Calendar, was: " +
                nodeText("search_result_schedule_event-google"),
            nodeText("search_result_schedule_event-google").contains("Google Calendar")
        )
    }

    @Test
    fun `typing a description-only query renders the note result row`() {
        val task = runBlocking {
            repository.createTask(
                userId = repository.currentUserId(),
                title = "Buy groceries",
                description = "Weekly shop at the market"
            )
        }
        setWiredSearchContent()

        // "market" matches only the description — the note row shows
        // it as its own group, and the Tasks group shows it too.
        composeRule.onNodeWithTag("search_field").performTextInput("market")
        waitForRow("search_result_note_${task.id}")

        composeRule.onNodeWithTag("search_result_note_${task.id}").assertExists()
        assertTrue(
            "note row should show the matching description, was: " +
                nodeText("search_result_note_${task.id}"),
            nodeText("search_result_note_${task.id}").contains("Weekly shop at the market")
        )
        // Design fix 18 (S4) — the prototype's note row: the title
        // is `Note on “<task title>”` and the meta is the description
        // in curly quotes (the old bare-description assertion above
        // still holds — the quotes wrap it, they don't replace it).
        assertTrue(
            "note row title should name the task, was: " +
                nodeText("search_result_note_${task.id}"),
            nodeText("search_result_note_${task.id}").contains("Note on “Buy groceries”")
        )
        assertTrue(
            "note row meta should quote the description, was: " +
                nodeText("search_result_note_${task.id}"),
            nodeText("search_result_note_${task.id}").contains("“Weekly shop at the market”")
        )
        composeRule.onNodeWithTag("search_result_task_${task.id}").assertExists()
        composeRule.onNodeWithTag("search_empty_notes").assertDoesNotExist()
    }

    @Test
    fun `typing a title-only query leaves the notes section empty`() {
        val task = runBlocking {
            repository.createTask(
                userId = repository.currentUserId(),
                title = "Buy groceries",
                description = "Weekly shop at the market"
            )
        }
        setWiredSearchContent()

        // "groceries" matches only the title — the Tasks group shows
        // the row, the Notes group honestly reports no results.
        composeRule.onNodeWithTag("search_field").performTextInput("groceries")
        waitForRow("search_result_task_${task.id}")

        composeRule.onNodeWithTag("search_result_task_${task.id}").assertExists()
        assertTrue(
            "notes empty state should report no results, was: " +
                nodeText("search_empty_notes"),
            nodeText("search_empty_notes").contains("No results")
        )
    }

    @Test
    fun `typing a matching query renders the group result row`() {
        runBlocking {
            db.groupDao().insertGroup(
                GroupEntity(
                    groupId = "g1",
                    name = "Weekend Runners",
                    code = "RUN123",
                    creatorUid = repository.currentUserId()
                )
            )
        }
        setWiredSearchContent()

        composeRule.onNodeWithTag("search_field").performTextInput("runners")
        waitForRow("search_result_group_g1")

        composeRule.onNodeWithTag("search_result_group_g1").assertExists()
        assertTrue(
            "result row should show the group name, was: " +
                nodeText("search_result_group_g1"),
            nodeText("search_result_group_g1").contains("Weekend Runners")
        )
        // A real result replaces the Groups empty state.
        composeRule.onNodeWithTag("search_empty_groups").assertDoesNotExist()
    }

    // ---- Design fix 3: landing samples + group meta ----

    @Test
    fun `blank query shows sample rows from real data`() {
        val task = runBlocking {
            repository.createTask(
                userId = repository.currentUserId(),
                title = "Buy groceries",
                description = "Weekly shop at the market"
            )
        }
        setSearchContent()

        // The sample task lands in Tasks — and its description lands
        // in Notes too; the sections with no data keep "Type to search".
        waitForRow("search_result_task_${task.id}")
        waitForRow("search_result_note_${task.id}")
        composeRule.onNodeWithTag("search_result_task_${task.id}").assertExists()
        assertTrue(
            "task row should show the sample title, was: " +
                nodeText("search_result_task_${task.id}"),
            nodeText("search_result_task_${task.id}").contains("Buy groceries")
        )
        composeRule.onNodeWithTag("search_result_note_${task.id}").assertExists()
        assertTrue(
            "schedules empty state should invite typing, was: " +
                nodeText("search_empty_schedules"),
            nodeText("search_empty_schedules").contains("Type to search")
        )
        assertTrue(
            "groups empty state should invite typing, was: " +
                nodeText("search_empty_groups"),
            nodeText("search_empty_groups").contains("Type to search")
        )
    }

    @Test
    fun `blank query group row shows member and open-task counts`() {
        runBlocking {
            val uid = repository.currentUserId()
            db.groupDao().insertGroup(
                GroupEntity(
                    groupId = "g1",
                    name = "Family",
                    code = "FAM001",
                    creatorUid = uid
                )
            )
            db.groupMemberDao().insertMembers(
                listOf(
                    GroupMemberEntity(groupId = "g1", uid = "u1", displayName = "A"),
                    GroupMemberEntity(groupId = "g1", uid = "u2", displayName = "B")
                )
            )
            db.taskDao().insertTask(TaskEntity(userId = uid, title = "Open 1", groupId = "g1"))
            db.taskDao().insertTask(TaskEntity(userId = uid, title = "Open 2", groupId = "g1"))
            db.taskDao().insertTask(
                TaskEntity(userId = uid, title = "Done 1", groupId = "g1", isCompleted = true)
            )
        }
        setWiredSearchContent()

        waitForRow("search_result_group_g1")
        // The row renders first with the bare "Group" meta; the counts
        // stream in from the ViewModel and the row recomposes.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            nodeText("search_result_group_g1").contains("2 members")
        }
        assertTrue(
            "group row meta should carry honest counts, was: " +
                nodeText("search_result_group_g1"),
            nodeText("search_result_group_g1")
                .contains("Group · 2 members · 2 open tasks")
        )
    }
}
