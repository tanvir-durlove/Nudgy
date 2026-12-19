package com.nextgentool.nudgy

import android.os.Looper
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import java.time.Duration
import org.junit.Assert.assertTrue
import org.robolectric.Shadows

/**
 * Drive the paused Main looper until [condition] holds or the timeout
 * hits — the single shared copy of what used to be four identical
 * private pumps (TemplatesScreenTest, PlanScreenTest, S14SmokeTest,
 * SampleTaskDeleteTest).
 *
 * Why not idle(): ShadowLooper.idle() only runs tasks scheduled
 * before or at the current virtual time, and in Robolectric's PAUSED
 * looper mode the virtual clock is frozen — real Thread.sleep does
 * not advance it. A message scheduled in the virtual future (a
 * recomposition frame callback, a postDelayed) therefore never
 * becomes due, no matter how long the loop sleeps: the condition
 * stays false for the whole timeout even though the data already
 * arrived. That stuck state is the TemplatesScreenTest flake
 * (failing test 10.88s vs a normal 0.85s — nothing arrived late,
 * one step simply never happened).
 *
 * idleFor(50ms) advances the virtual clock by the same 50ms the
 * loop really sleeps, so delayed messages become due at realtime
 * parity, and advanceTimeByFrame() ticks the Compose frame clock
 * so a pending recomposition actually applies to the semantics
 * tree. Callers without a Compose rule (SampleTaskDeleteTest) pass
 * none and get the looper half only.
 *
 * Do NOT add waitForIdle here — run 1191 proved each call blocks
 * long enough to starve the loop of looper idles and made the
 * failures worse (6 -> 9).
 *
 * On timeout the failure message carries [diagnostic] (caller
 * state, e.g. whether the ViewModel state ever arrived) plus the
 * looper's pending-task state, so the next failure names its own
 * stage instead of just timing out.
 */
fun pumpMainLooperUntil(
    timeoutMillis: Long = 10_000,
    composeRule: ComposeContentTestRule? = null,
    diagnostic: () -> String = { "" },
    condition: () -> Boolean
) {
    val shadowLooper = Shadows.shadowOf(Looper.getMainLooper())
    fun pumpOnce() {
        shadowLooper.idleFor(Duration.ofMillis(50))
        composeRule?.mainClock?.advanceTimeByFrame()
    }
    val deadline = System.currentTimeMillis() + timeoutMillis
    while (System.currentTimeMillis() < deadline) {
        pumpOnce()
        if (condition()) return
        Thread.sleep(50)
    }
    pumpOnce()
    if (!condition()) {
        val callerDiagnostic = diagnostic()
        assertTrue(
            "pumpMainLooperUntil timed out after ${timeoutMillis}ms" +
                (if (callerDiagnostic.isEmpty()) "" else "; $callerDiagnostic") +
                "; mainLooper.isIdle=${shadowLooper.isIdle}" +
                "; nextScheduledTaskTime=${shadowLooper.nextScheduledTaskTime}",
            false
        )
    }
}
