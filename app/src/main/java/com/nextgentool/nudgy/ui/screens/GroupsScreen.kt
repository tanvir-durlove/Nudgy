package com.nextgentool.nudgy.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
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
import com.nextgentool.nudgy.data.repository.GroupCompletion
import com.nextgentool.nudgy.data.repository.GroupError
import com.nextgentool.nudgy.data.repository.GroupMember
import com.nextgentool.nudgy.data.repository.GroupNotice
import com.nextgentool.nudgy.data.repository.GroupResult
import com.nextgentool.nudgy.data.repository.MAX_NOTICE_TEXT_LENGTH
import com.nextgentool.nudgy.data.repository.activityDisplayText
import com.nextgentool.nudgy.data.repository.effectiveCompletion
import com.nextgentool.nudgy.data.repository.formatCompletionCount
import com.nextgentool.nudgy.domain.startOfDayMillis
import com.nextgentool.nudgy.ui.components.NudgyCheckbox
import com.nextgentool.nudgy.ui.components.NudgyChip
import com.nextgentool.nudgy.ui.components.NudgyDialog
import com.nextgentool.nudgy.ui.components.NudgyBackBar
import com.nextgentool.nudgy.ui.components.NudgyIcons
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.components.NudgySheet
import com.nextgentool.nudgy.ui.components.NudgySheetHeader
import com.nextgentool.nudgy.ui.components.NudgyToast
import com.nextgentool.nudgy.ui.components.priorityDotColor
import com.nextgentool.nudgy.ui.sheets.EditTaskSheet
import com.nextgentool.nudgy.ui.sheets.GroupScheduleSheet
import com.nextgentool.nudgy.ui.sheets.GroupTaskDetailSheet
import com.nextgentool.nudgy.ui.sheets.SharedListItemSheet
import com.nextgentool.nudgy.ui.theme.NudgyAvatarPalettes
import com.nextgentool.nudgy.ui.theme.NudgyBorder
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyDoneChipBorder
import com.nextgentool.nudgy.ui.theme.NudgyError
import com.nextgentool.nudgy.ui.theme.NudgyFieldBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTealDark
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyTrack
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Groups tab (Group v1).
 *
 * List view: the user's groups with join codes. Detail view: the group's items
 * (tasks + schedules) with origin context. Rules enforced here:
 * - Guests see a sign-in prompt, never create/join controls.
 * - Only the creator sees Add task / Add schedule and the task/schedule delete icons.
 * - Figma redesign: hero + avatar cards, invite-code card, local progress bar;
 *   copy is generic; theme is Groups-only, token-based.
 * - Sprint 7 detail restyle (prototype scr-group-detail): backbar with the
 *   group name + RolePill; the notice card pinned at the top with the send
 *   flow in an inline card (the SendNoticeSheet is gone); "Group tasks &
 *   schedules" sec-title + intro with a two-pill seg as the creation entry
 *   (each pill opens the same sheet as the old buttons — no inline
 *   quick-add field, the sheets carry the full forms); task rows as
 *   .task buttons (checkbox + priority dot + donechip); Members, Schedule,
 *   Activity as sec-titles above cards; the invite code as a cream codebox.
 *   The aggregate "My progress" card is gone (the prototype has none —
 *   the per-task donechips carry the same info). Shared lists have no
 *   section yet (no shared-list data flows into the detail — that lands
 *   with the Shared-list micro-task).
 * - Restyle: one card system (20dp radius, 2dp elevation, 16dp card padding,
 *   20dp section gaps). Every section lives inside its own card (header +
 *   divider + rows) so no title is bare text on the background; member rows
 *   are avatar rows in a card.
 * - Tapping a group task opens EditTaskSheet for the creator (cloud write via
 *   GroupRepository) and the read-only GroupTaskDetailSheet for members
 *   (local completion toggle only).
 * - Schedule edit is not in v1: the creator deletes and re-creates a schedule
 *   to change it (see GroupScheduleSheet note).
 * - Phase 3: group detail shows the member list and a share-invite button;
 *   the creator sees Delete group, members see Leave (both confirmed).
 * - Sprint 5-1: the group-work sections (tasks, schedules, delete/leave)
 *   are gated behind groupWorkEnabled and land in S5-2/S5-4; until then
 *   the detail shows members + a placeholder.
 * - Sprint 5-2: the task/schedule sections moved behind groupTasksEnabled
 *   (split from groupWorkEnabled, which gates delete/leave). Each group
 *   task row shows the shared completion count
 *   ("৩/৫ করেছে", denominator = current members); tapping the count
 *   lists who completed it. The count is tasks-only (Q4=(a)).
 * - Sprint 5-4: delete/leave land (feature 33) — the creator's Delete
 *   group cascade and the member's Leave + rejoin, both confirmed, now
 *   behind groupWorkEnabled (ON in the NavHost).
 * - Sprint 5-3: the notices card behind groupNoticesEnabled — text-only
 *   admin notices (Q2=(a)), newest first, live via the listener; only
 *   the creator sees Post a new notice. A notification tap opens the detail
 *   for the notified group (openGroupId).
 * - Sprint 5-5: assign + activity history (feature 36, Q10=(a)) behind
 *   groupAssignEnabled — only the creator assigns (Q3=(b)); the
 *   assignee's name shows on the task row (and in the member's own
 *   list, from the denormalized name on the row); the Activity card
 *   lists who did what, newest first, live via the listener.
 * - Design Batch 3 Part B (Groups geometry/structure): prototype
 *   geometry throughout (backbar 40/gap6/-8, seg white-selected,
 *   memberrow role-under-name, activity kv date-left, shared-item
 *   assignee meta + comments chip, comment bubbles); who-completed
 *   and assign are bottom sheets / chiprows (D6); the Schedule
 *   section stays separate, restyled (D3). Behaviour guardrails
 *   unchanged: creator-only create/edit/assign/delete, members
 *   only complete, shared lists any-member.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupsScreen(
    user: NudgyUser,
    groups: List<GroupEntity>,
    allTasks: List<TaskEntity>,
    allEvents: List<CalendarEventEntity>,
    onCreateGroup: suspend (name: String) -> GroupResult<GroupEntity>,
    onJoinGroup: suspend (code: String) -> GroupResult<GroupEntity>,
    // The group-work callbacks (tasks, schedules, delete/leave) all
    // landed by S5-4; they still default to no-ops here so the screen
    // stays renderable in tests that pass only the create/join/member
    // wiring, never dead buttons.
    onCreateGroupTask: (
        groupId: String, title: String, description: String?, dueEpochMillis: Long,
        priority: Priority, category: TaskCategory, reminderSet: Boolean
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onCreateGroupSchedule: (
        groupId: String, title: String, startEpochMillis: Long, endEpochMillis: Long,
        locationOrLink: String?, eventType: String
    ) -> Unit = { _, _, _, _, _, _ -> },
    onUpdateGroupTask: (groupId: String, task: TaskEntity) -> Unit = { _, _ -> },
    onSignInClick: () -> Unit = {},
    onDeleteGroupItem: (groupId: String, itemId: String, isTask: Boolean) -> Unit = { _, _, _ -> },
    onDeleteGroup: (groupId: String) -> Unit = {},
    onLeaveGroup: (groupId: String) -> Unit = {},
    // Member list (minimization): cached rows flow from Room instantly,
    // refresh fetches remotely in the background on every detail open.
    onObserveMembers: (groupId: String) -> Flow<List<GroupMember>>,
    onRefreshMembers: suspend (groupId: String) -> List<GroupMember>,
    onToggleTask: (TaskEntity) -> Unit = {},
    // Ads placement: detail/edit-sheet toggles count like list
    // toggles, but a due interstitial defers past the open sheet.
    // Defaults to the list callback so existing call sites are
    // unchanged; NavHost passes the UI_DETAIL variant.
    onToggleTaskFromDetail: (TaskEntity) -> Unit = onToggleTask,
    // Sprint 5-2 — the shared completion per item doc (raw map from the
    // ViewModel; the detail filters each row to current members with
    // effectiveCompletion, Q6=(a)). Tasks only — schedules carry no count.
    completions: Map<String, GroupCompletion> = emptyMap(),
    // Sprint 5-2 — task/schedule sections. Split from groupWorkEnabled
    // (S5-4: delete/leave) so the task UI lands without dead buttons.
    groupTasksEnabled: Boolean = false,
    // Sprint 5-4 — group delete/leave (feature 33, spec §7): the
    // creator's Delete group cascade and the member's Leave + rejoin,
    // both confirmed. ON in the NavHost.
    groupWorkEnabled: Boolean = false,
    // Sprint 5-3 — notices (feature 32, Q2=(a) text-only). Same
    // observe + refresh pattern as members; the list is live via the
    // listener, the refresh warms it on detail open.
    groupNoticesEnabled: Boolean = false,
    onObserveNotices: (groupId: String) -> Flow<List<GroupNotice>> = { flowOf(emptyList()) },
    onRefreshNotices: suspend (groupId: String) -> List<GroupNotice> = { emptyList() },
    onSendNotice: (groupId: String, text: String) -> Unit = { _, _ -> },
    // Sprint 5-5 — assign + activity history (feature 36, Q10=(a)).
    // Same observe + refresh pattern as notices; the assign sheet is
    // creator-only (Q3=(b) — assigning is an edit). A null assignee
    // unassigns.
    groupAssignEnabled: Boolean = false,
    onObserveActivity: (groupId: String) -> Flow<List<GroupActivityEntry>> = { flowOf(emptyList()) },
    onRefreshActivity: suspend (groupId: String) -> List<GroupActivityEntry> = { emptyList() },
    onAssignGroupTask: (groupId: String, itemId: String, assigneeUid: String?) -> Unit = { _, _, _ -> },
    // Shared lists (micro-task 3): same observe pattern as
    // notices/activity; the create callback is fire-and-forget (the
    // ViewModel toasts errors on groupTaskError) and the counts
    // callback loads "N items · M done" per list (the repo has no
    // counts Flow). No creator gate — any member may create a list
    // (Q1=(a)); guests never reach the detail.
    onObserveSharedLists: (groupId: String) -> Flow<List<SharedListEntity>> = { flowOf(emptyList()) },
    onCreateSharedList: (groupId: String, name: String) -> Unit = { _, _ -> },
    onGetSharedListCounts: suspend (listId: String) -> Pair<Int, Int> = { 0 to 0 },
    // Shared lists (micro-task 4): the list detail screen lives
    // inside GroupsScreen as selectedSharedList state (same pattern
    // as selectedGroup — no new NavHost route, no BackHandler).
    // Item toggle/delete are any-member actions (Q1=(a)); the repo
    // enforces the delete rule (adder or group creator) and the
    // screen only shows the delete icon to those two.
    onObserveSharedListItems: (listId: String) -> Flow<List<SharedListItemEntity>> = { flowOf(emptyList()) },
    onAddSharedListItem: (groupId: String, listId: String, text: String) -> Unit = { _, _, _ -> },
    onToggleSharedListItem: (groupId: String, listId: String, item: SharedListItemEntity) -> Unit = { _, _, _ -> },
    onDeleteSharedListItem: (groupId: String, listId: String, itemId: String) -> Unit = { _, _, _ -> },
    // Shared lists (micro-task 6): the list delete — only the list
    // creator or the group creator (Q1=(a)); the repo enforces it
    // and the screen only shows the icon to those two.
    onDeleteSharedList: (groupId: String, listId: String) -> Unit = { _, _ -> },
    // Shared lists (micro-task 5): the item sheet — Mark done (the
    // micro-task 4 toggle), assign (any member, Q1=(a)), comments,
    // this item's activity. No attachments (Q2, parked to Phase 2).
    onObserveSharedListComments: (itemId: String) -> Flow<List<SharedListCommentEntity>> = { flowOf(emptyList()) },
    // Design Batch 3 (D5): live per-item comment counts for the
    // shared-list row chip (bubble + count), keyed by item id.
    onObserveSharedListCommentCounts: (listId: String) -> Flow<Map<String, Int>> = { flowOf(emptyMap()) },
    onAssignSharedListItem: (groupId: String, listId: String, itemId: String, assigneeUid: String?) -> Unit = { _, _, _, _ -> },
    onAddSharedListComment: (groupId: String, listId: String, itemId: String, text: String) -> Unit = { _, _, _, _ -> },
    onDeleteSharedListComment: (groupId: String, listId: String, itemId: String, commentId: String) -> Unit = { _, _, _, _ -> },
    // Sprint 5-3 — notification tap: opens the detail for this group
    // (the worker puts the group id in the launch intent; MainActivity
    // feeds it through NudgyApp → NavHost). Consumed once — even when
    // the group is not found (stale id), so a later tap can never loop.
    openGroupId: String? = null,
    onOpenGroupIdConsumed: () -> Unit = {},
    prefillJoinCode: String? = null,
    onPrefillJoinCodeConsumed: () -> Unit = {},
    // Detail entry: opens the detail for this group on first composition.
    // The NavHost leaves it null (tap-to-open); S5-3 notification taps
    // will pass the notified group here. The detail test also uses it:
    // the row tap proved untestable in the Robolectric harness (the
    // detail opened in only 1 of 4 diagnostic CI rounds with identical
    // tap code), so the tap itself is verified on the device (§10) and
    // CI verifies the detail rendering through this entry point.
    initialSelectedGroup: GroupEntity? = null,
    // Shared list detail entry (micro-task 4): same reason as
    // initialSelectedGroup — CI opens the list detail through this
    // entry point; the row tap is verified on the device.
    initialSelectedSharedList: SharedListEntity? = null,
    // Shared list item sheet entry (micro-task 5): same reason —
    // CI opens the sheet through this entry point; the row tap is
    // verified on the device.
    initialSheetSharedListItem: SharedListItemEntity? = null,
    // Device findings 2026-12-13 (item 2): Groups-tab reselection
    // counter from the bottom nav — each increment returns to the
    // groups list (detail/shared-list state lives here, not on
    // the nav stack, so a nav pop alone cannot reset it).
    resetSignal: Int = 0,
    // Offline local-first: writes saved on this phone but not yet
    // acked by the server. >0 shows the pending banner with a retry
    // tap — never a silent "saved" that only exists locally.
    pendingWriteCount: Int = 0,
    onRetryPendingWrites: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    // Sprint 7 — prototype accents for the list restyle. The Groups
    // screen's own palette already matches the Sprint 7 light tokens
    // (canvas #F4F6F5, charcoal #111827, muted #475569), so those stay.
    val teal = colorResource(R.color.nudgy_teal)
    val tealSoft = colorResource(R.color.nudgy_teal_soft)
    val tealDark = colorResource(R.color.nudgy_teal_dark)
    val cream = colorResource(R.color.nudgy_cream)
    val creamDark = colorResource(R.color.nudgy_cream_dark)
    val taskDateFormatter = remember {
        SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault())
    }
    val eventTimeFormatter = remember {
        SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault())
    }

    var selectedGroup by remember { mutableStateOf(initialSelectedGroup) }
    // Sprint 7 — the join/create flows live in inline cards on the
    // list now (prototype scr-groups), not in bottom sheets: the join
    // card is always visible, the create card opens from the
    // "Create a group" button. Same callbacks, same validation, same
    // results — only the presentation moved.
    val scope = rememberCoroutineScope()
    var joinCode by remember { mutableStateOf("") }
    var joinError by remember { mutableStateOf<GroupError?>(null) }
    var joinBusy by remember { mutableStateOf(false) }
    var showCreateCard by remember { mutableStateOf(false) }
    var createName by remember { mutableStateOf("") }
    var createError by remember { mutableStateOf<GroupError?>(null) }
    var createBusy by remember { mutableStateOf(false) }
    // Deep-link prefill (one-shot): MainActivity delivers a join code
    // from an App Links intent; it fills the join card's field and the
    // user still taps Join — never auto-joined.
    LaunchedEffect(prefillJoinCode) {
        if (prefillJoinCode != null) {
            joinCode = prefillJoinCode.uppercase().filter { it.isLetterOrDigit() }
            onPrefillJoinCodeConsumed()
        }
    }
    var showCreateSchedule by remember { mutableStateOf(false) }
    // Design fix 6 — group quick-add (prototype scr-group-detail):
    // the seg pills switch mode now (they no longer open the sheets);
    // the field + Save below them do the creating. quickAddHint holds
    // the type-first / saved message, or null for the default hint.
    // quickAddScheduleTitle carries the typed title into the schedule
    // sheet when schedule mode's Save opens it.
    var quickAddMode by remember { mutableStateOf(GroupQuickAddMode.TASK) }
    var quickAddText by remember { mutableStateOf("") }
    var quickAddHint by remember { mutableStateOf<String?>(null) }
    var quickAddScheduleTitle by remember { mutableStateOf("") }
    val quickAddFocusRequester = remember { FocusRequester() }
    var editTask by remember { mutableStateOf<TaskEntity?>(null) }
    var detailTask by remember { mutableStateOf<TaskEntity?>(null) }
    // Sprint 5-2 — the task whose "who completed" list is open.
    var whoCompletedTask by remember { mutableStateOf<TaskEntity?>(null) }
    // Sprint 5-5 — the task whose assign sheet is open (creator only).
    var assignTask by remember { mutableStateOf<TaskEntity?>(null) }
    var schedulePendingDelete by remember { mutableStateOf<CalendarEventEntity?>(null) }
    var taskPendingDelete by remember { mutableStateOf<TaskEntity?>(null) }
    // Shared lists (micro-task 4): the shared-list item awaiting its
    // delete confirm dialog (same pattern as taskPendingDelete).
    var sharedListItemPendingDelete by remember { mutableStateOf<SharedListItemEntity?>(null) }
    // Shared lists (micro-task 6): the shared list awaiting its
    // delete confirm dialog. It lives in the groupTasksEnabled block
    // below (same gate as the item-delete dialog — ON in the NavHost),
    // so tests must pass groupTasksEnabled = true to open it.
    var sharedListPendingDelete by remember { mutableStateOf<SharedListEntity?>(null) }
    var deleteGroupTarget by remember { mutableStateOf<GroupEntity?>(null) }
    var leaveGroupTarget by remember { mutableStateOf<GroupEntity?>(null) }
    // Members for the selected group, observed declaratively:
    // collectAsState is driven by the composition, so the rows arrive
    // with recomposition. (A manual LaunchedEffect + collect did not
    // deliver in the Robolectric harness — the detail test's members
    // never arrived in rounds 5-8.) The refresh effect only warms the
    // cache and records whether the refresh came back empty, for the
    // "No members yet." fallback.
    val selectedGroupId = selectedGroup?.groupId
    val membersFlow = remember(selectedGroupId) {
        if (selectedGroupId == null) flowOf(emptyList())
        else onObserveMembers(selectedGroupId)
    }
    val flowMembers by membersFlow.collectAsState(initial = null)
    var refreshEmpty by remember(selectedGroupId) { mutableStateOf(false) }
    LaunchedEffect(selectedGroupId) {
        val groupId = selectedGroupId ?: return@LaunchedEffect
        val refreshed = try {
            onRefreshMembers(groupId)
        } catch (e: Exception) {
            emptyList()
        }
        if (refreshed.isEmpty()) refreshEmpty = true
    }
    // An empty flow emission means "not loaded yet" (a group always has
    // its creator as a member): keep the loading state until real rows
    // arrive, unless the refresh already came back empty.
    val members: List<GroupMember>? = when {
        flowMembers != null && flowMembers!!.isNotEmpty() -> flowMembers
        refreshEmpty -> emptyList()
        else -> null
    }
    // Sprint 5-3 — notices for the selected group, observed
    // declaratively (same pattern as members). An empty list is a real
    // state ("No notices yet."), not loading — no tri-state needed.
    var showSendNotice by remember { mutableStateOf(false) }
    // Sprint 7 — the notice draft for the inline send card (same
    // validation as the old sheet: capped at MAX_NOTICE_TEXT_LENGTH).
    var noticeText by remember { mutableStateOf("") }
    val noticesFlow = remember(selectedGroupId) {
        if (selectedGroupId == null) flowOf(emptyList())
        else onObserveNotices(selectedGroupId)
    }
    val notices by noticesFlow.collectAsState(initial = emptyList())
    LaunchedEffect(selectedGroupId) {
        val groupId = selectedGroupId ?: return@LaunchedEffect
        try {
            onRefreshNotices(groupId)
        } catch (e: Exception) {
            // Refresh is best-effort — the listener feeds the list.
        }
    }
    // Sprint 5-5 — activity history for the selected group, observed
    // declaratively (same pattern as notices). An empty list is a real
    // state ("No activity yet."), not loading — no tri-state needed.
    val activityFlow = remember(selectedGroupId) {
        if (selectedGroupId == null) flowOf(emptyList())
        else onObserveActivity(selectedGroupId)
    }
    val activity by activityFlow.collectAsState(initial = emptyList())
    LaunchedEffect(selectedGroupId) {
        val groupId = selectedGroupId ?: return@LaunchedEffect
        try {
            onRefreshActivity(groupId)
        } catch (e: Exception) {
            // Refresh is best-effort — the listener feeds the list.
        }
    }
    // Shared lists (micro-task 3) — observed declaratively, same
    // pattern as notices/activity. An empty list is a real state
    // ("No shared lists yet."), not loading — no tri-state needed.
    // The counts have no Flow (the repo only has the suspend
    // getters), so they load in an effect and sit in state.
    val sharedListsFlow = remember(selectedGroupId) {
        if (selectedGroupId == null) flowOf(emptyList())
        else onObserveSharedLists(selectedGroupId)
    }
    val sharedLists by sharedListsFlow.collectAsState(initial = emptyList())
    var sharedListCounts by remember(selectedGroupId) { mutableStateOf<Map<String, Pair<Int, Int>>>(emptyMap()) }
    LaunchedEffect(sharedLists) {
        val counts = mutableMapOf<String, Pair<Int, Int>>()
        for (list in sharedLists) {
            counts[list.id] = try {
                onGetSharedListCounts(list.id)
            } catch (e: Exception) {
                0 to 0
            }
        }
        sharedListCounts = counts
    }
    var showCreateSharedList by remember(selectedGroupId) { mutableStateOf(false) }
    var newSharedListName by remember(selectedGroupId) { mutableStateOf("") }
    // The create call is fire-and-forget, so the card closes only
    // when the new list actually lands in the flow — on failure the
    // card stays open with the typed name intact (the error toasts
    // on groupTaskError). The pending total is the list size at
    // submit time, so a duplicate name still needs a genuinely new
    // row to close the card.
    var pendingSharedListTotal by remember(selectedGroupId) { mutableStateOf<Int?>(null) }
    LaunchedEffect(sharedLists, pendingSharedListTotal) {
        val pending = pendingSharedListTotal ?: return@LaunchedEffect
        if (sharedLists.size > pending) {
            showCreateSharedList = false
            newSharedListName = ""
            pendingSharedListTotal = null
        }
    }
    // Shared list detail (micro-task 4): same state pattern as
    // selectedGroup — the detail lives inside GroupsScreen, no new
    // NavHost route. The items are observed declaratively (same
    // pattern as notices/activity); the add field clears only when
    // the new item actually lands in the flow (same pending-total
    // pattern as the create card above).
    var selectedSharedList by remember(selectedGroupId) {
        mutableStateOf(initialSelectedSharedList)
    }
    LaunchedEffect(resetSignal) {
        if (resetSignal > 0) {
            selectedSharedList = null
            selectedGroup = null
        }
    }
    val selectedSharedListId = selectedSharedList?.id
    val sharedListItemsFlow = remember(selectedSharedListId) {
        if (selectedSharedListId == null) flowOf(emptyList())
        else onObserveSharedListItems(selectedSharedListId)
    }
    val sharedListItems by sharedListItemsFlow.collectAsState(initial = emptyList())
    // Design Batch 3 (D5): comment counts for the open list's rows.
    val commentCountsFlow = remember(selectedSharedListId) {
        if (selectedSharedListId == null) flowOf(emptyMap())
        else onObserveSharedListCommentCounts(selectedSharedListId)
    }
    val sharedListCommentCounts by commentCountsFlow.collectAsState(initial = emptyMap())
    var newSharedListItemText by remember(selectedSharedListId) { mutableStateOf("") }
    var pendingSharedListItemTotal by remember(selectedSharedListId) { mutableStateOf<Int?>(null) }
    LaunchedEffect(sharedListItems, pendingSharedListItemTotal) {
        val pending = pendingSharedListItemTotal ?: return@LaunchedEffect
        if (sharedListItems.size > pending) {
            newSharedListItemText = ""
            pendingSharedListItemTotal = null
        }
    }
    // Shared lists (micro-task 5): the item sheet — opened by tapping
    // an item row in the list detail; the comments are observed
    // declaratively (same pattern as notices/activity).
    var sheetSharedListItem by remember { mutableStateOf(initialSheetSharedListItem) }
    val sheetSharedListItemId = sheetSharedListItem?.id
    val sheetCommentsFlow = remember(sheetSharedListItemId) {
        if (sheetSharedListItemId == null) flowOf(emptyList())
        else onObserveSharedListComments(sheetSharedListItemId)
    }
    val sheetComments by sheetCommentsFlow.collectAsState(initial = emptyList())
    // Sprint 5-3 — notification tap: open the detail once the group
    // list has loaded (a stale id is consumed without opening).
    LaunchedEffect(openGroupId, groups) {
        if (openGroupId != null && groups.isNotEmpty()) {
            groups.firstOrNull { it.groupId == openGroupId }?.let { selectedGroup = it }
            onOpenGroupIdConsumed()
        }
    }
    // A group deleted elsewhere (creator cascade, member purge) must not
    // linger as a stale detail view.
    LaunchedEffect(groups) {
        val selected = selectedGroup
        if (selected != null && groups.none { it.groupId == selected.groupId }) {
            selectedGroup = null
            selectedSharedList = null
            sheetSharedListItem = null
        }
    }

    fun copyCode(code: String) {
        clipboardManager.setText(AnnotatedString(code))
        NudgyToast.show(context.getString(R.string.group_code_copied, code))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NudgyCanvas)
            .verticalScroll(rememberScrollState())
            // Batch 9 X-14: keyboard inset for the shared-list
            // composer (and this screen's other fields), matching
            // Create's scroll-column placement.
            .imePadding()
            // Prototype screen pad: 6 top, 18 sides. The Scaffold's
            // innerPadding already clears the bottom bar, so no
            // banner spacer is needed at the list's end (Batch 3 G15).
            .padding(
                start = NudgyTokens.screenPadding,
                end = NudgyTokens.screenPadding,
                top = 6.dp,
                bottom = 16.dp
            )
    ) {
        if (user.isGuest) {
            Text(
                stringResource(R.string.group_title),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 21.sp, fontWeight = FontWeight.ExtraBold
                ),
                color = NudgyCharcoal,
                // Batch 9 G1: prototype title margin-top 4.
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                shape = NudgyTokens.cardRadius,
                color = NudgyCard,
                border = BorderStroke(1.dp, NudgyCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        stringResource(R.string.group_sign_in_to_use),
                        style = MaterialTheme.typography.titleMedium,
                        color = NudgyCharcoal,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.group_sign_in_needed_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyMuted,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onSignInClick,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NudgyPrimary,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(100.dp),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Text(
                            stringResource(R.string.group_sign_in),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 15.sp, fontWeight = FontWeight.Medium
                            ),
                            color = Color.White
                        )
                    }
                }
            }
            return@Column
        }

        if (pendingWriteCount > 0) {
            Surface(
                shape = NudgyTokens.cardRadius,
                color = NudgyCard,
                border = BorderStroke(1.dp, NudgyCardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .testTag("group_pending_writes_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            R.string.group_pending_writes, pendingWriteCount
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyCharcoal,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRetryPendingWrites) {
                        Text(
                            text = stringResource(R.string.group_pending_retry),
                            color = tealDark,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        val group = selectedGroup
        if (group == null) {
            // ------------------------------------------------ list view
            // Sprint 7 — title + intro (prototype scr-groups,
            // verbatim). The hero banner and its Create / Join with
            // code buttons are gone: join and create live in inline
            // cards below the list now.
            Text(
                stringResource(R.string.group_title),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 21.sp, fontWeight = FontWeight.ExtraBold
                ),
                color = NudgyCharcoal,
                // Batch 9 G1: prototype title margin-top 4.
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                stringResource(R.string.group_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
            Spacer(modifier = Modifier.height(14.dp))
            // Design fix 19 (G-3) — the prototype has no empty-state
            // card: with no groups the screen is just the title + intro
            // + the Join card and Create button below (they are the
            // guidance — the card only repeated them).
            groups.sortedBy { it.name.lowercase() }.forEach { item ->
                val itemTaskCount = allTasks.count {
                    it.groupId == item.groupId && !it.isCompleted
                }
                // Sprint 7 — prototype avatar (.avatar): a 44dp
                // circle with the group's first letter; teal-soft
                // by default, cream for the hashed variant (the
                // prototype's .coralbg).
                val isCreamAvatar = (item.name.hashCode() and Int.MAX_VALUE) % 2 == 1
                val isCreator = item.creatorUid == user.uid
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = NudgyCard,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    onClick = { selectedGroup = item },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .testTag("group_row_${item.groupId}")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(if (isCreamAvatar) cream else tealSoft)
                        ) {
                            Text(
                                text = item.name.firstOrNull { it.isLetter() }?.uppercase() ?: "G",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold, fontSize = 16.sp
                                ),
                                color = if (isCreamAvatar) NudgyCharcoal else tealDark
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 15.5.sp, fontWeight = FontWeight.Medium
                                ),
                                color = NudgyCharcoal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(5.dp))
                            // D8: meta wraps (bn length), never the
                            // prototype's nowrap-scroll clip.
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                // Design fix 19 (G-1) — the prototype
                                // meta is "N members · M open tasks":
                                // the member count comes from the Room
                                // cache via onObserveMembers (the
                                // detail's observe pattern, per row).
                                // With no cached members yet the meta
                                // stays task-only — "0 members" would be
                                // a lie (a group always has its
                                // creator). The join code is gone from
                                // the row (the prototype has none) — it
                                // still lives in the detail's invite
                                // card.
                                GroupRowMeta(
                                    groupId = item.groupId,
                                    taskCount = itemTaskCount,
                                    onObserveMembers = onObserveMembers
                                )
                                RolePill(isCreator = isCreator)
                                // Sprint 7 — the prototype shows the
                                // teal "+ Add task" chip on every
                                // row, but the admin-only rule
                                // (Sprint 5 Q3, Tanvir's correction)
                                // forbids a member from creating a
                                // group task: the chip renders for
                                // creators only and opens the detail,
                                // where Add task lives at the top of
                                // the task list (the prototype's own
                                // note says creation happens there).
                                // Never a dead button for members.
                                if (isCreator) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(100.dp))
                                            .background(teal)
                                            .clickable { selectedGroup = item }
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                            .testTag("group_add_task_${item.groupId}")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.common_add_task),
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = 11.5.sp, fontWeight = FontWeight.Medium
                                            ),
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                        }
                        Icon(
                            imageVector = NudgyIcons.ChevronRight,
                            contentDescription = null,
                            tint = NudgyMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            // Sprint 7 — tiny note (prototype-verbatim): creation
            // happens in the detail, at the top of its task list.
            // Only when the list is non-empty — with no groups there is
            // nothing to tap yet.
            if (groups.isNotEmpty()) {
                Text(
                    text = buildAnnotatedString {
                        append(stringResource(R.string.group_tap_hint_start))
                        withStyle(SpanStyle(color = tealDark, fontWeight = FontWeight.Bold)) {
                            append(stringResource(R.string.group_tap_hint_bold))
                        }
                        append(stringResource(R.string.group_tap_hint_end))
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                    color = NudgyMuted,
                    modifier = Modifier.padding(start = 2.dp, top = 2.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
            // Sprint 7 — Join card (prototype scr-groups): always
            // visible; same validation, error display and callback as
            // the old sheet — only the presentation moved inline.
            Surface(
                shape = NudgyTokens.cardRadius,
                color = NudgyCard,
                shadowElevation = NudgyTokens.cardElevation,
                border = BorderStroke(1.dp, NudgyCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        stringResource(R.string.group_join_title),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold, fontSize = 15.5.sp
                        ),
                        color = NudgyCharcoal
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.group_join_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyMuted
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = joinCode,
                            onValueChange = {
                                joinCode = it.uppercase().filter { ch -> ch.isLetterOrDigit() }
                                joinError = null
                            },
                            placeholder = {
                                Text(
                                    stringResource(R.string.group_join_code_hint),
                                    color = NudgyDim
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = teal,
                                unfocusedBorderColor = NudgyFieldBorder
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                if (joinCode.isBlank() || joinBusy) return@Button
                                joinBusy = true
                                scope.launch {
                                    when (val result = onJoinGroup(joinCode)) {
                                        is GroupResult.Ok -> {
                                            joinCode = ""
                                            joinError = null
                                            joinBusy = false
                                        }
                                        is GroupResult.Err -> {
                                            joinError = result.error
                                            joinBusy = false
                                        }
                                    }
                                }
                            },
                            enabled = joinCode.isNotBlank() && !joinBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = teal),
                            shape = RoundedCornerShape(100.dp),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Text(
                                text = if (joinBusy) stringResource(R.string.group_joining) else stringResource(R.string.group_join),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp, fontWeight = FontWeight.Medium
                                ),
                                color = Color.White
                            )
                        }
                    }
                    joinError?.let { error ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(groupErrorStringRes(error)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = NudgyError
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.group_rejoin_hint),
                        // Batch 9 G10: .tiny 12, margin 8px 2px 0.
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                        color = NudgyMuted,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            // Sprint 7 — "Create a group" soft block button (prototype
            // scr-groups): toggles the create card below, like the
            // Templates inline-create pattern (S6-4 step 3c).
            Button(
                onClick = { showCreateCard = !showCreateCard },
                colors = ButtonDefaults.buttonColors(
                    containerColor = tealSoft,
                    contentColor = tealDark
                ),
                shape = RoundedCornerShape(100.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
            ) {
                Icon(
                    imageVector = NudgyIcons.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    stringResource(R.string.group_create_group_title),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 15.sp, fontWeight = FontWeight.Medium
                    ),
                    color = tealDark
                )
            }
            if (showCreateCard) {
                // Batch 3 (G13): the New-group card sits flush under
                // the Create button, no spacer.
                Surface(
                    shape = NudgyTokens.cardRadius,
                    color = NudgyCard,
                    shadowElevation = NudgyTokens.cardElevation,
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            stringResource(R.string.group_new_group),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold, fontSize = 15.5.sp
                            ),
                            color = NudgyCharcoal
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = createName,
                            onValueChange = { createName = it; createError = null },
                            placeholder = {
                                Text(
                                    stringResource(R.string.group_name_hint),
                                    color = NudgyDim
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = teal,
                                unfocusedBorderColor = NudgyFieldBorder
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        createError?.let { error ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(groupErrorStringRes(error)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = NudgyError
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = {
                                if (createName.isBlank() || createBusy) return@Button
                                createBusy = true
                                scope.launch {
                                    when (val result = onCreateGroup(createName)) {
                                        is GroupResult.Ok -> {
                                            showCreateCard = false
                                            createName = ""
                                            createError = null
                                            createBusy = false
                                        }
                                        is GroupResult.Err -> {
                                            createError = result.error
                                            createBusy = false
                                        }
                                    }
                                }
                            },
                            enabled = createName.isNotBlank() && !createBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = teal),
                            shape = RoundedCornerShape(100.dp),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                        ) {
                            Text(
                                text = if (createBusy) stringResource(R.string.group_creating) else stringResource(R.string.group_create_group),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp, fontWeight = FontWeight.Medium
                                ),
                                color = Color.White
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.group_become_admin),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                            color = NudgyMuted
                        )
                    }
                }
            }
            // Batch 3 (G15): the reserved 64+12 banner spacer is gone
            // — ads are OFF, there is no banner, and the Scaffold's
            // innerPadding already clears the bottom bar.
        } else if (selectedSharedList == null) {
            // ------------------------------------------------ detail view
            val isCreator = group.creatorUid == user.uid
            val groupTasks = allTasks.filter { it.groupId == group.groupId }
                .sortedBy { it.dueDateEpochMillis }
            val groupEvents = allEvents.filter { it.groupId == group.groupId }
                .sortedBy { it.startEpochMillis }

            // Sprint 7 — backbar (prototype scr-group-detail): back +
            // group name + RolePill. No "All groups" text, no avatar
            // block — the name + role live in the bar now. Batch 8a:
            // shared NudgyBackBar; tag/CD/trailing/callback unchanged.
            NudgyBackBar(
                title = group.name,
                onBack = {
                    selectedGroup = null
                    selectedSharedList = null
                },
                backContentDescription = stringResource(R.string.group_back_to_groups),
                testTag = "group_detail_backbar",
                titleWeight = true
            ) {
                RolePill(isCreator = isCreator)
            }
            // Sprint 5-3 — the Notices card (groupNoticesEnabled).
            // Text-only admin notices (Q2=(a)), newest first; every
            // member reads them, only the creator sends them. The
            // author is always the creator — a blank name reads "Admin"
            // (display names are "" until the Sprint 6 auth flow).
            if (groupNoticesEnabled) {
            Spacer(modifier = Modifier.height(2.dp))
            Surface(
                shape = NudgyTokens.cardRadius,
                color = NudgyCard,
                shadowElevation = 0.dp,
                border = BorderStroke(1.dp, NudgyCardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("notices_card")
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = NudgyIcons.Megaphone,
                            contentDescription = null,
                            tint = teal,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(9.dp))
                        Text(
                            stringResource(R.string.group_notice_title),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 16.sp, fontWeight = FontWeight.Bold
                            ),
                            color = NudgyCharcoal,
                            modifier = Modifier.weight(1f)
                        )
                        DetailTagChip(stringResource(R.string.group_from_admin))
                    }
                    if (notices.isEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.group_no_notices),
                            style = MaterialTheme.typography.bodyMedium,
                            color = NudgyMuted
                        )
                    } else {
                        val latest = notices.first()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = latest.text,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 15.5.sp, fontWeight = FontWeight.Medium
                            ),
                            color = NudgyCharcoal
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "— ${latest.authorName.ifBlank { stringResource(R.string.group_admin_fallback) }}" +
                                if (latest.createdAtEpochMillis > 0L) {
                                    ", ${taskDateFormatter.format(latest.createdAtEpochMillis)}"
                                } else {
                                    ""
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            color = NudgyMuted
                        )
                        if (notices.size > 1) {
                            Spacer(modifier = Modifier.height(12.dp))
                            HorizontalDivider(color = NudgyBorder, thickness = 1.dp)
                            notices.drop(1).forEachIndexed { index, notice ->
                                Column(modifier = Modifier.padding(vertical = 12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = notice.authorName.ifBlank { stringResource(R.string.group_admin_fallback) },
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = 12.5.sp, fontWeight = FontWeight.Bold
                                            ),
                                            color = NudgyCharcoal,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (notice.createdAtEpochMillis > 0L) {
                                            Text(
                                                text = taskDateFormatter.format(notice.createdAtEpochMillis),
                                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                                                color = NudgyMuted
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = notice.text,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp),
                                        color = NudgyCharcoal
                                    )
                                }
                                if (index != notices.lastIndex - 1) {
                                    HorizontalDivider(
                                        color = NudgyBorder,
                                        thickness = 1.dp
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.group_notice_admin_only),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                        color = NudgyMuted
                    )
                    if (isCreator) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { showSendNotice = !showSendNotice },
                            colors = ButtonDefaults.buttonColors(containerColor = teal),
                            shape = RoundedCornerShape(100.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .testTag("send_notice_open")
                        ) {
                            Text(
                                stringResource(R.string.group_post_new_notice),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp, fontWeight = FontWeight.Medium
                                ),
                                color = Color.White
                            )
                        }
                    }
                }
            }
            // Sprint 7 — the send flow lives in this inline card now
            // (prototype scr-group-detail), not in SendNoticeSheet:
            // same validation (2000 chars, blank → disabled) and the
            // same onSendNotice callback; failures still surface on
            // the shared group-error toast (no inline result).
            if (showSendNotice) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = NudgyTokens.cardRadius,
                    color = NudgyCard,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        OutlinedTextField(
                            shape = NudgyTokens.fieldRadius,
                            value = noticeText,
                            onValueChange = { noticeText = it.take(MAX_NOTICE_TEXT_LENGTH) },
                            placeholder = {
                                Text(
                                    stringResource(R.string.group_notice_hint),
                                    color = NudgyDim
                                )
                            },
                            minLines = 3,
                            maxLines = 6,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = NudgyPrimary,
                                unfocusedBorderColor = NudgyFieldBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("send_notice_field")
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "${noticeText.length} / $MAX_NOTICE_TEXT_LENGTH",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                            color = NudgyMuted,
                            modifier = Modifier.align(Alignment.End)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = {
                                onSendNotice(group.groupId, noticeText.trim())
                                noticeText = ""
                                showSendNotice = false
                            },
                            enabled = noticeText.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = teal),
                            shape = RoundedCornerShape(100.dp),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .testTag("send_notice_submit")
                        ) {
                            Text(
                                stringResource(R.string.group_post_notice),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp, fontWeight = FontWeight.Medium
                                ),
                                color = Color.White
                            )
                        }
                    }
                }
            }
            }
            // Sprint 7 — "Group tasks & schedules" (prototype
            // scr-group-detail): sec-title + verbatim intro. The seg card
            // below is the creation entry (creator only); the task and
            // schedule rows follow it.
            Text(
                stringResource(R.string.group_tasks_schedules),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp, fontWeight = FontWeight.Bold
                ),
                color = NudgyCharcoal,
                modifier = Modifier.padding(start = 2.dp, top = 22.dp, bottom = 6.dp)
            )
            Text(
                stringResource(R.string.group_shared_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted,
                modifier = Modifier.padding(start = 2.dp, bottom = 12.dp)
            )
            // Design fix 6 — creation entry as the prototype's card
            // (scr-group-detail): the two-pill seg switches the
            // quick-add mode, the inline field + Save below it do the
            // creating, and the hint sits under them. Task mode's Save
            // creates the task (due today, MEDIUM — the prototype's
            // defaults); schedule mode's Save opens the schedule sheet
            // with the typed title prefilled (a schedule needs a
            // start/end, so it cannot be created inline). The full
            // task form is gone from here — details are edited from
            // the created row's detail sheet (creator-only, Sprint 5 Q3).
            if (groupTasksEnabled && isCreator) {
                // The Save handler needs the formatted hint strings;
                // the placeholders read here (composition) and the
                // dynamic hints format via context.getString at tap
                // time (stringResource cannot run inside onClick).
                val quickAddTaskHint = stringResource(R.string.group_quickadd_task_hint)
                val quickAddScheduleHint = stringResource(R.string.group_quickadd_schedule_hint)
                val saveQuickAdd: () -> Unit = {
                    val title = quickAddText.trim()
                    if (title.isBlank()) {
                        quickAddHint = context.getString(R.string.group_quickadd_type_first)
                        quickAddFocusRequester.requestFocus()
                    } else if (quickAddMode == GroupQuickAddMode.TASK) {
                        onCreateGroupTask(
                            group.groupId, title, null,
                            startOfDayMillis(System.currentTimeMillis()),
                            Priority.MEDIUM, TaskCategory.WORK, false
                        )
                        quickAddText = ""
                        quickAddHint = context.getString(
                            R.string.group_quickadd_saved_task, title, group.name
                        )
                    } else {
                        quickAddScheduleTitle = title
                        showCreateSchedule = true
                    }
                }
                Surface(
                    shape = NudgyTokens.cardRadius,
                    color = NudgyCard,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        // Batch 3 (D11): prototype seg — track
                        // #E7ECEA pad4 gap4, selected WHITE/ink with
                        // shadow, unselected sub, total h46. (Was
                        // inverted: teal selected.)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(100.dp))
                                .background(NudgyTrack)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 38.dp)
                                    .then(
                                        if (quickAddMode == GroupQuickAddMode.TASK) {
                                            Modifier.shadow(1.dp, RoundedCornerShape(100.dp))
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(
                                        if (quickAddMode == GroupQuickAddMode.TASK) NudgyCard
                                        else Color.Transparent
                                    )
                                    .clickable { quickAddMode = GroupQuickAddMode.TASK }
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(
                                    stringResource(R.string.group_add_a_task),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 14.sp, fontWeight = FontWeight.Medium
                                    ),
                                    color = if (quickAddMode == GroupQuickAddMode.TASK) NudgyCharcoal
                                    else NudgyMuted
                                )
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 38.dp)
                                    .then(
                                        if (quickAddMode == GroupQuickAddMode.SCHEDULE) {
                                            Modifier.shadow(1.dp, RoundedCornerShape(100.dp))
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(
                                        if (quickAddMode == GroupQuickAddMode.SCHEDULE) NudgyCard
                                        else Color.Transparent
                                    )
                                    .clickable { quickAddMode = GroupQuickAddMode.SCHEDULE }
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(
                                    stringResource(R.string.group_add_a_schedule),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 14.sp, fontWeight = FontWeight.Medium
                                    ),
                                    color = if (quickAddMode == GroupQuickAddMode.SCHEDULE) NudgyCharcoal
                                    else NudgyMuted
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = quickAddText,
                                onValueChange = { quickAddText = it },
                                placeholder = {
                                    Text(
                                        if (quickAddMode == GroupQuickAddMode.TASK) quickAddTaskHint
                                        else quickAddScheduleHint,
                                        color = NudgyDim
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { saveQuickAdd() }),
                                shape = NudgyTokens.fieldRadius,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = NudgyPrimary,
                                    unfocusedBorderColor = NudgyFieldBorder
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(quickAddFocusRequester)
                                    .testTag("group_quickadd_field")
                            )
                            Button(
                                onClick = saveQuickAdd,
                                colors = ButtonDefaults.buttonColors(containerColor = teal),
                                shape = RoundedCornerShape(100.dp),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 44.dp)
                                    .testTag("group_quickadd_save")
                            ) {
                                Text(
                                    text = stringResource(R.string.group_quickadd_save),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 15.sp, fontWeight = FontWeight.Medium
                                    ),
                                    color = Color.White
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = quickAddHint
                                ?: stringResource(R.string.group_task_lands),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                            color = NudgyMuted,
                            modifier = Modifier
                                .padding(start = 2.dp)
                                .testTag("group_quickadd_hint")
                        )
                    }
                }
            }
            // Sprint 5-2 — the Tasks card (groupTasksEnabled). The
            // placeholder below takes its place until then (same for the
            // Schedule card); delete/leave stay behind groupWorkEnabled
            // for S5-4.
            if (groupTasksEnabled) {
            Spacer(modifier = Modifier.height(14.dp))
            // Sprint 7 — task rows as prototype .task buttons
            // (scr-group-detail): checkbox + priority dot + title/meta +
            // donechip. No card wrapper, no "SHARED WORK" header, no
            // "N open" count — the sec-title above covers the section.
            if (groupTasks.isEmpty()) {
                Text(
                    stringResource(R.string.group_no_tasks),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyMuted
                )
            } else {
                groupTasks.forEach { task ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = NudgyCard,
                        shadowElevation = 0.dp,
                        border = BorderStroke(1.dp, NudgyCardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    ) {
                        Row(
                            // Batch 3 (D17): prototype .task is
                            // flex-start; the pdot carries margin-top 6.
                            // Batch 7 (D3): order flips to the shared
                            // row language — pdot -> checkbox -> body.
                            // Gaps: 12 after the dot, 6 after the
                            // checkbox's 34dp hit box (its visual
                            // box aligns with the title top; title
                            // x = 75dp, same as Today/Tasks), 12
                            // before the done chip / assign button.
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isCreator) editTask = task else detailTask = task
                                }
                                .padding(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(priorityDotColor(task.priority))
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            NudgyCheckbox(
                                checked = task.isCompleted,
                                onCheckedChange = { onToggleTask(task) },
                                contentDescription = task.title
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = task.title,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 15.5.sp, fontWeight = FontWeight.Medium
                                    ),
                                    color = if (task.isCompleted) NudgyMuted else NudgyCharcoal,
                                    textDecoration = if (task.isCompleted) {
                                        TextDecoration.LineThrough
                                    } else {
                                        TextDecoration.None
                                    }
                                )
                                // Batch 3 (D15/D17): one meta line —
                                // date + assignee inline, mt5, gap
                                // 6x10, wrapping (D8). The assignee
                                // name is denormalized on the row;
                                // blank reads the localized "Member"
                                // fallback. Shown only when assigned.
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 5.dp)
                                ) {
                                    Text(
                                        text = taskDateFormatter.format(task.dueDateEpochMillis),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                                        color = NudgyMuted
                                    )
                                    if (task.assigneeUid != null) {
                                        Text(
                                            text = stringResource(R.string.group_assigned_to, memberDisplayName(task.assigneeName)),
                                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                                            color = NudgyMuted
                                        )
                                    }
                                }
                            }
                            // Sprint 5-2 (feature 31): the shared
                            // completion count as the prototype's
                            // donechip — teal-soft pill with a check;
                            // tapping it lists who completed. Hidden
                            // while the member list is still loading
                            // (no denominator yet).
                            val memberList = members
                            if (memberList != null && memberList.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(12.dp))
                                val completion = effectiveCompletion(
                                    completions[task.id] ?: GroupCompletion(),
                                    memberList.map { it.uid }.toSet()
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(100.dp))
                                        .background(tealSoft)
                                        .border(
                                            BorderStroke(1.dp, NudgyDoneChipBorder),
                                            RoundedCornerShape(100.dp)
                                        )
                                        .clickable { whoCompletedTask = task }
                                        .padding(horizontal = 11.dp, vertical = 6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = NudgyIcons.Check,
                                            contentDescription = null,
                                            tint = tealDark,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = formatCompletionCount(
                                                completion.completedCount, memberList.size
                                            ),
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = 12.5.sp, fontWeight = FontWeight.Bold
                                            ),
                                            color = tealDark
                                        )
                                    }
                                }
                            }
                            if (isCreator) {
                                // Sprint 5-5 (feature 36): assign
                                // is creator-only (Q3=(b)) — the
                                // button opens the assign sheet.
                                if (groupAssignEnabled) {
                                    Spacer(modifier = Modifier.width(12.dp))
                                    IconButton(
                                        onClick = { assignTask = task },
                                        modifier = Modifier.size(40.dp)
                                            .testTag("assign_task_open")
                                    ) {
                                        Icon(
                                            imageVector = NudgyIcons.PersonAdd,
                                            contentDescription = stringResource(R.string.group_assign_task),
                                            tint = NudgyMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { taskPendingDelete = task },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = NudgyIcons.Trash,
                                        contentDescription = stringResource(R.string.group_delete_task_cd),
                                        tint = NudgyMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            } else {
            Spacer(modifier = Modifier.height(14.dp))
            // Sprint 5-1 placeholder — shown while the task sections are
            // off (S5-2); the notices card has its own flag (S5-3).
            Surface(
                shape = NudgyTokens.cardRadius,
                color = NudgyCard,
                shadowElevation = 0.dp,
                border = BorderStroke(1.dp, NudgyCardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("group_work_placeholder")
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        stringResource(R.string.group_tasks_notices),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = NudgyCharcoal
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.group_shared_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyMuted
                    )
                }
            }
            }
            if (groupTasksEnabled) {
            // Batch 3 (D3, PO decision): the Schedule section stays
            // separate from the task list (delete semantics differ),
            // restyled to the .task row shape with a Schedule chip +
            // pdot. Sec-title rhythm: mt22, mb10.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 2.dp, top = 22.dp, bottom = 10.dp)
            ) {
                Text(
                    stringResource(R.string.group_schedule),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp, fontWeight = FontWeight.Bold
                    ),
                    color = NudgyCharcoal,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = stringResource(R.string.group_events_count, groupEvents.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyMuted
                )
            }
            if (groupEvents.isEmpty()) {
                Text(
                    stringResource(R.string.group_no_schedules),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyMuted
                )
            } else {
                groupEvents.forEach { event ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = NudgyCard,
                        shadowElevation = 0.dp,
                        border = BorderStroke(1.dp, NudgyCardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(teal)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = event.title,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 15.5.sp, fontWeight = FontWeight.Medium
                                    ),
                                    color = NudgyCharcoal
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 5.dp)
                                ) {
                                    Text(
                                        text = eventTimeFormatter.format(event.startEpochMillis) +
                                            (event.locationOrLink?.let { " · $it" } ?: ""),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                                        color = NudgyMuted
                                    )
                                    DetailTagChip(stringResource(R.string.group_schedule))
                                }
                            }
                            if (isCreator) {
                                IconButton(
                                    onClick = { schedulePendingDelete = event },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = NudgyIcons.Trash,
                                        contentDescription = stringResource(R.string.group_delete_schedule_cd),
                                        tint = NudgyMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
            // Sprint 7 — "Members · N" sec-title (prototype
            // scr-group-detail) above the card; the card keeps the
            // member rows. Batch 3 (D23): name 500 + tiny role under
            // the name ("Admin · You" / "Admin" / "Member"), no
            // right-side pills.
            Text(
                text = if (members != null) stringResource(R.string.group_members_count, members!!.size) else stringResource(R.string.group_members_title),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp, fontWeight = FontWeight.Bold
                ),
                color = NudgyCharcoal,
                modifier = Modifier.padding(start = 2.dp, top = 22.dp, bottom = 10.dp)
            )
            Surface(
                shape = NudgyTokens.cardRadius,
                color = NudgyCard,
                shadowElevation = 0.dp,
                border = BorderStroke(1.dp, NudgyCardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("group_members")
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    if (members == null) {
                        Text(
                            stringResource(R.string.group_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = NudgyMuted,
                            modifier = Modifier.padding(vertical = 11.dp)
                        )
                    } else if (members!!.isEmpty()) {
                        Text(
                            stringResource(R.string.group_no_members),
                            style = MaterialTheme.typography.bodyMedium,
                            color = NudgyMuted,
                            modifier = Modifier.padding(vertical = 11.dp)
                        )
                    } else {
                        members!!.forEachIndexed { index, member ->
                            MemberRow(
                                member = member,
                                isCreator = member.uid == group.creatorUid,
                                isSelf = member.uid == user.uid
                            )
                            if (index != members!!.lastIndex) {
                                HorizontalDivider(
                                    color = NudgyBorder,
                                    thickness = 1.dp
                                )
                            }
                        }
                    }
                }
            }
            // Shared lists (micro-task 3, prototype scr-group-detail):
            // sec-title + verbatim intro + .task rows (list icon +
            // name + "N items · M done · tap to open" + chevron) +
            // soft "New shared list" button + inline create card.
            // The row tap is a NO-OP for now — the list detail
            // screen lands in micro-task 4, so no fake screen, no
            // placeholder navigation, no dead navigation is wired
            // here. Any member may create a list (Q1=(a)) — no
            // isCreator gate on the button.
            Text(
                stringResource(R.string.group_shared_lists),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp, fontWeight = FontWeight.Bold
                ),
                color = NudgyCharcoal,
                modifier = Modifier.padding(start = 2.dp, top = 22.dp, bottom = 6.dp)
            )
            Text(
                stringResource(R.string.group_shared_list_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted,
                modifier = Modifier.padding(start = 2.dp, bottom = 12.dp)
            )
            if (sharedLists.isEmpty()) {
                Text(
                    stringResource(R.string.group_no_shared_lists),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyMuted
                )
            } else {
                sharedLists.forEach { sharedList ->
                    val counts = sharedListCounts[sharedList.id] ?: (0 to 0)
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = NudgyCard,
                        shadowElevation = 0.dp,
                        border = BorderStroke(1.dp, NudgyCardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .testTag("shared_list_row_${sharedList.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                // Micro-task 4: opens the list detail
                                // (selectedSharedList state below); the
                                // item sheet lands in micro-task 5.
                                .clickable { selectedSharedList = sharedList }
                                .padding(14.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(tealSoft)
                            ) {
                                Icon(
                                    imageVector = NudgyIcons.ListChecks,
                                    contentDescription = null,
                                    tint = tealDark,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sharedList.name,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 15.5.sp, fontWeight = FontWeight.Medium
                                    ),
                                    color = NudgyCharcoal
                                )
                                Text(
                                    text = stringResource(R.string.group_list_meta, counts.first, counts.second),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                                    color = NudgyMuted,
                                    modifier = Modifier.padding(top = 5.dp)
                                )
                            }
                            Icon(
                                imageVector = NudgyIcons.ChevronRight,
                                contentDescription = null,
                                tint = NudgyMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = { showCreateSharedList = !showCreateSharedList },
                colors = ButtonDefaults.buttonColors(
                    containerColor = tealSoft,
                    contentColor = tealDark
                ),
                shape = RoundedCornerShape(100.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .testTag("new_shared_list_open")
            ) {
                Icon(
                    imageVector = NudgyIcons.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    stringResource(R.string.group_new_shared_list),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 15.sp, fontWeight = FontWeight.Medium
                    ),
                    color = tealDark
                )
            }
            if (showCreateSharedList) {
                // Batch 3 (D27): new-list card pad14, flush under the button.
                Surface(
                    shape = NudgyTokens.cardRadius,
                    color = NudgyCard,
                    shadowElevation = NudgyTokens.cardElevation,
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        OutlinedTextField(
                            value = newSharedListName,
                            onValueChange = { newSharedListName = it },
                            placeholder = {
                                Text(
                                    stringResource(R.string.group_list_name_hint),
                                    color = NudgyDim
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = teal,
                                unfocusedBorderColor = NudgyFieldBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("new_shared_list_field")
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = {
                                val name = newSharedListName.trim()
                                if (name.isEmpty()) return@Button
                                pendingSharedListTotal = sharedLists.size
                                onCreateSharedList(group.groupId, name)
                            },
                            enabled = newSharedListName.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = teal),
                            shape = RoundedCornerShape(100.dp),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .testTag("create_shared_list_submit")
                        ) {
                            Text(
                                stringResource(R.string.group_create_shared_list),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp, fontWeight = FontWeight.Medium
                                ),
                                color = Color.White
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.group_shared_list_note),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                            color = NudgyMuted
                        )
                    }
                }
            }
            // Sprint 7 — "Invite members" (prototype scr-group-detail):
            // sec-title + cream codebox (JOIN CODE + code + Share code)
            // + verbatim tiny note. Copy stays (existing affordance).
            Text(
                stringResource(R.string.group_invite_members),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp, fontWeight = FontWeight.Bold
                ),
                color = NudgyCharcoal,
                modifier = Modifier.padding(start = 2.dp, top = 22.dp, bottom = 10.dp)
            )
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cream,
                border = BorderStroke(1.dp, creamDark),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.group_join_code_label),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            ),
                            color = NudgyMuted
                        )
                        Text(
                            text = group.code,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 20.sp, fontWeight = FontWeight.Black,
                                letterSpacing = 2.8.sp
                            ),
                            color = NudgyCharcoal
                        )
                    }
                    TextButton(onClick = { copyCode(group.code) }) {
                        Text(
                            stringResource(R.string.group_copy),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Medium
                            ),
                            color = teal
                        )
                    }
                    // Localized share text (i18n PR-2, G-75); the pure
                    // helper keeps its EN default for its locale-free test.
                    val inviteTemplate = stringResource(R.string.group_share_text)
                    Button(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(
                                    Intent.EXTRA_TEXT,
                                    groupInviteText(group.name, group.code, inviteTemplate)
                                )
                            }
                            context.startActivity(
                                Intent.createChooser(
                                    sendIntent,
                                    context.getString(R.string.group_invite_title, group.name)
                                )
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = teal),
                        shape = RoundedCornerShape(100.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                        modifier = Modifier.heightIn(min = 38.dp)
                    ) {
                        Text(
                            stringResource(R.string.group_share_code),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp, fontWeight = FontWeight.Medium
                            ),
                            color = Color.White
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                stringResource(R.string.group_code_note),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                color = NudgyMuted,
                modifier = Modifier.padding(start = 2.dp)
            )
            // Sprint 7 — "Activity history" sec-title (prototype
            // scr-group-detail) above the card. The sentence is built
            // by the pure activityDisplayText — the screen never
            // invents wording.
            if (groupAssignEnabled) {
            Text(
                stringResource(R.string.group_activity_history),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp, fontWeight = FontWeight.Bold
                ),
                color = NudgyCharcoal,
                modifier = Modifier.padding(start = 2.dp, top = 22.dp, bottom = 10.dp)
            )
            Surface(
                shape = NudgyTokens.cardRadius,
                color = NudgyCard,
                shadowElevation = 0.dp,
                border = BorderStroke(1.dp, NudgyCardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("activity_card")
            ) {
                // Batch 3 (D30/X14, D7): card 6x16, kv one-line rows —
                // short date left, sentence right (500, right-aligned).
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    if (activity.isEmpty()) {
                        Text(
                            stringResource(R.string.group_no_activity),
                            style = MaterialTheme.typography.bodyMedium,
                            color = NudgyMuted,
                            modifier = Modifier.padding(vertical = 11.dp)
                        )
                    } else {
                        activity.forEachIndexed { index, entry ->
                            if (index > 0) {
                                HorizontalDivider(color = NudgyBorder, thickness = 1.dp)
                            }
                            ActivityKvRow(entry)
                        }
                    }
                }
            }
            }
            Spacer(modifier = Modifier.height(18.dp))
            if (groupWorkEnabled) {
            // Batch 3 (D31): prototype ghost pill form — white fill,
            // line border, pill radius, h44. The single-button truth
            // stays (creator Delete / member Leave, never both).
            if (isCreator) {
                OutlinedButton(
                    onClick = { deleteGroupTarget = group },
                    shape = RoundedCornerShape(100.dp),
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = NudgyCard),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                ) {
                    Text(
                        stringResource(R.string.group_delete_group),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 15.sp, fontWeight = FontWeight.Medium
                        ),
                        color = NudgyError
                    )
                }
            } else {
                OutlinedButton(
                    onClick = { leaveGroupTarget = group },
                    shape = RoundedCornerShape(100.dp),
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = NudgyCard),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                ) {
                    Text(
                        stringResource(R.string.group_leave_group),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 15.sp, fontWeight = FontWeight.Medium
                        ),
                        color = NudgyCharcoal
                    )
                }
            }
            // Sprint 7 — verbatim tiny note (prototype
            // scr-group-detail) under the button.
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                stringResource(R.string.group_delete_leave_note),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                color = NudgyMuted,
                modifier = Modifier.padding(start = 2.dp)
            )
            }
        } else {
            // --------------------------------------- shared list detail
            // Shared lists (micro-task 4, prototype scr-shared-list):
            // backbar + intro + items card + ADD AN ITEM card +
            // Activity history. selectedGroup stays set, so back
            // returns to the group detail. The live list row wins
            // over the captured entity (a rename on another device
            // shows up); the captured entity is the fallback when
            // the list has not landed in the flow yet.
            val listState = selectedSharedList
            if (listState != null) {
                val sharedList = sharedLists.firstOrNull { it.id == listState.id } ?: listState
                val listItemIds = sharedListItems.map { it.id }.toSet()
                val listActivity = activity.filter {
                    it.itemId == sharedList.id || it.itemId in listItemIds
                }
                // Backbar (prototype scr-shared-list): back + list
                // name + "{group} group" tagchip. Batch 8a: shared
                // NudgyBackBar; tag/CD/trailing/callback unchanged.
                NudgyBackBar(
                    title = sharedList.name,
                    onBack = { selectedSharedList = null },
                    backContentDescription = stringResource(R.string.group_back_to_group),
                    testTag = "shared_list_detail_backbar",
                    titleWeight = true
                ) {
                    DetailTagChip(text = stringResource(R.string.group_tag, group.name))
                    // Shared lists (micro-task 6): delete is list-creator
                    // or group-creator only (the repo enforces it too);
                    // anyone else never sees the icon.
                    if (sharedList.createdByUid == user.uid || group.creatorUid == user.uid) {
                        IconButton(
                            onClick = { sharedListPendingDelete = sharedList },
                            modifier = Modifier
                                .size(40.dp)
                                .testTag("delete_shared_list_${sharedList.id}")
                        ) {
                            Icon(
                                imageVector = NudgyIcons.Trash,
                                contentDescription = stringResource(R.string.group_delete_list_cd),
                                tint = NudgyMuted,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                // Intro (prototype scr-shared-list, "attach a file"
                // left out on purpose — attachments are parked to
                // Phase 2, Q2).
                Text(
                    text = buildAnnotatedString {
                        append(stringResource(R.string.group_shared_list_intro_start, group.name))
                        withStyle(
                            SpanStyle(color = NudgyCharcoal, fontWeight = FontWeight.Bold)
                        ) {
                            append(stringResource(R.string.group_shared_list_intro_bold))
                        }
                        append(stringResource(R.string.group_shared_list_intro_end))
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyMuted,
                    modifier = Modifier.padding(horizontal = 2.dp).padding(bottom = 14.dp)
                )
                // Items card (prototype scr-shared-list): checkbox +
                // text per row; done mirrors the group task row
                // (muted + strikethrough). The row body tap opens the
                // item sheet (micro-task 5).
                Surface(
                    shape = NudgyTokens.cardRadius,
                    color = NudgyCard,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shared_list_items_card")
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        if (sharedListItems.isEmpty()) {
                            Text(
                                stringResource(R.string.group_no_items),
                                style = MaterialTheme.typography.bodyMedium,
                                color = NudgyMuted,
                                modifier = Modifier.padding(vertical = 11.dp)
                            )
                        } else {
                            sharedListItems.forEachIndexed { index, item ->
                                if (index > 0) {
                                    HorizontalDivider(color = NudgyBorder, thickness = 1.dp)
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { sheetSharedListItem = item }
                                        .padding(vertical = 11.dp)
                                ) {
                                    // Batch 7: 34dp hit box offset -6
                                    // so the visual box keeps its
                                    // position; the 34 layout width
                                    // absorbs the old 22 + 12 gap, so
                                    // the body x and row height are
                                    // unchanged. Gaps after the body
                                    // stay 12 via explicit spacers.
                                    NudgyCheckbox(
                                        checked = item.done,
                                        onCheckedChange = {
                                            onToggleSharedListItem(
                                                group.groupId, sharedList.id, item
                                            )
                                        },
                                        testTag = "shared_list_item_checkbox_${item.id}",
                                        contentDescription = item.text,
                                        modifier = Modifier.offset(x = (-6).dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.text,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontSize = 15.sp, fontWeight = FontWeight.Medium
                                            ),
                                            color = if (item.done) NudgyMuted else NudgyCharcoal,
                                            textDecoration = if (item.done) {
                                                TextDecoration.LineThrough
                                            } else {
                                                TextDecoration.None
                                            }
                                        )
                                        // Batch 3 (S4): assignee/done
                                        // meta line (prototype
                                        // renderSharedItems) — data is
                                        // already on the item row.
                                        Text(
                                            text = (
                                                if (item.assigneeUid != null) {
                                                    stringResource(
                                                        R.string.group_assigned_to,
                                                        memberDisplayName(item.assigneeName)
                                                    )
                                                } else {
                                                    stringResource(R.string.shared_list_unassigned_tap)
                                                }
                                                ) + if (item.done) {
                                                stringResource(R.string.shared_list_done_suffix)
                                            } else {
                                                ""
                                            },
                                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                                            color = NudgyMuted
                                        )
                                    }
                                    // Batch 3 (S5/D5): comments chip
                                    // — bubble 14 + count, h30, pad
                                    // 5x10, gap5, 12/600. Tapping it
                                    // opens the item sheet (the row
                                    // tap does the same).
                                    Spacer(modifier = Modifier.width(12.dp))
                                    val commentCount = sharedListCommentCounts[item.id] ?: 0
                                    val commentsCd = stringResource(
                                        R.string.shared_list_comments_cd, item.text
                                    )
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .heightIn(min = 30.dp)
                                            .clip(RoundedCornerShape(100.dp))
                                            .background(NudgyCard)
                                            .border(
                                                BorderStroke(1.dp, NudgyCardBorder),
                                                RoundedCornerShape(100.dp)
                                            )
                                            .clickable(role = Role.Button) { sheetSharedListItem = item }
                                            .semantics { contentDescription = commentsCd }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                            .testTag("shared_list_item_comments_${item.id}")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(
                                                imageVector = NudgyIcons.ChatBubble,
                                                contentDescription = null,
                                                tint = NudgyMuted,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = pluralStringResource(
                                                    R.plurals.shared_list_comments_count,
                                                    commentCount,
                                                    commentCount
                                                ),
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                color = NudgyMuted
                                            )
                                        }
                                    }
                                    // Delete is adder-or-creator only
                                    // (the repo enforces it too); anyone
                                    // else never sees the icon.
                                    if (item.addedByUid == user.uid || group.creatorUid == user.uid) {
                                        Spacer(modifier = Modifier.width(12.dp))
                                        IconButton(
                                            onClick = { sharedListItemPendingDelete = item },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .testTag("delete_shared_list_item_${item.id}")
                                        ) {
                                            Icon(
                                                imageVector = NudgyIcons.Trash,
                                                contentDescription = stringResource(R.string.group_delete_item_cd),
                                                tint = NudgyMuted,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                // ADD AN ITEM card (prototype scr-shared-list): always
                // visible, below the items card.
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = NudgyTokens.cardRadius,
                    color = NudgyCard,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            stringResource(R.string.group_add_an_item),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                letterSpacing = 0.52.sp
                            ),
                            color = NudgyMuted,
                            modifier = Modifier.padding(bottom = 9.dp)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = newSharedListItemText,
                                onValueChange = { newSharedListItemText = it },
                                placeholder = {
                                    Text(
                                        stringResource(R.string.group_item_hint),
                                        color = NudgyDim
                                    )
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = teal,
                                    unfocusedBorderColor = NudgyFieldBorder
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("add_shared_list_item_field")
                            )
                            Button(
                                onClick = {
                                    val text = newSharedListItemText.trim()
                                    if (text.isEmpty()) return@Button
                                    pendingSharedListItemTotal = sharedListItems.size
                                    onAddSharedListItem(group.groupId, sharedList.id, text)
                                },
                                enabled = newSharedListItemText.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = teal),
                                shape = RoundedCornerShape(100.dp),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 44.dp)
                                    .testTag("add_shared_list_item_submit")
                            ) {
                                Text(
                                    text = stringResource(R.string.group_add),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 15.sp, fontWeight = FontWeight.Medium
                                    ),
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
                // Activity history for THIS list only (prototype
                // scr-shared-list): the sentence comes from
                // activityDisplayText — the screen never invents
                // wording. LIST_CREATED / LIST_DELETED carry the
                // list id; item actions carry the item id.
                Text(
                    stringResource(R.string.group_activity_history),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp, fontWeight = FontWeight.Bold
                    ),
                    color = NudgyCharcoal,
                    modifier = Modifier.padding(start = 2.dp, top = 22.dp, bottom = 10.dp)
                )
                Surface(
                    shape = NudgyTokens.cardRadius,
                    color = NudgyCard,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shared_list_activity_card")
                ) {
                    // Batch 3 (S9): same kv rows as the group detail.
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        if (listActivity.isEmpty()) {
                            Text(
                                stringResource(R.string.group_no_activity),
                                style = MaterialTheme.typography.bodyMedium,
                                color = NudgyMuted,
                                modifier = Modifier.padding(vertical = 11.dp)
                            )
                        } else {
                            listActivity.forEachIndexed { index, entry ->
                                if (index > 0) {
                                    HorizontalDivider(color = NudgyBorder, thickness = 1.dp)
                                }
                                ActivityKvRow(entry)
                            }
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------ sheets & dialogs
    // Sprint 7 — the join/create sheets are gone: both flows live in
    // inline cards on the list now (see the list branch above). The
    // detail sheets below are untouched.
    val activeGroup = selectedGroup
    // Sprint 5-2 — the task/schedule/edit/detail sheets and the
    // item-delete dialogs live behind groupTasksEnabled (their buttons
    // are gated above); the group delete/leave dialogs live behind
    // groupWorkEnabled (S5-4, ON in the NavHost).
    if (groupTasksEnabled) {
    if (showCreateSchedule && activeGroup != null) {
        GroupScheduleSheet(
            onDismiss = { showCreateSchedule = false },
            // Design fix 6 — the quick-add field's typed title arrives
            // prefilled; on save the field clears and the hint reports
            // the schedule (the prototype's saved-schedule message).
            initialTitle = quickAddScheduleTitle,
            onSaveSchedule = { title, start, end, location, type ->
                onCreateGroupSchedule(activeGroup.groupId, title, start, end, location, type)
                showCreateSchedule = false
                quickAddText = ""
                quickAddHint = context.getString(
                    R.string.group_quickadd_saved_schedule, title, activeGroup.name
                )
            }
        )
    }
    editTask?.let { task ->
        val groupId = task.groupId
        if (groupId != null) {
            EditTaskSheet(
                task = task,
                onDismiss = { editTask = null },
                onUpdateTask = { updated ->
                    onUpdateGroupTask(groupId, updated)
                    editTask = null
                },
                onDeleteTask = { taskId ->
                    onDeleteGroupItem(groupId, taskId, true)
                    editTask = null
                },
                onToggleComplete = { onToggleTaskFromDetail(it) }
            )
        }
    }
    detailTask?.let { task ->
        GroupTaskDetailSheet(
            task = task,
            groupName = selectedGroup?.name ?: stringResource(R.string.group_name_fallback),
            onDismiss = { detailTask = null },
            onToggleComplete = { onToggleTaskFromDetail(it) }
        )
    }
    // Shared lists (micro-task 5): the item sheet — Mark done, assign
    // (any member, Q1=(a)), comments, this item's activity. The live
    // item row wins over the captured entity (a change on another
    // device shows up while the sheet is open); the captured entity
    // is the fallback when the item has not landed in the flow yet.
    sheetSharedListItem?.let { sheetItem ->
        val liveItem = sharedListItems.firstOrNull { it.id == sheetItem.id } ?: sheetItem
        val sheetList = sharedLists.firstOrNull { it.id == liveItem.listId } ?: selectedSharedList
        if (sheetList != null && activeGroup != null) {
            SharedListItemSheet(
                item = liveItem,
                listName = sheetList.name,
                groupName = activeGroup.name,
                members = members,
                comments = sheetComments,
                activity = activity,
                currentUserUid = user.uid,
                groupCreatorUid = activeGroup.creatorUid,
                onDismiss = { sheetSharedListItem = null },
                onToggleDone = { onToggleSharedListItem(it.groupId, it.listId, it) },
                onAssign = { assigneeUid ->
                    onAssignSharedListItem(
                        liveItem.groupId, liveItem.listId, liveItem.id, assigneeUid
                    )
                },
                onAddComment = { text ->
                    onAddSharedListComment(
                        liveItem.groupId, liveItem.listId, liveItem.id, text
                    )
                },
                onDeleteComment = { commentId ->
                    onDeleteSharedListComment(
                        liveItem.groupId, liveItem.listId, liveItem.id, commentId
                    )
                }
            )
        }
    }
    // Sprint 5-2 (feature 31, Q5=(a)): who completed this task — every
    // member sees the names. Batch 3 (D6, PO decision): a bottom sheet
    // of memberrows with Done / Not-yet pills (prototype sheet-who),
    // title "{task} — N of M done". Visible to all members, unchanged.
    whoCompletedTask?.let { task ->
        val memberList = members
        val completion = effectiveCompletion(
            completions[task.id] ?: GroupCompletion(),
            memberList?.map { it.uid }?.toSet() ?: emptySet()
        )
        WhoCompletedSheet(
            taskTitle = task.title,
            members = memberList,
            completedBy = completion.completedBy.toSet(),
            creatorUid = activeGroup?.creatorUid,
            currentUserUid = user.uid,
            onDismiss = { whoCompletedTask = null }
        )
    }
    // Sprint 5-5 (feature 36): assign this task — the creator-only
    // button on the task row opens it. Batch 3 (D6, PO re-opened the
    // K7 dialog pattern): a bottom sheet with a member chiprow
    // (prototype .chiprow/.chip); the current assignee's chip is the
    // teal .on state, "Nobody" unassigns, self reads "Name (you)".
    if (groupAssignEnabled) {
    assignTask?.let { task ->
        val groupId = task.groupId
        if (groupId != null) {
            AssignTaskSheet(
                taskTitle = task.title,
                members = members,
                assigneeUid = task.assigneeUid,
                currentUserUid = user.uid,
                onAssign = { assigneeUid ->
                    onAssignGroupTask(groupId, task.id, assigneeUid)
                    assignTask = null
                },
                onDismiss = { assignTask = null }
            )
        }
    }
    }
    taskPendingDelete?.let { task ->
        val groupId = task.groupId
        // Batch 4: shared dialog shell — ghost Cancel left,
        // destructive confirm right (D3).
        NudgyDialog(
            onDismissRequest = { taskPendingDelete = null },
            title = stringResource(R.string.group_delete_task_title),
            text = stringResource(R.string.group_delete_task_body, task.title),
            dismissButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { taskPendingDelete = null },
                    variant = NudgyPillButtonVariant.Ghost,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_delete),
                    onClick = {
                        if (groupId != null) {
                            onDeleteGroupItem(groupId, task.id, true)
                        }
                        taskPendingDelete = null
                    },
                    variant = NudgyPillButtonVariant.Destructive,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        )
    }
    // Shared lists (micro-task 4): the item delete confirm. The ids
    // come from the item itself (groupId + listId), so the dialog
    // needs no selected state.
    sharedListItemPendingDelete?.let { item ->
        // Batch 4: shared dialog shell — ghost Cancel left,
        // destructive confirm right (D3).
        NudgyDialog(
            onDismissRequest = { sharedListItemPendingDelete = null },
            title = stringResource(R.string.group_delete_item_title),
            text = stringResource(R.string.group_delete_item_body, item.text),
            dismissButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { sharedListItemPendingDelete = null },
                    variant = NudgyPillButtonVariant.Ghost,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_delete),
                    onClick = {
                        onDeleteSharedListItem(item.groupId, item.listId, item.id)
                        sharedListItemPendingDelete = null
                    },
                    variant = NudgyPillButtonVariant.Destructive,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        )
    }
    // Shared lists (micro-task 6): the list delete confirm — the
    // group creator or the list creator. Confirm closes the detail
    // (the list is gone), like the group delete dialog.
    sharedListPendingDelete?.let { list ->
        // Batch 4: shared dialog shell — ghost Cancel left,
        // destructive confirm right (D3).
        NudgyDialog(
            onDismissRequest = { sharedListPendingDelete = null },
            title = stringResource(R.string.group_delete_list_title),
            text = stringResource(R.string.group_delete_list_body, list.name),
            dismissButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { sharedListPendingDelete = null },
                    variant = NudgyPillButtonVariant.Ghost,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_delete),
                    onClick = {
                        onDeleteSharedList(list.groupId, list.id)
                        sharedListPendingDelete = null
                        selectedSharedList = null
                    },
                    variant = NudgyPillButtonVariant.Destructive,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        )
    }
    schedulePendingDelete?.let { event ->
        val groupId = event.groupId
        // Batch 4: shared dialog shell — ghost Cancel left,
        // destructive confirm right (D3).
        NudgyDialog(
            onDismissRequest = { schedulePendingDelete = null },
            title = stringResource(R.string.group_delete_schedule_title),
            text = stringResource(R.string.group_delete_schedule_body, event.title),
            dismissButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { schedulePendingDelete = null },
                    variant = NudgyPillButtonVariant.Ghost,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_delete),
                    onClick = {
                        if (groupId != null) {
                            onDeleteGroupItem(groupId, event.id, false)
                        }
                        schedulePendingDelete = null
                    },
                    variant = NudgyPillButtonVariant.Destructive,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        )
    }
    }
    // Sprint 7 — the send-notice sheet is gone: the flow lives in the
    // inline card on the Notices card above (same callbacks, same
    // validation); showSendNotice now toggles that card.
    // Sprint 5-4 — the group delete/leave dialogs, behind
    // groupWorkEnabled (their buttons are gated above).
    if (groupWorkEnabled) {
    deleteGroupTarget?.let { target ->
        // Batch 4: shared dialog shell — ghost Cancel left,
        // destructive confirm right (D3).
        NudgyDialog(
            onDismissRequest = { deleteGroupTarget = null },
            title = stringResource(R.string.group_delete_group_title),
            text = stringResource(R.string.group_delete_group_body, target.name),
            dismissButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { deleteGroupTarget = null },
                    variant = NudgyPillButtonVariant.Ghost,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_delete),
                    onClick = {
                        onDeleteGroup(target.groupId)
                        deleteGroupTarget = null
                        selectedGroup = null
                    },
                    variant = NudgyPillButtonVariant.Destructive,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        )
    }
    leaveGroupTarget?.let { target ->
        // Batch 4: shared dialog shell — ghost Cancel left,
        // destructive confirm right (D3).
        NudgyDialog(
            onDismissRequest = { leaveGroupTarget = null },
            title = stringResource(R.string.group_leave_title),
            text = stringResource(R.string.group_leave_body, target.name),
            dismissButton = {
                NudgyPillButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { leaveGroupTarget = null },
                    variant = NudgyPillButtonVariant.Ghost,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                NudgyPillButton(
                    text = stringResource(R.string.group_leave),
                    onClick = {
                        onLeaveGroup(target.groupId)
                        leaveGroupTarget = null
                        selectedGroup = null
                    },
                    variant = NudgyPillButtonVariant.Destructive,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        )
    }
    }
}


/** The App Links join URL for a group code (S2-4 pattern; the manifest already declares /nudgy/join — keep in sync with GROUP_JOIN_DEEP_LINK). */
fun groupJoinLink(code: String): String =
    "https://tanvir-durlove.github.io/nudgy/join?code=$code"

/** The invite text shared for a group (system share sheet). */
fun groupInviteText(
    groupName: String,
    code: String,
    // Localized in the UI via R.string.group_share_text; the EN default
    // keeps the pure-function test (GroupsScreenTest) locale-free.
    // ${'$'} is Kotlin's literal-dollar escape: the template must reach
    // String.format as "%1$s" / "%2$s".
    template: String = "Join \"%1${'$'}s\" on Nudgy: %2${'$'}s"
): String = template.format(groupName, groupJoinLink(code))

/** Batch 3 (D10): avatars are one letter — the two-initial groupInitials helper is gone. */

/** Stable pastel avatar palette, hashed by group name (same group, same colors). */
private fun groupAvatarPalette(name: String): Pair<Color, Color> {
    val index = (name.hashCode() and Int.MAX_VALUE) % NudgyAvatarPalettes.size
    return NudgyAvatarPalettes[index]
}

// Design fix 6 — the quick-add mode: which placeholder the field
// shows and what Save does (task → create inline; schedule → open
// the schedule sheet with the title prefilled).
private enum class GroupQuickAddMode { TASK, SCHEDULE }

/**
 * Sprint 7 — role tagchip (prototype scr-groups .tagchip.grp):
 * "You are admin" / "Member", cream fill, cream-dark border, ink
 * text. Shared by the list rows and the detail header — the detail
 * prototype uses the same chip, so the change lands in both.
 */
@Composable
private fun RolePill(isCreator: Boolean) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(colorResource(R.color.nudgy_cream))
            .border(
                BorderStroke(1.dp, colorResource(R.color.nudgy_cream_dark)),
                RoundedCornerShape(100.dp)
            )
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            text = if (isCreator) stringResource(R.string.group_you_are_admin) else stringResource(R.string.group_role_member),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 11.5.sp, fontWeight = FontWeight.Medium
            ),
            color = NudgyCharcoal
        )
    }
}

/**
 * Design fix 19 (G-1) — the group-list row meta ("N members ·
 * M open tasks", prototype scr-groups). The member count is observed
 * per row from the Room cache via [onObserveMembers] (the detail's
 * remember + collectAsState pattern — each row owns its own flow, so
 * remember never runs inside the list's forEach). Tri-state like the
 * detail: null / empty emission means "not loaded yet", so the meta
 * stays task-only — "0 members" would be a lie (a group always has
 * its creator as a member). No extra network refresh here; the cache
 * warms when the detail opens.
 */
@Composable
private fun GroupRowMeta(
    groupId: String,
    taskCount: Int,
    onObserveMembers: (String) -> Flow<List<GroupMember>>
) {
    val membersFlow = remember(groupId) { onObserveMembers(groupId) }
    val members by membersFlow.collectAsState(initial = null)
    val text = if (members != null && members!!.isNotEmpty()) {
        stringResource(R.string.group_row_meta, members!!.size, taskCount)
    } else {
        stringResource(R.string.group_row_meta_tasks, taskCount)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
        color = NudgyMuted
    )
}

/**
 * Sprint 7 — small cream tagchip (prototype .tagchip.grp) for inline
 * labels like "From the admin". Same styling as [RolePill].
 */
@Composable
private fun DetailTagChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(colorResource(R.color.nudgy_cream))
            .border(
                BorderStroke(1.dp, colorResource(R.color.nudgy_cream_dark)),
                RoundedCornerShape(100.dp)
            )
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 11.5.sp, fontWeight = FontWeight.Medium
            ),
            color = NudgyCharcoal
        )
    }
}


