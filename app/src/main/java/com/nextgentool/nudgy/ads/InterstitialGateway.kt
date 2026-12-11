package com.nextgentool.nudgy.ads

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.flow.StateFlow

/**
 * Ads placement — where a task completion came from. Only foreground
 * UI completions count toward the interstitial counter; chat/voice
 * and background (notification action) completions neither show nor
 * count (an ad over a chat reply, or a surprise ad on the next
 * in-app completion, breaks the placement rules in spirit).
 */
enum class CompletionSource {
    /** Today / Tasks / Matrix / Board checkbox, group list checkbox. */
    UI_LIST,

    /** Task detail sheet / group detail sheet "Mark done" (sheet open). */
    UI_DETAIL,

    /** Board drag into Done. */
    UI_BOARD,

    /** Chat/voice "mark X done". Never counts. */
    CHAT,

    /** Notification "Mark done" action. Never counts. */
    BACKGROUND
}

/**
 * One real not-done → done transition, emitted by the repositories
 * after their write. Group tasks count exactly like personal tasks
 * (PO decision D2, amended); subtasks never count.
 */
data class CompletionEvent(
    val source: CompletionSource,
    val groupId: String? = null,
    val parentTaskId: String? = null
)

/**
 * The repository → ads seam. Optional constructor parameter with a
 * [NoOp] default (the WidgetRefresher precedent) so frozen call
 * sites (ReminderReceiver, tests) keep compiling untouched; Hilt
 * supplies the [InterstitialTrigger] in production.
 */
interface CompletionListener {
    fun onTaskCompleted(event: CompletionEvent)

    object NoOp : CompletionListener {
        override fun onTaskCompleted(event: CompletionEvent) = Unit
    }
}

/**
 * The interstitial show seam, mirroring [RewardedAdGateway]: the
 * production implementation delegates to the [NudgyAds] singleton;
 * tests pass a fake — no AdMob SDK in unit tests.
 */
interface InterstitialGateway {
    /** True when an interstitial is preloaded and ready to show. */
    val isReady: StateFlow<Boolean>

    /** When the preloaded ad finished loading (epoch millis), or null. */
    fun loadedAtMillis(): Long?

    /** Shows the preloaded interstitial. True when shown. */
    fun show(activity: Activity): Boolean

    /** (Re)loads with the last fed unit id; no-op when none was fed. */
    fun reload()
}

/** Production [InterstitialGateway]: the [NudgyAds] singleton. */
class NudgyAdsInterstitialGateway(
    private val context: Context
) : InterstitialGateway {
    override val isReady: StateFlow<Boolean> = NudgyAds.interstitialReady

    override fun loadedAtMillis(): Long? = NudgyAds.interstitialLoadedAtMillis()

    override fun show(activity: Activity): Boolean =
        NudgyAds.showInterstitial(activity)

    override fun reload() {
        NudgyAds.reloadInterstitial(context)
    }
}
