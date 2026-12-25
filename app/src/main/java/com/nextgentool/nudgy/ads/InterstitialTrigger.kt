package com.nextgentool.nudgy.ads

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** The live ads config the trigger decides against (Remote Config + debug override). */
data class AdsTriggerConfig(
    val adsEnabled: Boolean,
    val frequency: Int,
    val sessionCapRelaxed: Boolean = false
)

/** What one completion event decided. Exposed for tests/diagnostics. */
enum class InterstitialDecision {
    COUNTED,
    SHOW,
    SKIP_SOURCE,
    SKIP_SUBTASK,
    SKIP_ADS_OFF,
    SKIP_FIRST_SESSION,
    SKIP_SESSION_CAP,
    SKIP_GAP,
    DEFERRED_DETAIL,
    SKIP_NOT_READY,
    SKIP_SHOW_IN_FLIGHT,
    SKIP_NOT_FIRST_CHAT
}

/**
 * Minimal key-value seam over the "nudgy_ads" SharedPreferences (the
 * ChatTurnCap file), so the trigger logic is pure-JVM testable with
 * a fake map — no Robolectric, no Android in the decision path.
 */
interface AdsPrefs {
    fun getInt(key: String, default: Int): Int
    fun getLong(key: String, default: Long): Long
    fun getBoolean(key: String, default: Boolean): Boolean
    fun putInt(key: String, value: Int)
    fun putLong(key: String, value: Long)
    fun putBoolean(key: String, value: Boolean)
}

/** Production [AdsPrefs]: the shared "nudgy_ads" preferences file. */
class SharedAdsPrefs(context: Context) : AdsPrefs {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun getInt(key: String, default: Int): Int = prefs.getInt(key, default)
    override fun getLong(key: String, default: Long): Long = prefs.getLong(key, default)
    override fun getBoolean(key: String, default: Boolean): Boolean =
        prefs.getBoolean(key, default)

    override fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    override fun putLong(key: String, value: Long) {
        prefs.edit().putLong(key, value).apply()
    }

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    companion object {
        const val PREFS = "nudgy_ads"
    }
}

/**
 * Ads placement — the interstitial trigger (PO decisions 2026-12-11).
 *
 * Rules: task completions only (personal AND group tasks; subtasks,
 * chat/voice and notification completions never count), every
 * [AdsTriggerConfig.frequency] completions, max 1 per foreground
 * session, a hardcoded 4-minute gap across sessions, never in the
 * first-ever session, and nothing at all — not even counting —
 * while `ads_enabled` is off (counting while off would fire an ad
 * on the first completion after the launch flip for every existing
 * user).
 *
 * The counter persists across sessions and days and resets only
 * when an ad is actually shown: a light user (2 completions/day)
 * reaches the threshold in ~2.5 days, where a daily/session reset
 * would exempt them forever. A skip (no ad loaded, stale ad, gap,
 * session cap, detail-sheet defer) keeps the counter at the
 * threshold, so the next counted completion is the retry point.
 *
 * Session = foreground with a 30-minute background gap; all state
 * lives in prefs, so process death cannot reset the caps into spam.
 * The show itself is the UI's job: [showEvents] fires on a SHOW
 * decision, NavHost delays ~900 ms (completion feedback first),
 * re-checks the activity is resumed, then calls [attemptShow] —
 * or [onShowDropped] when it cannot, which keeps the counter.
 *
 * Second placement (PO decision 2026-12-21): one interstitial
 * after the day's first completed chat turn — work first, ad
 * after, never on the first message. [onChatTurnCompleted] runs
 * the same ads-off / first-session / session-cap / gap / ready
 * guards; a blocked first chat does not retry on later turns
 * (they are not the first), and a shown chat ad resets the
 * completion counter like any shown interstitial.
 */