/**
 * i18n PR-1 (§4.3) — the display name the UI shows for a member.
 * The ViewModel no longer substitutes a fallback for blank names,
 * so the substitution lives here, localized: a blank (or missing)
 * name reads as "Member" in EN / "মেম্বার" in Bengali. Used at the
 * assignee line, the who-completed sheet, the assign chiprow and
 * the member row (whose avatar takes its first letter, Batch 3 D10).
 */
@Composable
private fun memberDisplayName(name: String?): String =
    if (name.isNullOrBlank()) stringResource(R.string.group_member_fallback) else name

/**
 * Batch 3 (D10/D24): member avatar — 44dp, ONE letter (prototype
 * .avatar 16/700), palette hashed by name as before.
 */
@Composable
private fun GroupMemberAvatar(member: GroupMember, testTag: String? = null) {
    val (avatarBg, avatarText) = groupAvatarPalette(member.displayName)
    val displayName = memberDisplayName(member.displayName)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(avatarBg)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    ) {
        Text(
            text = displayName.firstOrNull { it.isLetter() }?.uppercase() ?: "M",
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold, fontSize = 16.sp
            ),
            color = avatarText
        )
    }
}

/**
 * Member row (prototype .memberrow, Batch 3 D22/D23): pad11, gap12,
 * name 500 with the tiny role under it — "Admin · You" / "Admin" /
 * "Member" — and no right-side pills.
 */
