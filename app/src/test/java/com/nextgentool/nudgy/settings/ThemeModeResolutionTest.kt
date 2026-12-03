package com.nextgentool.nudgy.settings

import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Sprint 6-0 — the theme-mode resolution rule (v1, origin/main
 * MainActivity.kt:237). Pure: no Robolectric, plain JUnit.
 *
 * Dark-lock (2026-12-03, Tanvir's decision): the app is light-only
 * until a designed dark theme ships, so every mode resolves to
 * light — the old "dark is always dark" / "system follows the
 * system" assertions are converted, not deleted: the rule itself
 * changed, and these tests lock the new rule in.
 */
class ThemeModeResolutionTest {

    @Test
    fun `light is never dark`() {
        assertFalse(SettingsPreferences.resolveDarkTheme("light", true))
        assertFalse(SettingsPreferences.resolveDarkTheme("light", false))
    }

    @Test
    fun `dark is locked to light`() {
        assertFalse(SettingsPreferences.resolveDarkTheme("dark", true))
        assertFalse(SettingsPreferences.resolveDarkTheme("dark", false))
    }

    @Test
    fun `system is locked to light even on a dark system`() {
        assertFalse(SettingsPreferences.resolveDarkTheme("system", true))
        assertFalse(SettingsPreferences.resolveDarkTheme("system", false))
    }

    @Test
    fun `unknown mode is locked to light`() {
        assertFalse(SettingsPreferences.resolveDarkTheme("sepia", true))
        assertFalse(SettingsPreferences.resolveDarkTheme("sepia", false))
    }

    @Test
    fun `empty mode is locked to light`() {
        assertFalse(SettingsPreferences.resolveDarkTheme("", true))
        assertFalse(SettingsPreferences.resolveDarkTheme("", false))
    }
}
