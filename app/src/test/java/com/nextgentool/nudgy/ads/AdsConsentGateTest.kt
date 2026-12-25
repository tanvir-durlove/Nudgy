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
 * Decline needs the second signal: `canRequestAds()` is true
 * after reject-all too (a choice was gathered), so the gate also
 * reads the recorded TCF Purpose 1 choice. The combined-signal
 * tests below pin exactly that case.
 *
 * Pure-function test — [AdsConsentGate] touches no SDK, so no
 * Robolectric is needed. The wiring (NudgyAds calling these
 * decisions on every load/show/replay path) is proven by CI
 * compile + code trace; the live UMP form itself needs the
 * device test (EEA/UK consent form, decline, then no ad).
 */
class AdsConsentGateTest {

    // ---- Combined consent signal ----

    @Test
    fun `reject all blocks ads even though canRequestAds is true`() {
        // The CodeRabbit catch: UMP reports canRequestAds() == true
        // after reject-all (status OBTAINED — a choice was
        // gathered), and Google's flow would serve limited ads.
        // This app's rule is decline = no ad, so the recorded TCF
        // Purpose 1 '0' must close the gate on its own.
        val consentAllowsAds = AdsConsentGate.consentAllowsAds(
            canRequestAds = true,
            purposeConsents = "0000000000"
        )
        assertFalse(consentAllowsAds)
        assertEquals(
            AdsConsentGate.LoadDecision.DEFER_UNTIL_CONSENT,
            AdsConsentGate.loadDecision(consentAllowsAds)
        )
        assertEquals(
            AdsConsentGate.ShowDecision.BLOCK_NO_CONSENT,
            AdsConsentGate.showDecision(consentAllowsAds)
        )
    }

    @Test
    fun `consented purpose one allows ads once choice is gathered`() {
        assertTrue(
            AdsConsentGate.consentAllowsAds(
                canRequestAds = true,
                purposeConsents = "1111111111"
            )
        )
        // Partial choice with Purpose 1 consented: ads may run,
        // the SDK serves per the recorded TC string.
        assertTrue(
            AdsConsentGate.consentAllowsAds(
                canRequestAds = true,
                purposeConsents = "1000000000"
            )
        )
    }

    @Test
    fun `no recorded TCF choice leaves decision to canRequestAds`() {
        // Consent not required for this user (e.g. outside EEA/UK,
        // the debug device included): no TCF string is recorded,
        // so canRequestAds alone decides — test ads stay intact.
        assertTrue(AdsConsentGate.consentAllowsAds(true, null))
        assertTrue(AdsConsentGate.consentAllowsAds(true, ""))
        // Flow still running: no ads yet, TCF string or not.
        assertFalse(AdsConsentGate.consentAllowsAds(false, null))
        assertFalse(AdsConsentGate.consentAllowsAds(false, "1111111111"))
    }

    @Test
    fun `unparseable recorded choice fails closed`() {
        assertFalse(AdsConsentGate.purposeOneAllowsAds("x111111111"))
        assertFalse(AdsConsentGate.consentAllowsAds(true, "x111111111"))
    }

    // ---- Load gate ----

    @Test
    fun `load defers while consent does not allow ad requests`() {
        // Covers both blocked states: the consent flow is still
        // running (the first MainActivity feed lands here) and
        // the user declined (combined signal false, above).
        assertEquals(
            AdsConsentGate.LoadDecision.DEFER_UNTIL_CONSENT,
            AdsConsentGate.loadDecision(consentAllowsAds = false)
        )
    }

    @Test
    fun `load proceeds once consent allows ad requests`() {
        assertEquals(
            AdsConsentGate.LoadDecision.LOAD_NOW,
            AdsConsentGate.loadDecision(consentAllowsAds = true)
        )
    }

    // ---- Show gate ----

    @Test
    fun `show is blocked while consent does not allow ad requests`() {
        // An ad preloaded under an earlier consent must not show
        // after a decline; NudgyAds drops it on this decision.
        assertEquals(
            AdsConsentGate.ShowDecision.BLOCK_NO_CONSENT,
            AdsConsentGate.showDecision(consentAllowsAds = false)
        )
    }

    @Test
    fun `show proceeds once consent allows ad requests`() {
        assertEquals(
            AdsConsentGate.ShowDecision.SHOW,
            AdsConsentGate.showDecision(consentAllowsAds = true)
        )
    }

    // ---- Consent-arrival replay: deferred load runs then ----

    @Test
    fun `stored interstitial id replays when consent arrives`() {
        assertTrue(
            AdsConsentGate.shouldReplayInterstitial(
                consentAllowsAds = true,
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
                consentAllowsAds = true,
                storedUnitId = NudgyAds.TEST_INTERSTITIAL_UNIT_ID
            )
        )
    }

    @Test
    fun `interstitial does not replay without consent or without a fed id`() {
        // Declined: the stored id must never load.
        assertFalse(
            AdsConsentGate.shouldReplayInterstitial(
                consentAllowsAds = false,
                storedUnitId = "ca-app-pub-7794111343358988/4162114935"
            )
        )
        // Nothing fed yet: the RC defaults are the test ids and
        // must never load unfed in production.
        assertFalse(
            AdsConsentGate.shouldReplayInterstitial(
                consentAllowsAds = true,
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
                consentAllowsAds = true,
                rewardedIdFed = true
            )
        )
    }

    @Test
    fun `rewarded does not replay without consent or when never fed`() {
        // Declined: no rewarded ad, even with a fed id.
        assertFalse(
            AdsConsentGate.shouldReplayRewarded(
                consentAllowsAds = false,
                rewardedIdFed = true
            )
        )
        // Never fed: the stored id is still the test-id default
        // and must never load in production.
        assertFalse(
            AdsConsentGate.shouldReplayRewarded(
                consentAllowsAds = true,
                rewardedIdFed = false
            )
        )
    }

    @Test
    fun `ads disabled clears replay even when consent later arrives`() {
        // onAdsDisabled clears the stored interstitial id and the
        // rewarded fed flag; the consent-arrival replay then has
        // nothing to load, so OFF can never be followed by a
        // deferred first request.
        assertFalse(
            AdsConsentGate.shouldReplayInterstitial(
                consentAllowsAds = true,
                storedUnitId = null
            )
        )
        assertFalse(
            AdsConsentGate.shouldReplayRewarded(
                consentAllowsAds = true,
                rewardedIdFed = false
            )
        )
    }

    // ---- Decline: every path closed at once ----

    @Test
    fun `decline closes load show and replay together`() {
        val consentAllowsAds = false
        assertEquals(
            AdsConsentGate.LoadDecision.DEFER_UNTIL_CONSENT,
            AdsConsentGate.loadDecision(consentAllowsAds)
        )
        assertEquals(
            AdsConsentGate.ShowDecision.BLOCK_NO_CONSENT,
            AdsConsentGate.showDecision(consentAllowsAds)
        )
        assertFalse(
            AdsConsentGate.shouldReplayInterstitial(
                consentAllowsAds,
                NudgyAds.TEST_INTERSTITIAL_UNIT_ID
            )
        )
        assertFalse(
            AdsConsentGate.shouldReplayRewarded(
                consentAllowsAds,
                rewardedIdFed = true
            )
        )
    }
}
