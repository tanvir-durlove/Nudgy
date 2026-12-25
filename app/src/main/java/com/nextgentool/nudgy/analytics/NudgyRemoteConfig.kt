package com.nextgentool.nudgy.analytics

import android.os.SystemClock
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.remoteconfig.ConfigUpdate
import com.google.firebase.remoteconfig.ConfigUpdateListener
import com.google.firebase.remoteconfig.ConfigUpdateListenerRegistration
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigException
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RemoteConfigValues(
    val adsEnabled: Boolean = false,
    val adFrequencyTasks: Long = 5L,
    // No unit id until Remote Config delivers a real one: the
    // defaults are EMPTY, never Google's public test ids, so a
    // pending/failed fetch (or a launch flip whose console values
    // still hold test ids) can never load a zero-revenue test ad in
    // production. Debug builds get the test ids from
    // AdsDebugOverride instead.
    val adInterstitialUnitId: String = "",
    val adRewardedUnitId: String = "",
    // Free Gemini turns per local day (0 = unlimited is NOT allowed: a
    // non-positive fetched value falls back to the default, see below).
    val chatFreeTurnsPerDay: Long = 5L,
    // Max rewarded (+1 turn) grants per local day.
    val adRewardedMaxTurnsPerDay: Long = 3L,
    // Sprint 3-3 — CENTRAL ACTIVATION GATE (Q1 = (a)): the central
    // Gemini key (Firebase AI Logic) is OFF by default. Flipping this
    // on is a separate decision + billing + alerts + quota setup — it
    // must NEVER be turned on by a code change alone. With it off, a
    // user with a BYOK key still gets LLM; everyone else gets the
    // local fallback and spends no turn.
    val llmCentralEnabled: Boolean = false,
    // Batch 3 — chat engine v2 (proxy router) gate. Default OFF:
    // off = today's prefilter/preview-card path exactly, on = the
    // new router (PR-3). Flipping it is the rollout decision
    // (Batch 5, after the v4 pill re-test + privacy live), never a
    // code change alone. Turning it back off IS the preview-card
    // rollback (D1/D14) — there is no third path.
    val chatEngineV2: Boolean = false,
    val promoCardEnabled: Boolean = true,
    val promoHeadline: String = "Invite friends to Nudgy",
    val promoSubtitle: String = "Share daily rhythms & achieve streaks together.",
    val geminiModelVersion: String = "gemini-3.5-flash-lite"
)

class NudgyRemoteConfig {
    // Nullable: Firebase is unavailable when google-services.json is absent (e.g. CI builds).
    private val remoteConfig: FirebaseRemoteConfig? = try {
        Firebase.remoteConfig
    } catch (e: Exception) {
        Log.w(TAG, "RemoteConfig unavailable: ${e.message}")
        null
    }

    private val _configState = MutableStateFlow(RemoteConfigValues())
    val configState: StateFlow<RemoteConfigValues> = _configState.asStateFlow()

    // Splash: true once the first fetchAndActivate completes — success or
    // failure. MainActivity keeps the splash screen up only until this is
    // true or the splash timeout elapses, whichever comes first. A failed
    // fetch must never hold the launch hostage: defaults/cached values
    // apply instead.
    private val _fetchCompleted = MutableStateFlow(false)
    val fetchCompleted: StateFlow<Boolean> = _fetchCompleted.asStateFlow()

    // Elapsed-realtime clock at fetch start (Application.onCreate), so the
    // splash timeout is measured from app start, not from Activity creation.
    val fetchStartElapsedRealtime: Long = SystemClock.elapsedRealtime()

    // Realtime listener registration, held for the app's lifetime: this
    // class is an Application-owned singleton, so the listener is never
    // removed — a publish in the console must reach the running app
    // (e.g. flipping chat_engine_v2 during a device test, or rolling it
    // back) without waiting for the next cold start.
    private var configUpdateRegistration: ConfigUpdateListenerRegistration? = null

