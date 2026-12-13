package com.nextgentool.nudgy.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.GroupEntity
import com.nextgentool.nudgy.data.local.entity.SharedListCommentEntity
import com.nextgentool.nudgy.data.local.entity.SharedListEntity
import com.nextgentool.nudgy.data.local.entity.SharedListItemEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskCategory
import com.nextgentool.nudgy.data.repository.GroupActivityEntry
import com.nextgentool.nudgy.data.repository.GroupActivityType
import com.nextgentool.nudgy.data.repository.GroupCompletion
import com.nextgentool.nudgy.data.repository.GroupMember
import com.nextgentool.nudgy.data.repository.GroupNotice
import com.nextgentool.nudgy.data.repository.GroupError
import com.nextgentool.nudgy.data.repository.GroupResult
import com.nextgentool.nudgy.domain.startOfDayMillis
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Sprint 5-1 — Groups tab over the v1 screen (spec §4).
 *
 * Renders the pure [GroupsScreen] with hand-built state (no Hilt, no
 * ViewModel): the list (no empty-state card since design fix 19 —
 * the Join card and Create button are the guidance), the guest prompt, the detail
 * (members + placeholder, no group-work UI), the create/join inline
 * cards (Sprint 7 — the sheets are gone), and the deep-link prefill. Compose 1.7 member rules apply:
 * assertExists/assertDoesNotExist are members, never top-level imports.
 *
 * Sprint 5-2 — group tasks (spec §5, feature 31): the same screen
 * with groupTasksEnabled=true — the task rows with the shared
 * completion count, the who-completed dialog, the creator-only
 * Add task/schedule buttons, and the member toggle via the detail
 * sheet. The detail is a scrolling column: below-fold nodes are
 * scrolled to before tapping (performScrollTo) and asserted with
 * assertExists, not assertIsDisplayed.
 *
 * Sprint 5-3 — notices (spec §6, feature 32) + notification tap
 * (feature 34): the same screen with groupNoticesEnabled=true — the
 * notices card (newest first), the creator-only Send notice sheet,
 * and openGroupId opening the detail (the tap entry point).
 *
 * Sprint 5-4 — delete/leave (spec §7, feature 33): the same screen
 * with groupWorkEnabled=true — the creator sees Delete group, members
 * see Leave group; both open a confirm dialog that fires the
 * callback. The buttons are not rendered at all when the flag is off.
 *
 * Sprint 7 — the detail restyle (spec §4, prototype scr-group-detail):
 * backbar with the group name + RolePill, the pinned notice card with
 * the inline send card (the sheet is gone), the tasks seg + .task rows
 * with donechips, the cream invite codebox. The list tests above are
 * untouched.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GroupsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val creator = NudgyUser(uid = "user-1", displayName = "Ayesha", email = "")
    private val memberUser = NudgyUser(uid = "user-2", displayName = "Tanvir", email = "")
    private val guestUser = NudgyUser(uid = "guest", displayName = "", email = "", isGuest = true)

    private fun group(
        id: String = "g-1",
        name: String = "DIU 41",
        code: String = "K7Q2XA",
        creatorUid: String = "user-1"
    ) = GroupEntity(groupId = id, name = name, code = code, creatorUid = creatorUid)

    private val members = listOf(
        GroupMember(uid = "user-1", displayName = "Ayesha"),
        GroupMember(uid = "user-2", displayName = "Tanvir")
    )

    private fun render(
        user: NudgyUser = memberUser,
        groups: List<GroupEntity> = listOf(group()),
        allTasks: List<TaskEntity> = emptyList(),
        allEvents: List<CalendarEventEntity> = emptyList(),
        completions: Map<String, GroupCompletion> = emptyMap(),
        membersOverride: List<GroupMember>? = null,
        groupTasksEnabled: Boolean = false,
        groupNoticesEnabled: Boolean = false,
        groupWorkEnabled: Boolean = false,
        groupAssignEnabled: Boolean = false,
        noticesOverride: List<GroupNotice> = emptyList(),
        activityOverride: List<GroupActivityEntry> = emptyList(),
        sharedListsOverride: List<SharedListEntity> = emptyList(),
        sharedListsFlowOverride: Flow<List<SharedListEntity>>? = null,
        onCreateSharedList: (String, String) -> Unit = { _, _ -> },
        onGetSharedListCounts: suspend (String) -> Pair<Int, Int> = { 0 to 0 },
        sharedListItemsOverride: List<SharedListItemEntity> = emptyList(),
        sharedListItemsFlowOverride: Flow<List<SharedListItemEntity>>? = null,
        onAddSharedListItem: (String, String, String) -> Unit = { _, _, _ -> },
        onToggleSharedListItem: (String, String, SharedListItemEntity) -> Unit = { _, _, _ -> },
        onDeleteSharedListItem: (String, String, String) -> Unit = { _, _, _ -> },
        // Shared lists (micro-task 6): the list delete.
        onDeleteSharedList: (String, String) -> Unit = { _, _ -> },
        initialSelectedSharedList: SharedListEntity? = null,
        // Shared lists (micro-task 5): the item sheet.
        sharedListCommentsOverride: List<SharedListCommentEntity> = emptyList(),
        // Design Batch 3 (D5): per-item comment counts for the row chip.
        sharedListCommentCountsOverride: Map<String, Int> = emptyMap(),
        sharedListCommentsFlowOverride: Flow<List<SharedListCommentEntity>>? = null,
        onAssignSharedListItem: (String, String, String, String?) -> Unit = { _, _, _, _ -> },
        onAddSharedListComment: (String, String, String, String) -> Unit = { _, _, _, _ -> },
        onDeleteSharedListComment: (String, String, String, String) -> Unit = { _, _, _, _ -> },
        initialSheetSharedListItem: SharedListItemEntity? = null,
        onAssignGroupTask: (String, String, String?) -> Unit = { _, _, _ -> },
        onSendNotice: (String, String) -> Unit = { _, _ -> },
        // Design fix 6 — quick-add captures (task + schedule creates).
        onCreateGroupTask: (
            String, String, String?, Long,
            Priority, TaskCategory, Boolean
        ) -> Unit = { _, _, _, _, _, _, _ -> },
        onCreateGroupSchedule: (
            String, String, Long, Long, String?, String
        ) -> Unit = { _, _, _, _, _, _ -> },
        onDeleteGroup: (String) -> Unit = {},
        onLeaveGroup: (String) -> Unit = {},
        onToggleTask: (TaskEntity) -> Unit = {},
        onSignInClick: () -> Unit = {},
        onCreateGroup: suspend (String) -> GroupResult<GroupEntity> =
            { GroupResult.Ok(group()) },
        onJoinGroup: suspend (String) -> GroupResult<GroupEntity> =
            { GroupResult.Ok(group()) },
        prefillJoinCode: String? = null,
        initialSelectedGroup: GroupEntity? = null,
        openGroupId: String? = null,
        // i18n PR-2 (§6.2 #7): render through a Bengali-wrapped
        // context (the SettingsRowsTest pattern) so stringResource
        // resolves to the bn strings.
        bnLocale: Boolean = false
    ) {
        val shownMembers = membersOverride ?: members
        val bnContext = if (bnLocale) {
            AppLocale.wrap(
                ApplicationProvider.getApplicationContext(),
                SettingsPreferences.LANGUAGE_BENGALI
            )
        } else {
            null
        }
        @Composable
        fun screenContent() {
            NudgyTheme {
                GroupsScreen(
                    user = user,
                    groups = groups,
                    allTasks = allTasks,
                    allEvents = allEvents,
                    onCreateGroup = onCreateGroup,
                    onJoinGroup = onJoinGroup,
                    onObserveMembers = { flowOf(shownMembers) },
                    onRefreshMembers = { shownMembers },
                    onToggleTask = onToggleTask,
                    onCreateGroupTask = onCreateGroupTask,
                    onCreateGroupSchedule = onCreateGroupSchedule,
                    completions = completions,
                    groupTasksEnabled = groupTasksEnabled,
                    groupNoticesEnabled = groupNoticesEnabled,
                    groupWorkEnabled = groupWorkEnabled,
                    groupAssignEnabled = groupAssignEnabled,
                    onAssignGroupTask = onAssignGroupTask,
                    onDeleteGroup = onDeleteGroup,
                    onLeaveGroup = onLeaveGroup,
                    onObserveNotices = { flowOf(noticesOverride) },
                    onRefreshNotices = { noticesOverride },
                    onObserveActivity = { flowOf(activityOverride) },
                    onRefreshActivity = { activityOverride },
                    onObserveSharedLists = { sharedListsFlowOverride ?: flowOf(sharedListsOverride) },
                    onCreateSharedList = onCreateSharedList,
                    onGetSharedListCounts = onGetSharedListCounts,
                    onObserveSharedListItems = { sharedListItemsFlowOverride ?: flowOf(sharedListItemsOverride) },
                    onAddSharedListItem = onAddSharedListItem,
                    onToggleSharedListItem = onToggleSharedListItem,
                    onDeleteSharedListItem = onDeleteSharedListItem,
                    onDeleteSharedList = onDeleteSharedList,
                    onObserveSharedListComments = { sharedListCommentsFlowOverride ?: flowOf(sharedListCommentsOverride) },
                    onObserveSharedListCommentCounts = { flowOf(sharedListCommentCountsOverride) },
                    onAssignSharedListItem = onAssignSharedListItem,
                    onAddSharedListComment = onAddSharedListComment,
                    onDeleteSharedListComment = onDeleteSharedListComment,
                    onSendNotice = onSendNotice,
                    onSignInClick = onSignInClick,
                    openGroupId = openGroupId,
                    prefillJoinCode = prefillJoinCode,
                    initialSelectedGroup = initialSelectedGroup,
                    initialSelectedSharedList = initialSelectedSharedList,
                    initialSheetSharedListItem = initialSheetSharedListItem
                )
            }
        }
        composeRule.setContent {
            if (bnContext != null) {
                CompositionLocalProvider(LocalContext provides bnContext) {
                    screenContent()
                }
            } else {
                screenContent()
            }
        }
        composeRule.waitForIdle()
    }

    private fun groupTask(
        id: String = "t-1",
        title: String = "Homework",
        isCompleted: Boolean = false
    ) = TaskEntity(
        id = id, userId = "user-1", title = title,
        dueDateEpochMillis = 1_800_000_000_000L,
        isCompleted = isCompleted, groupId = "g-1"
    )

    /**
     * Design fix 20 (GD-3/GD-5) — the semantics tree's traversal
     * order, which follows layout order, as a list of text-node
     * strings. (PlanScreenTest pattern: onAllNodes is a rule member —
     * it takes NO import — and SemanticsConfiguration has no getOrNull
     * in Compose 1.7, hence contains + [] below. toString() on
     * purpose: the Text property's value type differs across Compose
     * versions — its string form is the text either way.)
     */
    private fun traversalTexts(): List<String> {
        val textNodes = SemanticsMatcher("node with text") { node ->
            node.config.contains(SemanticsProperties.Text)
        }
        return composeRule.onAllNodes(textNodes).fetchSemanticsNodes()
            .map {
                if (it.config.contains(SemanticsProperties.Text)) {
                    it.config[SemanticsProperties.Text].toString()
                } else {
                    ""
                }
            }
    }

    @Test
    fun `list shows groups with name meta and role pill`() {
        render()

        composeRule.onNodeWithText("Groups").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Tasks and schedules shared with your group — anything added here appears in every member's own list, with a group badge so you know where it came from."
        ).assertIsDisplayed()
        composeRule.onNodeWithText("DIU 41").assertIsDisplayed()
        // Design fix 19 (G-1) — the prototype meta is "N members ·
        // M open tasks"; the render's default membersOverride is 2
        // members, so the meta now carries the count.
        composeRule.onNodeWithText("2 members · 0 open tasks").assertIsDisplayed()
        // user-2 is a member of user-1's group, not the creator.
        composeRule.onNodeWithText("Member").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Add task at the top of its task list", substring = true
        ).assertIsDisplayed()
        // The join code is gone from the row (the prototype has none) —
        // it still lives in the detail's invite card.
        composeRule.onNodeWithText("K7Q2XA").assertDoesNotExist()
        // Members get no "+ Add task" chip (admin-only, Sprint 5 Q3).
        composeRule.onNodeWithText("+ Add task").assertDoesNotExist()
    }

    // Sprint 7 — the "+ Add task" chip: creators only, and it opens the
    // detail where Add task lives. The chip is a plain clickable Box
    // inside the scrolling column (the Calendar grid-day pattern), so
    // performClick + waitUntil is the reliable path here.
    @Test
    fun `creator row shows the Add task chip and tapping it opens the detail`() {
        render(user = creator)

        composeRule.onNodeWithTag("group_add_task_g-1").assertIsDisplayed()
        composeRule.onNodeWithText("+ Add task").assertIsDisplayed()
        composeRule.onNodeWithText("+ Add task").performClick()
        // Sprint 7 — the detail-only sec-title is the open signal
        // (the old "All groups" back text is gone); the backbar tag
        // is asserted right after.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Group tasks & schedules")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("group_detail_backbar").assertIsDisplayed()
    }

    // Design fix 19 (G-3) — the prototype has no empty-state card:
    // with no groups the screen is just the title + intro + the Join
    // card and the Create button (they are the guidance). The old
    // "No groups yet" card is gone.
    @Test
    fun `empty list shows join and create controls, no no-groups card`() {
        render(groups = emptyList())

        composeRule.onNodeWithText("Groups").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Tasks and schedules shared with your group — anything added here appears in every member's own list, with a group badge so you know where it came from."
        ).assertIsDisplayed()
        // Below the fold in the default viewport — assertExists, not
        // assertIsDisplayed (the detail-test pattern in this file).
        composeRule.onNodeWithText("Join a group").assertExists()
        composeRule.onNodeWithText("Create a group").assertExists()
        composeRule.onNodeWithText("No groups yet").assertDoesNotExist()
    }

    // i18n PR-2 (§6.2 #7) — the Groups list renders in Bengali when
    // the locale context is Bengali: the list title plus the join
    // card title. The join card is below the fold at scroll 0, so
    // assertExists (never assertIsDisplayed, never performScrollTo).
    // "গ্রুপ" needs substring = false: it is a substring of half the
    // screen's strings ("গ্রুপে যোগ দাও", "গ্রুপের টাস্ক…").
    @Test
    fun `bn locale renders Groups in Bengali`() {
        render(bnLocale = true)

        composeRule.onNodeWithText("গ্রুপ", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("গ্রুপে যোগ দাও", substring = false).assertExists()
    }

    // Design fix 19 (G-1) — no cached members means "not loaded yet":
    // the meta stays task-only; "0 members" would be a lie (a group
    // always has its creator).
    @Test
    fun `row with no cached members shows task-only meta`() {
        render(membersOverride = emptyList())

        composeRule.onNodeWithText("0 open tasks").assertIsDisplayed()
        composeRule.onNodeWithText("members", substring = true).assertDoesNotExist()
    }

    // Design fix 19 (G-1) — one open task + the default 2 members.
    @Test
    fun `row with members and an open task shows the full meta`() {
        render(allTasks = listOf(groupTask()))

        composeRule.onNodeWithText("2 members · 1 open tasks").assertIsDisplayed()
    }

    @Test
    fun `guest sees the sign-in prompt and no create or join controls`() {
        render(user = guestUser, groups = emptyList())

        composeRule.onNodeWithText("Sign in to use groups").assertIsDisplayed()
        composeRule.onNodeWithText("Create a group").assertDoesNotExist()
        composeRule.onNodeWithText("Join a group").assertDoesNotExist()
    }

    @Test
    fun `guest sign-in button fires the sign-in callback`() {
        // Sprint 5 fix round — the ci-792 device test found this button
        // dead (the NavHost never passed onSignInClick, so it defaulted
        // to {}): the screen must honour the callback it is given.
        var clicked = false
        render(user = guestUser, groups = emptyList(), onSignInClick = { clicked = true })

        composeRule.onNodeWithText("Sign in").performClick()

        assertTrue(clicked)
    }

    @Test
    fun `tapping a group shows members and the placeholder, no group-work UI`() {
        // The detail opens via initialSelectedGroup: the row tap itself
        // is verified on the device (§10) — in the Robolectric harness
        // it opened the detail in only 1 of 4 diagnostic CI rounds
        // with identical tap code (performClick, scrollTo+click, and
        // touch-tap all flaked the same way), while the detail
        // rendering + members flow are deterministic once open.
        render(initialSelectedGroup = group())

        // Sprint 7 — the detail backbar (group name + RolePill) is the
        // open signal now; the old "All groups" back text is gone.
        composeRule.onNodeWithTag("group_detail_backbar").assertIsDisplayed()
        // Members arrive via the observed flow — wait for them like
        // ChatScreenSmokeTest waits for the seeded welcome message.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Ayesha")
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Ayesha").assertIsDisplayed()
        // Design fix 20 (GD-4) — the 44dp avatar made each member row
        // 4dp taller, so the second row (Tanvir) now sits on the fold
        // edge of the harness viewport: assertExists, like the
        // below-fold placeholder below — the row renders, its
        // visibility is scroll-position, and the avatar size itself is
        // locked in by the bounds test below.
        composeRule.onNodeWithText("Tanvir").assertExists()
        // Batch 3 (D23): tiny role under the name, no right pills —
        // Ayesha (creator, not self) reads "Admin"; Tanvir (self,
        // member) reads "Member", which also matches the backbar
        // RolePill, so exactly two "Member" nodes.
        composeRule.onNodeWithText("Admin").assertIsDisplayed()
        assertEquals(
            2,
            composeRule.onAllNodesWithText("Member").fetchSemanticsNodes().size
        )
        composeRule.onNodeWithText("Creator").assertDoesNotExist()
        composeRule.onNodeWithText("You").assertDoesNotExist()
        // The placeholder sits at the bottom of the scrollable detail,
        // below the fold in the harness viewport — assertExists, not
        // assertIsDisplayed (the below-fold lesson from the board tests).
        composeRule.onNodeWithText("Group tasks and notices").assertExists()
        composeRule.onNodeWithText("Add task").assertDoesNotExist()
        composeRule.onNodeWithText("Add schedule").assertDoesNotExist()
        composeRule.onNodeWithText("Delete group").assertDoesNotExist()
        composeRule.onNodeWithText("Leave group").assertDoesNotExist()
    }

    // Design fix 20 (GD-4) — the member avatar is 44dp (prototype
    // .avatar), like the list row; the detail's 40dp was the outlier.
    @Test
    fun `member row avatar is 44dp`() {
        render(initialSelectedGroup = group())

        // Members arrive via the observed flow — wait for them like
        // the test above.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Ayesha")
                .fetchSemanticsNodes().isNotEmpty()
        }
        val width = composeRule.onAllNodesWithTag("member_avatar")
            .fetchSemanticsNodes().first().boundsInRoot.width
        val expected = with(composeRule.density) { 44.dp.toPx() }
        assertEquals(expected, width, 1f)
    }

    // Sprint 7 — the join/create sheets are inline cards now
    // (prototype scr-groups): the join card is always visible, the
    // create card opens from the "Create a group" button. Same
    // callbacks, same validation — the tests below prove the flows
    // through the cards.

    @Test
    fun `create card calls onCreateGroup with the typed name`() {
        var captured: String? = null
        render(onCreateGroup = { name ->
            captured = name
            GroupResult.Ok(group())
        })

        // The button sits below the fold (join card above it): scroll
        // it into view first — a below-fold performClick did not
        // reliably deliver here (run 1002 opened the card, run 1003
        // did not, identical click code), while the displayed chip
        // and Join clicks worked both runs.
        composeRule.onNodeWithText("Create a group").performScrollTo()
        composeRule.onNodeWithText("Create a group").performClick()
        composeRule.waitForIdle()
        // The card opens below the fold (title + intro + row + note +
        // join card + button sit above it), so assertExists — the card
        // is composed, just not visible on the test viewport.
        composeRule.onNodeWithText("New group").assertExists()
        // Scroll the field into view before typing: performTextInput
        // silently drops text typed into a composed-but-not-displayed
        // field. performScrollTo works on this screen — the detail
        // tests below use it throughout (no infinite transition here).
        composeRule.onNodeWithText("Group name, e.g. Flat 7B").performScrollTo()
        composeRule.onNodeWithText("Group name, e.g. Flat 7B").assertIsDisplayed()
        composeRule.onNodeWithText("Group name, e.g. Flat 7B").performTextInput("DIU 41")
        // The typed text appears twice in the semantics tree — the
        // field's EditableText AND its inner Text — so count both,
        // like "Ayesha"/"Member" elsewhere in this file. This is the
        // guard against the silent-drop trap: if the text had been
        // dropped, the count would be 0.
        assertEquals(
            2,
            composeRule.onAllNodesWithText("DIU 41").fetchSemanticsNodes().size
        )
        // The button sits below the field, still past the fold after
        // the field scroll — scroll it into view first, same
        // below-fold click-delivery lesson as the button above.
        composeRule.onNodeWithText("Create group").performScrollTo()
        composeRule.onNodeWithText("Create group").performClick()
        composeRule.waitForIdle()

        assertEquals("DIU 41", captured)
    }

    @Test
    fun `create a group button toggles the create card`() {
        render()

        composeRule.onNodeWithText("New group").assertDoesNotExist()
        // Below the fold — scroll into view first (see the test above).
        composeRule.onNodeWithText("Create a group").performScrollTo()
        composeRule.onNodeWithText("Create a group").performClick()
        composeRule.waitForIdle()
        // Below the fold once open (see the test above) — assertExists.
        composeRule.onNodeWithText("New group").assertExists()
        composeRule.onNodeWithText("Create a group").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("New group").assertDoesNotExist()
    }

    @Test
    fun `join card joins with the typed code`() {
        var captured: String? = null
        render(onJoinGroup = {
            captured = it
            GroupResult.Ok(group())
        })

        composeRule.onNodeWithText("Join a group").assertIsDisplayed()
        composeRule.onNodeWithText("Join code, e.g. FAM-2481").assertExists()
        composeRule.onNodeWithText("Join code, e.g. FAM-2481").performTextInput("K7Q2XA")
        composeRule.onNodeWithText("Join").performClick()
        composeRule.waitForIdle()

        assertEquals("K7Q2XA", captured)
    }

    @Test
    fun `join card shows the error for a wrong code`() {
        render(onJoinGroup = {
            // i18n PR-2 (§4.5): the repository returns a code now; the
            // UI renders the localized string for it (unchanged EN text).
            GroupResult.Err(GroupError.CODE_NO_MATCH)
        })

        composeRule.onNodeWithText("Join code, e.g. FAM-2481").performTextInput("ZZZZZZ")
        composeRule.onNodeWithText("Join").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(
            "That code doesn't match any group. Check the code and try again."
        ).assertIsDisplayed()
    }

    @Test
    fun `deep-link prefill fills the join card field and Join sends the code`() {
        var captured: String? = null
        render(
            prefillJoinCode = "K7Q2XA",
            onJoinGroup = {
                captured = it
                GroupResult.Ok(group())
            }
        )

        composeRule.onNodeWithText("Join a group").assertIsDisplayed()
        // The prefill fills the code field: the Join button is only
        // enabled with a non-blank code, and tapping it sends exactly the
        // prefilled code. Assert the value through that real flow instead
        // of through TextField semantics (assertTextEquals did not see the
        // prefilled value in round 4).
        composeRule.onNodeWithText("Join").assertIsEnabled()
        composeRule.onNodeWithText("Join").performClick()
        composeRule.waitForIdle()

        assertEquals("K7Q2XA", captured)
    }

    // ---- Sprint 5-2: group tasks + shared completion count (feature 31)

    @Test
    fun `creator detail with tasks enabled shows Add task and the shared count`() {
        render(
            user = creator,
            allTasks = listOf(groupTask()),
            completions = mapOf("t-1" to GroupCompletion(listOf("user-1"), 1)),
            groupTasksEnabled = true,
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithText("+ Add a task").assertExists()
        composeRule.onNodeWithText("+ Add a schedule").assertExists()
        composeRule.onNodeWithText("Group tasks and notices").assertDoesNotExist()
        composeRule.onNodeWithText("১/২ করেছে").assertExists()
        composeRule.onNodeWithText("Homework").assertExists()
    }

    @Test
    fun `member detail shows the count but no Add task`() {
        render(
            allTasks = listOf(groupTask()),
            completions = mapOf("t-1" to GroupCompletion(listOf("user-1"), 1)),
            groupTasksEnabled = true,
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithText("+ Add a task").assertDoesNotExist()
        composeRule.onNodeWithText("+ Add a schedule").assertDoesNotExist()
        composeRule.onNodeWithText("১/২ করেছে").assertExists()
    }

    @Test
    fun `tapping the count lists who completed it, blank names read as Member`() {
        render(
            allTasks = listOf(groupTask()),
            completions = mapOf(
                "t-1" to GroupCompletion(listOf("user-1", "user-2"), 2)
            ),
            membersOverride = listOf(
                GroupMember(uid = "user-1", displayName = "Ayesha"),
                GroupMember(uid = "user-2", displayName = "")
            ),
            groupTasksEnabled = true,
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithText("২/২ করেছে").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Batch 3 (D6): bottom sheet, count title, Done pills.
        composeRule.onNodeWithTag("who_completed_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("Homework — 2 of 2 done").assertIsDisplayed()
        assertEquals(
            2,
            composeRule.onAllNodesWithText("Done").fetchSemanticsNodes().size
        )
        // "Ayesha" appears twice — the members list AND the sheet —
        // so onNodeWithText (exactly one node) fails; count both via
        // fetchSemanticsNodes (assertCountEquals does not exist in
        // Compose 1.7 — same member-only API gap as onAllNodes).
        assertEquals(
            2,
            composeRule.onAllNodesWithText("Ayesha").fetchSemanticsNodes().size
        )
        // user-2 has a blank display name: the sheet falls back to
        // "Member", never a blank row. "Member" now appears five
        // times — the detail header's RolePill (Sprint 7), the
        // members-list row's name fallback AND its tiny role
        // (Batch 3 D23), and the sheet row's name fallback AND its
        // tiny role line (Batch 9 D32).
        assertEquals(
            5,
            composeRule.onAllNodesWithText("Member").fetchSemanticsNodes().size
        )
    }

    @Test
    fun `tapping the count with no completions shows no done pills`() {
        render(
            allTasks = listOf(groupTask()),
            completions = emptyMap(),
            groupTasksEnabled = true,
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithText("০/২ করেছে").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Batch 9 D32 (D8): no completions = memberrows with role
        // lines and NO pills (the Not-yet pill is gone) under a
        // 0-of-N count title.
        composeRule.onNodeWithTag("who_completed_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("Homework — 0 of 2 done").assertIsDisplayed()
        assertEquals(
            0,
            composeRule.onAllNodesWithText("Not yet").fetchSemanticsNodes().size
        )
        assertEquals(
            0,
            composeRule.onAllNodesWithText("Done").fetchSemanticsNodes().size
        )
        composeRule.onNodeWithText("No one has completed this yet.").assertDoesNotExist()
    }

    @Test
    fun `member marks a task done from the detail sheet`() {
        var toggled: TaskEntity? = null
        render(
            allTasks = listOf(groupTask()),
            completions = emptyMap(),
            groupTasksEnabled = true,
            onToggleTask = { toggled = it },
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithText("Homework").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Mark as done").performClick()
        composeRule.waitForIdle()

        assertEquals("t-1", toggled?.id)
    }

    // Design fix 6 — the seg pills switch the quick-add mode now
    // (they no longer open the create sheets); the field + Save do
    // the creating. Tapping the task pill shows the task placeholder
    // and opens no sheet.
    @Test
    fun `creator tapping Add task switches quick-add to task mode, no sheet`() {
        render(
            user = creator,
            groupTasksEnabled = true,
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithText("+ Add a task").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Task for the whole group…").assertExists()
        composeRule.onNodeWithText("Post a group task").assertDoesNotExist()
    }

    // ---- Design fix 6: group quick-add (field + Save) ----

    @Test
    fun `quick-add task Save creates the task due today MEDIUM and reports the save`() {
        data class CreatedTask(
            val groupId: String,
            val title: String,
            val description: String?,
            val due: Long,
            val priority: Priority,
            val category: TaskCategory,
            val reminderSet: Boolean
        )
        var created: CreatedTask? = null
        render(
            user = creator,
            groupTasksEnabled = true,
            onCreateGroupTask = { groupId, title, description, due, priority, category, reminderSet ->
                created = CreatedTask(
                    groupId, title, description, due, priority, category, reminderSet
                )
            },
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithTag("group_quickadd_field").performScrollTo()
            .performTextInput("Buy rice and oil")
        composeRule.onNodeWithTag("group_quickadd_save").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertTrue("onCreateGroupTask was not called", created != null)
        val task = created!!
        assertEquals("g-1", task.groupId)
        assertEquals("Buy rice and oil", task.title)
        assertEquals(null, task.description)
        assertEquals(startOfDayMillis(System.currentTimeMillis()), task.due)
        assertEquals(Priority.MEDIUM, task.priority)
        assertEquals(TaskCategory.WORK, task.category)
        assertEquals(false, task.reminderSet)
        // The hint reports the save, with the group name.
        composeRule.onNodeWithText(
            "Saved — “Buy rice and oil” was added to DIU 41 at the top of the list above."
        ).assertExists()
    }

    @Test
    fun `quick-add empty Save creates nothing and asks to type first`() {
        var called = false
        render(
            user = creator,
            groupTasksEnabled = true,
            onCreateGroupTask = { _, _, _, _, _, _, _ -> called = true },
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithTag("group_quickadd_save").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertTrue("nothing should be created from a blank field", !called)
        composeRule.onNodeWithText("Type it first — then tap Save.").assertExists()
    }

    @Test
    fun `quick-add schedule Save opens the schedule sheet with the title prefilled`() {
        var savedTitle: String? = null
        render(
            user = creator,
            groupTasksEnabled = true,
            onCreateGroupSchedule = { _, title, _, _, _, _ -> savedTitle = title },
            initialSelectedGroup = group()
        )

        // Schedule mode: the placeholder switches with the pill.
        composeRule.onNodeWithText("+ Add a schedule").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "Schedule for the whole group, e.g. Friday meeting 4 PM…"
        ).assertExists()
        composeRule.onNodeWithTag("group_quickadd_field").performScrollTo()
            .performTextInput("Friday meeting")
        composeRule.onNodeWithTag("group_quickadd_save").performScrollTo().performClick()
        composeRule.waitForIdle()

        // The sheet opens with the typed title prefilled: its save
        // button is enabled (it is disabled for a blank title), and
        // saving carries the typed title through. The button sits at
        // the bottom of the sheet's scrollable column, below the
        // default viewport's fold — scroll to it first (a bare
        // performClick lands outside the window and does nothing,
        // the calendar row-6 lesson; every other click in this file
        // already scrolls first).
        composeRule.onNodeWithText("Add a group schedule").assertIsDisplayed()
        composeRule.onNodeWithText("Post to group").assertIsEnabled()
        composeRule.onNodeWithText("Post to group").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals("Friday meeting", savedTitle)
    }

    @Test
    fun `quick-add placeholder follows the mode`() {
        render(
            user = creator,
            groupTasksEnabled = true,
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithText("Task for the whole group…").assertExists()
        composeRule.onNodeWithText("+ Add a schedule").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "Schedule for the whole group, e.g. Friday meeting 4 PM…"
        ).assertExists()
        composeRule.onNodeWithText("Task for the whole group…").assertDoesNotExist()
    }

    @Test
    fun `group task rows render in due order, today first`() {
        // The detail sorts group tasks by due date, so a due-today
        // task lands above later ones — the quick-add's new task (due
        // today) appears at the top by construction. Traversal order
        // is render order: read it from the semantics tree.
        render(
            user = creator,
            allTasks = listOf(
                groupTask(id = "t-later", title = "Later task").copy(
                    dueDateEpochMillis = 1_900_000_000_000L
                ),
                groupTask(id = "t-today", title = "Today task").copy(
                    dueDateEpochMillis = startOfDayMillis(System.currentTimeMillis())
                )
            ),
            groupTasksEnabled = true,
            initialSelectedGroup = group()
        )

        val texts = composeRule.onAllNodes(hasText("task", substring = true, ignoreCase = true))
            .fetchSemanticsNodes()
            .map { it.config[SemanticsProperties.Text].joinToString("") { text -> text.text } }
        val todayIndex = texts.indexOfFirst { it.contains("Today task") }
        val laterIndex = texts.indexOfFirst { it.contains("Later task") }
        assertTrue("both rows should render", todayIndex >= 0 && laterIndex >= 0)
        assertTrue(
            "today row ($todayIndex) should precede later row ($laterIndex)",
            todayIndex < laterIndex
        )
    }

    // ---------------------------------------------------------------- Sprint 5-3: notices + notification tap

    private fun notice(
        id: String = "n-1",
        text: String = "Class at 10",
        createdAt: Long = 2_000L
    ) = GroupNotice(id, "g-1", "user-1", "", text, createdAt)

    @Test
    fun `notices card lists notices newest first, no Send button for members`() {
        render(
            user = memberUser,
            groupTasksEnabled = true,
            groupNoticesEnabled = true,
            noticesOverride = listOf(
                notice("n-2", "Moved to 11", 3_000L),
                notice("n-1", "Class at 10", 2_000L)
            ),
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithTag("notices_card").assertExists()
        composeRule.onNodeWithText("Class at 10").assertExists()
        composeRule.onNodeWithText("Moved to 11").assertExists()
        composeRule.onNodeWithText("Post a new notice").assertDoesNotExist()
    }

    @Test
    fun `notices card shows the empty state when there are no notices`() {
        render(
            user = creator,
            groupTasksEnabled = true,
            groupNoticesEnabled = true,
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithText("No notices yet.").assertExists()
    }

    // Sprint 7 — the send flow lives in the inline card on the
    // Notices card now (prototype scr-group-detail), not in a sheet:
    // same validation (blank → disabled) and the same callback. The
    // field sits below the fold — scroll it into view before typing
    // (the silent-drop trap) and scroll the submit into view before
    // tapping it (the below-fold click lesson).
    @Test
    fun `creator sends a notice through the inline card`() {
        val sent = mutableListOf<Pair<String, String>>()
        render(
            user = creator,
            groupTasksEnabled = true,
            groupNoticesEnabled = true,
            onSendNotice = { groupId, text -> sent += groupId to text },
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithTag("send_notice_open").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("send_notice_field").performScrollTo()
        composeRule.onNodeWithTag("send_notice_field").assertIsDisplayed()
        composeRule.onNodeWithTag("send_notice_field").performTextInput("Class at 10")
        // The typed text lives in exactly one semantics node — the
        // field's EditableText. (The "2" copied from the list
        // create-card test counted the field PLUS the group row, whose
        // name "DIU 41" equalled the typed name; no other node here
        // shows "Class at 10".) The callback assertion below is the
        // real proof the text reached onSendNotice.
        assertEquals(
            1,
            composeRule.onAllNodesWithText("Class at 10").fetchSemanticsNodes().size
        )
        composeRule.onNodeWithTag("send_notice_submit").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("g-1" to "Class at 10"), sent)
    }

    // ---- Sprint 7: group detail restyle (spec §4, prototype
    // scr-group-detail) — backbar, pinned notice, tasks seg +
    // .task rows, invite codebox. The list tests above are untouched.

    @Test
    fun `detail backbar shows the group name and the role pill`() {
        render(user = creator, initialSelectedGroup = group())

        composeRule.onNodeWithTag("group_detail_backbar").assertIsDisplayed()
        composeRule.onNodeWithText("DIU 41").assertIsDisplayed()
        composeRule.onNodeWithText("You are admin").assertIsDisplayed()
    }

    @Test
    fun `detail shows the pinned notice with the prototype copy`() {
        render(
            user = creator,
            groupNoticesEnabled = true,
            noticesOverride = listOf(notice("n-1", "Class at 10", 2_000L)),
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithText("Group notice").assertExists()
        composeRule.onNodeWithText("From the admin").assertExists()
        composeRule.onNodeWithText("Class at 10").assertExists()
        composeRule.onNodeWithText(
            "stays pinned at the top of the group", substring = true
        ).assertExists()
        composeRule.onNodeWithText("Post a new notice").assertExists()
    }

    @Test
    fun `detail shows the tasks sec-title and intro`() {
        render(
            user = creator,
            groupTasksEnabled = true,
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithText("Group tasks & schedules").assertExists()
        composeRule.onNodeWithText(
            "Tap a “done” chip on a task to see who has finished it.",
            substring = true
        ).assertExists()
        // The "Members · N" sec-title needs the observed member flow —
        // wait for a member row first, like the detail test above.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Ayesha")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Members · 2").assertExists()
    }

    @Test
    fun `detail invite card shows the join code and share copy`() {
        render(initialSelectedGroup = group())

        composeRule.onNodeWithText("Invite members").assertExists()
        composeRule.onNodeWithText("JOIN CODE").assertExists()
        composeRule.onNodeWithText("K7Q2XA").assertExists()
        composeRule.onNodeWithText("Share code").assertExists()
        composeRule.onNodeWithText("Copy").assertExists()
        composeRule.onNodeWithText(
            "Members who leave can rejoin with the same code.",
            substring = true
        ).assertExists()
    }

    // Shared lists (micro-task 3): the detail section sits between
    // Members and Invite (prototype scr-group-detail) — sec-title +
    // verbatim intro + empty state + the "New shared list" button
    // (no creator gate — any member may create, Q1=(a)).
    @Test
    fun `detail shows the Shared lists section with the empty state`() {
        render(initialSelectedGroup = group())

        composeRule.onNodeWithText("Shared lists").assertExists()
        composeRule.onNodeWithText(
            "A shared list belongs to the whole group",
            substring = true
        ).assertExists()
        composeRule.onNodeWithText("No shared lists yet.").assertExists()
        composeRule.onNodeWithTag("new_shared_list_open").assertExists()
    }

    @Test
    fun `detail shared-list row shows the name and counts`() {
        render(
            sharedListsOverride = listOf(
                SharedListEntity(
                    id = "l-1", groupId = "g-1", name = "Monthly shopping",
                    createdByUid = "user-1", createdByName = "Ayesha"
                )
            ),
            onGetSharedListCounts = { 3 to 1 },
            initialSelectedGroup = group()
        )

        // The counts load in an effect, so wait for the meta text
        // instead of asserting the initial 0/0.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("3 items · 1 done · tap to open")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Monthly shopping").assertExists()
    }

    @Test
    fun `new shared list card creates through the callback and closes when the list lands`() {
        val created = mutableListOf<Pair<String, String>>()
        val listsFlow = MutableStateFlow<List<SharedListEntity>>(emptyList())
        render(
            sharedListsFlowOverride = listsFlow,
            onCreateSharedList = { groupId, name -> created += groupId to name },
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithTag("new_shared_list_open").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("new_shared_list_field").performScrollTo()
        composeRule.onNodeWithTag("new_shared_list_field").assertIsDisplayed()
        composeRule.onNodeWithTag("new_shared_list_field").performTextInput("Eid shopping")
        composeRule.onNodeWithTag("create_shared_list_submit").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("g-1" to "Eid shopping"), created)
        // The list has not landed in the flow yet, so the card stays
        // open with the typed name intact (the error case behaves
        // the same — the card only closes on a real new row).
        composeRule.onNodeWithTag("new_shared_list_field").assertIsDisplayed()

        listsFlow.value = listOf(
            SharedListEntity(
                id = "l-1", groupId = "g-1", name = "Eid shopping",
                createdByUid = "user-2", createdByName = "Tanvir"
            )
        )
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("create_shared_list_submit")
                .fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("create_shared_list_submit").assertDoesNotExist()
    }

    // Shared lists (micro-task 4): the list detail screen — backbar
    // + intro + items card (checkbox + text) + ADD AN ITEM card +
    // Activity history filtered to this list. The row body tap is a
    // no-op (the item sheet lands in micro-task 5); the checkbox
    // toggles, the delete icon is adder-or-creator only.
    private fun sharedList(
        id: String = "l-1",
        name: String = "Monthly shopping",
        createdByUid: String = "user-1"
    ) = SharedListEntity(
        id = id, groupId = "g-1", name = name,
        createdByUid = createdByUid, createdByName = "Ayesha"
    )

    private fun sharedListItem(
        id: String = "i-1",
        text: String = "Milk 2 L",
        addedByUid: String = "user-1",
        done: Boolean = false
    ) = SharedListItemEntity(
        id = id, listId = "l-1", groupId = "g-1", text = text,
        addedByUid = addedByUid, addedByName = "Ayesha", done = done
    )

    @Test
    fun `shared list detail shows items and the add card`() {
        render(
            sharedListItemsOverride = listOf(
                sharedListItem(),
                sharedListItem(id = "i-2", text = "Rice 10 kg", addedByUid = "user-2", done = true)
            ),
            sharedListCommentCountsOverride = mapOf("i-1" to 2),
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList()
        )

        composeRule.onNodeWithTag("shared_list_detail_backbar").assertExists()
        composeRule.onNodeWithText("Monthly shopping").assertExists()
        composeRule.onNodeWithText("Milk 2 L").assertExists()
        composeRule.onNodeWithText("Rice 10 kg").assertExists()
        // Batch 3 (S4): assignee/done meta line per row.
        composeRule.onNodeWithText("Unassigned — tap to assign").assertExists()
        composeRule.onNodeWithText("Unassigned — tap to assign · Done").assertExists()
        // Batch 3 (S5/D5): comments chip counts (2 on i-1, 0 on i-2).
        composeRule.onNodeWithTag("shared_list_item_comments_i-1").assertExists()
        composeRule.onNodeWithText("2 comments").assertExists()
        composeRule.onNodeWithText("0 comments").assertExists()
        composeRule.onNodeWithText("ADD AN ITEM").assertExists()
        composeRule.onNodeWithTag("add_shared_list_item_field").assertExists()
        composeRule.onNodeWithTag("add_shared_list_item_submit").assertExists()
        composeRule.onNodeWithText("Activity history").assertExists()
        composeRule.onNodeWithText("No activity yet.").assertExists()
    }

    @Test
    fun `shared list detail checkbox toggles through the callback`() {
        val toggled = mutableListOf<Triple<String, String, SharedListItemEntity>>()
        render(
            sharedListItemsOverride = listOf(sharedListItem()),
            onToggleSharedListItem = { groupId, listId, item ->
                toggled += Triple(groupId, listId, item)
            },
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList()
        )

        // The checkbox carries its own test tag (NudgyCheckbox's
        // optional testTag param) — neither onAllNodesWithRole nor
        // hasRole exists in this Compose 1.7 build.
        composeRule.onNodeWithTag("shared_list_item_checkbox_i-1").performClick()
        composeRule.waitForIdle()

        // Compare ids only: sharedListItem() defaults createdAt/updatedAt
        // to System.currentTimeMillis(), so two calls never equal.
        assertEquals(
            listOf(Triple("g-1", "l-1", "i-1")),
            toggled.map { Triple(it.first, it.second, it.third.id) }
        )
    }

    @Test
    fun `add shared list item calls the callback and clears the field when it lands`() {
        val added = mutableListOf<Triple<String, String, String>>()
        val itemsFlow = MutableStateFlow<List<SharedListItemEntity>>(emptyList())
        render(
            sharedListItemsFlowOverride = itemsFlow,
            onAddSharedListItem = { groupId, listId, text ->
                added += Triple(groupId, listId, text)
            },
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList()
        )

        composeRule.onNodeWithTag("add_shared_list_item_field").performScrollTo()
        composeRule.onNodeWithTag("add_shared_list_item_field").assertIsDisplayed()
        composeRule.onNodeWithTag("add_shared_list_item_field").performTextInput("Milk 2 L")
        composeRule.onNodeWithTag("add_shared_list_item_submit").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(Triple("g-1", "l-1", "Milk 2 L")), added)
        // The item has not landed in the flow yet, so the field keeps
        // its text (the error case behaves the same — the field only
        // clears on a real new row).
        composeRule.onNodeWithTag("add_shared_list_item_submit").assertIsEnabled()

        itemsFlow.value = listOf(sharedListItem())
        // The placeholder only renders when the field is empty, so
        // waiting for it is waiting for the clear itself (the item
        // text "Milk 2 L" would match the field's typed text too).
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("e.g. Milk 2 L")
                .fetchSemanticsNodes().isNotEmpty()
        }
        // The field cleared once the item landed, so Add is disabled.
        composeRule.onNodeWithTag("add_shared_list_item_submit").assertIsNotEnabled()
    }

    @Test
    fun `delete icon shows only for the adder or the creator`() {
        // memberUser (user-2) added i-2 but not i-1 (added by user-1,
        // the group creator) — only i-2 shows the icon.
        render(
            sharedListItemsOverride = listOf(
                sharedListItem(),
                sharedListItem(id = "i-2", text = "Rice 10 kg", addedByUid = "user-2")
            ),
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList()
        )

        composeRule.onNodeWithTag("delete_shared_list_item_i-1").assertDoesNotExist()
        composeRule.onNodeWithTag("delete_shared_list_item_i-2").assertExists()
    }

    @Test
    fun `delete icon shows for the group creator on every item`() {
        render(
            user = creator,
            sharedListItemsOverride = listOf(
                sharedListItem(),
                sharedListItem(id = "i-2", text = "Rice 10 kg", addedByUid = "user-2")
            ),
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList()
        )

        composeRule.onNodeWithTag("delete_shared_list_item_i-1").assertExists()
        composeRule.onNodeWithTag("delete_shared_list_item_i-2").assertExists()
    }

    @Test
    fun `shared list detail activity shows only this lists entries`() {
        render(
            activityOverride = listOf(
                GroupActivityEntry(
                    id = "a-1", groupId = "g-1", actorUid = "user-1", actorName = "Ayesha",
                    type = GroupActivityType.LIST_CREATED, itemId = "l-1",
                    itemTitle = "Monthly shopping",
                    createdAtEpochMillis = 1_700_000_000_000L
                ),
                GroupActivityEntry(
                    id = "a-2", groupId = "g-1", actorUid = "user-1", actorName = "Ayesha",
                    type = GroupActivityType.LIST_ITEM_ADDED, itemId = "i-1",
                    itemTitle = "Milk 2 L",
                    createdAtEpochMillis = 1_700_000_000_000L
                ),
                GroupActivityEntry(
                    id = "a-3", groupId = "g-1", actorUid = "user-2", actorName = "Tanvir",
                    type = GroupActivityType.LIST_CREATED, itemId = "l-2",
                    itemTitle = "Other list",
                    createdAtEpochMillis = 1_700_000_000_000L
                )
            ),
            sharedListItemsOverride = listOf(sharedListItem()),
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList()
        )

        composeRule.onNodeWithText("Ayesha created list \u201CMonthly shopping\u201D").assertExists()
        composeRule.onNodeWithText("Ayesha added \u201CMilk 2 L\u201D").assertExists()
        composeRule.onNodeWithText("Tanvir created list \u201COther list\u201D").assertDoesNotExist()
    }

    private fun sharedListComment(
        id: String = "c-1",
        authorUid: String = "user-1",
        authorName: String = "Ayesha",
        text: String = "Buy the low-fat one"
    ) = SharedListCommentEntity(
        id = id, itemId = "i-1", listId = "l-1", groupId = "g-1",
        authorUid = authorUid, authorName = authorName, text = text,
        createdAtEpochMillis = 1_700_000_000_000L
    )

    // ---- Shared lists (micro-task 5): the item sheet ----

    @Test
    fun `shared list item sheet shows title meta mark done assignee comments and activity`() {
        render(
            user = creator,
            groupTasksEnabled = true,
            activityOverride = listOf(
                GroupActivityEntry(
                    id = "a-1", groupId = "g-1", actorUid = "user-1", actorName = "Ayesha",
                    type = GroupActivityType.LIST_ITEM_ADDED, itemId = "i-1",
                    itemTitle = "Milk 2 L",
                    createdAtEpochMillis = 1_700_000_000_000L
                )
            ),
            sharedListItemsOverride = listOf(sharedListItem()),
            sharedListCommentsOverride = listOf(sharedListComment()),
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList(),
            initialSheetSharedListItem = sharedListItem()
        )

        composeRule.onNodeWithTag("shared_list_item_sheet_title").assertExists()
        composeRule.onNodeWithText("Shared list · Monthly shopping · DIU 41 group").assertExists()
        composeRule.onNodeWithText("Mark done").assertExists()
        composeRule.onNodeWithText("Not assigned yet — anyone can take it.").assertExists()
        composeRule.onNodeWithText("Buy the low-fat one").assertExists()
        // Batch 3 (S13): comment bubble who line is uppercase.
        composeRule.onNodeWithText("AYESHA").assertExists()
        composeRule.onNodeWithTag("delete_shared_list_comment_c-1").assertExists()
        composeRule.onNodeWithText("Comments").assertExists()
        // "Activity history" renders in the detail AND the sheet (2);
        // the activity sentence does too — the sheet contributes one.
        assertEquals(
            2,
            composeRule.onAllNodesWithText("Activity history").fetchSemanticsNodes().size
        )
        assertEquals(
            2,
            composeRule.onAllNodesWithText("Ayesha added \u201CMilk 2 L\u201D")
                .fetchSemanticsNodes().size
        )
        // No Attachments section (Q2, parked to Phase 2).
        composeRule.onNodeWithText("Attachments").assertDoesNotExist()
        composeRule.onNodeWithText("Attach a file").assertDoesNotExist()
    }

    @Test
    fun `shared list item sheet mark done toggles through the callback`() {
        val toggled = mutableListOf<Triple<String, String, SharedListItemEntity>>()
        render(
            groupTasksEnabled = true,
            sharedListItemsOverride = listOf(sharedListItem()),
            onToggleSharedListItem = { groupId, listId, item ->
                toggled += Triple(groupId, listId, item)
            },
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList(),
            initialSheetSharedListItem = sharedListItem()
        )

        composeRule.onNodeWithTag("shared_list_item_sheet_mark_done").performClick()
        composeRule.waitForIdle()

        // Compare ids only: sharedListItem() defaults createdAt/updatedAt
        // to System.currentTimeMillis(), so two calls never equal.
        assertEquals(
            listOf(Triple("g-1", "l-1", "i-1")),
            toggled.map { Triple(it.first, it.second, it.third.id) }
        )
    }

    @Test
    fun `shared list item sheet done item shows mark as not done`() {
        val toggled = mutableListOf<String>()
        render(
            groupTasksEnabled = true,
            sharedListItemsOverride = listOf(sharedListItem(done = true)),
            onToggleSharedListItem = { _, _, item -> toggled += item.id },
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList(),
            initialSheetSharedListItem = sharedListItem(done = true)
        )

        composeRule.onNodeWithText("Mark as not done").assertExists()
        composeRule.onNodeWithTag("shared_list_item_sheet_mark_done").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("i-1"), toggled)
    }

    @Test
    fun `add shared list comment calls the callback and clears the field when it lands`() {
        val added = mutableListOf<String>()
        val commentsFlow = MutableStateFlow<List<SharedListCommentEntity>>(emptyList())
        render(
            groupTasksEnabled = true,
            sharedListItemsOverride = listOf(sharedListItem()),
            sharedListCommentsFlowOverride = commentsFlow,
            onAddSharedListComment = { groupId, listId, itemId, text ->
                added += "$groupId|$listId|$itemId|$text"
            },
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList(),
            initialSheetSharedListItem = sharedListItem()
        )

        composeRule.onNodeWithTag("add_shared_list_comment_field").performScrollTo()
        composeRule.onNodeWithTag("add_shared_list_comment_field").assertIsDisplayed()
        composeRule.onNodeWithTag("add_shared_list_comment_field").performTextInput("Buy the low-fat one")
        composeRule.onNodeWithTag("add_shared_list_comment_submit").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("g-1|l-1|i-1|Buy the low-fat one"), added)
        // The comment has not landed in the flow yet, so the field keeps
        // its text (the error case behaves the same — the field only
        // clears on a real new row).
        composeRule.onNodeWithTag("add_shared_list_comment_submit").assertIsEnabled()

        commentsFlow.value = listOf(sharedListComment())
        // The placeholder only renders when the field is empty, so
        // waiting for it is waiting for the clear itself.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Add a comment…")
                .fetchSemanticsNodes().isNotEmpty()
        }
        // The field cleared once the comment landed, so Post is disabled.
        composeRule.onNodeWithTag("add_shared_list_comment_submit").assertIsNotEnabled()
    }

    @Test
    fun `delete comment icon shows only for the author or the creator`() {
        // memberUser (user-2) wrote c-2 but not c-1 (by user-1) —
        // only c-2 shows the icon.
        render(
            groupTasksEnabled = true,
            sharedListItemsOverride = listOf(sharedListItem()),
            sharedListCommentsOverride = listOf(
                sharedListComment(),
                sharedListComment(id = "c-2", authorUid = "user-2", authorName = "Tanvir", text = "Got it")
            ),
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList(),
            initialSheetSharedListItem = sharedListItem()
        )

        composeRule.onNodeWithTag("delete_shared_list_comment_c-1").assertDoesNotExist()
        composeRule.onNodeWithTag("delete_shared_list_comment_c-2").assertExists()
    }

    @Test
    fun `delete comment icon shows for the group creator on every comment`() {
        render(
            user = creator,
            groupTasksEnabled = true,
            sharedListItemsOverride = listOf(sharedListItem()),
            sharedListCommentsOverride = listOf(
                sharedListComment(),
                sharedListComment(id = "c-2", authorUid = "user-2", authorName = "Tanvir", text = "Got it")
            ),
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList(),
            initialSheetSharedListItem = sharedListItem()
        )

        composeRule.onNodeWithTag("delete_shared_list_comment_c-1").assertExists()
        composeRule.onNodeWithTag("delete_shared_list_comment_c-2").assertExists()
    }

    @Test
    fun `shared list item assign chiprow assigns through the callback`() {
        val assigned = mutableListOf<String>()
        render(
            groupTasksEnabled = true,
            sharedListItemsOverride = listOf(sharedListItem()),
            onAssignSharedListItem = { groupId, listId, itemId, assigneeUid ->
                assigned += "$groupId|$listId|$itemId|${assigneeUid ?: "null"}"
            },
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList(),
            initialSheetSharedListItem = sharedListItem()
        )

        // Batch 3 (D6): the chiprow is inline in the sheet — no
        // picker dialog to open. Self (user-2, Tanvir) reads
        // "Tanvir (you)".
        composeRule.onNodeWithTag("assign_shared_list_item_chiprow").assertExists()
        composeRule.onNodeWithText("Tanvir (you)").assertExists()
        composeRule.onNodeWithTag("assign_shared_list_item_chip_user-2")
            .performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("g-1|l-1|i-1|user-2"), assigned)
    }

    @Test
    fun `shared list item assign chiprow nobody unassigns`() {
        val assigned = mutableListOf<String?>()
        val item = sharedListItem().copy(assigneeUid = "user-1", assigneeName = "Ayesha")
        render(
            groupTasksEnabled = true,
            sharedListItemsOverride = listOf(item),
            onAssignSharedListItem = { _, _, _, assigneeUid -> assigned += assigneeUid },
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList(),
            initialSheetSharedListItem = item
        )

        // Batch 3 S4: the assignee meta line on the shared row plus
        // the sheet's own line — the text now exists twice.
        assertEquals(
            2,
            composeRule.onAllNodesWithText("Assigned to Ayesha").fetchSemanticsNodes().size
        )
        composeRule.onNodeWithTag("assign_shared_list_item_chip_nobody")
            .performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf<String?>(null), assigned)
    }

    @Test
    fun `shared list item sheet activity shows only this items entries`() {
        render(
            groupTasksEnabled = true,
            activityOverride = listOf(
                GroupActivityEntry(
                    id = "a-1", groupId = "g-1", actorUid = "user-1", actorName = "Ayesha",
                    type = GroupActivityType.LIST_ITEM_ADDED, itemId = "i-1",
                    itemTitle = "Milk 2 L",
                    createdAtEpochMillis = 1_700_000_000_000L
                ),
                GroupActivityEntry(
                    id = "a-2", groupId = "g-1", actorUid = "user-2", actorName = "Tanvir",
                    type = GroupActivityType.LIST_ITEM_ADDED, itemId = "i-2",
                    itemTitle = "Rice 10 kg",
                    createdAtEpochMillis = 1_700_000_000_000L
                )
            ),
            sharedListItemsOverride = listOf(
                sharedListItem(),
                sharedListItem(id = "i-2", text = "Rice 10 kg", addedByUid = "user-2")
            ),
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList(),
            initialSheetSharedListItem = sharedListItem()
        )

        // This item's entry renders in the detail AND the sheet (2);
        // the other item's entry renders in the detail only (1).
        assertEquals(
            2,
            composeRule.onAllNodesWithText("Ayesha added \u201CMilk 2 L\u201D")
                .fetchSemanticsNodes().size
        )
        assertEquals(
            1,
            composeRule.onAllNodesWithText("Tanvir added \u201CRice 10 kg\u201D")
                .fetchSemanticsNodes().size
        )
    }

    private fun groupEvent(
        id: String = "e-1",
        title: String = "Planning meet"
    ) = CalendarEventEntity(
        id = id, userId = "user-1", title = title,
        startEpochMillis = 1_800_000_000_000L,
        endEpochMillis = 1_800_003_600_000L,
        groupId = "g-1"
    )

    @Test
    fun `detail schedule section lists events`() {
        render(
            user = creator,
            groupTasksEnabled = true,
            allEvents = listOf(groupEvent()),
            initialSelectedGroup = group()
        )

        // Batch 3 (D3): "Schedule" is the section title AND the
        // row's Schedule chip — exactly two nodes.
        assertEquals(
            2,
            composeRule.onAllNodesWithText("Schedule").fetchSemanticsNodes().size
        )
        composeRule.onNodeWithText("1 events").assertExists()
        composeRule.onNodeWithText("Planning meet").assertExists()
    }

    @Test
    fun `openGroupId opens the detail for the notified group`() {
        render(
            groupTasksEnabled = true,
            groupNoticesEnabled = true,
            openGroupId = "g-1"
        )

        composeRule.onNodeWithTag("group_detail_backbar").assertIsDisplayed()
        composeRule.onNodeWithText("Ayesha").assertExists()
    }

    @Test
    fun `openGroupId with an unknown group stays on the list`() {
        render(
            groupTasksEnabled = true,
            groupNoticesEnabled = true,
            openGroupId = "g-gone"
        )

        composeRule.onNodeWithTag("group_detail_backbar").assertDoesNotExist()
        composeRule.onNodeWithText("DIU 41").assertExists()
    }

    // ---- Sprint 5-4: delete / leave (feature 33, spec §7)

    @Test
    fun `creator sees Delete group and confirming fires the callback`() {
        var deleted: String? = null
        render(
            user = creator,
            groupWorkEnabled = true,
            initialSelectedGroup = group(),
            onDeleteGroup = { deleted = it }
        )

        composeRule.onNodeWithText("Delete group").performScrollTo().performClick()
        composeRule.onNodeWithText("Delete this group?").assertIsDisplayed()
        composeRule.onNodeWithText("Delete").performClick()

        assertEquals("g-1", deleted)
    }

    @Test
    fun `member sees Leave group and confirming fires the callback`() {
        var left: String? = null
        render(
            groupWorkEnabled = true,
            initialSelectedGroup = group(),
            onLeaveGroup = { left = it }
        )

        composeRule.onNodeWithText("Leave group").performScrollTo().performClick()
        composeRule.onNodeWithText("Leave this group?").assertIsDisplayed()
        composeRule.onNodeWithText("Leave").performClick()

        assertEquals("g-1", left)
    }

    @Test
    fun `delete and leave buttons are hidden when groupWorkEnabled is off`() {
        render(initialSelectedGroup = group())

        composeRule.onNodeWithText("Delete group").assertDoesNotExist()
        composeRule.onNodeWithText("Leave group").assertDoesNotExist()
    }

    // ---- Sprint 5-5: assign + activity history (feature 36, Q10=(a))

    private fun activity(
        id: String = "a-1",
        type: String = GroupActivityType.TASK_CREATED,
        actorUid: String = "user-1",
        actorName: String = "Ayesha",
        itemTitle: String? = "Homework",
        assigneeName: String? = null,
        createdAt: Long = 2_000L
    ) = GroupActivityEntry(
        id, "g-1", actorUid, actorName, type,
        itemId = "i-1", itemTitle = itemTitle,
        assigneeName = assigneeName, createdAtEpochMillis = createdAt
    )

    @Test
    fun `creator detail shows the assignee name on a task row`() {
        render(
            user = creator,
            groupTasksEnabled = true,
            groupAssignEnabled = true,
            allTasks = listOf(
                groupTask().copy(assigneeUid = "user-2", assigneeName = "Tanvir")
            ),
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithText("Assigned to Tanvir").assertExists()
    }

    // Batch 3 (D15/D17) — one meta line: "Fri, Nov 20 · 5:00 PM"
    // shape, no "Due" prefix, assignee inline in the same meta row
    // (a separate Text element beside the date, wrapping per D8).
    // The expected meta is built with the same formatter as the
    // code — never a hardcoded, timezone-bound string.
    @Test
    fun `group detail task meta has no Due prefix and the assignee is inline`() {
        val expectedMeta = SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault())
            .format(Date(1_800_000_000_000L))
        render(
            user = creator,
            groupTasksEnabled = true,
            groupAssignEnabled = true,
            allTasks = listOf(
                groupTask().copy(assigneeUid = "user-2", assigneeName = "Tanvir")
            ),
            initialSelectedGroup = group()
        )

        // The meta node is exactly the formatted date — no "Due" prefix.
        composeRule.onNodeWithText(expectedMeta).assertExists()
        composeRule.onNodeWithText("Due", substring = true).assertDoesNotExist()
        // The assignee is its own Text element in the meta FlowRow,
        // not folded into the date string — the row merges its
        // descendants into one semantics node, so read that node's
        // Text list: merging concatenates the children's lists, so
        // the two Texts stay separate elements.
        val metaNode = composeRule.onNodeWithText(expectedMeta).fetchSemanticsNode()
        val nodeTexts = metaNode.config[SemanticsProperties.Text].map { it.text }
        assertTrue("meta should be its own text element", nodeTexts.contains(expectedMeta))
        assertTrue(
            "assignee should be its own text element",
            nodeTexts.contains("Assigned to Tanvir")
        )
    }

    @Test
    fun `creator assign button opens the chiprow sheet and picking a member fires the callback`() {
        val assigned = mutableListOf<Triple<String, String, String?>>()
        render(
            user = creator,
            groupTasksEnabled = true,
            groupAssignEnabled = true,
            allTasks = listOf(groupTask()),
            onAssignGroupTask = { groupId, taskId, uid -> assigned += Triple(groupId, taskId, uid) },
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithTag("assign_task_open").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assign_task_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("Assign task").assertIsDisplayed()
        composeRule.onNodeWithTag("assign_member_row_user-2").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(Triple("g-1", "t-1", "user-2")), assigned)
    }

    @Test
    fun `assign sheet marks the current assignee chip and Nobody unassigns`() {
        val assigned = mutableListOf<Triple<String, String, String?>>()
        render(
            user = creator,
            groupTasksEnabled = true,
            groupAssignEnabled = true,
            allTasks = listOf(
                groupTask().copy(assigneeUid = "user-2", assigneeName = "Tanvir")
            ),
            onAssignGroupTask = { groupId, taskId, uid -> assigned += Triple(groupId, taskId, uid) },
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithTag("assign_task_open").performScrollTo().performClick()
        composeRule.waitForIdle()
        // Batch 3 (D6): the current assignee is the teal .on chip —
        // the label is the plain name now, no "(assigned)" suffix.
        composeRule.onNodeWithTag("assign_member_row_user-2").assertExists()
        composeRule.onNodeWithText("Tanvir (assigned)").assertDoesNotExist()
        composeRule.onNodeWithTag("assign_member_row_nobody").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(Triple("g-1", "t-1", null)), assigned)
    }

    @Test
    fun `member detail shows the assignee but no assign button`() {
        render(
            user = memberUser,
            groupTasksEnabled = true,
            groupAssignEnabled = true,
            allTasks = listOf(
                groupTask().copy(assigneeUid = "user-2", assigneeName = "Tanvir")
            ),
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithText("Assigned to Tanvir").assertExists()
        composeRule.onNodeWithTag("assign_task_open").assertDoesNotExist()
    }

    @Test
    fun `activity card lists entries with their sentence`() {
        render(
            user = creator,
            groupTasksEnabled = true,
            groupAssignEnabled = true,
            activityOverride = listOf(
                activity("a-2", GroupActivityType.TASK_ASSIGNED, assigneeName = "Tanvir", createdAt = 3_000L),
                activity("a-1", GroupActivityType.TASK_CREATED, createdAt = 2_000L)
            ),
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithTag("activity_card").assertExists()
        composeRule.onNodeWithText("Ayesha assigned \u201CHomework\u201D to Tanvir").assertExists()
        composeRule.onNodeWithText("Ayesha created task \u201CHomework\u201D").assertExists()
    }

    // Batch 3 (D30/X14, D7) — activity kv rows: short date LEFT,
    // sentence RIGHT, same line, so in traversal order each date
    // precedes its sentence. Seeds are relative (now / yesterday)
    // so the short forms are "Today, h:mm a" / "Yesterday" in any
    // timezone; the expected Today string is built with the same
    // formatter as the code, never hardcoded.
    @Test
    fun `activity entries show the short date left of the sentence`() {
        val now = System.currentTimeMillis()
        val yesterday = now - 86_400_000L
        val expectedToday = "Today, " + SimpleDateFormat("h:mm a", Locale.getDefault())
            .format(Date(now))
        render(
            user = creator,
            groupTasksEnabled = true,
            groupAssignEnabled = true,
            activityOverride = listOf(
                activity("a-2", GroupActivityType.TASK_ASSIGNED, assigneeName = "Tanvir", createdAt = now),
                activity("a-1", GroupActivityType.TASK_CREATED, createdAt = yesterday)
            ),
            initialSelectedGroup = group()
        )

        val texts = traversalTexts()
        val firstDateIndex = texts.indexOfFirst { it.contains(expectedToday) }
        val firstSentenceIndex = texts.indexOfFirst {
            it.contains("Ayesha assigned \u201CHomework\u201D to Tanvir")
        }
        val secondDateIndex = texts.indexOfFirst { it.contains("Yesterday") }
        val secondSentenceIndex = texts.indexOfFirst {
            it.contains("Ayesha created task \u201CHomework\u201D")
        }
        assertTrue("today date should render", firstDateIndex >= 0)
        assertTrue("first sentence should render", firstSentenceIndex >= 0)
        assertTrue("yesterday date should render", secondDateIndex >= 0)
        assertTrue("second sentence should render", secondSentenceIndex >= 0)
        assertTrue(
            "today date ($firstDateIndex) should precede its sentence ($firstSentenceIndex)",
            firstDateIndex < firstSentenceIndex
        )
        assertTrue(
            "yesterday date ($secondDateIndex) should precede its sentence ($secondSentenceIndex)",
            secondDateIndex < secondSentenceIndex
        )
    }

    // Batch 3 (S9) — the shared-list detail's activity card is the
    // same kv shape as the group detail's: short date left of the
    // sentence. The activity() helper's hardcoded itemId "i-1"
    // passes the list filter (sharedListItem()'s id is "i-1"), so
    // no helper change is needed.
    @Test
    fun `shared list activity entries show the short date left of the sentence`() {
        val now = System.currentTimeMillis()
        val yesterday = now - 86_400_000L
        val expectedToday = "Today, " + SimpleDateFormat("h:mm a", Locale.getDefault())
            .format(Date(now))
        render(
            sharedListItemsOverride = listOf(sharedListItem()),
            activityOverride = listOf(
                activity("a-2", GroupActivityType.LIST_ITEM_ADDED, createdAt = now),
                activity("a-1", GroupActivityType.LIST_ITEM_COMPLETED, createdAt = yesterday)
            ),
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList()
        )

        composeRule.onNodeWithTag("shared_list_activity_card").assertExists()

        val texts = traversalTexts()
        val firstDateIndex = texts.indexOfFirst { it.contains(expectedToday) }
        val firstSentenceIndex = texts.indexOfFirst {
            it.contains("Ayesha added \u201CHomework\u201D")
        }
        val secondDateIndex = texts.indexOfFirst { it.contains("Yesterday") }
        val secondSentenceIndex = texts.indexOfFirst {
            it.contains("Ayesha completed \u201CHomework\u201D")
        }
        assertTrue("today date should render", firstDateIndex >= 0)
        assertTrue("first sentence should render", firstSentenceIndex >= 0)
        assertTrue("yesterday date should render", secondDateIndex >= 0)
        assertTrue("second sentence should render", secondSentenceIndex >= 0)
        assertTrue(
            "today date ($firstDateIndex) should precede its sentence ($firstSentenceIndex)",
            firstDateIndex < firstSentenceIndex
        )
        assertTrue(
            "yesterday date ($secondDateIndex) should precede its sentence ($secondSentenceIndex)",
            secondDateIndex < secondSentenceIndex
        )
    }

    @Test
    fun `activity card shows the empty state when there is no history`() {
        render(
            user = creator,
            groupTasksEnabled = true,
            groupAssignEnabled = true,
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithText("No activity yet.").assertExists()
    }

    @Test
    fun `activity card is hidden when groupAssignEnabled is off`() {
        render(
            user = creator,
            groupTasksEnabled = true,
            activityOverride = listOf(activity()),
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithTag("activity_card").assertDoesNotExist()
    }

    // ---- Shared lists (micro-task 6): the list delete + row tap ----

    @Test
    fun `shared list row tap opens the detail`() {
        render(
            sharedListsOverride = listOf(sharedList()),
            initialSelectedGroup = group()
        )

        composeRule.onNodeWithTag("shared_list_row_l-1").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("shared_list_detail_backbar").assertExists()
        composeRule.onNodeWithText("ADD AN ITEM").assertExists()
    }

    @Test
    fun `shared list detail back returns to the group detail`() {
        render(
            sharedListItemsOverride = listOf(sharedListItem()),
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList()
        )

        composeRule.onNodeWithContentDescription("Back to group").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("shared_list_detail_backbar").assertDoesNotExist()
        composeRule.onNodeWithTag("group_detail_backbar").assertExists()
    }

    @Test
    fun `delete list icon shows for the list creator`() {
        // memberUser (user-2) created this list — the icon shows even
        // though user-2 is not the group creator.
        render(
            sharedListItemsOverride = listOf(sharedListItem()),
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList(createdByUid = "user-2")
        )

        composeRule.onNodeWithTag("delete_shared_list_l-1").assertExists()
    }

    @Test
    fun `delete list icon shows for the group creator`() {
        render(
            user = creator,
            sharedListItemsOverride = listOf(sharedListItem()),
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList(createdByUid = "user-2")
        )

        composeRule.onNodeWithTag("delete_shared_list_l-1").assertExists()
    }

    @Test
    fun `delete list icon hides for a plain member`() {
        // memberUser (user-2) is neither the list creator (user-1)
        // nor the group creator (user-1).
        render(
            sharedListItemsOverride = listOf(sharedListItem()),
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList()
        )

        composeRule.onNodeWithTag("delete_shared_list_l-1").assertDoesNotExist()
    }

    @Test
    fun `delete list confirm calls the callback and closes the detail`() {
        val deleted = mutableListOf<Pair<String, String>>()
        render(
            groupTasksEnabled = true,
            sharedListItemsOverride = listOf(sharedListItem()),
            onDeleteSharedList = { groupId, listId -> deleted += groupId to listId },
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList(createdByUid = "user-2")
        )

        composeRule.onNodeWithTag("delete_shared_list_l-1").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete this list?").assertExists()
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("g-1" to "l-1"), deleted)
        composeRule.onNodeWithTag("shared_list_detail_backbar").assertDoesNotExist()
        composeRule.onNodeWithTag("group_detail_backbar").assertExists()
    }

    @Test
    fun `delete list cancel keeps the detail open`() {
        val deleted = mutableListOf<Pair<String, String>>()
        render(
            groupTasksEnabled = true,
            sharedListItemsOverride = listOf(sharedListItem()),
            onDeleteSharedList = { groupId, listId -> deleted += groupId to listId },
            initialSelectedGroup = group(),
            initialSelectedSharedList = sharedList(createdByUid = "user-2")
        )

        composeRule.onNodeWithTag("delete_shared_list_l-1").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()

        assertTrue(deleted.isEmpty())
        composeRule.onNodeWithTag("shared_list_detail_backbar").assertExists()
    }

}

/** Sprint 5-1 — the invite link format (pure, no Compose). */
class GroupInviteLinkTest {

    @Test
    fun `join link carries the code as a query param`() {
        assertEquals(
            "https://tanvir-durlove.github.io/nudgy/join?code=K7Q2XA",
            groupJoinLink("K7Q2XA")
        )
    }

    @Test
    fun `invite text names the group and the link`() {
        assertEquals(
            "Join \"DIU 41\" on Nudgy: https://tanvir-durlove.github.io/nudgy/join?code=K7Q2XA",
            groupInviteText("DIU 41", "K7Q2XA")
        )
    }
}
