package com.nextgentool.nudgy.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.ChatMessageEntity
import com.nextgentool.nudgy.settings.AppLocale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Chat UX PR-1 (U4) — welcome seed race + duplicate cleanup.
 * The seed id is deterministic (`welcome_msg_<uid>`) with an
 * IGNORE insert, so concurrent seeds write one row; devices
 * already carrying racing duplicates keep the oldest exact
 * welcome row and lose the rest — never a user message.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChatRepositoryWelcomeTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var repository: ChatRepository

    private val uid = "welcome-user"

    private fun greeting(code: String): String =
        AppLocale.wrap(context, code).getString(R.string.chat_welcome)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NudgyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ChatRepository(context, db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `concurrent seeds write exactly one deterministic welcome row`() =
        runBlocking {
            // The old init race: several seed calls at once, all
            // seeing an empty history.
            withContext(Dispatchers.IO) {
                (1..8).map {
                    async { repository.checkAndSeedWelcomeMessage(uid, "") }
                }.awaitAll()
            }
            val rows = db.chatDao().getMessagesFlow(uid).first()
            assertEquals(1, rows.size)
            assertEquals("welcome_msg_$uid", rows.single().id)
            assertEquals(false, rows.single().senderIsUser)
            // Chat UX PR-2 (U3): no seeded suggestion row — the
            // hero quick prompts are the one pill row.
            assertEquals("", rows.single().quickSuggestionsRaw)
            // A later seed is still a no-op.
            repository.checkAndSeedWelcomeMessage(uid, "")
            assertEquals(
                1, db.chatDao().getMessagesFlow(uid).first().size
            )
        }

    @Test
    fun `seed after guest migration still greets the returning guest`() =
        runBlocking {
            // CodeRabbit PR #274: guest sign-in migrates the
            // welcome row to the account keeping its id; returning
            // to guest must seed a fresh greeting, not collide
            // with the migrated row's primary key forever.
            val guest = "guest_user_local"
            repository.checkAndSeedWelcomeMessage(guest, "")
            db.chatDao().reassignUser(guest, uid)
            assertEquals(
                1, db.chatDao().getMessagesFlow(uid).first().size
            )
            assertEquals(
                0, db.chatDao().getMessagesFlow(guest).first().size
            )
            // Concurrent reseeds still write exactly one row.
            withContext(Dispatchers.IO) {
                (1..8).map {
                    async {
                        repository.checkAndSeedWelcomeMessage(guest, "")
                    }
                }.awaitAll()
            }
            val guestRows = db.chatDao().getMessagesFlow(guest).first()
            assertEquals(1, guestRows.size)
            assertTrue(guestRows.single().id.startsWith("welcome_msg_"))
            // The migrated row is untouched.
            assertEquals(
                "welcome_msg_$guest",
                db.chatDao().getMessagesFlow(uid).first().single().id
            )
        }

    @Test
    fun `cleanup deletes only exact welcome duplicates, oldest stays`() =
        runBlocking {
            val dao = db.chatDao()
            val en = greeting("en")
            val bn = greeting("bn")
            // Racing duplicates from the old random-UUID seed, in
            // both locales (seed persists in the active locale).
            dao.insertMessage(
                ChatMessageEntity(
                    id = "welcome_msg_oldest", userId = uid,
                    senderIsUser = false, text = en, timestampMillis = 100
                )
            )
            dao.insertMessage(
                ChatMessageEntity(
                    id = "welcome_msg_copy", userId = uid,
                    senderIsUser = false, text = en, timestampMillis = 200
                )
            )
            dao.insertMessage(
                ChatMessageEntity(
                    id = "welcome_msg_bn_copy", userId = uid,
                    senderIsUser = false, text = bn, timestampMillis = 300
                )
            )
            // Never touched: a user message with the greeting text
            // (even under a welcome-pattern id), an assistant
            // message sharing only the text, and a welcome-pattern
            // row with different text.
            dao.insertMessage(
                ChatMessageEntity(
                    id = "welcome_msg_user_typed", userId = uid,
                    senderIsUser = true, text = en, timestampMillis = 400
                )
            )
            dao.insertMessage(
                ChatMessageEntity(
                    id = "assistant-plain", userId = uid,
                    senderIsUser = false, text = en, timestampMillis = 500
                )
            )
            dao.insertMessage(
                ChatMessageEntity(
                    id = "welcome_msg_other_text", userId = uid,
                    senderIsUser = false, text = "Something else",
                    timestampMillis = 600
                )
            )

            repository.checkAndSeedWelcomeMessage(uid, "")

            val ids = dao.getMessagesFlow(uid).first().map { it.id }
            assertEquals(
                listOf(
                    "welcome_msg_oldest",
                    "welcome_msg_user_typed",
                    "assistant-plain",
                    "welcome_msg_other_text"
                ),
                ids
            )
            // History exists, so no fresh deterministic seed either.
            assertTrue("welcome_msg_$uid" !in ids)
        }

    @Test
    fun `single welcome and user history are left alone`() = runBlocking {
        val dao = db.chatDao()
        dao.insertMessage(
            ChatMessageEntity(
                id = "welcome_msg_only", userId = uid,
                senderIsUser = false, text = greeting("bn"),
                timestampMillis = 100
            )
        )
        dao.insertMessage(
            ChatMessageEntity(
                id = "user-1", userId = uid,
                senderIsUser = true, text = "মাকে কল",
                timestampMillis = 200
            )
        )
        repository.checkAndSeedWelcomeMessage(uid, "")
        assertEquals(
            listOf("welcome_msg_only", "user-1"),
            dao.getMessagesFlow(uid).first().map { it.id }
        )
    }
}
