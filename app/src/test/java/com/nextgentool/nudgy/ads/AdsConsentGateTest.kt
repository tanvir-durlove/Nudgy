package com.nextgentool.nudgy.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ads consent gate — no ad load or show while UMP consent does
 * not allow ad requests.
 *
 * The audit finding: `canRequestAds()` was only consulted for SDK
 * start, so MainActivity's immediate unit-id feeds started loads
 * before the consent flow finished, and a preloaded ad could show
 * after a decline. The fix gates the single load/show choke point
 * ([NudgyAds]) on the pure decisions pinned here: load defers
 * (stored id replays when consent arrives), show blocks and drops
 * (never queued), decline means no ad at all.
 *
 * Pure-function test — [AdsConsentGate] touches no SDK, so no
 * Robolectric is needed. The wiring (NudgyAds calling these
 * decisions on every load/show/replay path) is proven by CI
 * compile + code trace; the live UMP form itself needs the
 * device test (EEA/UK consent form, decline, then no ad).
 */
class AdsConsentGateTest {

    // ---- Load gate ----

    @Test
    fun `load defers while consent does not allow ad requests`() {
        // Covers both UMP states that report canRequestAds() ==
        // false: the consent flow is still running (the first
        // MainActivity feed lands here) and the user declined.
        assertEquals(
            AdsConsentGate.LoadDecision.DEFER_UNTIL_CONSENT,
            AdsConsentGate.loadDecision(canRequestAds = false)
        )
    }

    @Test
    fun `load proceeds once consent allows ad requests`() {
        assertEquals(
            AdsConsentGate.LoadDecision.LOAD_NOW,
            AdsConsentGate.loadDecision(canRequestAds = true)
        )
    }

    // ---- Show gate ----

    @Test
    fun `show is blocked while consent does not allow ad requests`() {
        // An ad preloaded under an earlier consent must not show
        // after a decline; NudgyAds drops it on this decision.
        assertEquals(
            AdsConsentGate.ShowDecision.BLOCK_NO_CONSENT,
            AdsConsentGate.showDecision(canRequestAds = false)
        )
    }

    @Test
    fun `show proceeds once consent allows ad requests`() {
        assertEquals(
            AdsConsentGate.ShowDecision.SHOW,
            AdsConsentGate.showDecision(canRequestAds = true)
        )
    }

    // ---- Consent-arrival replay: deferred load runs then ----

    @Test
    fun `stored interstitial id replays when consent arrives`() {
        assertTrue(
            AdsConsentGate.shouldReplayInterstitial(
                canRequestAds = true,
                storedUnitId = "ca-app-pub-7794111343358988/4162114935"
            )
        )
    }

    @Test
    fun `debug test interstitial id replays when consent arrives`() {
        // The debug test-ad path stays intact: the test id fed
        // with allowTestId before consent completes is stored and
        // loads as soon as UMP allows requests — no bypass, no
        // lost load.
        assertTrue(
            AdsConsentGate.shouldReplayInterstitial(
                canRequestAds = true,
                storedUnitId = NudgyAds.TEST_INTERSTITIAL_UNIT_ID
            )
        )
    }

    @Test
    fun `interstitial does not replay without consent or without a fed id`() {
        // Declined: the stored id must never load.
        assertFalse(
            AdsConsentGate.shouldReplayInterstitial(
                canRequestAds = false,
                storedUnitId = "ca-app-pub-7794111343358988/4162114935"
            )
        )
        // Nothing fed yet: the RC defaults are the test ids and
        // must never load unfed in production.
        assertFalse(
            AdsConsentGate.shouldReplayInterstitial(
                canRequestAds = true,
                storedUnitId = null
            )
        )
    }

    @Test
    fun `fed rewarded id replays when consent arrives`() {
        // Fed = a real id in production, or the test id fed with
        // allowTestId in a debug build; both replay identically.
        assertTrue(
            AdsConsentGate.shouldReplayRewarded(
                canRequestAds = true,
                rewardedIdFed = true
            )
        )
    }

    @Test
    fun `rewarded does not replay without consent or when never fed`() {
        // Declined: no rewarded ad, even with a fed id.
        assertFalse(
            AdsConsentGate.shouldReplayRewarded(
                canRequestAds = false,
                rewardedIdFed = true
            )
        )
        // Never fed: the stored id is still the test-id default
        // and must never load in production.
        assertFalse(
            AdsConsentGate.shouldReplayRewarded(
                canRequestAds = true,
                rewardedIdFed = false
            )
        )
    }

    // ---- Decline: every path closed at once ----

    @Test
    fun `decline closes load show and replay together`() {
        val canRequestAds = false
        assertEquals(
            AdsConsentGate.LoadDecision.DEFER_UNTIL_CONSENT,
            AdsConsentGate.loadDecision(canRequestAds)
        )
        assertEquals(
            AdsConsentGate.ShowDecision.BLOCK_NO_CONSENT,
            AdsConsentGate.showDecision(canRequestAds)
        )
        assertFalse(
            AdsConsentGate.shouldReplayInterstitial(
                canRequestAds,
                NudgyAds.TEST_INTERSTITIAL_UNIT_ID
            )
        )
        assertFalse(
            AdsConsentGate.shouldReplayRewarded(
                canRequestAds,
                rewardedIdFed = true
            )
        )
    }
}
