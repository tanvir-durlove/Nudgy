package com.nextgentool.nudgy.auth

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.repository.TaskRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Design fix 10 (SI-8) — the safety net for the swapped launch
 * order: Onboarding now runs BEFORE any sign-in, so its sample
 * tasks seed under the guest id; Google sign-in must migrate them
 * to the new account (AuthManager.migrateGuestDataToUser) or the
 * samples silently vanish from Today.
 *
 * Uses the singleton file-backed database (NudgyDatabase.getInstance,
 * the PomodoroReceiverTest precedent) because that is the instance
 * migrateGuestDataToUser reads — an in-memory test DB would test
 * nothing. Probe rows carry a unique title prefix and are deleted
 * in tearDown so the shared singleton stays clean for other tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GuestDataMigrationTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var taskRepository: TaskRepository
    private lateinit var authManager: AuthManager

    private val guestUid = AuthManager.GUEST_USER_ID
    private val newUid = "migration-test-google-user"
    private val probeTitles = listOf(
        "Migration probe A",
        "Migration probe B",
        "Migration probe C"
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = NudgyDatabase.getInstance(context)
        taskRepository = TaskRepository(context, db)
        authManager = AuthManager(context)
        cleanupProbes()
    }

    @After
    fun tearDown() {
        cleanupProbes()
    }

    private fun cleanupProbes() = runBlocking {
        for (uid in listOf(guestUid, newUid)) {
            taskRepository.getAllTasksOnce(uid)
                .filter { it.title in probeTitles }
                .forEach { db.taskDao().deleteTaskById(it.id) }
        }
    }

    private fun seedGuestProbes() = runBlocking {
        probeTitles.forEach { title ->
            taskRepository.createTask(userId = guestUid, title = title)
        }
    }

    @Test
    fun `guest sample tasks move to the new user on google sign-in`() = runBlocking {
        seedGuestProbes()
        assertEquals(
            probeTitles.sorted(),
            taskRepository.getAllTasksOnce(guestUid)
                .map { it.title }.filter { it in probeTitles }.sorted()
        )

        authManager.migrateGuestDataToUser(newUid)

        assertEquals(
            probeTitles.sorted(),
            taskRepository.getAllTasksOnce(newUid)
                .map { it.title }.filter { it in probeTitles }.sorted()
        )
        assertTrue(
            taskRepository.getAllTasksOnce(guestUid)
                .none { it.title in probeTitles }
        )
    }

    @Test
    fun `migration is a no-op for a blank or guest target id`() = runBlocking {
        seedGuestProbes()

        authManager.migrateGuestDataToUser("")
        authManager.migrateGuestDataToUser(guestUid)

        assertEquals(
            probeTitles.sorted(),
            taskRepository.getAllTasksOnce(guestUid)
                .map { it.title }.filter { it in probeTitles }.sorted()
        )
        assertTrue(
            taskRepository.getAllTasksOnce(newUid)
                .none { it.title in probeTitles }
        )
    }
}
