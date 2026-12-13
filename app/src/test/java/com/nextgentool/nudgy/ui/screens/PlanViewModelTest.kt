package com.nextgentool.nudgy.ui.screens

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.repository.FocusHabitRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.domain.todayDateString
import com.nextgentool.nudgy.domain.usecase.CarryOverUseCase
import com.nextgentool.nudgy.domain.usecase.PlanDayUseCase
import com.nextgentool.nudgy.ui.viewmodel.PlanViewModel
import com.nextgentool.nudgy.ui.viewmodel.startOfTodayMillis
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Sprint 1-2 — PlanViewModel without Compose: pins the draft order and
 * the "Start my day" database contract directly, so a failure here
 * names the ViewModel / use-case logic instead of the Compose harness.
 *
 * The Main looper is pumped explicitly (Robolectric pauses it):
 * viewModelScope work resumes on Dispatchers.Main after its IO hops.
 * uiState is stateIn(WhileSubscribed), so the test collects it — an
 * uncollected StateFlow never leaves its initial (loading) value and
 * startMyDay would early-return on it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlanViewModelTest {

    private lateinit var db: NudgyDatabase
    private lateinit var repository: TaskRepository
    private lateinit var viewModel: PlanViewModel
    private lateinit var scope: CoroutineScope
    private val viewModelStore = ViewModelStore()

    private fun at(dayOffset: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            add(Calendar.DAY_OF_MONTH, dayOffset)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = TaskRepository(context, db)
        // Seed BEFORE the ViewModel exists, as in production (Plan opens
        // onto tasks that already exist).
        runBlocking {
            repository.createTask(
                userId = repository.currentUserId(),
                title = "Old report",
                dueEpochMillis = at(-1, 14),
                estimatedMinutes = 120
            )
            repository.createTask(
                userId = repository.currentUserId(),
                title = "Dentist",
                dueEpochMillis = at(0, 15),
                estimatedMinutes = 60
            )
            repository.createTask(
                userId = repository.currentUserId(),
                title = "Big project",
                dueEpochMillis = at(0, 10),
                estimatedMinutes = 500
            )
            repository.createTask(
                userId = repository.currentUserId(),
                title = "No-est task",
                dueEpochMillis = startOfTodayMillis(),
                estimatedMinutes = null
            )
        }
        viewModel = PlanViewModel(
            repository = repository,
            planDayUseCase = PlanDayUseCase(),
            carryOverUseCase = CarryOverUseCase()
        ).also { viewModelStore.put("plan", it) }
        scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        scope.launch { viewModel.uiState.collect {} }
    }

    @After
    fun tearDown() {
        // PR #86 rule: cancel the ViewModel scopes before the database
        // closes, so no viewModelScope coroutine can run Room work
        // against the closed DB and poison the next test's TestScope.
        viewModelStore.clear()
        scope.cancel()
        // S4-1 round 7 — drain in-flight Room IO before closing the DB.
        // clear() cancels the ViewModels' scopes, but a Room call already
        // running on a real IO thread (a ViewModel init sync, or a
        // never-ending Room Flow collection re-querying after a write)
        // does not notice the cancellation until it returns; closing the
        // DB first makes that call throw IllegalStateException, which the
        // global coroutines-test ExceptionCollector buffers and replays
        // into the next test's runTest enter() as UncaughtExceptionsBeforeTest
        // (the compose rule wraps every test method in runTest, so the
        // victim is the next compose test — BoardDragTest). 500ms is ample
        // for in-memory Room calls.
        Thread.sleep(500)
        db.close()
    }

    /** Drive the paused Main looper until [condition] holds. */
    private fun pumpUntil(timeoutMillis: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(50)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(condition())
    }

    /** Idle the Main looper a few turns, for work with no signal to wait on. */
    private fun idleABit(times: Int = 10) {
        repeat(times) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
    }

    /** A second ViewModel wired to the real planning repository (ST-3). */
    private fun buildViewModelWithPlanning(): PlanViewModel {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return PlanViewModel(
            repository = repository,
            planDayUseCase = PlanDayUseCase(),
            carryOverUseCase = CarryOverUseCase(),
            focusHabitRepository = FocusHabitRepository(context, db)
        ).also {
            viewModelStore.put("plan-planning", it)
            scope.launch { it.uiState.collect {} }
        }
    }

    @Test
    fun `draft is carry-over first, then timed, then timeless, within budget`() {
        pumpUntil { !viewModel.uiState.value.isLoading }
        val state = viewModel.uiState.value
        assertEquals(
            listOf("Old report", "Dentist", "No-est task"),
            state.pickedRows.map { it.task.title }
        )
        assertEquals(listOf("Big project"), state.unpickedRows.map { it.task.title })
        assertEquals(180, state.totalEstimatedMinutes)
    }

    @Test
    fun `startMyDay stamps the plan into Room`() {
        pumpUntil { !viewModel.uiState.value.isLoading }
        viewModel.startMyDay()
        val today = todayDateString()
        // Wait for planApplied, not for a single task: the stamp loop
        // writes in picked order (Old, Dentist, No-est), so waiting for
        // the Dentist alone can return while No-est is still unstamped
        // and the read below would see a half-finished plan.
        pumpUntil { viewModel.uiState.value.planApplied }
        val tasks = runBlocking {
            repository.getAllTasksOnce(repository.currentUserId())
        }
        val oldReport = tasks.first { it.title == "Old report" }
        val dentist = tasks.first { it.title == "Dentist" }
        val bigProject = tasks.first { it.title == "Big project" }
        val noEst = tasks.first { it.title == "No-est task" }
        assertEquals(today, oldReport.plannedDate)
        assertEquals(today, dentist.plannedDate)
        assertEquals(today, noEst.plannedDate)
        // The carried-over task moved: due is today, origin recorded.
        assertTrue(
            oldReport.dueDateEpochMillis in startOfTodayMillis() until
                startOfTodayMillis() + 24 * 60 * 60 * 1000L
        )
        assertEquals(
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                .format(at(-1, 14)),
            oldReport.carriedOverFromDate
        )
        // The dentist keeps its due time as its planned start.
        assertEquals(at(0, 15), dentist.plannedStartEpochMillis)
        // The unpicked task is not planned.
        assertNull(bigProject.plannedDate)
        assertNull(bigProject.plannedStartEpochMillis)
    }

    @Test
    fun `startMyDay records the planned day`() {
        val planningViewModel = buildViewModelWithPlanning()
        pumpUntil { !planningViewModel.uiState.value.isLoading }
        planningViewModel.startMyDay()
        pumpUntil { planningViewModel.uiState.value.planApplied }
        val dates = runBlocking {
            db.planDayDao().getPlannedDates(repository.currentUserId())
        }
        assertEquals(listOf(todayDateString()), dates)
    }

    @Test
    fun `startMyDay with no picks applies empty and records nothing`() {
        val planningViewModel = buildViewModelWithPlanning()
        pumpUntil { !planningViewModel.uiState.value.isLoading }
        planningViewModel.uiState.value.pickedRows
            .map { it.task.id }
            .forEach { planningViewModel.togglePick(it) }
        pumpUntil { planningViewModel.uiState.value.pickedRows.isEmpty() }
        planningViewModel.startMyDay()
        // D2: the empty path applies (screen returns to Today) but
        // stamps nothing and records no planned day (ST-3 guard).
        pumpUntil { planningViewModel.uiState.value.planApplied }
        idleABit()
        val dates = runBlocking {
            db.planDayDao().getPlannedDates(repository.currentUserId())
        }
        assertTrue(dates.isEmpty())
        val tasks = runBlocking {
            repository.getAllTasksOnce(repository.currentUserId())
        }
        assertTrue(tasks.all { it.plannedDate == null })
        assertTrue(tasks.all { it.plannedStartEpochMillis == null })
    }

    @Test
    fun `startMyDay twice in one day records one row`() {
        val planningViewModel = buildViewModelWithPlanning()
        pumpUntil { !planningViewModel.uiState.value.isLoading }
        planningViewModel.startMyDay()
        pumpUntil { planningViewModel.uiState.value.planApplied }
        planningViewModel.startMyDay()
        idleABit()
        val dates = runBlocking {
            db.planDayDao().getPlannedDates(repository.currentUserId())
        }
        assertEquals(listOf(todayDateString()), dates)
    }
}
