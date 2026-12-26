package com.nextgentool.nudgy.ads

import android.app.Activity
import android.content.Context
import android.preference.PreferenceManager
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.nextgentool.nudgy.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * AdMob wiring — one preloaded interstitial and one preloaded
 * rewarded ad. (Banner was dropped 2026-12-11: near-zero BD eCPM
 * against a permanent design cost; native ads are a post-launch
 * experiment.)
 *
 * Flow: UMP consent first (legally required before requesting ads in
 * EEA/UK and good practice everywhere), then the Mobile Ads SDK, then
 * preloaded full-screen ads that reload after every show/failure.
 * Every load and every show passes the [AdsConsentGate]: while
 * consent does not allow ads (flow still running, or the user
 * declined — reject-all included, see [consentAllowsAds]) no load
 * starts and nothing is shown — a fed unit
 * id stays stored and its load replays when consent arrives, and a
 * preloaded ad is dropped rather than shown after a decline. This
 * object is the only caller of the SDK load/show APIs, so gating
 * here gates every path (feeds, reloads, dismiss/failure reloads,
 * both placements). Debug test ads pass the same gate: the test-id
 * feed is deferred until consent allows requests, then loads and
 * shows exactly as before — no debug bypass.
 * Whether an ad is actually SHOWN is decided by the caller using Remote
 * Config (ads_enabled, default OFF, and the task-completion frequency),
 * so this object never shows anything on its own — except the rewarded
 * ad, which is shown only when the user taps "Watch ad for +1 turn" in
 * Chat after hitting the free daily cap. While ads_enabled is off the
 * caller does not even call [initialize] (no consent form, no SDK
 * start, no ad requests).
 *
 * All unit IDs come from Remote Config (ad_interstitial_unit_id,
 * ad_rewarded_unit_id) through the feeds below. There is NO test-ID
 * fallback anywhere in this object: a pending/failed fetch, a blank
 * or malformed ID, or a launch flip whose console values still hold
 * Google's public TEST IDs loads NOTHING in a release build (the
 * rewarded offer is hidden too — see RemoteConfigLlmConfigProvider),
 * so a production user can never be shown a zero-revenue test ad.
 * The one exception is a debug build, where AdsDebugOverride forces
 * the test IDs for device verification and the feeds/loaders accept
 * them explicitly. Swap the IDs in the Remote Config console — no
 * app update needed. The App ID in the manifest is separate and
 * stays hardcoded. Real unit IDs must NEVER be hardcoded here.
 */
object NudgyAds {
    private const val TAG = "NudgyAds"
    const val TEST_INTERSTITIAL_UNIT_ID = "ca-app-pub-3940256099942544/1033173712"
    const val TEST_REWARDED_UNIT_ID = "ca-app-pub-3940256099942544/5224354917"

    // AdMob unit IDs look like ca-app-pub-<16 digits>/<10 digits>.
    private val UNIT_ID_REGEX = Regex("^ca-app-pub-\\d{16}/\\d{10}$")

    // Every Google public test unit lives under this publisher id —
    // not just the two constants above. A test unit of the WRONG
    // format (or any other Google test unit) pasted into Remote
    // Config is still a test ad, never a real id.
    private const val TEST_PUBLISHER_PREFIX = "ca-app-pub-3940256099942544/"

    // Rewarded load-error marker while the consent gate blocks the
    // load. Never displayed as text (the Chat UI only checks for
    // non-null to offer its retry affordance instead of stranding
    // the button on "Loading ad…" when no load can complete).
    private const val CONSENT_NOT_GRANTED = "Consent not granted"

    /**
     * The raw UMP signal: true once a consent choice has been
     * gathered or none is required. It does NOT mean the user
     * accepted — after "reject all" it is true as well (Google's
     * flow would serve limited ads then). Never gate ads on this
     * alone; [consentAllowsAds] is the gate. Fail-closed: any UMP
     * error reads as false.
     */
    fun canRequestAds(context: Context): Boolean {
        return try {
            UserMessagingPlatform.getConsentInformation(context).canRequestAds()
        } catch (e: Exception) {
            false
        }
    }

