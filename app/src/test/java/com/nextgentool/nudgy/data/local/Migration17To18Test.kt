package com.nextgentool.nudgy.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.entity.TaskAttachmentEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskStatus
import com.nextgentool.nudgy.domain.model.SavedViewFilter
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Project + Tag full removal (PO decision 2026-12-13) —
 * MIGRATION_17_18 test (MANDATORY: no merge of this removal
 * without it).
 *
 * Same hand-rolled pattern as Migration16To17Test (exportSchema =
 * false, so no MigrationTestHelper): builds a real v17 database
 * from raw SQL (the exact v17 schema), inserts tester-shaped
 * fixture rows — a personal task carrying a project + tag +
 * attachment, a subtask, a group task, and a saved view whose
 * filterJson still names the removed keys — then opens it with
 * Room + MIGRATION_17_18. Room runs the migration AND validates
 * the resulting schema against the v18 entities on open.
 *
 * The migration drops task_tags / tags / projects and rebuilds
 * `tasks` without projectId. The dangerous step is the rebuild:
 * task_attachments FK-references tasks with ON DELETE CASCADE, so
 * a naive DROP TABLE tasks would wipe every attachment row. This
 * test proves the attachment survives, the tasks/subtask/group
 * row/saved view survive, the three tables and the column are
 * gone, and the recreated attachment FK still cascades.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Migration17To18Test {

    private val dbName = "migration-17-18-test.db"
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        context.getDatabasePath(dbName).delete()
    }

    /**
     * The v17 schema, verbatim: the v16 tables (as in
     * Migration16To17Test) plus the `googleEventUid` column
     * MIGRATION_16_17 added. Room validates ALL tables on open, so
     * the fixture must contain every v17 table — including the
     * tags / task_tags / projects tables the migration drops.
     */
    private fun createV17Database() {
        val file = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `tasks` (
                `id` TEXT NOT NULL,
                `userId` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `description` TEXT,
                `dueDateEpochMillis` INTEGER NOT NULL,
                `priority` TEXT NOT NULL,
                `category` TEXT NOT NULL,
                `isCompleted` INTEGER NOT NULL,
                `completedAtEpochMillis` INTEGER,
                `reminderSet` INTEGER NOT NULL,
                `reminderEpochMillis` INTEGER,
                `recurrenceRule` TEXT,
                `isSyncedToCloud` INTEGER NOT NULL,
                `createdAtEpochMillis` INTEGER NOT NULL,
                `updatedAtEpochMillis` INTEGER NOT NULL,
                `groupId` TEXT,
                `status` TEXT NOT NULL DEFAULT 'TODO',
                `plannedStartEpochMillis` INTEGER,
                `plannedDate` TEXT,
                `estimatedMinutes` INTEGER,
                `actualMinutes` INTEGER,
                `parentTaskId` TEXT,
                `projectId` TEXT,
                `carriedOverFromDate` TEXT,
                `templateId` TEXT,
                `reminderRepeatMinutes` INTEGER,
                `boardOrder` INTEGER NOT NULL DEFAULT 0,
                `assigneeUid` TEXT,
                `assigneeName` TEXT,
                `isSample` INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `calendar_events` (
                `id` TEXT NOT NULL,
                `userId` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `startEpochMillis` INTEGER NOT NULL,
                `endEpochMillis` INTEGER NOT NULL,
                `locationOrLink` TEXT,
                `eventType` TEXT NOT NULL,
                `isAllDay` INTEGER NOT NULL,
                `googleCalendarEventId` INTEGER,
                `isFromGoogleCalendar` INTEGER NOT NULL,
                `groupId` TEXT,
                `googleEventUid` TEXT,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `group_members` (
                `groupId` TEXT NOT NULL,
                `uid` TEXT NOT NULL,
                `displayName` TEXT NOT NULL,
                `cachedAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`groupId`, `uid`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `groups` (
                `groupId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `code` TEXT NOT NULL,
                `creatorUid` TEXT NOT NULL,
                `joinedAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`groupId`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `nudgy_memories` (
                `id` TEXT NOT NULL,
                `userId` TEXT NOT NULL,
                `content` TEXT NOT NULL,
                `createdAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `daily_briefs` (
                `userId` TEXT NOT NULL,
                `dateString` TEXT NOT NULL,
                `headline` TEXT NOT NULL,
                `summary` TEXT NOT NULL,
                `createdAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`userId`, `dateString`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `chat_messages` (
                `id` TEXT NOT NULL,
                `userId` TEXT NOT NULL,
                `senderIsUser` INTEGER NOT NULL,
                `text` TEXT NOT NULL,
                `timestampMillis` INTEGER NOT NULL,
                `actionType` TEXT NOT NULL,
                `associatedTaskId` TEXT,
                `associatedTaskTitle` TEXT,
                `associatedTaskDueMillis` INTEGER,
                `associatedEventId` TEXT,
                `associatedEventTitle` TEXT,
                `associatedEventStartMillis` INTEGER,
                `associatedEventEndMillis` INTEGER,
                `focusStartMillis` INTEGER,
                `focusEndMillis` INTEGER,
                `focusDurationMinutes` INTEGER NOT NULL,
                `focusActionCompleted` INTEGER NOT NULL,
                `quickSuggestionsRaw` TEXT NOT NULL,
                `isVoice` INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `tags` (
                `id` TEXT NOT NULL,
                `userId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `color` TEXT NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `task_tags` (
                `taskId` TEXT NOT NULL,
                `tagId` TEXT NOT NULL,
                PRIMARY KEY(`taskId`, `tagId`),
                FOREIGN KEY(`taskId`) REFERENCES `tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `projects` (
                `id` TEXT NOT NULL,
                `userId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `color` TEXT NOT NULL,
                `createdAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `saved_views` (
                `id` TEXT NOT NULL,
                `userId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `filterJson` TEXT NOT NULL,
                `createdAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `task_attachments` (
                `id` TEXT NOT NULL,
                `taskId` TEXT NOT NULL,
                `userId` TEXT NOT NULL,
                `fileName` TEXT NOT NULL,
                `mimeType` TEXT NOT NULL,
                `localPath` TEXT NOT NULL,
                `sizeBytes` INTEGER NOT NULL,
                `createdAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`taskId`) REFERENCES `tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `task_templates` (
                `id` TEXT NOT NULL,
                `userId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `templateJson` TEXT NOT NULL,
                `isBuiltIn` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `focus_sessions` (
                `id` TEXT NOT NULL,
                `userId` TEXT NOT NULL,
                `taskId` TEXT,
                `startedAtEpochMillis` INTEGER NOT NULL,
                `plannedEndEpochMillis` INTEGER NOT NULL,
                `endedAtEpochMillis` INTEGER,
                `durationMinutes` INTEGER NOT NULL,
                `completed` INTEGER NOT NULL,
                `kind` TEXT NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `habits` (
                `id` TEXT NOT NULL,
                `userId` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `createdAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `habit_check_ins` (
                `habitId` TEXT NOT NULL,
                `localDate` TEXT NOT NULL,
                `checkedAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`habitId`, `localDate`),
                FOREIGN KEY(`habitId`) REFERENCES `habits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `shared_lists` (
                `id` TEXT NOT NULL,
                `groupId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `createdByUid` TEXT NOT NULL,
                `createdByName` TEXT NOT NULL,
                `createdAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `shared_list_items` (
                `id` TEXT NOT NULL,
                `listId` TEXT NOT NULL,
                `groupId` TEXT NOT NULL,
                `text` TEXT NOT NULL,
                `addedByUid` TEXT NOT NULL,
                `addedByName` TEXT NOT NULL,
                `done` INTEGER NOT NULL,
                `doneByUid` TEXT,
                `assigneeUid` TEXT,
                `assigneeName` TEXT,
                `createdAtEpochMillis` INTEGER NOT NULL,
                `updatedAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`listId`) REFERENCES `shared_lists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `shared_list_comments` (
                `id` TEXT NOT NULL,
                `itemId` TEXT NOT NULL,
                `listId` TEXT NOT NULL,
                `groupId` TEXT NOT NULL,
                `authorUid` TEXT NOT NULL,
                `authorName` TEXT NOT NULL,
                `text` TEXT NOT NULL,
                `createdAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`itemId`) REFERENCES `shared_list_items`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `plan_days` (
                `userId` TEXT NOT NULL,
                `localDate` TEXT NOT NULL,
                `recordedAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`userId`, `localDate`)
            )
            """.trimIndent()
        )
        // Room records the schema version in the file header (user_version
        // pragma); the migration only runs if it reads 16.
        // Room records the schema version in the file header (user_version
        // pragma); the migration only runs if it reads 17.
        db.setVersion(17)

        // Fixture rows — shaped like real tester data, with the
        // project/tag labels the migration must drop and everything
        // else it must keep.
        db.execSQL(
            """
            INSERT INTO `projects`
            (`id`, `userId`, `name`, `color`, `createdAtEpochMillis`)
            VALUES (?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>("proj-1", "user-1", "Home", "#0F766E", CREATED)
        )
        db.execSQL(
            """
            INSERT INTO `tags` (`id`, `userId`, `name`, `color`)
            VALUES (?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>("tag-1", "user-1", "Errands", "#0B5E57")
        )
        db.execSQL(
            """
            INSERT INTO `tasks`
            (`id`, `userId`, `title`, `description`, `dueDateEpochMillis`, `priority`,
             `category`, `isCompleted`, `completedAtEpochMillis`, `reminderSet`,
             `reminderEpochMillis`, `recurrenceRule`, `isSyncedToCloud`,
             `createdAtEpochMillis`, `updatedAtEpochMillis`, `groupId`, `status`,
             `plannedStartEpochMillis`, `plannedDate`, `estimatedMinutes`,
             `actualMinutes`, `parentTaskId`, `projectId`, `carriedOverFromDate`,
             `templateId`, `reminderRepeatMinutes`, `boardOrder`,
             `assigneeUid`, `assigneeName`, `isSample`)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "t-1", "user-1", "Keep me", "With a note",
                1000L, "HIGH", "PERSONAL", 0, null, 1,
                500L, null, 0, CREATED, CREATED, null, "IN_PROGRESS",
                null, null, 30, 10, null, "proj-1", null, null, null, 2, null, null, 0
            )
        )
        db.execSQL(
            """
            INSERT INTO `tasks`
            (`id`, `userId`, `title`, `description`, `dueDateEpochMillis`, `priority`,
             `category`, `isCompleted`, `completedAtEpochMillis`, `reminderSet`,
             `reminderEpochMillis`, `recurrenceRule`, `isSyncedToCloud`,
             `createdAtEpochMillis`, `updatedAtEpochMillis`, `groupId`, `status`,
             `plannedStartEpochMillis`, `plannedDate`, `estimatedMinutes`,
             `actualMinutes`, `parentTaskId`, `projectId`, `carriedOverFromDate`,
             `templateId`, `reminderRepeatMinutes`, `boardOrder`,
             `assigneeUid`, `assigneeName`, `isSample`)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "t-sub", "user-1", "Subtask", null,
                0L, "MEDIUM", "WORK", 1, 900L, 0,
                null, null, 0, CREATED, CREATED, null, "DONE",
                null, null, null, null, "t-1", "proj-1", null, null, null, 0, null, null, 0
            )
        )
        db.execSQL(
            """
            INSERT INTO `tasks`
            (`id`, `userId`, `title`, `description`, `dueDateEpochMillis`, `priority`,
             `category`, `isCompleted`, `completedAtEpochMillis`, `reminderSet`,
             `reminderEpochMillis`, `recurrenceRule`, `isSyncedToCloud`,
             `createdAtEpochMillis`, `updatedAtEpochMillis`, `groupId`, `status`,
             `plannedStartEpochMillis`, `plannedDate`, `estimatedMinutes`,
             `actualMinutes`, `parentTaskId`, `projectId`, `carriedOverFromDate`,
             `templateId`, `reminderRepeatMinutes`, `boardOrder`,
             `assigneeUid`, `assigneeName`, `isSample`)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "t-group", "user-1", "Group homework", null,
                2000L, "HIGH", "WORK", 0, null, 0,
                null, null, 0, CREATED, CREATED, "g-1", "TODO",
                null, null, null, null, null, null, null, null, null, 5, "user-2", "Bob", 0
            )
        )
        db.execSQL(
            """
            INSERT INTO `task_tags` (`taskId`, `tagId`) VALUES (?, ?)
            """.trimIndent(),
            arrayOf<Any?>("t-1", "tag-1")
        )
        // The row the rebuild must not cascade-wipe.
        db.execSQL(
            """
            INSERT INTO `task_attachments`
            (`id`, `taskId`, `userId`, `fileName`, `mimeType`, `localPath`,
             `sizeBytes`, `createdAtEpochMillis`)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "att-1", "t-1", "user-1", "photo.jpg", "image/jpeg",
                "/data/photo.jpg", 1234L, CREATED
            )
        )
        // A saved view whose filterJson still carries the removed
        // keys — the row and its JSON survive untouched (D6).
        db.execSQL(
            """
            INSERT INTO `saved_views`
            (`id`, `userId`, `name`, `filterJson`, `createdAtEpochMillis`)
            VALUES (?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "view-1", "user-1", "Home errands",
                """{"projectId":"proj-1","tagIds":["tag-1"],"priority":"HIGH"}""",
                CREATED
            )
        )
        db.close()
    }


    private fun openMigratedDatabase(): NudgyDatabase {
        // Opening with the v18 entities + MIGRATION_17_18 runs the
        // migration and validates the whole schema. Any mismatch
        // throws here.
        return Room.databaseBuilder(context, NudgyDatabase::class.java, dbName)
            .addMigrations(MIGRATION_17_18, MIGRATION_18_19)
            .allowMainThreadQueries()
            .build()
    }

    /** Table names in the migrated database, straight from sqlite_master. */
    private fun tableNames(db: NudgyDatabase): Set<String> {
        val names = mutableSetOf<String>()
        db.openHelper.readableDatabase
            .query("SELECT name FROM sqlite_master WHERE type = 'table'")
            .use { cursor ->
                while (cursor.moveToNext()) names += cursor.getString(0)
            }
        return names
    }

    /** Column names of one table, straight from PRAGMA table_info. */
    private fun columnNames(db: NudgyDatabase, table: String): List<String> {
        val names = mutableListOf<String>()
        db.openHelper.readableDatabase
            .query("PRAGMA table_info(`$table`)")
            .use { cursor ->
                val nameCol = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) names += cursor.getString(nameCol)
            }
        return names
    }

    @Test
    fun `migrate 17 to 18 drops project and tag data and keeps tasks and attachments`() = runTest {
        createV17Database()
        val db = openMigratedDatabase()
        try {
            // The personal task survives whole — only its project
            // label is gone (the column itself no longer exists).
            val task = db.taskDao().getTaskById("t-1")
            checkNotNull(task)
            assertEquals("Keep me", task.title)
            assertEquals("With a note", task.description)
            assertEquals(TaskStatus.IN_PROGRESS, task.status)
            assertEquals(30, task.estimatedMinutes)
            assertEquals(10, task.actualMinutes)
            assertEquals(2, task.boardOrder)
            assertTrue(task.reminderSet)
            assertEquals(500L, task.reminderEpochMillis)
            assertFalse(task.isSample)

            // The subtask and the group row survive the rebuild too.
            val subtask = db.taskDao().getTaskById("t-sub")
            checkNotNull(subtask)
            assertEquals("t-1", subtask.parentTaskId)
            assertTrue(subtask.isCompleted)
            val groupTask = db.taskDao().getTaskById("t-group")
            checkNotNull(groupTask)
            assertEquals("g-1", groupTask.groupId)
            assertEquals("user-2", groupTask.assigneeUid)
            assertEquals("Bob", groupTask.assigneeName)
            assertEquals(5, groupTask.boardOrder)

            // THE proof: the attachment row was not cascade-wiped
            // by the tasks rebuild.
            val attachments = db.taskAttachmentDao().getAttachmentsForTaskOnce("t-1")
            assertEquals(1, attachments.size)
            assertEquals("att-1", attachments.single().id)
            assertEquals("photo.jpg", attachments.single().fileName)
            assertEquals(1234L, attachments.single().sizeBytes)

            // The saved view survives with its JSON untouched; the
            // reader ignores the removed keys and keeps the rest.
            val views = db.savedViewDao().getSavedViewsOnce("user-1")
            assertEquals(1, views.size)
            assertEquals("Home errands", views.single().name)
            val filter = SavedViewFilter.fromJson(views.single().filterJson)
            assertEquals(Priority.HIGH, filter.priority)

            // The three tables, the backup table and the column are
            // all gone.
            val tables = tableNames(db)
            assertFalse("tags" in tables)
            assertFalse("task_tags" in tables)
            assertFalse("projects" in tables)
            assertFalse("task_attachments_backup" in tables)
            assertTrue("tasks" in tables)
            assertTrue("task_attachments" in tables)
            assertTrue("saved_views" in tables)
            assertFalse("projectId" in columnNames(db, "tasks"))

            // The recreated attachment FK still cascades: deleting
            // the task removes its attachment rows.
            db.taskDao().deleteTaskById("t-1")
            assertTrue(db.taskAttachmentDao().getAttachmentsForTaskOnce("t-1").isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun `fresh v18 install round-trips a task and its attachment`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val task = TaskEntity(
                id = "t-fresh", userId = "user-1", title = "Fresh task",
                dueDateEpochMillis = 1000L
            )
            db.taskDao().insertTask(task)
            val attachment = TaskAttachmentEntity(
                id = "att-fresh", taskId = "t-fresh", userId = "user-1",
                fileName = "note.pdf", mimeType = "application/pdf",
                localPath = "/data/note.pdf", sizeBytes = 42L
            )
            db.taskAttachmentDao().insertAttachment(attachment)
            assertEquals("Fresh task", db.taskDao().getTaskById("t-fresh")?.title)
            assertEquals(
                listOf(attachment),
                db.taskAttachmentDao().getAttachmentsForTaskOnce("t-fresh")
            )
            // No project/tag tables on a fresh install either.
            val tables = tableNames(db)
            assertFalse("tags" in tables)
            assertFalse("projects" in tables)
            assertFalse("projectId" in columnNames(db, "tasks"))
        } finally {
            db.close()
        }
    }

    private companion object {
        const val CREATED = 1_779_900_000_000L
    }
}
