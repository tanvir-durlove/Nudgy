package com.nextgentool.nudgy.ui.viewmodel

import com.nextgentool.nudgy.ads.CompletionSource
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextgentool.nudgy.auth.AuthManager
import com.nextgentool.nudgy.auth.GroupAuth
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.data.local.entity.ProjectEntity
import com.nextgentool.nudgy.data.local.entity.TaskAttachmentEntity
import com.nextgentool.nudgy.data.local.entity.TaskTagCrossRef
import com.nextgentool.nudgy.data.local.entity.SavedViewEntity
import com.nextgentool.nudgy.data.local.entity.TagEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.model.SavedViewFilter
import com.nextgentool.nudgy.domain.usecase.AddSubtaskUseCase
import com.nextgentool.nudgy.domain.usecase.CreateTaskUseCase
import com.nextgentool.nudgy.domain.usecase.DeleteTaskUseCase
import com.nextgentool.nudgy.domain.usecase.EisenhowerQuadrant
import com.nextgentool.nudgy.domain.usecase.SaveViewUseCase
import com.nextgentool.nudgy.domain.usecase.ToggleTaskCompletionUseCase
import com.nextgentool.nudgy.domain.usecase.UpdateTaskUseCase
import com.nextgentool.nudgy.domain.usecase.moveTargetFor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject

/** One row in the Tasks list: the task plus everything its row shows. */
data class TaskListItem(
    val task: TaskEntity,
    val tags: List<TagEntity> = emptyList(),
    val project: ProjectEntity? = null,
    val subtaskDone: Int = 0,
    val subtaskTotal: Int = 0
)

/** The open detail sheet's data, derived from the same flows as the list. */
data class TaskDetailState(
    val task: TaskEntity,
    val subtasks: List<TaskEntity> = emptyList(),
    val tags: List<TagEntity> = emptyList()
)

data class TasksUiState(
    val isLoading: Boolean = true,
    /** Filtered top-level tasks in display order (active first, then done). */
    val items: List<TaskListItem> = emptyList(),
    val totalCount: Int = 0,
    val tags: List<TagEntity> = emptyList(),
    val projects: List<ProjectEntity> = emptyList(),
    val savedViews: List<SavedViewEntity> = emptyList(),
    val filter: SavedViewFilter = SavedViewFilter.empty(),
    val activeViewId: String? = null,
    val selectedDetail: TaskDetailState? = null,
    /** The task just created — its inline due/priority row shows under QuickAdd. */
    val lastCreatedTaskId: String? = null,
    /** Double-tap guard: a create is in flight. */
    val isCreating: Boolean = false
)

/**
 * Start of today (00:00) in local time.
 *
 * UI-FIX 2026-11-16 (product decision, recorded): a task created from
 * Today's quick-add is due TODAY — it gets this instant, so it shows in
 * My Day / Timeline immediately instead of vanishing into "No date".
 * The Tasks-screen quick-add keeps the no-date option (due = 0).
 */
