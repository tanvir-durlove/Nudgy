package com.nextgentool.nudgy.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Sprint 6-0 — the Settings preference store (foundation).
 *
 * Uses a test-only SharedPreferences file so the tests never touch
 * the real "nudgy_settings" file (which also holds the BYOK key).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsPreferencesTest {

    private lateinit var prefs: SharedPreferences
    private lateinit var store: SettingsPreferences

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        prefs = context.getSharedPreferences("test_s6_0_settings", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        store = SettingsPreferences(prefs)
    }

    @After
    fun tearDown() {
        prefs.edit().clear().commit()
    }

    @Test
    fun `defaults are light theme, English, onboarding not seen`() {
        assertEquals(SettingsPreferences.THEME_LIGHT, store.themeMode.value)
        assertEquals(SettingsPreferences.LANGUAGE_ENGLISH, store.language.value)
        assertFalse(store.hasSeenOnboarding.value)
    }

    @Test
    fun `setThemeMode persists and emits, and a rebuilt store reads it back`() {
        store.setThemeMode(SettingsPreferences.THEME_DARK)
        assertEquals(SettingsPreferences.THEME_DARK, store.themeMode.value)
        assertEquals(SettingsPreferences.THEME_DARK, prefs.getString("theme_mode", null))
        assertEquals(
            SettingsPreferences.THEME_DARK,
            SettingsPreferences(prefs).themeMode.value
        )
    }

    @Test
    fun `unknown theme mode falls back to light and persists light`() {
        store.setThemeMode("sepia")
        assertEquals(SettingsPreferences.THEME_LIGHT, store.themeMode.value)
        assertEquals(SettingsPreferences.THEME_LIGHT, prefs.getString("theme_mode", null))
    }

    @Test
    fun `setLanguage persists and emits`() {
        store.setLanguage(SettingsPreferences.LANGUAGE_BENGALI)
        assertEquals(SettingsPreferences.LANGUAGE_BENGALI, store.language.value)
        assertEquals(SettingsPreferences.LANGUAGE_BENGALI, prefs.getString("language", null))
        assertEquals(
            SettingsPreferences.LANGUAGE_BENGALI,
            SettingsPreferences(prefs).language.value
        )
    }

    @Test
    fun `voice language defaults to null when nothing is stored`() {
        assertNull(store.voiceLanguageCode.value)
    }

    @Test
    fun `setVoiceLanguage persists and emits, and a rebuilt store reads it back`() {
        store.setVoiceLanguage("bn-BD")
        assertEquals("bn-BD", store.voiceLanguageCode.value)
        assertEquals("bn-BD", prefs.getString("voice_language", null))
        assertEquals(
            "bn-BD",
            SettingsPreferences(prefs).voiceLanguageCode.value
        )
        store.setVoiceLanguage("en-US")
        assertEquals("en-US", store.voiceLanguageCode.value)
        assertEquals("en-US", prefs.getString("voice_language", null))
    }

    @Test
    fun `setHasSeenOnboarding persists and emits`() {
        store.setHasSeenOnboarding(true)
        assertTrue(store.hasSeenOnboarding.value)
        assertTrue(prefs.getBoolean("has_seen_onboarding", false))
        assertTrue(SettingsPreferences(prefs).hasSeenOnboarding.value)
    }

    // ---- Sprint 6-2 — the notification toggles (spec §2 Q8=(a)) ----

    @Test
    fun `notification toggles default ON (v1 initial state)`() {
        assertTrue(store.morningBriefEnabled.value)
        assertTrue(store.soundEnabled.value)
    }

    @Test
    fun `setMorningBriefEnabled persists and a rebuilt store reads it back`() {
        store.setMorningBriefEnabled(false)
        assertFalse(store.morningBriefEnabled.value)
        assertFalse(prefs.getBoolean("morning_brief_enabled", true))
        assertFalse(SettingsPreferences(prefs).morningBriefEnabled.value)

        store.setMorningBriefEnabled(true)
        assertTrue(SettingsPreferences(prefs).morningBriefEnabled.value)
    }

    @Test
    fun `setSoundEnabled persists and a rebuilt store reads it back`() {
        store.setSoundEnabled(false)
        assertFalse(store.soundEnabled.value)
        assertFalse(prefs.getBoolean("sound_enabled", true))
        assertFalse(SettingsPreferences(prefs).soundEnabled.value)

        store.setSoundEnabled(true)
        assertTrue(SettingsPreferences(prefs).soundEnabled.value)
    }

    // ---- Design fix 11 (SE-5) — the two new notification toggles ----

    @Test
    fun `task reminders and repeat toggles default ON`() {
        assertTrue(store.taskRemindersEnabled.value)
        assertTrue(store.repeatUntilDoneEnabled.value)
    }

    @Test
    fun `setTaskRemindersEnabled persists and a rebuilt store reads it back`() {
        store.setTaskRemindersEnabled(false)
        assertFalse(store.taskRemindersEnabled.value)
        assertFalse(prefs.getBoolean("task_reminders_enabled", true))
        assertFalse(SettingsPreferences(prefs).taskRemindersEnabled.value)

        store.setTaskRemindersEnabled(true)
        assertTrue(SettingsPreferences(prefs).taskRemindersEnabled.value)
    }

    @Test
    fun `setRepeatUntilDoneEnabled persists and a rebuilt store reads it back`() {
        store.setRepeatUntilDoneEnabled(false)
        assertFalse(store.repeatUntilDoneEnabled.value)
        assertFalse(prefs.getBoolean("repeat_until_done_enabled", true))
        assertFalse(SettingsPreferences(prefs).repeatUntilDoneEnabled.value)

        store.setRepeatUntilDoneEnabled(true)
        assertTrue(SettingsPreferences(prefs).repeatUntilDoneEnabled.value)
    }

    // ---- Sprint 6-6 (step 4a) — the app lock (spec §2 Q6=(a)) ----

    @Test
    fun `app lock defaults OFF (v1 had no lock)`() {
        assertFalse(store.appLockEnabled.value)
    }

    @Test
    fun `setAppLockEnabled persists and a rebuilt store reads it back`() {
        store.setAppLockEnabled(true)
        assertTrue(store.appLockEnabled.value)
        assertTrue(prefs.getBoolean("app_lock_enabled", false))
        assertTrue(SettingsPreferences(prefs).appLockEnabled.value)

        store.setAppLockEnabled(false)
        assertFalse(SettingsPreferences(prefs).appLockEnabled.value)
    }

    @Test
    fun `static app-lock reader matches the store (same key, same default)`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        // The static reader reads the real "nudgy_settings" file —
        // write then restore, so no other test's leftovers (and no
        // ordering) can affect the assertions.
        val realPrefs = context.getSharedPreferences(
            SettingsPreferences.PREFS_NAME, Context.MODE_PRIVATE
        )
        assertFalse(SettingsPreferences.isAppLockEnabled(context))
        realPrefs.edit().putBoolean("app_lock_enabled", true).commit()
        assertTrue(SettingsPreferences.isAppLockEnabled(context))
        realPrefs.edit().putBoolean("app_lock_enabled", false).commit()
        assertFalse(SettingsPreferences.isAppLockEnabled(context))
    }

    @Test
    fun `static readers match the store (same keys, same defaults)`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        // The static readers read the real "nudgy_settings" file, not
        // the test file — write then restore, so no other test's
        // leftovers (and no ordering) can affect the assertions.
        val realPrefs = context.getSharedPreferences(
            SettingsPreferences.PREFS_NAME, Context.MODE_PRIVATE
        )
        assertTrue(SettingsPreferences.isMorningBriefEnabled(context))
        assertTrue(SettingsPreferences.isSoundEnabled(context))
        assertTrue(SettingsPreferences.isTaskRemindersEnabled(context))
        assertTrue(SettingsPreferences.isRepeatUntilDoneEnabled(context))
        realPrefs.edit()
            .putBoolean("morning_brief_enabled", false)
            .putBoolean("sound_enabled", false)
            .putBoolean("task_reminders_enabled", false)
            .putBoolean("repeat_until_done_enabled", false)
            .commit()
        assertFalse(SettingsPreferences.isMorningBriefEnabled(context))
        assertFalse(SettingsPreferences.isSoundEnabled(context))
        assertFalse(SettingsPreferences.isTaskRemindersEnabled(context))
        assertFalse(SettingsPreferences.isRepeatUntilDoneEnabled(context))
        realPrefs.edit()
            .putBoolean("morning_brief_enabled", true)
            .putBoolean("sound_enabled", true)
            .putBoolean("task_reminders_enabled", true)
            .putBoolean("repeat_until_done_enabled", true)
            .commit()
    }
    // ---- Coach-mark tour (2026-12-24, spec §2 T1/T2/T3) ----

    @Test
    fun `fresh install owes the coach tour, even after onboarding`() {
        // setUp built the store on cleared prefs (onboarding unseen):
        // the eligibility marker is written at construction.
        assertFalse(store.hasSeenCoachTour.value)
        assertTrue(prefs.getBoolean("coach_tour_eligible", false))
        // Finishing onboarding then killing the app before first
        // Today: a rebuilt store must still owe the tour (T3/T4),
        // not mistake this user for an old one.
        store.setHasSeenOnboarding(true)
        assertFalse(SettingsPreferences(prefs).hasSeenCoachTour.value)
    }

    @Test
    fun `existing user updating never gets the coach tour`() {
        // Old install: onboarding seen long ago, no coach keys at
        // all. First store construction on the new version marks
        // the tour seen silently (T1 — new installs only).
        prefs.edit().clear()
            .putBoolean("has_seen_onboarding", true)
            .commit()
        val updated = SettingsPreferences(prefs)
        assertTrue(updated.hasSeenCoachTour.value)
        assertTrue(prefs.getBoolean("has_seen_coach_tour", false))
        assertTrue(SettingsPreferences(prefs).hasSeenCoachTour.value)
    }

    @Test
    fun `coach tour flag only moves on finish skip or replay`() {
        // Pending survives rebuilds until finish/skip writes true.
        assertFalse(SettingsPreferences(prefs).hasSeenCoachTour.value)
        store.setHasSeenCoachTour(true)
        assertTrue(store.hasSeenCoachTour.value)
        assertTrue(SettingsPreferences(prefs).hasSeenCoachTour.value)
        // Settings replay (T2) writes false; it stays pending
        // across launches until finished/skipped again.
        store.setHasSeenCoachTour(false)
        assertFalse(SettingsPreferences(prefs).hasSeenCoachTour.value)
    }
}