class InterstitialTrigger(
    private val prefs: AdsPrefs,
    private val gateway: InterstitialGateway,
    private val configProvider: () -> AdsTriggerConfig,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : CompletionListener {

    private val lock = Any()

    // First-ever process session after install. In-memory on
    // purpose: rotation keeps the same singleton (guard holds), and
    // process death before the first onStop leaves the persisted
    // flag unset, so the next process is still "first" — the safe
    // direction. Completions here neither show nor count.
    private val isFirstSession: Boolean =
        !prefs.getBoolean(KEY_FIRST_SESSION_DONE, false)

    // A SHOW decision is waiting for the UI's attemptShow/onShowDropped.
    // Guards against two rapid completions double-emitting.
    private var showInFlight = false

    private val _showEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Fires once per SHOW decision; collect in the UI (NavHost). */
    val showEvents: SharedFlow<Unit> = _showEvents.asSharedFlow()

    override fun onTaskCompleted(event: CompletionEvent) {
        handle(event)
    }

    /** One completion transition → one decision. See class KDoc for the rules. */
    fun handle(event: CompletionEvent): InterstitialDecision = synchronized(lock) {
        if (event.parentTaskId != null) return InterstitialDecision.SKIP_SUBTASK
        if (event.source == CompletionSource.CHAT ||
            event.source == CompletionSource.BACKGROUND
        ) {
            return InterstitialDecision.SKIP_SOURCE
        }
        val config = configProvider()
        if (!config.adsEnabled) return InterstitialDecision.SKIP_ADS_OFF
        if (isFirstSession) return InterstitialDecision.SKIP_FIRST_SESSION

        val frequency = config.frequency.coerceAtLeast(1)
        // Cap at the threshold so completions can never bank
        // multiple ads while a cap/gap/skip blocks the show.
        val count = (prefs.getInt(KEY_COUNT, 0) + 1).coerceAtMost(frequency)
        prefs.putInt(KEY_COUNT, count)
        if (count < frequency) return InterstitialDecision.COUNTED

        // Due. Every block below keeps the counter at the threshold.
        val now = clock()
        capGapBlock(config, now)?.let { return it }
        if (event.source == CompletionSource.UI_DETAIL) {
            // The detail sheet is open — never show over it. The
            // next non-detail counted completion shows instead;
            // pending expires when a new session starts.
            prefs.putBoolean(KEY_PENDING_DETAIL, true)
            return InterstitialDecision.DEFERRED_DETAIL
        }
        readyOrEmit(now)
    }

    /**
     * The day's first completed chat turn (engine hook, after the
     * reply executed) → one interstitial, same guards as a due
     * completion. Later turns never trigger; a blocked first turn
     * is not retried — the completion placement still applies.
     */
    fun onChatTurnCompleted(firstToday: Boolean): InterstitialDecision =
        synchronized(lock) {
            if (!firstToday) return InterstitialDecision.SKIP_NOT_FIRST_CHAT
            val config = configProvider()
            if (!config.adsEnabled) return InterstitialDecision.SKIP_ADS_OFF
            if (isFirstSession) return InterstitialDecision.SKIP_FIRST_SESSION
            val now = clock()
            capGapBlock(config, now)?.let { return it }
            readyOrEmit(now)
        }

    /** In-flight / session-cap / gap blocks shared by both placements. */
    private fun capGapBlock(
        config: AdsTriggerConfig,
        now: Long
    ): InterstitialDecision? {
        if (showInFlight) return InterstitialDecision.SKIP_SHOW_IN_FLIGHT
        if (!config.sessionCapRelaxed && prefs.getBoolean(KEY_SESSION_SHOWN, false)) {
            return InterstitialDecision.SKIP_SESSION_CAP
        }
        val lastShownAt = prefs.getLong(KEY_LAST_SHOWN_AT, 0L)
        if (lastShownAt > 0L && now - lastShownAt < GAP_MILLIS) {
            return InterstitialDecision.SKIP_GAP
        }
        return null
    }

    /** Ready ad → SHOW event; otherwise skip silently and reload. */
    private fun readyOrEmit(now: Long): InterstitialDecision {
        val loadedAt = gateway.loadedAtMillis()
        val stale = loadedAt != null && now - loadedAt > MAX_AD_AGE_MILLIS
        if (!gateway.isReady.value || stale) {
            // No ad (consent declined, still loading) or an expired
            // preload: skip silently, reload, retry next trigger.
            gateway.reload()
            return InterstitialDecision.SKIP_NOT_READY
        }
        showInFlight = true
        _showEvents.tryEmit(Unit)
        return InterstitialDecision.SHOW
    }

    /**
     * The UI's show attempt after the feedback delay. Bookkeeping
     * (counter reset, gap stamp, session cap) happens ONLY when the
     * gateway actually shows; a failed show keeps the counter at
     * the threshold for the next completion.
     */
    fun attemptShow(activity: Activity): Boolean = synchronized(lock) {
        if (!showInFlight) return false
        showInFlight = false
        val shown = gateway.show(activity)
        if (shown) {
            prefs.putInt(KEY_COUNT, 0)
            prefs.putLong(KEY_LAST_SHOWN_AT, clock())
            prefs.putBoolean(KEY_SESSION_SHOWN, true)
            prefs.putBoolean(KEY_PENDING_DETAIL, false)
        }
        shown
    }

    /**
     * The UI could not attempt the show (backgrounded / finishing
     * during the feedback delay). The counter stays at the
     * threshold; the next counted completion retries. Never show
     * on return-to-app — that reads as a launch ad.
     */
    fun onShowDropped() = synchronized(lock) {
        showInFlight = false
    }

    /**
     * Foreground return (MainActivity.onResume). A background gap
     * over 30 minutes — or no session yet — starts a new session:
     * the session cap clears and a pending detail defer expires.
     * Process death changes nothing: prefs survive, and a relaunch
     * inside 30 minutes resumes the same session, cap intact.
     */
    fun onForeground() = synchronized(lock) {
        val now = clock()
        val lastBackgroundAt = prefs.getLong(KEY_LAST_BACKGROUND_AT, 0L)
        val sessionId = prefs.getLong(KEY_SESSION_ID, 0L)
        if (sessionId == 0L || lastBackgroundAt == 0L ||
            now - lastBackgroundAt > SESSION_GAP_MILLIS
        ) {
            prefs.putLong(KEY_SESSION_ID, sessionId + 1)
            prefs.putBoolean(KEY_SESSION_SHOWN, false)
            prefs.putBoolean(KEY_PENDING_DETAIL, false)
        }
    }

    /**
     * Real backgrounding (MainActivity.onStop, not rotation). Stamps
     * the background time for the session gap and, the first time
     * only, ends the first-ever session.
     */
    fun onBackground() = synchronized(lock) {
        prefs.putLong(KEY_LAST_BACKGROUND_AT, clock())
        if (isFirstSession) {
            prefs.putBoolean(KEY_FIRST_SESSION_DONE, true)
        }
    }

    companion object {
        /** Cross-session minimum gap between interstitials (D4: hardcoded). */
        const val GAP_MILLIS = 4 * 60_000L

        /** Background gap that ends a foreground session. */
        const val SESSION_GAP_MILLIS = 30 * 60_000L

        /** Interstitials expire ~1 h after load; reload past this age. */
        const val MAX_AD_AGE_MILLIS = 50 * 60_000L

        private const val KEY_COUNT = "interstitial_count_since_ad"
        private const val KEY_SESSION_ID = "ads_session_id"
        private const val KEY_SESSION_SHOWN = "ads_session_shown"
        private const val KEY_LAST_BACKGROUND_AT = "ads_last_background_at"
        private const val KEY_LAST_SHOWN_AT = "ads_last_shown_at"
        private const val KEY_FIRST_SESSION_DONE = "ads_first_session_done"
        private const val KEY_PENDING_DETAIL = "ads_pending_detail"
    }
}
