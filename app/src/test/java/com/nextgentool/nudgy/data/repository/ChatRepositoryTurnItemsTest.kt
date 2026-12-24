package com.nextgentool.nudgy.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.ai.TurnItem
import com.nextgentool.nudgy.ai.TurnItemCodec
import com.nextgentool.nudgy.ai.TurnItemKind
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.local.entity.ChatMessageEntity
import com.nextgentool.nudgy.ui.screens.ChatMessage
import kotlinx.coroutines.flow.first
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
 * Chat UX PR-3 (U5) — stored turn rows: an assistant message
 * written with [TurnItem]s reads back with the same rows (kind,
 * id, title snapshot, start, note), a message written without
 * them (every flag-off / pre-v19 row) reads back with none, and
 * a corrupt raw value decodes to none instead of breaking the
 * history flow.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChatRepositoryTurnItemsTest {

    private lateinit var context: Context
    private lateinit var db: NudgyDatabase
    private lateinit var repository: ChatRepository

    private val uid = "history-user"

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
    fun `turn items round-trip through the message row`() = runBlocking {
        val items = listOf(
            TurnItem(
                TurnItemKind.TASK, "t-1", "মাকে কল", 1_700_000_000_000L,
                note = "খেয়াল করো: ওই সময়ে আরেকটা আছে।"
            ),
            TurnItem(TurnItemKind.EVENT, "e-1", "Focus", 1_700_003_600_000L),
            TurnItem(TurnItemKind.NOTE, null, "একটা note", null),
            // A row whose task this same turn deleted: no id.
            TurnItem(TurnItemKind.TASK, null, "মুছে ফেলা কাজ", null)
        )
        repository.addMessage(
            uid,
            ChatMessage(
                id = "a1", senderIsUser = false, text = "Done.",
                timestampMillis = 1000L, turnItems = items
            )
        )
        val messages = repository.observeMessages(uid).first()
        assertEquals(items, messages.single().turnItems)
        // The raw column really carries JSON, not a delimiter join.
        val raw = db.chatDao().getMessagesFlow(uid).first()
            .single().turnItemsRaw
        assertTrue(raw.startsWith("["))
        assertEquals(items, TurnItemCodec.decode(raw))
    }

    @Test
    fun `message without turn items stores and reads empty`() =
        runBlocking {
            repository.addMessage(
                uid,
                ChatMessage(
                    id = "a1", senderIsUser = false, text = "Hi.",
                    timestampMillis = 1000L
                )
            )
            val raw = db.chatDao().getMessagesFlow(uid).first()
                .single().turnItemsRaw
            assertEquals("", raw)
            assertEquals(
                emptyList<TurnItem>(),
                repository.observeMessages(uid).first()
                    .single().turnItems
            )
        }

    @Test
    fun `corrupt raw decodes to no rows, history still loads`() =
        runBlocking {
            db.chatDao().insertMessage(
                ChatMessageEntity(
                    id = "a-bad", userId = uid, senderIsUser = false,
                    text = "Done.", timestampMillis = 1000L,
                    turnItemsRaw = "not json at all"
                )
            )
            db.chatDao().insertMessage(
                ChatMessageEntity(
                    id = "a-mixed", userId = uid, senderIsUser = false,
                    text = "Done.", timestampMillis = 2000L,
                    // One good entry, one unknown kind, one untitled:
                    // the good one survives, the rest are skipped.
                    turnItemsRaw = """[{"kind":"TASK","id":"t-9",""" +
                        """"title":"Keep"},""" +
                        """{"kind":"WIDGET","title":"Skip"},""" +
                        """{"kind":"TASK","id":"t-10"}]"""
                )
            )
            val messages = repository.observeMessages(uid).first()
            assertEquals(2, messages.size)
            assertEquals(emptyList<TurnItem>(), messages[0].turnItems)
            assertEquals(
                listOf(TurnItem(TurnItemKind.TASK, "t-9", "Keep", null)),
                messages[1].turnItems
            )
        }
}