    init {
        // If Firebase is unavailable (no google-services.json), keep the default values.
        remoteConfig?.let { rc ->
            try {
                val configSettings = remoteConfigSettings {
                    // 5 minutes, all builds: device tests run the release
                    // APK (DEBUG=false), so a debug-only short interval
                    // would never apply where flag flips are verified.
                    // The realtime listener below is the primary path;
                    // this bounds staleness when it is unavailable.
                    minimumFetchIntervalInSeconds = MINIMUM_FETCH_INTERVAL_SECONDS
                }
                rc.setConfigSettingsAsync(configSettings)

                val defaults = mapOf<String, Any>(
                    KEY_ADS_ENABLED to false,
                    KEY_AD_FREQUENCY to 5L,
                    KEY_AD_INTERSTITIAL_UNIT_ID to "",
                    KEY_AD_REWARDED_UNIT_ID to "",
                    KEY_CHAT_FREE_TURNS_PER_DAY to 5L,
                    KEY_AD_REWARDED_MAX_TURNS_PER_DAY to 3L,
                    KEY_LLM_CENTRAL_ENABLED to false,
                    KEY_CHAT_ENGINE_V2 to false,
                    KEY_PROMO_CARD_ENABLED to true,
                    KEY_PROMO_HEADLINE to "Invite friends to Nudgy",
                    KEY_PROMO_SUBTITLE to "Share daily rhythms & achieve streaks together.",
                    KEY_MODEL_VERSION to "gemini-3.5-flash-lite"
                )
                rc.setDefaultsAsync(defaults)

                rc.fetchAndActivate().addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        publishValues(readValues(rc))
                    }
                    // Success or failure: the fetch is done either way.
                    _fetchCompleted.value = true
                }

                // Realtime updates: when a new template version is
                // published, Firebase fetches it and calls onUpdate;
                // the fetched values only become visible after
                // activate(), so publish to configState from its
                // completion — the same read+publish path as the
                // initial fetch. onError (e.g. realtime API disabled,
                // no connection) only logs: the fetch interval above
                // still bounds staleness, and defaults/cached values
                // keep applying.
                configUpdateRegistration = rc.addOnConfigUpdateListener(
                    object : ConfigUpdateListener {
                        override fun onUpdate(configUpdate: ConfigUpdate) {
                            rc.activate().addOnCompleteListener { task ->
                                if (task.isSuccessful) {
                                    publishValues(readValues(rc))
                                } else {
                                    Log.w(
                                        TAG,
                                        "Realtime config activate failed: ${task.exception?.message}"
                                    )
                                }
                            }
                        }

                        override fun onError(error: FirebaseRemoteConfigException) {
                            Log.w(TAG, "Realtime config listener error: ${error.message}")
                        }
                    }
                )
            } catch (e: Exception) {
                Log.w(TAG, "Remote Config initialization warning: ${e.message}")
                _fetchCompleted.value = true
            }
        } ?: run {
            // No Firebase (e.g. CI builds without google-services.json):
            // there is no fetch to wait for.
            _fetchCompleted.value = true
        }
    }

    // The single publish path into configState, shared by the initial
    // fetchAndActivate and the realtime listener. Internal so tests can
    // drive a realtime-style update without a live Firebase backend.
    internal fun publishValues(values: RemoteConfigValues) {
        _configState.value = values
    }

    private fun readValues(rc: FirebaseRemoteConfig): RemoteConfigValues {
        val fetchedModel = rc.getString(KEY_MODEL_VERSION)
        val sanitizedModel = when {
            fetchedModel.isEmpty() || fetchedModel.contains("1.5") || fetchedModel.contains("2.0") || fetchedModel.contains("3.1") -> "gemini-3.5-flash-lite"
            else -> fetchedModel
        }
        return RemoteConfigValues(
            adsEnabled = rc.getBoolean(KEY_ADS_ENABLED),
            adFrequencyTasks = rc.getLong(KEY_AD_FREQUENCY).takeIf { it > 0 } ?: 5L,
            // Empty stays empty — no test-id fallback (see the
            // RemoteConfigValues defaults above).
            adInterstitialUnitId = rc.getString(KEY_AD_INTERSTITIAL_UNIT_ID),
            adRewardedUnitId = rc.getString(KEY_AD_REWARDED_UNIT_ID),
            chatFreeTurnsPerDay = rc.getLong(KEY_CHAT_FREE_TURNS_PER_DAY).takeIf { it > 0 } ?: 5L,
            adRewardedMaxTurnsPerDay = rc.getLong(KEY_AD_REWARDED_MAX_TURNS_PER_DAY).takeIf { it > 0 } ?: 3L,
            llmCentralEnabled = rc.getBoolean(KEY_LLM_CENTRAL_ENABLED),
            chatEngineV2 = rc.getBoolean(KEY_CHAT_ENGINE_V2),
            promoCardEnabled = rc.getBoolean(KEY_PROMO_CARD_ENABLED),
            promoHeadline = rc.getString(KEY_PROMO_HEADLINE).ifEmpty { "Invite friends to Nudgy" },
            promoSubtitle = rc.getString(KEY_PROMO_SUBTITLE).ifEmpty { "Share daily rhythms & achieve streaks together." },
            geminiModelVersion = sanitizedModel
        )
    }

    companion object {
        private const val TAG = "NudgyRemoteConfig"

        // 5 minutes (was 3600). Applies to every build type — see the
        // configSettings comment in init. Pinned by test.
        const val MINIMUM_FETCH_INTERVAL_SECONDS = 300L
        const val KEY_ADS_ENABLED = "ads_enabled"
        const val KEY_AD_FREQUENCY = "ad_interstitial_task_frequency"
        const val KEY_AD_INTERSTITIAL_UNIT_ID = "ad_interstitial_unit_id"
        const val KEY_AD_REWARDED_UNIT_ID = "ad_rewarded_unit_id"
        const val KEY_CHAT_FREE_TURNS_PER_DAY = "chat_free_turns_per_day"
        const val KEY_AD_REWARDED_MAX_TURNS_PER_DAY = "ad_rewarded_max_turns_per_day"
        // Sprint 3-3 — central activation gate (Q1 = (a)). Default
        // false; see RemoteConfigValues.llmCentralEnabled.
        const val KEY_LLM_CENTRAL_ENABLED = "llm_central_enabled"
        // Batch 3 — proxy chat router gate, default false (above).
        const val KEY_CHAT_ENGINE_V2 = "chat_engine_v2"
        const val KEY_PROMO_CARD_ENABLED = "promo_card_enabled"
        const val KEY_PROMO_HEADLINE = "promo_card_headline"
        const val KEY_PROMO_SUBTITLE = "promo_card_subtitle"
        const val KEY_MODEL_VERSION = "gemini_model_version"
    }
}