    /**
     * The consent gate for SDK start AND every load/show (see
     * [AdsConsentGate]): UMP has gathered a choice (or none is
     * required) AND that choice was not a decline. Decline is read
     * from the IAB TCF choice in local storage — Purpose 1
     * consented or not — because `canRequestAds()` stays true
     * after reject-all and this app's rule is decline = no ad,
     * stricter than Google's limited-ads flow. Fail-closed on any
     * read error.
     */
    fun consentAllowsAds(context: Context): Boolean {
        return try {
            AdsConsentGate.consentAllowsAds(
                canRequestAds = canRequestAds(context),
                purposeConsents = readPurposeConsents(context)
            )
        } catch (e: Exception) {
            false
        }
    }

    /**
     * The recorded TCF purpose choices (`IABTCF_PurposeConsents`
     * in the default SharedPreferences, where UMP/TCF writes
     * them), or null when no TCF choice is recorded for this user
     * — consent not required here, e.g. outside EEA/UK.
     */
    @Suppress("DEPRECATION") // Google's TCF read snippet uses PreferenceManager.
    private fun readPurposeConsents(context: Context): String? =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getString("IABTCF_PurposeConsents", null)

    @Volatile
    private var interstitial: InterstitialAd? = null

    @Volatile
    private var loading = false

    @Volatile
    private var initialized = false

    // Last fed (accepted) interstitial unit ID; null until
    // feedInterstitialUnitId accepts one. All internal reloads reuse
    // it, so a shown real-ID ad is never reloaded with another ID —
    // and with nothing fed, nothing ever loads: there is no test-ID
    // fallback to strand production on.
    @Volatile
    private var currentUnitId: String? = null

    // Unit ID of the currently preloaded ad, if any.
    @Volatile
    private var loadedUnitId: String? = null

    // When the preloaded interstitial finished loading. Interstitials
    // expire ~1 h after load; the trigger reloads past 50 min.
    @Volatile
    private var interstitialLoadedAt: Long? = null

    // True when an interstitial is preloaded and ready to show.
    private val _interstitialReady = MutableStateFlow(false)
    val interstitialReady: StateFlow<Boolean> = _interstitialReady.asStateFlow()

    /** When the preloaded interstitial loaded (epoch millis), or null. */
    fun interstitialLoadedAtMillis(): Long? = interstitialLoadedAt

    // Unit ID of the load currently in flight, if any.
    @Volatile
    private var loadingUnitId: String? = null

    // A different ID requested while a load was in flight; applied when
    // that load finishes instead of being silently dropped.
    @Volatile
    private var pendingUnitId: String? = null

