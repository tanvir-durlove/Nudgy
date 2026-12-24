package com.nextgentool.nudgy.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chat UX PR-1 (U8) — the shared cap holder: one snapshot for
 * Chat + Quick Add, stale fetches dropped by generation, flip
 * clear that a second clear cannot turn into a fetch killer.
 */
class ServerCapHolderTest {

    private fun cap(remaining: Int) = ProxyCap(
        used = 5 - remaining,
        freeLimit = 5,
        rewardedGranted = 0,
        remaining = remaining,
        rewardedAvailable = true
    )

    @Test
    fun `update publishes the one snapshot and clear empties it`() {
        val holder = ServerCapHolder()
        assertNull(holder.cap.value)
        holder.update(cap(4))
        assertEquals(4, holder.cap.value?.remaining)
        holder.update(cap(2))
        assertEquals(2, holder.cap.value?.remaining)
        holder.clear()
        assertNull(holder.cap.value)
    }

    @Test
    fun `fetch applies only when nothing newer landed`() {
        val holder = ServerCapHolder()
        holder.update(cap(5))
        val fetchGeneration = holder.currentGeneration()
        // A turn on the other surface lands while the fetch runs.
        holder.update(cap(2))
        assertFalse(holder.updateIfCurrent(fetchGeneration, cap(5)))
        assertEquals(2, holder.cap.value?.remaining)
        // A fetch started after that applies normally.
        val freshGeneration = holder.currentGeneration()
        assertTrue(holder.updateIfCurrent(freshGeneration, cap(1)))
        assertEquals(1, holder.cap.value?.remaining)
    }

    @Test
    fun `stale turn snapshot cannot overwrite a fresher one`() {
        val holder = ServerCapHolder()
        holder.update(cap(3))
        // An earlier-committed turn publishing late (used lower)
        // is dropped; the fresher number stays.
        holder.update(cap(4))
        assertEquals(3, holder.cap.value?.remaining)
        // A rewarded claim (granted up, used unchanged) lands.
        holder.update(
            ProxyCap(
                used = 2, freeLimit = 5, rewardedGranted = 1,
                remaining = 4, rewardedAvailable = false
            )
        )
        assertEquals(4, holder.cap.value?.remaining)
        // A pre-claim snapshot (granted lower) is stale too.
        holder.update(cap(3))
        assertEquals(4, holder.cap.value?.remaining)
    }

    @Test
    fun `second clear is a no-op and keeps the new fetch valid`() {
        val holder = ServerCapHolder()
        holder.update(cap(3))
        // Both ViewModels clear on the same account flip; the
        // new account's fetch starts after the first clear.
        holder.clear()
        val fetchGeneration = holder.currentGeneration()
        holder.clear()
        assertTrue(holder.updateIfCurrent(fetchGeneration, cap(5)))
        assertEquals(5, holder.cap.value?.remaining)
    }
}
