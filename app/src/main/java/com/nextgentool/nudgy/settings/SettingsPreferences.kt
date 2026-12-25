package com.nextgentool.nudgy.settings

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Sprint 6-0 — the Settings preference store (foundation).
 *
 * All Sprint 6 settings live in the v1 SharedPreferences file
 * "nudgy_settings" (v1 MainActivity/YourNudgySheet precedent — the
 * BYOK key already lives there in the rebuild, GeminiClient.kt:74).
 * Each value is a StateFlow seeded from the prefs at construction,
 * so a write in S6-2's Appearance/language UI recomposes every
 * collector (MainActivity → NudgyApp → NudgyTheme) with no restart.
 *
 * What this sub-PR wires: theme_mode read at app start (S6-2 adds
 * the Appearance UI). What it only exposes: the language preference
 * (English default; S6-2 adds the Bengali strings + UI) and the
 * onboarding flag (S6-3 reads it to show the tutorial once).
 *
 * Sprint 6-2 — the notification toggles (spec §2 Q8=(a)): v1's
 * "Notification Preferences" dialog had exactly two Switches
 * ("Morning Brief Alert" + "Sound & Haptics") but NEITHER was
 * persisted — both were `remember { mutableStateOf(true) }` only,
 * resetting to ON every time the sheet opened. Here both persist
 * in the same "nudgy_settings" file, default ON (v1's initial
 * state). The Morning Brief worker and the reminder notification
 * path read them through the static readers below (a receiver /
 * worker has only a Context, not the @Singleton store).
 */
class SettingsPreferences(private val prefs: SharedPreferences) {

    // Dark-lock (2026-12-03, Tanvir's decision): the dark theme is
    // withdrawn until a designed dark theme ships — the app is
    // light-only. A stored value outside the known set (e.g. written
    // by hand or an older build) normalizes to "light" — the flow
    // never carries an invalid mode. Stored "dark"/"system" values
    // are kept as-is (no migration); resolveDarkTheme maps every
    // mode to light, so old installs go light silently.
    private val _themeMode = MutableStateFlow(
        prefs.getString(KEY_THEME_MODE, THEME_LIGHT)?.takeIf { it in THEME_MODES }
            ?: THEME_LIGHT
    )

    /** "system" | "light" | "dark" — v1 key "theme_mode", default "light" (dark-locked). */
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _language = MutableStateFlow(
        prefs.getString(KEY_LANGUAGE, LANGUAGE_ENGLISH) ?: LANGUAGE_ENGLISH
    )

    /** "en" default; "bn" when S6-2 wires the Bengali setting. */
    val language: StateFlow<String> = _language.asStateFlow()

    private val _voiceLanguageCode = MutableStateFlow(
        prefs.getString(KEY_VOICE_LANGUAGE, null)
    )

    /**
     * A10 — the voice toggle's stored choice ("en-US" / "bn-BD"), or
     * null until the user flips the toggle once. The ChatViewModel
     * reads it at construction: a stored choice wins; with nothing
     * stored the app language decides the default (Bengali UI ->
     * Bengali voice). The store itself does not default it — a null
     * here must stay distinguishable from an explicit choice.
     */
    val voiceLanguageCode: StateFlow<String?> = _voiceLanguageCode.asStateFlow()

    private val _hasSeenOnboarding = MutableStateFlow(
        prefs.getBoolean(KEY_HAS_SEEN_ONBOARDING, false)
    )

    /** False until the S6-3 tutorial is shown once. */
    val hasSeenOnboarding: StateFlow<Boolean> = _hasSeenOnboarding.asStateFlow()

    // Coach-mark tour (2026-12-24, spec §2 T1): only a NEW install
    // gets the tour. The store is first built in MainActivity before
    // any gate renders, so at construction the two cases are still
    // distinguishable: onboarding already seen + no coach keys at
    // all means an existing user updating to this version — mark the
    // tour seen silently, they never get it. Onboarding not yet seen
    // means a fresh install — write the eligibility marker NOW, so
    // killing the app after finishing onboarding (before sign-in /
    // first Today) still leaves the tour pending on the next launch
    // instead of looking like an old user. The flag itself is only
    // set true on tour finish/skip (T3), and Settings replay sets it
    // false again (T2) — presence of the key then keeps it pending.
    private val _hasSeenCoachTour = MutableStateFlow(
        when {
            prefs.contains(KEY_HAS_SEEN_COACH_TOUR) ->
                prefs.getBoolean(KEY_HAS_SEEN_COACH_TOUR, true)
            prefs.contains(KEY_COACH_TOUR_ELIGIBLE) -> false
            _hasSeenOnboarding.value -> {
                prefs.edit().putBoolean(KEY_HAS_SEEN_COACH_TOUR, true).apply()
                true
            }
            else -> {
                prefs.edit().putBoolean(KEY_COACH_TOUR_ELIGIBLE, true).apply()
                false
            }
        }
    )