    fun initialize(activity: Activity) {
        if (initialized) return
        initialized = true
        val consentInformation = UserMessagingPlatform.getConsentInformation(activity)
        val params = ConsentRequestParameters.Builder().build()
        consentInformation.requestConsentInfoUpdate(
            activity,
            params,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { _ ->
                    if (consentAllowsAds(activity)) {
                        // Consent arrived: startSdk replays the
                        // loads the gate deferred while the form
                        // was running.
                        startSdk(activity)
                    } else {
                        // Declined — reject-all included, where
                        // canRequestAds() is still true — or the
                        // form failed without consent: the SDK does
                        // not start and no ad may load or show.
                        // Drop anything preloaded under an earlier
                        // consent; the stored unit ids stay, but
                        // the load/show gate keeps blocking while
                        // consent does not allow ads.
                        dropPreloadedAds()
                    }
                }
            },
            { error ->
                // A consent failure must never take the app down with it.
                Log.w(TAG, "Consent update failed: ${error.message}")
                if (consentAllowsAds(activity)) {
                    startSdk(activity)
                } else {
                    // No prior consent to fall back on (or a prior
                    // decline): no ads this session. The next
                    // launch retries the consent update.
                    dropPreloadedAds()
                }
            }
        )
        // Already-consented users skip straight to SDK start. A
        // prior decline does not: consentAllowsAds reads the
        // recorded TCF choice, so reject-all stays ad-free from
        // the first feed.
        if (consentAllowsAds(activity)) {
            startSdk(activity)
        }
    }

    private fun startSdk(context: Context) {
        try {
            MobileAds.initialize(context.applicationContext) {
                // Consent-arrival replay: MainActivity feeds both
                // unit ids immediately after initialize(), before
                // the UMP flow finishes, so those first loads are
                // deferred by the consent gate with the ids stored.
                // Now that consent allows requests, load them.
                // Consent is re-checked here (not just at startSdk
                // call time) and again inside each load, so a
                // consent change in between still blocks the load.
                //
                // Ads placement — preload ONLY ids the feeds accepted
                // (real ids in production; test ids only when a debug
                // build fed them explicitly). The RC defaults ARE the
                // test ids, so with nothing fed the first load waits
                // for the MainActivity RC feed — a test ad must never
                // load in production. A stored rewarded id exists only
                // when an accepted id was fed, so its presence is the
                // fed signal the replay gate takes.
                val consent = consentAllowsAds(context)
                currentUnitId
                    ?.takeIf {
                        AdsConsentGate.shouldReplayInterstitial(consent, it)
                    }
                    ?.let { loadInterstitial(context, it) }
                if (AdsConsentGate.shouldReplayRewarded(
                        consent,
                        currentRewardedUnitId != null
                    )
                ) {
                    currentRewardedUnitId?.let { loadRewarded(context, it) }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "MobileAds init failed: ${e.message}")
        }
    }

    /**
     * Drops both preloaded ads and clears both ready flows. Used
     * when consent does not allow ad requests: a preloaded ad must
     * never survive into a show after a decline. Stored unit ids
     * are kept — they are only ever loaded through the consent
     * gate, so keeping them lets a later consent replay the load
     * without a new feed.
     */
    private fun dropPreloadedAds() {
        dropPreloadedInterstitial()
        dropPreloadedRewarded()
    }

    private fun dropPreloadedInterstitial() {
        interstitial = null
        loadedUnitId = null
        interstitialLoadedAt = null
        _interstitialReady.value = false
        // The newest stored id supersedes any queued mid-load id;
        // clearing the queue stops a stale pending id from
        // overwriting it when the in-flight load finishes.
        pendingUnitId = null
    }

    private fun dropPreloadedRewarded(consentBlocked: Boolean = true) {
        rewardedAd = null
        loadedRewardedUnitId = null
        _rewardedReady.value = false
        if (consentBlocked) {
            // No load can complete while consent blocks it: surface
            // the retry affordance instead of "Loading ad…"
            // forever. A later consent replay clears this when its
            // load starts.
            _rewardedLoadError.value = CONSENT_NOT_GRANTED
        }
    }

    /**
     * ads_enabled flipped OFF (MainActivity's Remote Config
     * collector): revoke everything the feeds armed. Preloaded
     * ads drop, and the stored interstitial / rewarded ids
     * clear, so a load deferred by the consent gate can
     * never replay after OFF — the consent-arrival callback must
     * not send the first ad request for a config that is no
     * longer current. A later ON re-feeds both ids through the
     * normal feeds. Safe to call repeatedly while OFF.
     */
    fun onAdsDisabled() {
        dropPreloadedInterstitial()
        dropPreloadedRewarded(consentBlocked = false)
        _rewardedLoadError.value = null
        currentUnitId = null
        currentRewardedUnitId = null
    }

    /**
     * Step 2-3 — true only for a real (non-test) rewarded unit id: a
     * well-formed AdMob id that is NOT Google's public rewarded test
     * id. The Remote Config defaults ARE the test ids, so this is how
     * the production feed tells "fetch completed with a real id" from
     * "fetch pending/failed, still on defaults". Pure function, unit
     * tested (NudgyAdsTest).
     */
    fun isRealRewardedUnitId(unitId: String): Boolean =
        UNIT_ID_REGEX.matches(unitId) && !unitId.startsWith(TEST_PUBLISHER_PREFIX)

    /** Interstitial twin of [isRealRewardedUnitId]. Pure, unit tested. */
    fun isRealInterstitialUnitId(unitId: String): Boolean =
        UNIT_ID_REGEX.matches(unitId) && !unitId.startsWith(TEST_PUBLISHER_PREFIX)

    /**
     * The rewarded id a load may use, or null when nothing may load:
     * a real id always; the exact rewarded TEST id only when
     * [allowTestId] (a debug build verifying placement on device);
     * blank/malformed/any other test id never. There is deliberately
     * no fallback id — null means the rewarded path stays off.
     * Pure decision seam so tests can pin both build flavours.
     */
    internal fun acceptedRewardedUnitId(unitId: String, allowTestId: Boolean): String? =
        when {
            isRealRewardedUnitId(unitId) -> unitId
            allowTestId && unitId == TEST_REWARDED_UNIT_ID -> unitId
            else -> null
        }

    /** Interstitial twin of [acceptedRewardedUnitId]. Pure, unit tested. */
    internal fun acceptedInterstitialUnitId(unitId: String, allowTestId: Boolean): String? =
        when {
            isRealInterstitialUnitId(unitId) -> unitId
            allowTestId && unitId == TEST_INTERSTITIAL_UNIT_ID -> unitId
            else -> null
        }

    /**
     * The Remote Config rewarded feed (called from MainActivity
     * whenever the RC values change, and once at app start with the
     * current value). Loads a rewarded ad ONLY for an accepted id
     * (see [acceptedRewardedUnitId]): a test/blank/malformed id is
     * skipped with a warning, never loaded — a test ad must never be
     * shown in production, and a failed/pending RC fetch or a launch
     * flip with test ids still in the console must never strand the
     * app on a test load. The load itself is [loadRewarded]'s: a
     * preloaded ad for the same id is a no-op, a stale id is dropped
     * and reloaded. Retries after a failed load keep using the
     * stored accepted id (see [reloadRewarded]).
     *
     * Ads placement (D6): [allowTestId] is true only in debug builds
     * (AdsDebugOverride), where the test id is fed on purpose for
     * device verification. Either way the load passes the consent
     * gate in [loadRewarded]: fed before consent completes, it is
     * deferred and replayed when consent arrives; declined, it
     * never loads — debug test ads included.
     */
    fun feedRewardedUnitId(context: Context, unitId: String, allowTestId: Boolean = false) {
        if (acceptedRewardedUnitId(unitId, allowTestId) == null) {
            Log.w(TAG, "Skipping rewarded preload: no real unit id yet (RC fetch pending/failed, or test id)")
            return
        }
        loadRewarded(context, unitId)
    }

    /**
     * Ads placement — the Remote Config interstitial feed, mirroring
     * [feedRewardedUnitId]: loads ONLY for an accepted id (a real id,
     * or the test id in a debug build, [allowTestId]). MainActivity
     * calls this only while ads_enabled is on, so OFF means no ad
     * requests at all.
     */
    fun feedInterstitialUnitId(context: Context, unitId: String, allowTestId: Boolean = false) {
        if (acceptedInterstitialUnitId(unitId, allowTestId) == null) {
            Log.w(TAG, "Skipping interstitial preload: no real unit id yet (RC fetch pending/failed, or test id)")
            return
        }
        loadInterstitial(context, unitId)
    }

    /**
     * Reloads the interstitial with the last fed unit id (the
     * trigger's skip/stale retry). A no-op when nothing was ever
     * fed — there is no test-id fallback to strand production on.
     */
    fun reloadInterstitial(context: Context) {
        currentUnitId?.let { loadInterstitial(context, it) }
    }

    /**
     * Preloads an interstitial for [unitId]. The load layer itself
     * re-checks acceptance (defense in depth behind the feed): in a
     * release build only a real id loads — a test/blank/malformed ID
     * is skipped, never replaced by a fallback. If an ad is already
     * preloaded for this ID, this is a no-op; if one is preloaded
     * for a different ID, it is dropped and reloaded. A different ID
     * requested mid-load is queued and applied when the in-flight
     * load finishes. A stale preload (same ID, loaded over
     * [InterstitialTrigger.MAX_AD_AGE_MILLIS] ago) is dropped and
     * reloaded — interstitials expire ~1 h after load.
     *
     * Consent gate: while UMP consent does not allow ad requests
     * (flow still running, or declined) no load starts. The id is
     * stored first, so [startSdk] replays this load the moment
     * consent arrives; any ad preloaded under an earlier consent
     * is dropped so it cannot be shown after a decline.
     */
    fun loadInterstitial(context: Context, unitId: String) {
        val effectiveId = acceptedInterstitialUnitId(unitId, BuildConfig.DEBUG) ?: run {
            Log.w(TAG, "Refusing interstitial load: no real unit id (test/blank/malformed id in a release build)")
            return
        }
        currentUnitId = effectiveId
        if (AdsConsentGate.loadDecision(consentAllowsAds(context)) ==
            AdsConsentGate.LoadDecision.DEFER_UNTIL_CONSENT
        ) {
            Log.w(TAG, "Interstitial load deferred: consent does not allow ad requests yet")
            dropPreloadedInterstitial()
            return
        }
        if (interstitial != null) {
            val loadedAt = interstitialLoadedAt
            val stale = loadedAt != null &&
                System.currentTimeMillis() - loadedAt > InterstitialTrigger.MAX_AD_AGE_MILLIS
            if (loadedUnitId == effectiveId && !stale) return
            // Preloaded ad is for a stale ID, or expired — drop + reload.
            interstitial = null
            loadedUnitId = null
            interstitialLoadedAt = null
            _interstitialReady.value = false
        }
        if (loading) {
            if (loadingUnitId != effectiveId) {
                pendingUnitId = effectiveId
            }
            return
        }
        loading = true
        loadingUnitId = effectiveId
        try {
            InterstitialAd.load(
                context.applicationContext,
                effectiveId,
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        val pending = pendingUnitId
                        if (pending != null && pending != effectiveId) {
                            // A newer ID arrived mid-load; skip this ad
                            // and load with the newer ID instead.
                            pendingUnitId = null
                            loading = false
                            loadingUnitId = null
                            loadInterstitial(context, pending)
                            return
                        }
                        pendingUnitId = null
                        loading = false
                        loadingUnitId = null
                        if (AdsConsentGate.loadDecision(consentAllowsAds(context)) ==
                            AdsConsentGate.LoadDecision.DEFER_UNTIL_CONSENT
                        ) {
                            // Consent was withdrawn while this load
                            // was in flight: the ad must not become
                            // ready to show.
                            Log.w(TAG, "Interstitial loaded after consent withdrawn — dropping")
                            dropPreloadedInterstitial()
                            return
                        }
                        interstitial = ad
                        loadedUnitId = effectiveId
                        interstitialLoadedAt = System.currentTimeMillis()
                        _interstitialReady.value = true
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        interstitial = null
                        loadedUnitId = null
                        interstitialLoadedAt = null
                        _interstitialReady.value = false
                        loading = false
                        loadingUnitId = null
                        Log.w(TAG, "Interstitial load failed: ${error.message}")
                        val pending = pendingUnitId
                        if (pending != null) {
                            pendingUnitId = null
                            loadInterstitial(context, pending)
                        }
                    }
                }
            )
        } catch (e: Exception) {
            loading = false
            loadingUnitId = null
            Log.w(TAG, "Interstitial load error: ${e.message}")
            val pending = pendingUnitId
            if (pending != null) {
                pendingUnitId = null
                loadInterstitial(context, pending)
            }
        }
    }

    /**
     * Shows the preloaded interstitial if one is ready. True when
     * shown. Consent gate: while UMP consent does not allow ad
     * requests (still running, or declined after the ad loaded)
     * nothing is shown, the preloaded ad is dropped, and no reload
     * is triggered — a blocked show is never queued for later.
     */
    fun showInterstitial(activity: Activity): Boolean {
        if (AdsConsentGate.showDecision(consentAllowsAds(activity)) ==
            AdsConsentGate.ShowDecision.BLOCK_NO_CONSENT
        ) {
            Log.w(TAG, "Interstitial show blocked: consent does not allow ad requests")
            dropPreloadedInterstitial()
            return false
        }
        val ad = interstitial ?: run {
            reloadInterstitial(activity)
            return false
        }
        interstitial = null
        loadedUnitId = null
        interstitialLoadedAt = null
        _interstitialReady.value = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                reloadInterstitial(activity)
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                reloadInterstitial(activity)
            }
        }
        return try {
            ad.show(activity)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Interstitial show failed: ${e.message}")
            reloadInterstitial(activity)
            false
        }
    }

    // ---- Rewarded (Chat: +1 AI turn after the free daily cap) ----

    @Volatile
    private var rewardedAd: RewardedAd? = null

    @Volatile
    private var rewardedLoading = false

    // Last fed (accepted) rewarded unit ID; null until
    // feedRewardedUnitId accepts one. All reloads reuse it, and with
    // nothing fed nothing ever loads — mirroring the interstitial
    // currentUnitId. (This used to default to the TEST id, so a
    // show/retry tap before any real id was fed loaded a test ad in
    // production; that fallback is gone.)
    @Volatile
    private var currentRewardedUnitId: String? = null

    // Unit ID of the currently preloaded rewarded ad, if any.
    @Volatile
    private var loadedRewardedUnitId: String? = null

    // True when a rewarded ad is preloaded and ready to show. The Chat
    // screen disables the "Watch ad" button while this is false.
    private val _rewardedReady = MutableStateFlow(false)
    val rewardedReady: StateFlow<Boolean> = _rewardedReady.asStateFlow()

    // Last rewarded load failure, if any. Cleared when a load starts or
    // succeeds — the Chat screen shows a retry affordance while it is set,
    // so a failed load can never strand the button on "Loading ad…" forever.
    private val _rewardedLoadError = MutableStateFlow<String?>(null)
    val rewardedLoadError: StateFlow<String?> = _rewardedLoadError.asStateFlow()

    /**
     * Preloads a rewarded ad for [unitId]. The load layer itself
     * re-checks acceptance (defense in depth behind the feed): in a
     * release build only a real id loads — a test/blank/malformed ID
     * is refused (logged, never a crash) and never replaced by a
     * test-ID fallback, and a refused id never overwrites the stored
     * accepted one. If an ad is already preloaded for this ID, this
     * is a no-op; a load already in flight is left alone (the caller
     * retries on show if nothing is ready).
     *
     * Consent gate: while UMP consent does not allow ad requests
     * (flow still running, or declined) no load starts. The id is
     * stored first, so [startSdk] replays this load the moment
     * consent arrives (only for a fed id — see
     * [AdsConsentGate.shouldReplayRewarded]); any ad preloaded
     * under an earlier consent is dropped so it cannot be shown
     * after a decline.
     */
    fun loadRewarded(context: Context, unitId: String) {
        val effectiveId = acceptedRewardedUnitId(unitId, BuildConfig.DEBUG) ?: run {
            Log.w(TAG, "Refusing rewarded load: no real unit id (test/blank/malformed id in a release build)")
            return
        }
        currentRewardedUnitId = effectiveId
        if (AdsConsentGate.loadDecision(consentAllowsAds(context)) ==
            AdsConsentGate.LoadDecision.DEFER_UNTIL_CONSENT
        ) {
            Log.w(TAG, "Rewarded load deferred: consent does not allow ad requests yet")
            dropPreloadedRewarded()
            return
        }
        if (rewardedAd != null) {
            if (loadedRewardedUnitId == effectiveId) return
            // Preloaded ad is for a stale ID — drop it and reload.
            rewardedAd = null
            loadedRewardedUnitId = null
            _rewardedReady.value = false
        }
        if (rewardedLoading) return
        rewardedLoading = true
        _rewardedLoadError.value = null
        try {
            RewardedAd.load(
                context.applicationContext,
                effectiveId,
                AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        rewardedLoading = false
                        if (AdsConsentGate.loadDecision(consentAllowsAds(context)) ==
                            AdsConsentGate.LoadDecision.DEFER_UNTIL_CONSENT
                        ) {
                            // Consent was withdrawn while this load
                            // was in flight: the ad must not become
                            // ready to show.
                            Log.w(TAG, "Rewarded loaded after consent withdrawn — dropping")
                            dropPreloadedRewarded()
                            return
                        }
                        rewardedAd = ad
                        loadedRewardedUnitId = effectiveId
                        _rewardedReady.value = true
                        _rewardedLoadError.value = null
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        rewardedAd = null
                        loadedRewardedUnitId = null
                        rewardedLoading = false
                        _rewardedReady.value = false
                        _rewardedLoadError.value = error.message
                        Log.w(TAG, "Rewarded load failed: ${error.message}")
                    }
                }
            )
        } catch (e: Exception) {
            rewardedLoading = false
            _rewardedReady.value = false
            _rewardedLoadError.value = e.message
            Log.w(TAG, "Rewarded load error: ${e.message}")
        }
    }

    /**
     * Retries the rewarded preload with the last fed (accepted) unit
     * id — the Chat screen's retry button. A no-op when nothing was
     * ever fed: there is no test-id fallback to strand production on.
     * Sprint 3-4 (rewarded entry wiring).
     */
    fun reloadRewarded(context: Context) {
        currentRewardedUnitId?.let { loadRewarded(context, it) }
    }

    /**
     * Shows the preloaded rewarded ad. [onRewardEarned] fires ONLY when
     * the user earns the reward (completed viewing) — never on load,
     * click, dismiss, or failure. Returns true when an ad was shown.
     * With nothing preloaded (including "no real id was ever fed") it
     * returns false and only re-requests the last fed id, if any —
     * never a test id. After the ad closes (or fails to show) a fresh
     * ad is preloaded. Callers must grant the reward only inside
     * [onRewardEarned].
     *
     * Consent gate: while UMP consent does not allow ad requests
     * (still running, or declined after the ad loaded) nothing is
     * shown, [onRewardEarned] never fires, the preloaded ad is
     * dropped, and no reload is triggered — a blocked show is
     * never queued for later.
     */
    fun showRewarded(activity: Activity, onRewardEarned: () -> Unit): Boolean {
        if (AdsConsentGate.showDecision(consentAllowsAds(activity)) ==
            AdsConsentGate.ShowDecision.BLOCK_NO_CONSENT
        ) {
            Log.w(TAG, "Rewarded show blocked: consent does not allow ad requests")
            dropPreloadedRewarded()
            return false
        }
        val ad = rewardedAd ?: run {
            reloadRewarded(activity)
            return false
        }
        rewardedAd = null
        loadedRewardedUnitId = null
        _rewardedReady.value = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                reloadRewarded(activity)
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                reloadRewarded(activity)
            }
        }
        return try {
            ad.show(activity) { onRewardEarned() }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Rewarded show failed: ${e.message}")
            reloadRewarded(activity)
            false
        }
    }
}
