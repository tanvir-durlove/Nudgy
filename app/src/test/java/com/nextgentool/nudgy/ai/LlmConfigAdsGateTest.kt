package com.nextgentool.nudgy.ai

import com.nextgentool.nudgy.ads.NudgyAds
import com.nextgentool.nudgy.analytics.RemoteConfigValues
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rewarded-offer gate ([LlmConfig.adsEnabled] via [llmConfigFrom]):
 * the offer exists only while ads_enabled is on AND an accepted
 * rewarded unit id is present. A launch flip whose Remote Config
 * values still hold Google's test id (or a blank/malformed id) must
 * HIDE the offer in a release build — no zero-revenue test ad, no
 * dead "Loading ad…" button. A debug build forces ads on with the
 * test id for device verification, so the offer shows there.
 *
 * Pure-function test: [llmConfigFrom] touches only the debug
 * override copy and the unit-id guard, no Android/SDK calls.
 */
class LlmConfigAdsGateTest {

    private val realRewardedId = "ca-app-pub-7794111343358988/2849033263"

    @Test
    fun `release - ads on with test id hides the rewarded offer`() {
        val config = llmConfigFrom(
            RemoteConfigValues(
                adsEnabled = true,
                adRewardedUnitId = NudgyAds.TEST_REWARDED_UNIT_ID
            ),
            debug = false
        )
        assertFalse(config.adsEnabled)
    }

    @Test
    fun `release - ads on with blank or malformed id hides the offer`() {
        assertFalse(
            llmConfigFrom(
                RemoteConfigValues(adsEnabled = true, adRewardedUnitId = ""),
                debug = false
            ).adsEnabled
        )
        assertFalse(
            llmConfigFrom(
                RemoteConfigValues(
                    adsEnabled = true,
                    adRewardedUnitId = "not-an-ad-unit-id"
                ),
                debug = false
            ).adsEnabled
        )
    }

    @Test
    fun `release - ads on with a real id shows the offer`() {
        val config = llmConfigFrom(
            RemoteConfigValues(
                adsEnabled = true,
                adRewardedUnitId = realRewardedId
            ),
            debug = false
        )
        assertTrue(config.adsEnabled)
    }

    @Test
    fun `release - ads off hides the offer even with a real id`() {
        val config = llmConfigFrom(
            RemoteConfigValues(
                adsEnabled = false,
                adRewardedUnitId = realRewardedId
            ),
            debug = false
        )
        assertFalse(config.adsEnabled)
    }

    @Test
    fun `release - defaults hide the offer`() {
        // No fetch yet: ads off, unit ids empty.
        assertFalse(llmConfigFrom(RemoteConfigValues(), debug = false).adsEnabled)
    }

    @Test
    fun `debug - offer shows with the forced test id`() {
        // AdsDebugOverride forces ads on + test ids in debug, even
        // when Remote Config says off/blank.
        assertTrue(llmConfigFrom(RemoteConfigValues(), debug = true).adsEnabled)
    }
}