    /** False while the first-run coach-mark tour is still owed. */
    val hasSeenCoachTour: StateFlow<Boolean> = _hasSeenCoachTour.asStateFlow()

    private val _hasSeenChatTip = MutableStateFlow(
        prefs.getBoolean(KEY_HAS_SEEN_CHAT_TIP, false)
    )

    /**
     * Chat fix (2026-12-03) — the Chat Tip bubble is a one-time
     * onboarding hint: false until the Tip has been shown once on
     * the Chat screen, then true forever (a reinstall / data-clear
     * resets it, so a fresh install sees the Tip once again).
     */
    val hasSeenChatTip: StateFlow<Boolean> = _hasSeenChatTip.asStateFlow()

    private val _morningBriefEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_MORNING_BRIEF, true)
    )

    /** Sprint 6-2 — the 8:00 AM daily summary. Default ON (v1's initial state). */
    val morningBriefEnabled: StateFlow<Boolean> = _morningBriefEnabled.asStateFlow()

    private val _soundEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_SOUND_ENABLED, true)
    )

    /** Sprint 6-2 — reminder sound + vibration. Default ON (v1's initial state). */
    val soundEnabled: StateFlow<Boolean> = _soundEnabled.asStateFlow()

    private val _taskRemindersEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_TASK_REMINDERS, true)
    )

    /**
     * Design fix 11 (SE-5) — the "Task reminders" toggle. Default ON
     * (the app has always reminded 2h before due); OFF suppresses
     * due-reminder posts in ReminderReceiver (the repeat chain stops
     * with them — no fire, no next fire). Pomodoro end signals are
     * untouched: they are focus sessions, not task reminders.
     */
    val taskRemindersEnabled: StateFlow<Boolean> = _taskRemindersEnabled.asStateFlow()

    private val _repeatUntilDoneEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_REPEAT_UNTIL_DONE, true)
    )

    /**
     * Design fix 11 (SE-5) — the "Repeat until done" toggle. Default
     * ON (the per-task repeat interval has always re-fired until the
     * task is done); OFF stops ReminderReceiver scheduling the next
     * repeat fire, even when a task carries a repeat interval.
     */
    val repeatUntilDoneEnabled: StateFlow<Boolean> = _repeatUntilDoneEnabled.asStateFlow()

    private val _appLockEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_APP_LOCK_ENABLED, false)
    )

    /**
     * Sprint 6-6 (step 4a) — the optional app lock (spec §2 Q6=(a),
     * §8). Default OFF (v1 had no lock at all — SILENT). When ON,
     * MainActivity shows the system BiometricPrompt on launch and
     * on every return from background; the Settings toggle itself
     * (step 4d) is the only writer besides this setter.
     */
    val appLockEnabled: StateFlow<Boolean> = _appLockEnabled.asStateFlow()

    fun setMorningBriefEnabled(enabled: Boolean) {
        if (enabled == _morningBriefEnabled.value) return
        _morningBriefEnabled.value = enabled
        prefs.edit().putBoolean(KEY_MORNING_BRIEF, enabled).apply()
    }

    fun setSoundEnabled(enabled: Boolean) {
        if (enabled == _soundEnabled.value) return
        _soundEnabled.value = enabled
        prefs.edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply()
    }

    fun setTaskRemindersEnabled(enabled: Boolean) {
        if (enabled == _taskRemindersEnabled.value) return
        _taskRemindersEnabled.value = enabled
        prefs.edit().putBoolean(KEY_TASK_REMINDERS, enabled).apply()
    }

    fun setRepeatUntilDoneEnabled(enabled: Boolean) {
        if (enabled == _repeatUntilDoneEnabled.value) return
        _repeatUntilDoneEnabled.value = enabled
        prefs.edit().putBoolean(KEY_REPEAT_UNTIL_DONE, enabled).apply()
    }

    fun setAppLockEnabled(enabled: Boolean) {
        if (enabled == _appLockEnabled.value) return
        _appLockEnabled.value = enabled
        prefs.edit().putBoolean(KEY_APP_LOCK_ENABLED, enabled).apply()
    }

    /**
     * Unknown values fall back to "system" (never a crash, never
     * stuck dark/light). The normalized value is always persisted —
     * no early return: setting "sepia" while already on "system"
     * must still write "system", so the stored value is the
     * effective value.
     */
    fun setThemeMode(mode: String) {
        val clean = if (mode in THEME_MODES) mode else THEME_LIGHT
        _themeMode.value = clean
        prefs.edit().putString(KEY_THEME_MODE, clean).apply()
    }

    fun setLanguage(code: String) {
        if (code == _language.value) return
        _language.value = code
        prefs.edit().putString(KEY_LANGUAGE, code).apply()
    }

    fun setVoiceLanguage(code: String) {
        if (code == _voiceLanguageCode.value) return
        _voiceLanguageCode.value = code
        prefs.edit().putString(KEY_VOICE_LANGUAGE, code).apply()
    }

    fun setHasSeenOnboarding(seen: Boolean) {
        if (seen == _hasSeenOnboarding.value) return
        _hasSeenOnboarding.value = seen
        prefs.edit().putBoolean(KEY_HAS_SEEN_ONBOARDING, seen).apply()
    }

    fun setHasSeenCoachTour(seen: Boolean) {
        // Always persist (no early return): Settings replay writes
        // false over an already-false flow in edge cases, and the
        // key's presence is what keeps a pending tour pending
        // across launches (see the eligibility note above).
        _hasSeenCoachTour.value = seen
        prefs.edit().putBoolean(KEY_HAS_SEEN_COACH_TOUR, seen).apply()
    }

    fun setHasSeenChatTip(seen: Boolean) {
        if (seen == _hasSeenChatTip.value) return
        _hasSeenChatTip.value = seen
        prefs.edit().putBoolean(KEY_HAS_SEEN_CHAT_TIP, seen).apply()
    }

    companion object {
        const val PREFS_NAME = "nudgy_settings"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_LANGUAGE = "language"
        const val KEY_VOICE_LANGUAGE = "voice_language"
        const val KEY_HAS_SEEN_ONBOARDING = "has_seen_onboarding"
        const val KEY_HAS_SEEN_CHAT_TIP = "has_seen_chat_tip"
        const val KEY_HAS_SEEN_COACH_TOUR = "has_seen_coach_tour"
        const val KEY_COACH_TOUR_ELIGIBLE = "coach_tour_eligible"
        const val KEY_MORNING_BRIEF = "morning_brief_enabled"
        const val KEY_SOUND_ENABLED = "sound_enabled"
        const val KEY_TASK_REMINDERS = "task_reminders_enabled"
        const val KEY_REPEAT_UNTIL_DONE = "repeat_until_done_enabled"
        const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"

        /**
         * Static readers for Context-only callers (ReminderReceiver,
         * MorningBriefWorker): the same keys, the same defaults —
         * never a second source of truth.
         */
        fun isMorningBriefEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_MORNING_BRIEF, true)

        fun isSoundEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_SOUND_ENABLED, true)

        fun isTaskRemindersEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_TASK_REMINDERS, true)

        fun isRepeatUntilDoneEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_REPEAT_UNTIL_DONE, true)

        fun isAppLockEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_APP_LOCK_ENABLED, false)

        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"
        val THEME_MODES: Set<String> = setOf(THEME_SYSTEM, THEME_LIGHT, THEME_DARK)

        const val LANGUAGE_ENGLISH = "en"
        const val LANGUAGE_BENGALI = "bn"

        fun from(context: Context): SettingsPreferences =
            SettingsPreferences(
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            )

        /**
         * Dark-lock (2026-12-03, Tanvir's decision): the app is
         * light-only until a designed dark theme ships, so this
         * always returns false — "dark" and "system" (even on a
         * system-dark phone) resolve to light, as does any unknown
         * mode. The stored mode is preserved untouched, so the
         * preference can come back with a real dark theme. Pure —
         * unit-tested without Robolectric.
         */
        fun resolveDarkTheme(themeMode: String, isSystemDark: Boolean): Boolean = false
    }
}
