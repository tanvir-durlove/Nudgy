package com.nextgentool.nudgy.ui.viewmodel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Device findings 2026-12-13 (item 1) — the delete guard: a
 * repository failure must surface through onError (toast), never
 * escape as an uncaught coroutine exception that crashes the app.
 * Pure JVM: the ViewModel's Main-launched delete hangs Robolectric
 * (SampleTaskDeleteTest KDoc), so the failure path is proven here
 * against the extracted helper every delete path shares.
 */
class DeleteSafelyTest {

    @Test
    fun `successful delete does not report an error`() = runBlocking {
        var errors = 0
        var ran = false
        runDeleteSafely(onError = { errors++ }) { ran = true }
        assertEquals(true, ran)
        assertEquals(0, errors)
    }

    @Test
    fun `failing delete reports the error instead of throwing`() = runBlocking {
        var errors = 0
        runDeleteSafely(onError = { errors++ }) {
            throw IllegalStateException("room exploded")
        }
        assertEquals(1, errors)
    }

    @Test
    fun `cancellation is never swallowed`() {
        assertThrows(CancellationException::class.java) {
            runBlocking {
                runDeleteSafely(onError = {}) { throw CancellationException() }
            }
        }
    }
}