@Composable
private fun MemberRow(member: GroupMember, isCreator: Boolean, isSelf: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp)
    ) {
        GroupMemberAvatar(member, testTag = "member_avatar")
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = memberDisplayName(member.displayName),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 16.sp, fontWeight = FontWeight.Medium
                ),
                color = NudgyCharcoal
            )
            Text(
                text = when {
                    isCreator && isSelf -> stringResource(R.string.group_member_role_admin_you)
                    isCreator -> stringResource(R.string.group_member_role_admin)
                    else -> stringResource(R.string.group_role_member)
                },
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                color = NudgyMuted
            )
        }
    }
}

/**
 * Batch 3 (D7/D30): the activity kv date, short form — "Today,
 * 9:12 AM" / "Yesterday" / "Nov 14" (year added when it is not the
 * current year, so old entries never read as this year's). The
 * Today/Yesterday labels are localized resources; the date/time
 * itself formats in the default locale like every other formatter
 * on this screen (bn renders Bengali digits/AM-PM there).
 */
internal fun activityKvDateText(
    epochMillis: Long,
    todayFormat: String,
    yesterdayLabel: String,
    nowMillis: Long = System.currentTimeMillis()
): String {
    val dayMillis = 86_400_000L
    val dayDiff = (startOfDayMillis(nowMillis) - startOfDayMillis(epochMillis)) / dayMillis
    val locale = Locale.getDefault()
    return when {
        dayDiff == 0L -> todayFormat.format(
            SimpleDateFormat("h:mm a", locale).format(epochMillis)
        )
        dayDiff == 1L -> yesterdayLabel
        Calendar.getInstance().apply { timeInMillis = epochMillis }
            .get(Calendar.YEAR) ==
            Calendar.getInstance().apply { timeInMillis = nowMillis }
                .get(Calendar.YEAR) ->
            SimpleDateFormat("MMM d", locale).format(epochMillis)
        else -> SimpleDateFormat("MMM d, yyyy", locale).format(epochMillis)
    }
}

