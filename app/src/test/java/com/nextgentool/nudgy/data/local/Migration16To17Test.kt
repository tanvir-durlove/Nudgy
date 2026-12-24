package com.nextgentool.nudgy.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.HabitEntity
import com.nextgentool.nudgy.data.local.entity.SharedListCommentEntity
import com.nextgentool.nudgy.data.local.entity.SharedListEntity
import com.nextgentool.nudgy.data.local.entity.SharedListItemEntity
import com.nextgentool.nudgy.data.model.TaskStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * D2 — MIGRATION_16_17 test (MANDATORY: no merge of this feature
 * without it).
 *
 * Same hand-rolled pattern as Migration15To16Test (exportSchema =
 * false, so no MigrationTestHelper): builds a real v16 database
 * from raw SQL (the exact v16 schema — the v15 tables plus the
 * `plan_days` table MIGRATION_15_16 added), inserts tester-shaped
 * fixture rows, then opens it with Room + MIGRATION_16_17. Room runs
 * the migration AND validates the resulting schema against the v17
 * entities on open.
 *
 * MIGRATION_16_17 adds one nullable column (`googleEventUid` on
 * `calendar_events`) and nothing else: the test proves a v16 tester
 * database opens as v17 with every row intact (including a voice
 * chat message and a shared-list row set), the pre-migration event
 * reads back with a null stable key (no backfill — the next sync
 * heals it), and a fresh v17 install round-trips a calendar event
 * carrying a stable key through the DAO.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Migration16To17Test {

    private val dbName = "migration-16-17-test.db"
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
     * The v16 schema, verbatim: the v15 tables (as in
     * Migration15To16Test) plus the `plan_days` table
     * MIGRATION_15_16 added (its SQL copied verbatim). Room validates
     * ALL tables on open, so the fixture must contain every v16 table.
     */
    private fun createV16Database() {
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
        // The three shared-list tables MIGRATION_14_15 added — its
        // SQL verbatim, so the v15 fixture is complete.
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
        // The plan_days table MIGRATION_15_16 added — its SQL
        // verbatim, so the v16 fixture is complete.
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
        db.setVersion(16)

        // Fixture rows — shaped like real tester data.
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
             `assigneeUid`, `assigneeName`)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "t-1", "user-1", "Keep me", null,
                1000L, "MEDIUM", "WORK", 0, null, 0,
                null, null, 0, CREATED, CREATED, null, "TODO",
                null, null, 30, null, null, null, null, null, null, 2, "user-2", "Bob"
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
             `assigneeUid`, `assigneeName`)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "t-group", "user-1", "Group homework", null,
                2000L, "HIGH", "WORK", 0, null, 0,
                null, null, 0, CREATED, CREATED, "g-1", "TODO",
                null, null, null, null, null, null, null, null, null, 5, null, null
            )
        )
        db.execSQL(
            """
            INSERT INTO `calendar_events`
            (`id`, `userId`, `title`, `startEpochMillis`, `endEpochMillis`,
             `locationOrLink`, `eventType`, `isAllDay`, `googleCalendarEventId`,
             `isFromGoogleCalendar`, `groupId`)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "e-1", "user-1", "Standup", 1000L, 2000L,
                null, "MEETING", 0, null, 0, null
            )
        )
        // A pre-migration chat message (v14 carries isVoice): a voice
        // brain-dump message the user sent before the update — it must
        // survive the step with its flag intact.
        db.execSQL(
            """
            INSERT INTO `chat_messages`
            (`id`, `userId`, `senderIsUser`, `text`, `timestampMillis`,
             `actionType`, `associatedTaskId`, `associatedTaskTitle`,
             `associatedTaskDueMillis`, `associatedEventId`,
             `associatedEventTitle`, `associatedEventStartMillis`,
             `associatedEventEndMillis`, `focusStartMillis`,
             `focusEndMillis`, `focusDurationMinutes`,
             `focusActionCompleted`, `quickSuggestionsRaw`, `isVoice`)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "m-1", "user-1", 1, "Call Tasnim at 5pm", CREATED,
                "NONE", null, null, null, null, null, null, null,
                null, null, 45, 0, "", 1
            )
        )
        // A shared-list row set from before the update — the migration
        // adds a table, it touches no row.
        db.execSQL(
            """
            INSERT INTO `shared_lists`
            (`id`, `groupId`, `name`, `createdByUid`, `createdByName`, `createdAtEpochMillis`)
            VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>("l-1", "g-1", "Monthly shopping", "user-1", "Tanvir", CREATED)
        )
        db.execSQL(
            """
            INSERT INTO `shared_list_items`
            (`id`, `listId`, `groupId`, `text`, `addedByUid`, `addedByName`,
             `done`, `doneByUid`, `assigneeUid`, `assigneeName`,
             `createdAtEpochMillis`, `updatedAtEpochMillis`)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "i-1", "l-1", "g-1", "Milk 2 L", "user-1", "Tanvir",
                0, null, null, null, CREATED, CREATED
            )
        )
        db.execSQL(
            """
            INSERT INTO `shared_list_comments`
            (`id`, `itemId`, `listId`, `groupId`, `authorUid`, `authorName`,
             `text`, `createdAtEpochMillis`)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "c-1", "i-1", "l-1", "g-1", "user-2", "Karim",
                "The shop near the mosque is cheaper", CREATED
            )
        )
        db.close()
    }

    private fun openMigratedDatabase(): NudgyDatabase {
        // Opening with the v17 entities + MIGRATION_16_17 runs the
        // migration and validates the whole schema. Any mismatch throws here.
        return Room.databaseBuilder(context, NudgyDatabase::class.java, dbName)
            .addMigrations(MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19)
            .allowMainThreadQueries()
            .build()
    }

    @Test
    fun `migrate 16 to 17 keeps tester data and starts stable keys null`() = runTest {
        createV16Database()
        val db = openMigratedDatabase()
        try {
            // Old data survives intact — personal row and group row alike.
            val task = db.taskDao().getTaskById("t-1")
            checkNotNull(task)
            assertEquals("Keep me", task.title)
            assertEquals(TaskStatus.TODO, task.status)
            assertEquals(30, task.estimatedMinutes)
            assertEquals(2, task.boardOrder)
            assertNull(task.groupId)
            // The v14 assignee and sample flag survive the migration untouched.
            assertEquals("user-2", task.assigneeUid)
            assertEquals("Bob", task.assigneeName)
            assertFalse(task.isSample)
            val groupTask = db.taskDao().getTaskById("t-group")
            checkNotNull(groupTask)
            assertEquals("Group homework", groupTask.title)
            assertEquals("g-1", groupTask.groupId)
            assertEquals(5, groupTask.boardOrder)
            assertNull(groupTask.assigneeUid)
            assertNull(groupTask.assigneeName)
            assertFalse(groupTask.isSample)
            val event = db.calendarDao().getEventById("e-1")
            checkNotNull(event)
            assertEquals("Standup", event.title)
            // D2: the pre-migration event has no stable key — the
            // migration adds the column with no backfill (NULL), and
            // the next Google sync heals it (attach + rename).
            assertNull(event.googleEventUid)

            // The pre-migration voice message survives with its flag
            // intact — the migration adds a table, it touches no row.
            val entities = db.chatDao().getMessagesFlow("user-1").first()
            assertEquals(1, entities.size)
            assertEquals("Call Tasnim at 5pm", entities.single().text)
            assertTrue(entities.single().senderIsUser)
            assertTrue(entities.single().isVoice)

            // The S4 tables survive the migration too.
            assertEquals(emptyList<HabitEntity>(), db.habitDao().getHabitsOnce("user-1"))
            assertEquals(0L, db.focusSessionDao().getFocusMinutesInRange("user-1", 0L, Long.MAX_VALUE))

            // The shared-list row set survives the migration too.
            val lists = db.sharedListDao().getListsOnce("g-1")
            assertEquals(1, lists.size)
            assertEquals("Monthly shopping", lists.single().name)
            val items = db.sharedListItemDao().getItemsOnce("l-1")
            assertEquals(1, items.size)
            assertEquals("Milk 2 L", items.single().text)
            val comments = db.sharedListCommentDao().getCommentsOnce("i-1")
            assertEquals(1, comments.size)
            assertEquals("The shop near the mosque is cheaper", comments.single().text)

            // The v16 plan_days table survives the migration and
            // starts empty — no tester install has planned-day rows yet.
            assertEquals(emptyList<String>(), db.planDayDao().getPlannedDates("user-1"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `fresh v17 install round-trips a calendar event with a stable key`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.calendarDao()
            val event = CalendarEventEntity(
                id = "gcal-sync-42-1000", userId = "user-1", title = "Standup",
                startEpochMillis = 1000L, endEpochMillis = 2000L,
                locationOrLink = null, eventType = "MEETING", isAllDay = false,
                googleCalendarEventId = 42L, isFromGoogleCalendar = true,
                googleEventUid = "sync-42"
            )
            dao.insertEvent(event)
            val readBack = dao.getEventById("gcal-sync-42-1000")
            checkNotNull(readBack)
            assertEquals("sync-42", readBack.googleEventUid)
            assertEquals(42L, readBack.googleCalendarEventId)
            assertEquals("Standup", readBack.title)
            // A row without a stable key still reads back null — the
            // column is nullable by design (pre-D2 rows, app rows).
            dao.insertEvent(event.copy(id = "local-1", googleEventUid = null))
            assertNull(dao.getEventById("local-1")?.googleEventUid)
        } finally {
            db.close()
        }
    }

    private companion object {
        const val CREATED = 1_779_900_000_000L
    }
}
