package com.nextgentool.nudgy.ads

import android.app.Activity
import com.nextgentool.nudgy.analytics.RemoteConfigValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito

/**
 * Ads placement — the interstitial trigger decision logic, pure JVM
 * (fake prefs/gateway/clock; no Robolectric, no sleeps). Rules under
 * test: every-5 counting (personal AND group tasks), persistent
 * counter reset only on an actual show, session cap, 4-minute gap,
 * first-session and ads-off no-count guards, detail-sheet defer,
 * not-ready/stale skip keeping the counter, debug override.
 */
class InterstitialTriggerTest {

    private class FakePrefs : AdsPrefs {
        val ints = mutableMapOf<String, Int>()
        val longs = mutableMapOf<String, Long>()
        val booleans = mutableMapOf<String, Boolean>()
        override fun getInt(key: String, default: Int) = ints[key] ?: default
        override fun getLong(key: String, default: Long) = longs[key] ?: default
        override fun getBoolean(key: String, default: Boolean) = booleans[key] ?: default
        override fun putInt(key: String, value: Int) { ints[key] = value }
        override fun putLong(key: String, value: Long) { longs[key] = value }
        override fun putBoolean(key: String, value: Boolean) { booleans[key] = value }
    }

    private class FakeGateway : InterstitialGateway {
        val ready = MutableStateFlow(true)
        override val isReady: StateFlow<Boolean> = ready
        var loadedAt: Long? = 0L
        var showResult = true
        var showCalls = 0
        var reloadCalls = 0
        override fun loadedAtMillis(): Long? = loadedAt
        override fun show(activity: Activity): Boolean {
            showCalls++
            return showResult
        }
        override fun reload() { reloadCalls++ }
    }

    private var now = 1_000_000_000L
    private val prefs = FakePrefs()
    private val gateway = FakeGateway()
    private var config = AdsTriggerConfig(adsEnabled = true, frequency = 5)

    private fun trigger(
        prefs: AdsPrefs = this.prefs,
        gateway: InterstitialGateway = this.gateway
    ): InterstitialTrigger {
        // Not the first-ever session unless a test says so.
        (prefs as? FakePrefs)?.booleans?.put("ads_first_session_done", true)
        (gateway as? FakeGateway)?.loadedAt = now
        return InterstitialTrigger(prefs, gateway, { config }) { now }.also {
            it.onForeground()
        }
    }

    private fun complete(
        trigger: InterstitialTrigger,
        source: CompletionSource = CompletionSource.UI_LIST,
        groupId: String? = null,
        parentTaskId: String? = null
    ): InterstitialDecision =
        trigger.handle(CompletionEvent(source, groupId, parentTaskId))

    private fun completeTimes(trigger: InterstitialTrigger, times: Int): InterstitialDecision {
        var last = InterstitialDecision.COUNTED
        repeat(times) { last = complete(trigger) }
        return last
    }

    @Test
    fun `counts one to four and shows on the fifth`() {
        val trigger = trigger()
        repeat(4) {
            assertEquals(InterstitialDecision.COUNTED, complete(trigger))
        }
        assertEquals(InterstitialDecision.SHOW, complete(trigger))
    }

    @Test
    fun `group task completions count like personal ones`() {
        val trigger = trigger()
        repeat(4) {
            assertEquals(
                InterstitialDecision.COUNTED,
                complete(trigger, groupId = "group-1")
            )
        }
        assertEquals(
            InterstitialDecision.SHOW,
            complete(trigger, groupId = "group-1")
        )
    }

    @Test
    fun `subtask chat and background completions never count`() {
        val trigger = trigger()
        assertEquals(
            InterstitialDecision.SKIP_SUBTASK,
            complete(trigger, parentTaskId = "parent-1")
        )
        assertEquals(
            InterstitialDecision.SKIP_SOURCE,
            complete(trigger, source = CompletionSource.CHAT)
        )
        assertEquals(
            InterstitialDecision.SKIP_SOURCE,
            complete(trigger, source = CompletionSource.BACKGROUND)
        )
        // None of the three moved the counter: still 5 to go.
        assertEquals(InterstitialDecision.COUNTED, completeTimes(trigger, 4))
        assertEquals(InterstitialDecision.SHOW, complete(trigger))
    }

    @Test
    fun `ads off neither counts nor shows`() {
        config = AdsTriggerConfig(adsEnabled = false, frequency = 5)
        val trigger = trigger()
        repeat(6) {
            assertEquals(InterstitialDecision.SKIP_ADS_OFF, complete(trigger))
        }
        // Flipping ON starts from zero — no loaded counter.
        config = AdsTriggerConfig(adsEnabled = true, frequency = 5)
        assertEquals(InterstitialDecision.COUNTED, completeTimes(trigger, 4))
        assertEquals(InterstitialDecision.SHOW, complete(trigger))
    }