fun startOfTodayMillis(): Long = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** Start of tomorrow (00:00) in local time. */
fun startOfTomorrowMillis(): Long = Calendar.getInstance().apply {
    add(Calendar.DAY_OF_MONTH, 1)
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** True when the due instant falls on today's local date. */
fun isDueToday(dueEpochMillis: Long): Boolean =
    dueEpochMillis in startOfTodayMillis() until startOfTomorrowMillis()

/**
 * Sprint 1-1 — Tasks screen ViewModel (Features 1–2).
 *
 * One combined flow turns the repository's five streams into the whole
 * screen state. Filtering and search run in memory over the loaded list
 * (title / description / tag name): the list is small, the work is
 * trivial, and it keeps filter + search in exactly one place — the
 * [SavedViewFilter] — so a saved view captures both.
 *
 * Display order: active tasks by due date (no-date last), then completed
 * tasks by completion time. Group rows (groupId != null) appear with a
 * badge and are read-only here — no edit/delete; toggling completion is
 * local-only, as in v1.
 */
@HiltViewModel
class TasksViewModel @Inject constructor(
    private val repository: TaskRepository,
    private val createTaskUseCase: CreateTaskUseCase,
    private val toggleCompletion: ToggleTaskCompletionUseCase,
    private val updateTask: UpdateTaskUseCase,
    private val deleteTaskUseCase: DeleteTaskUseCase,
    private val addSubtaskUseCase: AddSubtaskUseCase,
    private val saveView: SaveViewUseCase,
    // Sprint 5 fix round 4 — the live-user seam (device test on
    // ci-803: tab ViewModels froze the uid captured at construction).
    // Nullable with a default on purpose (TodayViewModel precedent):
    // Hilt always injects the real seam in production (AuthModule
    // provides it); call sites that don't pass one keep the previous
    // frozen-uid behaviour.
    private val groupAuth: GroupAuth? = null
) : ViewModel() {

    /**
     * Sprint 5 fix round 4 — the LIVE user (GroupsViewModel pattern,
     * PR #98). The fallback is the TaskRepository-derived user (blank
     * display name); the auth flow overrides it the moment it emits a
     * signed-in user. The equality guard cannot skip a real Google
     * sign-in: the fallback has a blank email while a real sign-in
     * always carries a non-blank one.
     */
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

    /** Live uid — read at call time so a sign-in flip is followed. */
    private val currentUserId: String get() = userFlow.value.uid

    private val filterFlow = MutableStateFlow(SavedViewFilter.empty())
    private val activeViewIdFlow = MutableStateFlow<String?>(null)
    private val selectedTaskIdFlow = MutableStateFlow<String?>(null)
    private val lastCreatedTaskIdFlow = MutableStateFlow<String?>(null)
    private val isCreatingFlow = MutableStateFlow(false)

    /**
     * The 10 streams arrive in two 5-flow combines: a single 10-flow
     * combine does not resolve under this Kotlin version (the compiler
     * picks the vararg overload and the lambda parameters lose their
     * types — CI compileReleaseKotlin, 2026-11-16). Two 5-flow combines
     * plus one 2-flow combine resolve cleanly.
     */
    private data class TasksData(
        val allTasks: List<TaskEntity>,
        val tags: List<TagEntity>,
        val crossRefs: List<TaskTagCrossRef>,
        val projects: List<ProjectEntity>,
        val savedViews: List<SavedViewEntity>
    )

    private data class TasksUi(
        val filter: SavedViewFilter,
        val activeViewId: String?,
        val selectedTaskId: String?,
        val lastCreatedTaskId: String?,
        val isCreating: Boolean
    )

    val uiState: StateFlow<TasksUiState> = userFlow.flatMapLatest { user ->
        combine(
            combine(
                repository.observeAllTasks(user.uid),
                repository.observeTags(user.uid),
                repository.observeAllTaskTags(),
                repository.observeProjects(user.uid),
                repository.observeSavedViews(user.uid)
            ) { allTasks, tags, crossRefs, projects, savedViews ->
                TasksData(allTasks, tags, crossRefs, projects, savedViews)
            },
            combine(
                filterFlow,
                activeViewIdFlow,
                selectedTaskIdFlow,
                lastCreatedTaskIdFlow,
                isCreatingFlow
            ) { filter, activeViewId, selectedTaskId, lastCreatedTaskId, isCreating ->
                TasksUi(filter, activeViewId, selectedTaskId, lastCreatedTaskId, isCreating)
            }
        ) { data, ui ->
        val (allTasks, tags, crossRefs, projects, savedViews) = data
        val (filter, activeViewId, selectedTaskId, lastCreatedTaskId, isCreating) = ui
        val tagsById = tags.associateBy { it.id }
        val tagIdsByTask = crossRefs.groupBy({ it.taskId }, { it.tagId })
            .mapValues { it.value.toSet() }
        val projectsById = projects.associateBy { it.id }
        val topLevel = allTasks.filter { it.parentTaskId == null }
        val subtasksByParent = allTasks.filter { it.parentTaskId != null }
            .groupBy { it.parentTaskId!! }

        val query = filter.text.trim()
        val items = topLevel
            .filter { task ->
                val taskTagIds = tagIdsByTask[task.id].orEmpty()
                if (!filter.matches(task, taskTagIds)) return@filter false
                if (query.isEmpty()) return@filter true
                if (task.title.contains(query, ignoreCase = true)) return@filter true
                if (task.description?.contains(query, ignoreCase = true) == true) return@filter true
                taskTagIds.any { (tagsById[it]?.name ?: "").contains(query, ignoreCase = true) }
            }
            .map { task ->
                val subs = subtasksByParent[task.id].orEmpty()
                TaskListItem(
                    task = task,
                    tags = tagIdsByTask[task.id].orEmpty().mapNotNull { tagsById[it] },
                    project = task.projectId?.let { projectsById[it] },
                    subtaskDone = subs.count { it.isCompleted },
                    subtaskTotal = subs.size
                )
            }
            .sortedWith(
                compareBy<TaskListItem> { it.task.isCompleted }
                    .thenBy { if (it.task.isCompleted) 0L else dueSortKey(it.task) }
                    .thenByDescending { it.task.completedAtEpochMillis ?: 0L }
            )

        val selectedTask = selectedTaskId?.let { id -> allTasks.firstOrNull { it.id == id } }
        val selectedDetail = selectedTask?.let {
            TaskDetailState(
                task = it,
                subtasks = subtasksByParent[it.id].orEmpty()
                    .sortedBy { sub -> sub.createdAtEpochMillis },
                tags = tagIdsByTask[it.id].orEmpty().mapNotNull { tagId -> tagsById[tagId] }
            )
        }

        TasksUiState(
            isLoading = false,
            items = items,
            totalCount = topLevel.size,
            tags = tags,
            projects = projects,
            savedViews = savedViews,
            filter = filter,
            activeViewId = activeViewId,
            selectedDetail = selectedDetail,
            lastCreatedTaskId = lastCreatedTaskId,
            isCreating = isCreating
        )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TasksUiState()
    )

    /** No-date tasks sort after every dated task. */
    private fun dueSortKey(task: TaskEntity): Long =
        if (task.dueDateEpochMillis == TaskRepository.NO_DUE_DATE) Long.MAX_VALUE
        else task.dueDateEpochMillis

    // ------------------------------------------------------------ quick add

    /** Tasks-screen quick-add: no due date (lands in "No date"). */
    fun createTask(title: String) {
        createTaskWithDue(title, TaskRepository.NO_DUE_DATE)
    }

    /**
     * Today quick-add (UI-FIX 2026-11-16): due TODAY at 00:00 local, so
     * the task appears in My Day / Timeline right away. The confirmation
     * card's "Set time" refines it to a real time.
     */
    fun createTaskForToday(title: String) {
        createTaskWithDue(title, startOfTodayMillis())
    }

    private fun createTaskWithDue(title: String, dueEpochMillis: Long) {
        if (isCreatingFlow.value) return // double-tap guard
        viewModelScope.launch {
            isCreatingFlow.value = true
            try {
                val created = createTaskUseCase(title, dueEpochMillis = dueEpochMillis)
                lastCreatedTaskIdFlow.value = created?.id
            } finally {
                isCreatingFlow.value = false
            }
        }
    }

    /** Inline due/priority for the just-created task (Feature 1, no sheet). */
    fun setLastCreatedDue(dueEpochMillis: Long) {
        val id = lastCreatedTaskIdFlow.value ?: return
        val task = uiState.value.items.firstOrNull { it.task.id == id }?.task ?: return
        viewModelScope.launch { updateTask(task.copy(dueDateEpochMillis = dueEpochMillis)) }
    }

    fun setLastCreatedPriority(priority: Priority) {
        val id = lastCreatedTaskIdFlow.value ?: return
        val task = uiState.value.items.firstOrNull { it.task.id == id }?.task ?: return
        viewModelScope.launch { updateTask(task.copy(priority = priority)) }
    }

    fun clearLastCreated() {
        lastCreatedTaskIdFlow.value = null
    }

    // ------------------------------------------------------------ task actions

    fun toggleTask(task: TaskEntity) {
        viewModelScope.launch { toggleCompletion(task) }
    }

    /**
     * Device findings 2026-12-13 (item 1) — one-shot delete failures:
     * every personal delete below runs through [launchDelete], so a
     * Room/repository exception toasts (the screens collect this and
     * show R.string.delete_failed) instead of crashing the app from
     * an uncaught viewModelScope coroutine. Replay 0, buffer 1
     * (SettingsViewModel.settingsError pattern).
     */
    private val _deleteError = MutableSharedFlow<Unit>(replay = 0, extraBufferCapacity = 1)
    val deleteError: SharedFlow<Unit> = _deleteError

    private fun launchDelete(block: suspend () -> Unit) {
        viewModelScope.launch {
            runDeleteSafely(onError = { _deleteError.tryEmit(Unit) }, block = block)
        }
    }

    fun deleteTask(task: TaskEntity) {
        if (task.groupId != null) return // group rows are read-only here (Sprint 5)
        // Close the detail sheet BEFORE the async delete: the sheet
        // dismiss and the list-row removal no longer race in the
        // same recomposition (device findings item 1, cause 2).
        if (selectedTaskIdFlow.value == task.id) selectedTaskIdFlow.value = null
        launchDelete { deleteTaskUseCase(task) }
    }

    fun selectTask(taskId: String) {
        selectedTaskIdFlow.value = taskId
    }

    fun dismissDetail() {
        selectedTaskIdFlow.value = null
    }

    fun updateSelectedTask(task: TaskEntity) {
        if (task.groupId != null) return // group rows are read-only here
        // Ads placement: detail-sheet completions count, but a due
        // interstitial defers to the next non-detail completion.
        viewModelScope.launch { updateTask(task, CompletionSource.UI_DETAIL) }
    }

    /**
     * Sprint 1-4g — Board reorder (Feature 5). The Board passes the drop
     * position among the VISIBLE cards of the target column plus those
     * cards in display order; the repository maps the visible index onto
     * the full status column. [updatePlannedStart] is true only for the
     * My Day Board (e2) — there the drop re-slots the day (see
     * TaskRepository.moveTaskToPosition); the Tasks Board never touches
     * plannedStart.
     */
    fun moveTaskToPosition(
        task: TaskEntity,
        targetStatus: TaskStatus,
        targetIndex: Int,
        visibleItems: List<TaskEntity>,
        updatePlannedStart: Boolean = false
    ) {
        viewModelScope.launch {
            repository.moveTaskToPosition(
                task, targetStatus, targetIndex, visibleItems, updatePlannedStart
            )
        }
    }

    /**
     * Sprint 4-3 — Eisenhower move (spec §6, Q8=(a)). A quadrant move
     * is a priority + due change, NOT a position change: the Board's
     * boardOrder rules do not apply here. Written through the same
     * UpdateTaskUseCase as every other edit, so the List shows the new
     * priority/due from the same TaskEntity — and the reminder stays in
     * sync with the new due time via the repository's update path.
     */
    fun moveTaskToQuadrant(task: TaskEntity, quadrant: EisenhowerQuadrant) {
        viewModelScope.launch {
            val target = moveTargetFor(quadrant)
            updateTask(
                task.copy(
                    priority = target.priority,
                    dueDateEpochMillis = target.dueDateEpochMillis
                )
            )
        }
    }

    /**
     * Sprint 1-3a — whether the system allows exact alarms. Read fresh on
     * each access (the user can toggle it in system settings while the app
     * runs); the detail sheet uses it for the "missed" state and hint.
     */
    val exactAlarmsAllowed: Boolean
        get() = repository.canScheduleExactAlarms()

    // ---------------------------------------------------------- attachments

    init {
        // Sprint 1-4 — seeds the 3 approved built-in templates (Feature 13).
        // Idempotent: a re-seed never duplicates them. Seeded for the
        // fallback uid here, and again for the new uid on a flip
        // (Sprint 5 fix round 4), so the new user's templates exist.
        viewModelScope.launch { repository.seedBuiltInTemplates(fallbackUser.uid) }
        groupAuth?.let { auth ->
            viewModelScope.launch {
                auth.userState.collect { authUser ->
                    val newUser =
                        if (authUser == null || authUser.isGuest) fallbackUser else authUser
                    if (newUser == userFlow.value) return@collect
                    userFlow.value = newUser
                    repository.seedBuiltInTemplates(newUser.uid)
                }
            }
        }
    }

    /** Sprint 1-4 — latest attachment rejection, shown in the detail sheet. */
    private val _attachmentError = MutableStateFlow<String?>(null)
    val attachmentError: StateFlow<String?> = _attachmentError.asStateFlow()

    /** Sprint 1-4 — attachments of the task currently open in the sheet. */
    fun observeAttachments(taskId: String): Flow<List<TaskAttachmentEntity>> =
        repository.observeAttachments(taskId)

    /** Sprint 1-4 — adds a picked file; a rejection lands in [attachmentError]. */
    fun attachFile(taskId: String, uri: Uri) {
        viewModelScope.launch {
            when (val result = repository.addAttachment(taskId, uri)) {
                is TaskRepository.AddAttachmentResult.Added -> _attachmentError.value = null
                is TaskRepository.AddAttachmentResult.Rejected ->
                    _attachmentError.value = result.reason
            }
        }
    }

    fun removeAttachment(attachmentId: String) {
        launchDelete { repository.deleteAttachment(attachmentId) }
    }

    fun setAttachmentError(message: String) {
        _attachmentError.value = message
    }

    fun clearAttachmentError() {
        _attachmentError.value = null
    }

    // ------------------------------------------------------------- subtasks

    fun addSubtask(parentId: String, title: String) {
        viewModelScope.launch { addSubtaskUseCase(parentId, title) }
    }

    fun toggleSubtask(subtask: TaskEntity) {
        viewModelScope.launch { repository.toggleSubtask(subtask) }
    }

    fun deleteSubtask(subtaskId: String) {
        launchDelete { repository.deleteSubtask(subtaskId) }
    }

    // ------------------------------------------------------- tags / projects

    fun createTag(name: String, color: String) {
        viewModelScope.launch { repository.createTag(currentUserId, name, color) }
    }

    fun renameTag(tag: TagEntity, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { repository.updateTag(tag.copy(name = name.trim())) }
    }

    fun deleteTag(tagId: String) {
        launchDelete { repository.deleteTag(currentUserId, tagId) }
    }

    fun setTaskTags(taskId: String, tagIds: List<String>) {
        viewModelScope.launch { repository.setTaskTags(taskId, tagIds) }
    }

    fun createProject(name: String, color: String) {
        viewModelScope.launch { repository.createProject(currentUserId, name, color) }
    }

    fun renameProject(project: ProjectEntity, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { repository.updateProject(project.copy(name = name.trim())) }
    }

    fun deleteProject(projectId: String) {
        launchDelete { repository.deleteProject(currentUserId, projectId) }
    }

    // ------------------------------------------------------- filter / search

    fun setFilter(filter: SavedViewFilter) {
        filterFlow.value = filter
        activeViewIdFlow.value = null
    }

    fun setSearchText(text: String) {
        filterFlow.value = filterFlow.value.copy(text = text)
        activeViewIdFlow.value = null
    }

    fun clearFilter() {
        filterFlow.value = SavedViewFilter.empty()
        activeViewIdFlow.value = null
    }

    fun applySavedView(view: SavedViewEntity) {
        filterFlow.value = SavedViewFilter.fromJson(view.filterJson)
        activeViewIdFlow.value = view.id
    }

    fun saveCurrentView(name: String) {
        viewModelScope.launch {
            val saved = saveView(name, filterFlow.value)
            if (saved != null) activeViewIdFlow.value = saved.id
        }
    }

    fun deleteSavedView(viewId: String) {
        launchDelete {
            repository.deleteSavedView(currentUserId, viewId)
            if (activeViewIdFlow.value == viewId) {
                activeViewIdFlow.value = null
                filterFlow.value = SavedViewFilter.empty()
            }
        }
    }
}

/**
 * Device findings 2026-12-13 (item 1) — the delete guard every
 * personal delete path shares: a failure is reported through
 * [onError] (toast) instead of escaping as an uncaught coroutine
 * exception that crashes the app. Cancellation is never swallowed.
 * Top-level and pure so the failure path is unit-testable without
 * a ViewModel (the VM's Main-launched delete hangs Robolectric —
 * SampleTaskDeleteTest KDoc).
 */
internal suspend fun runDeleteSafely(onError: () -> Unit, block: suspend () -> Unit) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onError()
    }
}
