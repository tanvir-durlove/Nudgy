package com.nextgentool.nudgy.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Chat UX PR-1 (U8) — the ONE owner of the server cap snapshot.
 *
 * Before this, ChatViewModel and QuickAddViewModel each kept their
 * own copy: a turn spent in Quick Add left Chat showing the old
 * number (5 while the server said 2). Now both ViewModels read
 * and write this singleton [StateFlow], so every surface shows
 * the same server snapshot the moment any turn lands. The number
 * is always a server snapshot (turn/claim/fetch response), never
 * a local count (Batch 3 §4.1).
 *
 * The generation counter is the cross-surface stale-fetch guard:
 * a cap fetch captures [currentGeneration] before it starts and
 * applies through [updateIfCurrent]; any newer snapshot (a turn
 * on either surface, a claim, an account-flip [clear]) bumps the
 * generation and the stale fetch drops its result instead of
 * overwriting fresher truth.
 */
@Singleton
class ServerCapHolder @Inject constructor() {

    private val lock = Any()

    private val _cap = MutableStateFlow<ProxyCap?>(null)

    /** The latest server cap snapshot; null until first fetch/turn. */
    val cap: StateFlow<ProxyCap?> = _cap.asStateFlow()

    private var generation: Int = 0

    /** Snapshot generation, for [updateIfCurrent] fetch guards. */
    fun currentGeneration(): Int = synchronized(lock) { generation }

    /**
     * A turn/claim snapshot lands. Monotonic guard (CodeRabbit
     * PR #274): two surfaces can run turns concurrently, and the
     * earlier-committed turn may publish after the later one —
     * its snapshot has a lower used/granted count and must not
     * overwrite the fresher number on both surfaces. A rewarded
     * claim (granted up, used unchanged) still lands. The one
     * legitimate regression, day rollover, reconciles through
     * the authoritative fetch ([updateIfCurrent]) on Chat entry.
     */
    fun update(cap: ProxyCap) {
        synchronized(lock) {
            val current = _cap.value
            if (current != null &&
                (cap.used < current.used ||
                    cap.rewardedGranted < current.rewardedGranted)
            ) {
                return
            }
            generation++
            _cap.value = cap
        }
    }

    /**
     * Applies a fetched snapshot only when nothing newer landed
     * since the fetch started ([generationAtFetchStart] still
     * current). Returns whether it applied.
     */
    fun updateIfCurrent(generationAtFetchStart: Int, cap: ProxyCap): Boolean =
        synchronized(lock) {
            if (generation != generationAtFetchStart) {
                false
            } else {
                generation++
                _cap.value = cap
                true
            }
        }

    /**
     * Account flip / flag off: the previous account's snapshot
     * must never show for the next one. A no-op when already
     * empty — both ViewModels clear on the same flip, and the
     * second clear must not invalidate the new account's cap
     * fetch that the first clear's owner already started (the
     * ViewModels' own account-generation guards drop in-flight
     * results from the previous account).
     */
    fun clear() {
        synchronized(lock) {
            if (_cap.value == null) return
            generation++
            _cap.value = null
        }
    }
}
