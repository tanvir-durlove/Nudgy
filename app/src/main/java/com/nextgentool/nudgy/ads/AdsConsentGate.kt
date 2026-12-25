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
 * Two signals decide whether ads may run at all
 * ([consentAllowsAds]):
 * 1. UMP `canRequestAds()` — true once a consent choice has been
 *    gathered (`OBTAINED`) or none is required (`NOT_REQUIRED`).
 *    It does NOT mean the user accepted: after "reject all" it is
 *    true as well, and Google's flow would then serve limited /
 *    non-personalised ads. This app's rule is stricter — decline
 *    means no ad — so this signal alone is not enough.
 * 2. The IAB TCF choice itself, read from local storage
 *    (`IABTCF_PurposeConsents`, per Google's "read consent
 *    choices" guidance): Purpose 1 (store and/or access
 *    information on a device) must be consented. A reject-all
 *    records '0' there and blocks every load/show even though
 *    `canRequestAds()` is true. No recorded TCF choice (consent
 *    not required for this user, e.g. outside EEA/UK) leaves the
 *    decision to signal 1 alone.
 *
 * Rules, applied at the single load/show choke point ([NudgyAds]
 * is the only caller of `InterstitialAd.load` / `RewardedAd.load`
 * / `ad.show`):
 * - Load: while consent does not allow ads — the flow is still
 *   running, or the user declined — no load starts. The request
 *   is not lost: [NudgyAds] keeps the fed unit id stored and
 *   replays the load when consent arrives (see the replay rules
 *   below). Turning ads_enabled OFF clears the stored ids, so a
 *   deferred load can never fire after OFF.
 * - Show: while consent does not allow ads, nothing is shown and
 *   the preloaded ad is dropped. A blocked show is never queued —
 *   an ad must not pop up later, unprompted, if consent state
 *   changes.
 * - Replay (consent just arrived): a stored interstitial id loads
 *   then; a rewarded load replays only when an id was actually
 *   fed through the real-ID-only feed (or the test id in a debug
 *   build). The unfed rewarded default IS Google's test id, so
 *   replaying unfed would load a test ad in production.
 *
 * Debug test ads go through the same gate, unchanged: the debug
 * override still feeds the test ids with `allowTestId`, the load
 * is deferred until consent allows ads (immediately after the
 * consent update where no form is required, or after the user
 * consents), and then loads/shows exactly as before. There is
 * deliberately no debug bypass — a decline means no ad, test or
 * real.
 *
 * Pure functions, unit tested (AdsConsentGateTest) — the UMP SDK
 * call and the TCF storage read stay in [NudgyAds], fail-closed.
 */
object AdsConsentGate {

    /**
     * The combined consent signal every decision below takes:
     * UMP has gathered a choice (or none is required) AND that
     * choice was not a decline of TCF Purpose 1. [purposeConsents]
     * is the raw `IABTCF_PurposeConsents` value, or null/empty
     * when no TCF choice is recorded for this user.
     */
    fun consentAllowsAds(
        canRequestAds: Boolean,
        purposeConsents: String?
    ): Boolean = canRequestAds && purposeOneAllowsAds(purposeConsents)

    /**
     * TCF Purpose 1 (store and/or access information on a device)
     * is the first character of [purposeConsents]: '1' consented,
     * '0' declined — a reject-all records '0'. Null/empty means no
     * TCF choice was recorded (consent not required here), which
     * does not block. Anything else recorded but not '1' fails
     * closed: a decline we cannot parse is still no ad.
     */
    fun purposeOneAllowsAds(purposeConsents: String?): Boolean =
        purposeConsents.isNullOrEmpty() || purposeConsents.first() == '1'

    /** What a load request may do right now. */
    enum class LoadDecision {
        /** Consent allows ads: load immediately. */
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
        /** Consent allows ads: show the preloaded ad. */
        SHOW,

        /**
         * Consent pending or declined: show nothing, drop any
         * preloaded ad, and never queue the show for later.
         */
        BLOCK_NO_CONSENT
    }

    fun loadDecision(consentAllowsAds: Boolean): LoadDecision =
        if (consentAllowsAds) {
            LoadDecision.LOAD_NOW
        } else {
            LoadDecision.DEFER_UNTIL_CONSENT
        }

    fun showDecision(consentAllowsAds: Boolean): ShowDecision =
        if (consentAllowsAds) {
            ShowDecision.SHOW
        } else {
            ShowDecision.BLOCK_NO_CONSENT
        }

    /**
     * Consent-arrival replay for the interstitial: load only when
     * consent allows it AND a unit id was fed and stored. With
     * nothing fed — or after ads_enabled OFF cleared the stored
     * id — there is nothing to replay (the Remote Config defaults
     * are the test ids and must never load unfed).
     */
    fun shouldReplayInterstitial(
        consentAllowsAds: Boolean,
        storedUnitId: String?
    ): Boolean = consentAllowsAds && storedUnitId != null

    /**
     * Consent-arrival replay for the rewarded ad: load only when
     * consent allows it AND an id was fed through
     * [NudgyAds.feedRewardedUnitId] (a real id, or the test id in
     * a debug build). Unfed — or after ads_enabled OFF cleared the
     * fed flag — the stored id must never load.
     */
    fun shouldReplayRewarded(
        consentAllowsAds: Boolean,
        rewardedIdFed: Boolean
    ): Boolean = consentAllowsAds && rewardedIdFed
}