    @Test
    fun `first session neither counts nor shows`() {
        val firstPrefs = FakePrefs() // ads_first_session_done unset
        val first = InterstitialTrigger(firstPrefs, gateway, { config }) { now }
        first.onForeground()
        repeat(6) {
            assertEquals(InterstitialDecision.SKIP_FIRST_SESSION, complete(first))
        }
        // Session ends; the next process counts from zero.
        first.onBackground()
        now += InterstitialTrigger.SESSION_GAP_MILLIS + 1
        val second = trigger(prefs = firstPrefs)
        assertEquals(InterstitialDecision.COUNTED, completeTimes(second, 4))
        assertEquals(InterstitialDecision.SHOW, complete(second))
    }

    @Test
    fun `counter resets only on an actual show`() {
        val trigger = trigger()
        assertEquals(InterstitialDecision.SHOW, completeTimes(trigger, 5))
        val activity = Mockito.mock(Activity::class.java)
        assertTrue(trigger.attemptShow(activity))
        assertEquals(1, gateway.showCalls)
        // Back to zero: four more counted, fifth due — but the
        // session cap blocks the second show this session.
        assertEquals(InterstitialDecision.COUNTED, completeTimes(trigger, 4))
        assertEquals(InterstitialDecision.SKIP_SESSION_CAP, complete(trigger))
    }

    @Test
    fun `failed show keeps the counter at the threshold`() {
        val trigger = trigger()
        assertEquals(InterstitialDecision.SHOW, completeTimes(trigger, 5))
        gateway.showResult = false
        assertFalse(trigger.attemptShow(Mockito.mock(Activity::class.java)))
        // Next completion retries the show immediately.
        gateway.showResult = true
        assertEquals(InterstitialDecision.SHOW, complete(trigger))
    }

    @Test
    fun `dropped show keeps the counter and clears in-flight`() {
        val trigger = trigger()
        assertEquals(InterstitialDecision.SHOW, completeTimes(trigger, 5))
        // A second completion while the show is in flight cannot
        // double-emit.
        assertEquals(InterstitialDecision.SKIP_SHOW_IN_FLIGHT, complete(trigger))
        trigger.onShowDropped()
        assertEquals(InterstitialDecision.SHOW, complete(trigger))
    }

    @Test
    fun `new session after thirty minute background gap allows again`() {
        val trigger = trigger()
        assertEquals(InterstitialDecision.SHOW, completeTimes(trigger, 5))
        assertTrue(trigger.attemptShow(Mockito.mock(Activity::class.java)))
        assertEquals(InterstitialDecision.COUNTED, completeTimes(trigger, 4))
        assertEquals(InterstitialDecision.SKIP_SESSION_CAP, complete(trigger))
        // Background 31 minutes: new session, cap clears; the
        // 4-minute gap has also long passed.
        trigger.onBackground()
        now += InterstitialTrigger.SESSION_GAP_MILLIS + 60_000L
        trigger.onForeground()
        assertEquals(InterstitialDecision.SHOW, complete(trigger))
    }

    @Test
    fun `four minute gap blocks across sessions`() {
        val trigger = trigger()
        assertEquals(InterstitialDecision.SHOW, completeTimes(trigger, 5))
        assertTrue(trigger.attemptShow(Mockito.mock(Activity::class.java)))
        // New session quickly (process death + relaunch past the
        // session gap is simulated by the prefs state directly):
        // clear the session cap the way a new session would, but
        // stay inside the 4-minute gap.
        prefs.booleans["ads_session_shown"] = false
        now += 60_000L
        gateway.loadedAt = now
        assertEquals(InterstitialDecision.COUNTED, completeTimes(trigger, 4))
        assertEquals(InterstitialDecision.SKIP_GAP, complete(trigger))
        // After the gap the next completion shows (counter kept).
        now += InterstitialTrigger.GAP_MILLIS
        gateway.loadedAt = now
        assertEquals(InterstitialDecision.SHOW, complete(trigger))
    }

    @Test
    fun `detail sheet completion defers to next non-detail completion`() {
        val trigger = trigger()
        assertEquals(InterstitialDecision.COUNTED, completeTimes(trigger, 4))
        assertEquals(
            InterstitialDecision.DEFERRED_DETAIL,
            complete(trigger, source = CompletionSource.UI_DETAIL)
        )
        assertEquals(InterstitialDecision.SHOW, complete(trigger))
    }

    @Test
    fun `not ready skip keeps counter and reloads`() {
        gateway.ready.value = false
        val trigger = trigger()
        assertEquals(InterstitialDecision.COUNTED, completeTimes(trigger, 4))
        assertEquals(InterstitialDecision.SKIP_NOT_READY, complete(trigger))
        assertTrue(gateway.reloadCalls > 0)
        gateway.ready.value = true
        gateway.loadedAt = now
        assertEquals(InterstitialDecision.SHOW, complete(trigger))
    }

    @Test
    fun `stale preload skip keeps counter and reloads`() {
        val trigger = trigger()
        gateway.loadedAt = now - InterstitialTrigger.MAX_AD_AGE_MILLIS - 1
        assertEquals(InterstitialDecision.COUNTED, completeTimes(trigger, 4))
        assertEquals(InterstitialDecision.SKIP_NOT_READY, complete(trigger))
        assertTrue(gateway.reloadCalls > 0)
        gateway.loadedAt = now
        assertEquals(InterstitialDecision.SHOW, complete(trigger))
    }

