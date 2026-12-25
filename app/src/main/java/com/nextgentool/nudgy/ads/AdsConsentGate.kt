package com.nextgentool.nudgy.ads

/**
 * Ads consent gate — the pure decision layer between UMP consent
 * and every ad load/show in [NudgyAds].
 *
 * Audit finding this closes: `canRequestAds()` existed but was
 * only consulted for SDK start. MainActivity feeds both unit ids
 * immediately after `initialize()`, so the first load started
 * before the UMP consent flow finished, and a preloaded ad could
 * still be shown after the user declined — an EEA/UK policy risk.
 *
 * Rules, applied at the single load/show choke point ([NudgyAds]
 * is the only caller of `InterstitialAd.load` / `RewardedAd.load`
 * / `ad.show`):
 * - Load: while consent does not allow ad requests — the flow is
 *   still running OR the user declined; UMP reports both as
 *   `canRequestAds() == false` — no load starts. The request is
 *   not lost: [NudgyAds] keeps the fed unit id stored and replays
 *   the load when consent arrives (see the replay rules below).
 * - Show: while consent does not allow ad requests, nothing is
 *   shown and the preloaded ad is dropped. A blocked show is
 *   never queued — an ad must not pop up later, unprompted, if
 *   consent state changes.
 * - Replay (consent just arrived): a stored interstitial id loads
 *   then; a rewarded load replays only when an id was actually
 *   fed through the real-ID-only feed (or the test id in a debug
 *   build). The unfed rewarded default IS Google's test id, so
 *   replaying unfed would load a test ad in production.
 *
 * Debug test ads go through the same gate, unchanged: the debug
 * override still feeds the test ids with `allowTestId`, the load
 * is deferred until UMP reports `canRequestAds()` (immediately
 * after the consent update where no form is required, or after
 * the user consents), and then loads/shows exactly as before.
 * There is deliberately no debug bypass — a decline means no ad,
 * test or real.
 *
 * Pure functions, unit tested (AdsConsentGateTest) — the UMP SDK
 * call itself stays in [NudgyAds.canRequestAds], fail-closed.
 */
object AdsConsentGate {

    /** What a load request may do right now. */
    enum class LoadDecision {
        /** Consent allows ad requests: load immediately. */
        LOAD_NOW,

        /**
         * Consent pending or declined: do not load. The fed unit
         * id stays stored in [NudgyAds] and the load replays if
         * and when consent arrives.
         */
        DEFER_UNTIL_CONSENT
    }

    /** What a show request may do right now. */
    enum class ShowDecision {
        /** Consent allows ad requests: show the preloaded ad. */
        SHOW,

        /**
         * Consent pending or declined: show nothing, drop any
         * preloaded ad, and never queue the show for later.
         */
        BLOCK_NO_CONSENT
    }

    fun loadDecision(canRequestAds: Boolean): LoadDecision =
        if (canRequestAds) {
            LoadDecision.LOAD_NOW
        } else {
            LoadDecision.DEFER_UNTIL_CONSENT
        }

    fun showDecision(canRequestAds: Boolean): ShowDecision =
        if (canRequestAds) {
            ShowDecision.SHOW
        } else {
            ShowDecision.BLOCK_NO_CONSENT
        }

    /**
     * Consent-arrival replay for the interstitial: load only when
     * consent allows it AND a unit id was fed and stored. With
     * nothing fed there is nothing to replay (the Remote Config
     * defaults are the test ids and must never load unfed).
     */
    fun shouldReplayInterstitial(
        canRequestAds: Boolean,
        storedUnitId: String?
    ): Boolean = canRequestAds && storedUnitId != null

    /**
     * Consent-arrival replay for the rewarded ad: load only when
     * consent allows it AND an id was fed through
     * [NudgyAds.feedRewardedUnitId] (a real id, or the test id in
     * a debug build). Unfed, the stored id is still the test-id
     * default and must never load in production.
     */
    fun shouldReplayRewarded(
        canRequestAds: Boolean,
        rewardedIdFed: Boolean
    ): Boolean = canRequestAds && rewardedIdFed
}
