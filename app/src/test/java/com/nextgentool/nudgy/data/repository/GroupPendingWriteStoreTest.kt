package com.nextgentool.nudgy.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * PR #293 CodeRabbit Major fixes at the store level: one process-wide
 * outbox owner (shared flow + lock across instances), checked
 * synchronous commit (a failed commit publishes nothing and [put]
 * throws), and atomic compare-and-remove / compare-and-update so an
 * ack or failure record can never delete/overwrite a newer edit or
 * resurrect a cleared entry.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GroupPendingWriteStoreTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("nudgy_group_pending_writes", Context.MODE_PRIVATE)
            .edit().clear().commit()
        // Construction re-reads disk and republishes the shared flow.
        GroupPendingWriteStore(context).clear()
    }

    private fun entry(
        key: String = "k1",
        title: String = "Homework",
        createdAt: Long = 1_000L
    ) = GroupPendingWrite(
        key = key,
        op = GroupPendingOp.WRITE_ITEM,
        groupId = "g1",
        itemId = "item-1",
        fields = mapOf("title" to title),
        createdAtEpochMillis = createdAt
    )

    @Test
    fun `instances share one flow and one lock`() {
        val ui = GroupPendingWriteStore(context)
        val worker = GroupPendingWriteStore(context)

        ui.put(entry())
        // The worker instance sees the UI's queued write at once —
        // its pending guard can no longer read a stale empty list.
        assertEquals(listOf("k1"), worker.flow.value.map { it.key })
        assertEquals(listOf("k1"), worker.all().map { it.key })

        worker.remove("k1")
        assertTrue(ui.flow.value.isEmpty())
    }

    @Test
    fun `put is durable on return`() {
        val store = GroupPendingWriteStore(context)
        store.put(entry())
        // Checked synchronous commit: the raw prefs already hold the
        // entry when put returns — no async apply() window in which
        // a process kill could keep the Room row but lose the write.
        val raw = context
            .getSharedPreferences("nudgy_group_pending_writes", Context.MODE_PRIVATE)
            .getString("entries", null)
        assertTrue(raw!!.contains("Homework"))
        // A fresh instance (process restart) reads it back.
        assertEquals(
            listOf("k1"),
            GroupPendingWriteStore(context).flow.value.map { it.key }
        )
    }

    @Test
    fun `failed commit throws and publishes nothing`() {
        val failing = FailingCommitPrefs()
        val store = GroupPendingWriteStore.forTest(failing)
        try {
            store.put(entry())
            fail("put must throw when the checked commit fails")
        } catch (expected: IllegalStateException) {
            // expected
        }
        assertTrue(store.flow.value.isEmpty())
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `compare-and-remove refuses a newer coalesced edit`() {
        val store = GroupPendingWriteStore(context)
        val sent = entry(title = "Draft")
        store.put(sent)
        // A newer edit replaces the key while the send is in flight.
        val newer = entry(title = "Final", createdAt = 2_000L)
        store.put(newer)

        assertFalse(store.removeIfEquals(sent))
        assertEquals(listOf(newer), store.all())

        assertTrue(store.removeIfEquals(newer))
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `compare-and-update refuses newer edit and cleared entry`() {
        val store = GroupPendingWriteStore(context)
        val sent = entry(title = "Draft")
        store.put(sent)
        val newer = entry(title = "Final", createdAt = 2_000L)
        store.put(newer)

        // Failure record for the old send must not overwrite the edit.
        assertFalse(
            store.updateIfEquals(sent) { it.copy(attempts = it.attempts + 1) }
        )
        assertEquals(listOf(newer), store.all())

        // Nor resurrect an entry a concurrent clear removed.
        store.clear()
        assertFalse(
            store.updateIfEquals(newer) { it.copy(attempts = it.attempts + 1) }
        )
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `not-ready entry is held out of drains until local apply finishes`() {
        val store = GroupPendingWriteStore(context)
        store.put(entry(), ready = false)
        assertFalse(store.isReady("k1"))
        store.markReady("k1")
        assertTrue(store.isReady("k1"))
    }

    /** SharedPreferences whose commit always fails (disk-full model). */
    private class FailingCommitPrefs : SharedPreferences {
        private val values = mutableMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String, defValue: String?): String? =
            values[key] as? String ?: defValue
        override fun getStringSet(
            key: String,
            defValues: MutableSet<String>?
        ): MutableSet<String>? = defValues
        override fun getInt(key: String, defValue: Int): Int = defValue
        override fun getLong(key: String, defValue: Long): Long = defValue
        override fun getFloat(key: String, defValue: Float): Float = defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = defValue
        override fun contains(key: String): Boolean = key in values
        override fun edit(): SharedPreferences.Editor = Editor()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false
            override fun putString(key: String, value: String?) = apply {
                pending[key] = value
            }
            override fun putStringSet(key: String, values: MutableSet<String>?) = this
            override fun putInt(key: String, value: Int) = this
            override fun putLong(key: String, value: Long) = this
            override fun putFloat(key: String, value: Float) = this
            override fun putBoolean(key: String, value: Boolean) = this
            override fun remove(key: String) = apply { pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean = false
            override fun apply() = Unit
        }
    }
}