    @Test
    fun `persistent counter survives process death for a light user`() {
        // 2 completions/day: day 1 and 2 count, day 3 reaches 5.
        val day1 = trigger()
        assertEquals(InterstitialDecision.COUNTED, completeTimes(day1, 2))
        day1.onBackground()
        now += 24 * 60 * 60_000L
        val day2 = trigger()
        assertEquals(InterstitialDecision.COUNTED, completeTimes(day2, 2))
        day2.onBackground()
        now += 24 * 60 * 60_000L
        val day3 = trigger()
        assertEquals(InterstitialDecision.SHOW, complete(day3))
    }

    @Test
    fun `debug override forces test ids and frequency only in debug`() {
        val values = RemoteConfigValues()
        val release = AdsDebugOverride.apply(values, debug = false)
        assertEquals(values, release)
        val debug = AdsDebugOverride.apply(values, debug = true)
        assertTrue(debug.adsEnabled)
        assertEquals(2L, debug.adFrequencyTasks)
        assertEquals(NudgyAds.TEST_INTERSTITIAL_UNIT_ID, debug.adInterstitialUnitId)
        assertEquals(NudgyAds.TEST_REWARDED_UNIT_ID, debug.adRewardedUnitId)
    }

    // --- First-chat placement (2026-12-21 ads decision) ---

    @Test
    fun `first chat of the day shows, later turns never do`() {
        val trigger = trigger()
        assertEquals(
            InterstitialDecision.SHOW,
            trigger.onChatTurnCompleted(firstToday = true)
        )
        assertTrue(trigger.attemptShow(Mockito.mock(Activity::class.java)))
        assertEquals(
            InterstitialDecision.SKIP_NOT_FIRST_CHAT,
            trigger.onChatTurnCompleted(firstToday = false)
        )
    }

    @Test
    fun `first chat respects ads off and first session`() {
        config = AdsTriggerConfig(adsEnabled = false, frequency = 5)
        assertEquals(
            InterstitialDecision.SKIP_ADS_OFF,
            trigger().onChatTurnCompleted(firstToday = true)
        )
        config = AdsTriggerConfig(adsEnabled = true, frequency = 5)
        val firstPrefs = FakePrefs() // ads_first_session_done unset
        val first = InterstitialTrigger(firstPrefs, gateway, { config }) { now }
        first.onForeground()
        assertEquals(
            InterstitialDecision.SKIP_FIRST_SESSION,
            first.onChatTurnCompleted(firstToday = true)
        )
    }

    @Test
    fun `first chat respects session cap and gap`() {
        val trigger = trigger()
        // Completion ad shown this session first.
        assertEquals(InterstitialDecision.SHOW, completeTimes(trigger, 5))
        assertTrue(trigger.attemptShow(Mockito.mock(Activity::class.java)))
        assertEquals(
            InterstitialDecision.SKIP_SESSION_CAP,
            trigger.onChatTurnCompleted(firstToday = true)
        )
        // New session inside the 4-minute gap: still blocked.
        prefs.booleans["ads_session_shown"] = false
        now += 60_000L
        gateway.loadedAt = now
        assertEquals(
            InterstitialDecision.SKIP_GAP,
            trigger.onChatTurnCompleted(firstToday = true)
        )
    }

    @Test
    fun `first chat not ready skips and reloads without retry`() {
        gateway.ready.value = false
        val trigger = trigger()
        assertEquals(
            InterstitialDecision.SKIP_NOT_READY,
            trigger.onChatTurnCompleted(firstToday = true)
        )
        assertTrue(gateway.reloadCalls > 0)
        // Later turns are not the first — no retry from chat.
        gateway.ready.value = true
        gateway.loadedAt = now
        assertEquals(
            InterstitialDecision.SKIP_NOT_FIRST_CHAT,
            trigger.onChatTurnCompleted(firstToday = false)
        )
    }

    @Test
    fun `shown first chat ad resets the completion counter`() {
        val trigger = trigger()
        assertEquals(InterstitialDecision.COUNTED, completeTimes(trigger, 4))
        assertEquals(
            InterstitialDecision.SHOW,
            trigger.onChatTurnCompleted(firstToday = true)
        )
        assertTrue(trigger.attemptShow(Mockito.mock(Activity::class.java)))
        // Counter back to zero (session cap aside): four counted.
        assertEquals(InterstitialDecision.COUNTED, completeTimes(trigger, 4))
    }

    @Test
    fun `interstitial test id is never a real id`() {
        assertFalse(NudgyAds.isRealInterstitialUnitId(NudgyAds.TEST_INTERSTITIAL_UNIT_ID))
        assertFalse(NudgyAds.isRealInterstitialUnitId(""))
        assertFalse(NudgyAds.isRealInterstitialUnitId("not-an-ad-unit-id"))
        assertTrue(
            NudgyAds.isRealInterstitialUnitId("ca-app-pub-7794111343358988/4162114935")
        )
    }
}
