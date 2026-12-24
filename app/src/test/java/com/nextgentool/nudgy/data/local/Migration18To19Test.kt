package com.nextgentool.nudgy.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.data.local.entity.ChatMessageEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Chat UX PR-3 (U5) — MIGRATION_18_19: `chat_messages` gains
 * `turnItemsRaw` (the turn's stored result rows as JSON).
 *
 * The v18 fixture is a real Room-created database rewound to the
 * v18 shape: every table except `chat_messages` is identical in
 * v18 and v19, so the fixture rebuilds only that one table
 * without the new column, drops the Room identity table (the
 * hand-rolled fixtures never carry one), stamps user_version 18
 * and inserts tester-shaped rows. Opening with Room +
 * MIGRATION_18_19 then runs the migration AND validates the
 * whole schema against the v19 entities.
 *
 * Old rows must survive whole and migrate `turnItemsRaw = ""`
 * (no history menu — those turns' task ids were never stored);
 * a new row must round-trip its JSON.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Migration18To19Test {

    private val dbName = "migration-18-19-test.db"
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getDatabasePath(dbName).delete()
    }

    @After
    fun tearDown() {
        context.getDatabasePath(dbName).delete()
    }

    private fun createV18Database() {
        // A fresh v19 file first — its schema is the v18 schema
        // plus exactly one column.
        val fresh = Room.databaseBuilder(
            context, NudgyDatabase::class.java, dbName
        ).allowMainThreadQueries().build()
        // Force the file (and every table) into existence.
        fresh.openHelper.writableDatabase
        fresh.close()

        val file = context.getDatabasePath(dbName)
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        // Rewind chat_messages to its exact v18 shape (the v17
        // fixture's table — v18 did not touch it).
        db.execSQL("DROP TABLE `chat_messages`")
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
        // Tester-shaped history: a voice user message and the
        // assistant reply that followed it.
        db.execSQL(
            """
            INSERT INTO `chat_messages`
            (`id`, `userId`, `senderIsUser`, `text`, `timestampMillis`,
             `actionType`, `focusDurationMinutes`,
             `focusActionCompleted`, `quickSuggestionsRaw`, `isVoice`)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "m-user", "user-1", 1, "মাকে কল করো", 1000L,
                "NONE", 45, 0, "", 1
            )
        )
        db.execSQL(
            """
            INSERT INTO `chat_messages`
            (`id`, `userId`, `senderIsUser`, `text`, `timestampMillis`,
             `actionType`, `focusDurationMinutes`,
             `focusActionCompleted`, `quickSuggestionsRaw`, `isVoice`)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                "m-assistant", "user-1", 0, "হয়ে গেছে।", 2000L,
                "NONE", 45, 0, "আরেকটা||বাদ দাও", 0
            )
        )
        db.execSQL("DROP TABLE IF EXISTS `room_master_table`")
        // Room records the schema version in the file header
        // (user_version pragma); stamp 18 so opening runs
        // MIGRATION_18_19 instead of treating the file as fresh.
        db.setVersion(18)
        db.close()
    }

    @Test
    fun `migrate 18 to 19 keeps history and adds empty turnItemsRaw`() =
        runTest {
            createV18Database()
            val db = Room.databaseBuilder(
                context, NudgyDatabase::class.java, dbName
            ).addMigrations(MIGRATION_18_19)
                .allowMainThreadQueries()
                .build()
            try {
                val rows = db.chatDao().getMessagesFlow("user-1").first()
                assertEquals(2, rows.size)
                val user = rows[0]
                assertEquals("m-user", user.id)
                assertTrue(user.senderIsUser)
                assertTrue(user.isVoice)
                assertEquals("", user.turnItemsRaw)
                val assistant = rows[1]
                assertEquals("m-assistant", assistant.id)
                assertEquals("হয়ে গেছে।", assistant.text)
                assertEquals(
                    "আরেকটা||বাদ দাও", assistant.quickSuggestionsRaw
                )
                // Pre-v19 turns carry no stored rows (spec §6).
                assertEquals("", assistant.turnItemsRaw)

                // A new engine turn's rows round-trip as JSON.
                val raw = """[{"kind":"TASK","id":"t-1",""" +
                    """"title":"মাকে কল","startMillis":123}]"""
                db.chatDao().insertMessage(
                    ChatMessageEntity(
                        id = "m-new", userId = "user-1",
                        senderIsUser = false, text = "Done.",
                        timestampMillis = 3000L, turnItemsRaw = raw
                    )
                )
                val after = db.chatDao().getMessagesFlow("user-1").first()
                assertEquals(3, after.size)
                assertEquals(raw, after.last().turnItemsRaw)
            } finally {
                db.close()
            }
        }
}
