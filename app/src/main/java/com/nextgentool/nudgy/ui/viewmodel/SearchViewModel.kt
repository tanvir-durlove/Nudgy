package com.nextgentool.nudgy.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextgentool.nudgy.auth.AuthManager
import com.nextgentool.nudgy.auth.GroupAuth
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.GroupEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.GroupRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Sprint 6-4 (step 2b) — global search ViewModel (approved Sprint 6
 * spec, Q5 + §7: a separate search screen, grouped results, tap
 * navigates).
 *
 * The query is a plain StateFlow set ([setQuery] launches nothing, so
 * tests may call it directly — the S6-3 rule: never call a
 * viewModelScope.launch method from a plain-JUnit/Robolectric test).
 * [taskResults] follows the query + the live user (TasksViewModel
 * pattern). Design fix 3 — the landing: a blank query shows the
 * first 2 real items per section (the prototype's sample rows, real
 * data only — never demo data), so a blank query is no longer an
 * empty list; a section with no data at all still shows the screen's
 * "Type to search".
 *
 * Scope of this step: tasks only (title / description / tag name, one
 * grouped result — "notes" means task notes/descriptions, spec Q5).
 * Schedules, Notes-as-own-section and Groups land in step 2c.
 *
 * Step 2c — the remaining three groups are wired: schedules (the
 * calendar_events LIKE query), notes (description hits of the same
 * task search, as their own group) and groups (name filter over
 * GroupRepository.observeGroups()). Tap targets: a schedule goes to
 * the Calendar screen; a note goes to its task (same as the Tasks
 * group); a group opens that group's detail through the S5-3
 * openGroupId mechanism (the NavHost sets it from the search tap).
 * A deep-link to one exact calendar event is a follow-up, same as
 * the task deep-link from step 2b.
 *
 * Live user (Sprint 5 fix round 4 — TasksViewModel pattern): the
 * fallback is the TaskRepository-derived user; the auth flow overrides
 * it the moment it emits a signed-in user. groupAuth is nullable with
 * a default on purpose (Hilt always injects the real seam in
 * production; call sites that don't pass one keep the previous
 * repository-derived behaviour).
 */

/**
 * Design fix 3 — the landing sample size: a blank query shows the
 * first [LANDING_SAMPLE_SIZE] real items per section (the prototype
 * scr-search shows 2 per section); never demo data.
 */
private const val LANDING_SAMPLE_SIZE = 2

/**
 * Design fix 3 — one group's honest counts for the search meta
 * ("Group · N members · M open tasks"): members from the Room cache
 * ([GroupRepository.observeGroupMembers]) + open group tasks
 * (TaskEntity rows with this groupId that are not completed — the
 * GroupsScreen group-detail pattern). GroupEntity carries neither
 * count, so the counts are resolved here, never invented.
 */