/**
 * Batch 3 (D30/X14): one activity kv row (prototype .kv) — pad9,
 * gap12, short date left (sub), sentence right (500, right-aligned),
 * same line; the sentence wraps within its share, never truncates.
 */
@Composable
internal fun ActivityKvRow(entry: GroupActivityEntry) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp)
    ) {
        if (entry.createdAtEpochMillis > 0L) {
            Text(
                text = activityKvDateText(
                    entry.createdAtEpochMillis,
                    stringResource(R.string.group_activity_today),
                    stringResource(R.string.group_activity_yesterday)
                ),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                color = NudgyMuted
            )
        }
        Text(
            text = activityDisplayText(entry),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp, fontWeight = FontWeight.Medium
            ),
            color = NudgyCharcoal,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Batch 3 (D6): one assign chip — shared by the group-task assign
 * sheet and the shared-item sheet chiprow. Batch 4 (D4): delegates
 * to the shared NudgyChip (same 36/7x13 pill values; selected state
 * now announced via selectable semantics). testTags unchanged.
 */
@Composable
internal fun AssignChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    NudgyChip(
        label = label,
        selected = selected,
        onClick = onClick,
        testTag = testTag
    )
}

/**
 * Batch 3 (D6): who-completed bottom sheet (prototype sheet-who) —
 * memberrows with Done (teal-soft pill-note) / Not-yet (bg/line
 * pill) on the right. Batch 4: shared NudgySheet chrome; content
 * and testTag unchanged.
 */
