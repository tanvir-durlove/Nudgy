package com.nextgentool.nudgy.ui.screens

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Design Batch 3 — Settings regrouped into the prototype's
 * structure: profile card + six titled group cards (General,
 * Notifications, Language, Connected & AI, Security & data,
 * About) with hairline dividers, guest sign-in pill, Delete
 * block and footer. The 15 section headers are gone; every
 * `settings_row_<slug>` tag survives, and the Weekly review row
 * (Sprint 4-4) keeps `settings_weekly_review`. Simplification S3
 * removed the Statistics row (the Today hero ring is Stats' only
 * entry), so its tag must be absent.
 *
 * The waitForIdle() IS the blink guard (S5 fix round): an infinite
 * transition keeps the test clock busy, so reintroducing a shimmer
 * here stalls the test instead of shipping a blinking screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ShellScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `settings shell renders the six group titles and every row, with no placeholder rows`() {
        composeRule.setContent {
            NudgyTheme { SettingsShell() }
        }
        composeRule.waitForIdle()
        // No placeholder rows anywhere on the Settings screen.
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("settings_placeholder_row")
                .fetchSemanticsNodes().size
        )
        // One title per prototype group, in order.
        val groups = listOf(
            "general",
            "notifications",
            "language",
            "connected_ai",
            "security_data",
            "about"
        )
        for (group in groups) {
            assertEquals(
                1,
                composeRule.onAllNodesWithTag("settings_group_$group")
                    .fetchSemanticsNodes().size
            )
        }
        // Every row tag from the card-per-row layout survives the
        // regrouping (guest state: sign-in pill present, no
        // sign-out block).
        val rows = listOf(
            "profile",
            "sign_in",
            "widget",
            "memories",
            "notifications",
            "language",
            "calendar",
            "gemini_key",
            "app_lock",
            "data",
            "privacy",
            "help_feedback",
            "onboarding",
            "delete_account"
        )
        for (slug in rows) {
            assertEquals(
                1,
                composeRule.onAllNodesWithTag("settings_row_$slug")
                    .fetchSemanticsNodes().size
            )
        }
        // Simplification S3: no Statistics row in Settings.
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("settings_row_statistics")
                .fetchSemanticsNodes().size
        )
        // The Weekly review row (Sprint 4-4) keeps its historical
        // tag inside the General group.
        assertEquals(
            1,
            composeRule.onAllNodesWithTag("settings_weekly_review")
                .fetchSemanticsNodes().size
        )
        // Guests never see the sign-out block.
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("settings_sign_out_button")
                .fetchSemanticsNodes().size
        )
    }
}