data class GroupSearchMeta(val memberCount: Int, val openTaskCount: Int)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repository: TaskRepository,
    private val groupAuth: GroupAuth? = null,
    // Step 2c — the schedule + group sources. Nullable with a
    // default on purpose, same pattern as groupAuth (Hilt always
    // injects the real repositories in production; tests that only
    // cover tasks pass nothing and those flows stay empty).
    private val calendarRepository: CalendarRepository? = null,
    private val groupRepository: GroupRepository? = null
) : ViewModel() {

    private val fallbackUser: NudgyUser = run {
        val uid = repository.currentUserId()
        NudgyUser(
            uid = uid,
            displayName = "",
            email = "",
            isGuest = uid == AuthManager.GUEST_USER_ID
        )
    }
    private val userFlow = MutableStateFlow(fallbackUser)

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** Plain StateFlow set — no coroutine, safe to call from tests. */
    fun setQuery(value: String) {
        _query.value = value
    }

    /** Tasks matching the query; a blank query shows the landing samples. */
    val taskResults: StateFlow<List<TaskEntity>> =
        combine(_query, userFlow) { query, user -> query to user.uid }
            .flatMapLatest { (query, uid) ->
                if (query.isBlank()) {
                    // Design fix 3 — landing samples: LIKE "%%" matches
                    // everything, due-date order; take the first 2.
                    repository.searchTasks(uid, "").map { it.take(LANDING_SAMPLE_SIZE) }
                } else {
                    repository.searchTasks(uid, query)
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Calendar events matching the query; a blank query shows the landing samples. */
    val scheduleResults: StateFlow<List<CalendarEventEntity>> =
        combine(_query, userFlow) { query, user -> query to user.uid }
            .flatMapLatest { (query, uid) ->
                if (query.isBlank()) {
                    // Design fix 3 — landing samples: LIKE "%%" matches
                    // everything, start-time order; take the first 2.
                    calendarRepository?.searchEvents(uid, "")?.map { it.take(LANDING_SAMPLE_SIZE) }
                        ?: flowOf(emptyList())
                } else {
                    calendarRepository?.searchEvents(uid, query) ?: flowOf(emptyList())
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Step 2c — the Notes group: tasks whose DESCRIPTION matches the
     * query, as their own group (spec Q5: notes = task notes /
     * descriptions, NOT Memories text — the Tasks group already
     * searches descriptions, this filters the same LIKE results to
     * description hits only). The contains check is literal (no LIKE
     * wildcards), so it agrees with the escaped SQL match.
     *
     * Design fix 3 — the landing: a blank query shows the sample
     * tasks that actually have a description, first 2.
     */
    val noteResults: StateFlow<List<TaskEntity>> =
        combine(taskResults, _query) { tasks, query ->
            if (query.isBlank()) {
                tasks.filter { !it.description.isNullOrBlank() }.take(LANDING_SAMPLE_SIZE)
            } else {
                tasks.filter { it.description?.contains(query, ignoreCase = true) == true }
            }
        }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Groups whose name matches the query; a blank query shows the landing samples. */
    val groupResults: StateFlow<List<GroupEntity>> =
        combine(_query, groupRepository?.observeGroups() ?: flowOf(emptyList())) { query, groups ->
            if (query.isBlank()) groups.take(LANDING_SAMPLE_SIZE)
            else groups.filter { it.name.contains(query, ignoreCase = true) }
        }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Design fix 3 — one group's honest counts for the search meta,
     * live from Room: the member cache
     * ([GroupRepository.observeGroupMembers]) + the open group tasks
     * ([TaskRepository.observeAllTasks] rows with this groupId that
     * are not completed — the GroupsScreen group-detail pattern).
     * Empty while there are no groups (or no group source); the screen
     * falls back to the bare "Group" meta when a group has no entry.
     */
    val groupMeta: StateFlow<Map<String, GroupSearchMeta>> =
        combine(
            userFlow,
            groupRepository?.observeGroups() ?: flowOf(emptyList())
        ) { user, groups -> user.uid to groups }
            .flatMapLatest { (uid, groups) ->
                if (groups.isEmpty()) {
                    flowOf(emptyMap())
                } else {
                    combine(
                        repository.observeAllTasks(uid),
                        combine(
                            groups.map { group ->
                                (groupRepository?.observeGroupMembers(group.groupId)
                                    ?: flowOf(emptyList()))
                                    .map { members -> group.groupId to members.size }
                            }
                        ) { pairs -> pairs.toMap() }
                    ) { allTasks, memberCounts ->
                        groups.associate { group ->
                            group.groupId to GroupSearchMeta(
                                memberCount = memberCounts[group.groupId] ?: 0,
                                openTaskCount = allTasks.count {
                                    it.groupId == group.groupId && !it.isCompleted
                                }
                            )
                        }
                    }
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /**
     * Design fix 18 — project names for the task meta ("Project:
     * Home"): TaskEntity carries only projectId, so the names are
     * resolved here from [TaskRepository.observeProjects] (the
     * groupMeta pattern) — the screen falls back to the bare
     * due/description meta when a task has no entry (no project, or
     * an orphaned projectId — never an invented name).
     */
    val projectNames: StateFlow<Map<String, String>> =
        userFlow.flatMapLatest { user ->
            repository.observeProjects(user.uid).map { projects ->
                projects.associate { it.id to it.name }
            }
        }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    init {
        groupAuth?.let { auth ->
            viewModelScope.launch {
                auth.userState.collect { authUser ->
                    val newUser =
                        if (authUser == null || authUser.isGuest) fallbackUser else authUser
                    if (newUser == userFlow.value) return@collect
                    userFlow.value = newUser
                }
            }
        }
    }
}
