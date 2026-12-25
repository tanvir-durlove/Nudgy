package com.nextgentool.nudgy.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The unit-id guards: only a real (non-test) id may ever trigger an
 * ad load in a release build, and there is no test-id fallback at
 * any layer (feed, load, reload, show). A fetch that hasn't
 * completed, a blank/malformed console value, or a launch flip with
 * Google's test ids still in Remote Config must load NOTHING —
 * never a zero-revenue test ad. A debug build is the one exception:
 * the exact test id is accepted there for device verification.
 *
 * Pure-function test — the guards touch only a regex and string
 * constants, no SDK calls, so no Robolectric is needed. The wiring
 * itself (MainActivity's initialize call + RC feed collector)
 * cannot run in a unit test — MainActivity is @AndroidEntryPoint
 * and is never launched here (see MainActivitySplashTest) — so CI
 * compile + the device test prove that part: exhaust the 5 free
 * turns, the Watch-ad button enables, a real rewarded ad plays,
 * +1 turn is granted.
 */
class NudgyAdsTest {

    @Test
    fun `rewarded test id is never a real id`() {
        // Feeding this in a release build would load a test ad in
        // production.
        assertFalse(NudgyAds.isRealRewardedUnitId(NudgyAds.TEST_REWARDED_UNIT_ID))
    }

    @Test
    fun `blank and malformed ids are never real ids`() {
        assertFalse(NudgyAds.isRealRewardedUnitId(""))
        assertFalse(NudgyAds.isRealRewardedUnitId("not-an-ad-unit-id"))
        // Right shape family, wrong digit counts.
        assertFalse(NudgyAds.isRealRewardedUnitId("ca-app-pub-123/456"))
    }

    @Test
    fun `production Remote Config rewarded id is real`() {
        // Remote Config production v6: ad_rewarded_unit_id.
        assertTrue(NudgyAds.isRealRewardedUnitId("ca-app-pub-7794111343358988/2849033263"))
    }

    @Test
    fun `a test id of the wrong format is never a real id`() {
        // The interstitial TEST id pasted into the rewarded slot (or
        // vice versa) is still a Google test ad, not a real id.
        assertFalse(NudgyAds.isRealRewardedUnitId(NudgyAds.TEST_INTERSTITIAL_UNIT_ID))
        assertFalse(NudgyAds.isRealInterstitialUnitId(NudgyAds.TEST_REWARDED_UNIT_ID))
        // Any other Google public test unit (banner) likewise.
        assertFalse(NudgyAds.isRealRewardedUnitId("ca-app-pub-3940256099942544/6300978111"))
        assertFalse(NudgyAds.isRealInterstitialUnitId("ca-app-pub-3940256099942544/6300978111"))
    }

    @Test
    fun `release build accepts only a real rewarded id - no test fallback`() {
        // allowTestId = false is the release branch: every non-real
        // id is refused (null = load nothing), never swapped for the
        // test id.
        assertNull(NudgyAds.acceptedRewardedUnitId(NudgyAds.TEST_REWARDED_UNIT_ID, allowTestId = false))
        assertNull(NudgyAds.acceptedRewardedUnitId(NudgyAds.TEST_INTERSTITIAL_UNIT_ID, allowTestId = false))
        assertNull(NudgyAds.acceptedRewardedUnitId("", allowTestId = false))
        assertNull(NudgyAds.acceptedRewardedUnitId("not-an-ad-unit-id", allowTestId = false))
        assertEquals(
            "ca-app-pub-7794111343358988/2849033263",
            NudgyAds.acceptedRewardedUnitId(
                "ca-app-pub-7794111343358988/2849033263", allowTestId = false
            )
        )
    }

    @Test
    fun `debug build accepts the exact rewarded test id only`() {
        assertEquals(
            NudgyAds.TEST_REWARDED_UNIT_ID,
            NudgyAds.acceptedRewardedUnitId(NudgyAds.TEST_REWARDED_UNIT_ID, allowTestId = true)
        )
        // Even in debug, blank/malformed/wrong-format ids load nothing.
        assertNull(NudgyAds.acceptedRewardedUnitId("", allowTestId = true))
        assertNull(NudgyAds.acceptedRewardedUnitId("not-an-ad-unit-id", allowTestId = true))
        assertNull(NudgyAds.acceptedRewardedUnitId(NudgyAds.TEST_INTERSTITIAL_UNIT_ID, allowTestId = true))
        // A real id still loads as itself in debug.
        assertEquals(
            "ca-app-pub-7794111343358988/2849033263",
            NudgyAds.acceptedRewardedUnitId(
                "ca-app-pub-7794111343358988/2849033263", allowTestId = true
            )
        )
    }

    @Test
    fun `release build accepts only a real interstitial id - no test fallback`() {
        assertNull(NudgyAds.acceptedInterstitialUnitId(NudgyAds.TEST_INTERSTITIAL_UNIT_ID, allowTestId = false))
        assertNull(NudgyAds.acceptedInterstitialUnitId(NudgyAds.TEST_REWARDED_UNIT_ID, allowTestId = false))
        assertNull(NudgyAds.acceptedInterstitialUnitId("", allowTestId = false))
        assertNull(NudgyAds.acceptedInterstitialUnitId("not-an-ad-unit-id", allowTestId = false))
        assertEquals(
            "ca-app-pub-7794111343358988/4162114935",
            NudgyAds.acceptedInterstitialUnitId(
                "ca-app-pub-7794111343358988/4162114935", allowTestId = false
            )
        )
    }

    @Test
    fun `debug build accepts the exact interstitial test id only`() {
        assertEquals(
            NudgyAds.TEST_INTERSTITIAL_UNIT_ID,
            NudgyAds.acceptedInterstitialUnitId(NudgyAds.TEST_INTERSTITIAL_UNIT_ID, allowTestId = true)
        )
        assertNull(NudgyAds.acceptedInterstitialUnitId("", allowTestId = true))
        assertNull(NudgyAds.acceptedInterstitialUnitId("not-an-ad-unit-id", allowTestId = true))
        assertNull(NudgyAds.acceptedInterstitialUnitId(NudgyAds.TEST_REWARDED_UNIT_ID, allowTestId = true))
    }
}
