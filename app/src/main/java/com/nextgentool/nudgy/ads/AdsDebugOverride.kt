package com.nextgentool.nudgy.ads

import com.nextgentool.nudgy.BuildConfig
import com.nextgentool.nudgy.analytics.RemoteConfigValues

/**
 * Ads placement (D6) — device verification without flipping
 * production Remote Config.
 *
 * In a DEBUG build only, the effective ads config is forced ON with
 * Google's public TEST unit IDs and a frequency of 2, so the PO can
 * verify placement on a fresh install (debug signing) without every
 * closed tester seeing test ads and without a secret toggle in the
 * production binary. In release builds [apply] is the identity
 * function and the debug branch is compile-time dead (R8 strips it):
 * it cannot leak.
 */
object AdsDebugOverride {

    /** True only in debug builds: the max-1-per-session cap is relaxed. */
    val sessionCapRelaxed: Boolean get() = BuildConfig.DEBUG

    fun apply(values: RemoteConfigValues): RemoteConfigValues =
        apply(values, BuildConfig.DEBUG)

    /** Decision-level seam so tests can pin both branches. */
    internal fun apply(values: RemoteConfigValues, debug: Boolean): RemoteConfigValues =
        if (!debug) {
            values
        } else {
            values.copy(
                adsEnabled = true,
                adFrequencyTasks = 2L,
                adInterstitialUnitId = NudgyAds.TEST_INTERSTITIAL_UNIT_ID,
                adRewardedUnitId = NudgyAds.TEST_REWARDED_UNIT_ID
            )
        }
}