@Composable
private fun WhoCompletedSheet(
    taskTitle: String,
    members: List<GroupMember>?,
    completedBy: Set<String>,
    creatorUid: String?,
    currentUserUid: String,
    onDismiss: () -> Unit
) {
    NudgySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .testTag("who_completed_sheet")
        ) {
            NudgySheetHeader(
                title = stringResource(
                    R.string.group_who_completed_count,
                    taskTitle,
                    completedBy.size,
                    members?.size ?: 0
                ),
                onClose = onDismiss,
                closeContentDescription = stringResource(R.string.common_close)
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (members == null) {
                Text(
                    stringResource(R.string.group_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyMuted,
                    modifier = Modifier.padding(vertical = 11.dp)
                )
            } else {
                members.forEachIndexed { index, member ->
                    if (index > 0) {
                        HorizontalDivider(color = NudgyBorder, thickness = 1.dp)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 11.dp)
                    ) {
                        GroupMemberAvatar(member)
                        // Batch 9 D32 (D8): name 16/500 + tiny role
                        // line under it (same strings as MemberRow);
                        // the Not-yet pill is gone — only Done shows.
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = memberDisplayName(member.displayName),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 16.sp, fontWeight = FontWeight.Medium
                                ),
                                color = NudgyCharcoal
                            )
                            Text(
                                text = when {
                                    member.uid == creatorUid &&
                                        member.uid == currentUserUid ->
                                        stringResource(R.string.group_member_role_admin_you)
                                    member.uid == creatorUid ->
                                        stringResource(R.string.group_member_role_admin)
                                    else -> stringResource(R.string.group_role_member)
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                                color = NudgyMuted
                            )
                        }
                        if (member.uid in completedBy) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(NudgyTealSoft)
                                    .padding(horizontal = 11.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.group_who_done),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 12.5.sp, fontWeight = FontWeight.Medium
                                    ),
                                    color = NudgyTealDark
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Batch 3 (D6): group-task assign bottom sheet — member chiprow
 * (prototype .chiprow: gap8, pad 3x2, horizontal scroll) instead of
 * the old AlertDialog list. Creator-only entry, unchanged.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssignTaskSheet(
    taskTitle: String,
    members: List<GroupMember>?,
    assigneeUid: String?,
    currentUserUid: String,
    onAssign: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    NudgySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Scrolls under the shared 88% cap with many members.
                .verticalScroll(rememberScrollState())
                .testTag("assign_task_sheet")
        ) {
            NudgySheetHeader(
                title = stringResource(R.string.group_assign_task),
                onClose = onDismiss,
                closeContentDescription = stringResource(R.string.common_close)
            )
            Text(
                text = taskTitle,
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            if (members == null) {
                Text(
                    stringResource(R.string.group_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyMuted,
                    modifier = Modifier.padding(vertical = 11.dp)
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 3.dp)
                ) {
                    if (assigneeUid != null) {
                        AssignChip(
                            label = stringResource(R.string.group_nobody),
                            selected = false,
                            testTag = "assign_member_row_nobody",
                            onClick = { onAssign(null) }
                        )
                    }
                    members.forEach { member ->
                        val name = memberDisplayName(member.displayName)
                        AssignChip(
                            label = if (member.uid == currentUserUid) {
                                stringResource(R.string.group_assign_you, name)
                            } else {
                                name
                            },
                            selected = member.uid == assigneeUid,
                            testTag = "assign_member_row_${member.uid}",
                            onClick = { onAssign(member.uid) }
                        )
                    }
                }
            }
        }
    }
}
