package com.nextgentool.nudgy.ui.screens

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import com.nextgentool.nudgy.ui.navigation.NudgyRoute
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Step 5b (polish item 2) — the in-app Privacy Policy screen:
 * the full published policy (eleven sections) renders, the
 * last-updated line renders, the footer web link and the back
 * button fire their callbacks, and the route resolves.
 *
 * The screen is pure static content — no ViewModel, no Room —
 * so there is no test-hygiene burden here (no ViewModelStore,
 * no database).
 *
 * Sprint 7 — Privacy layout: the backbar + the per-section cards
 * are pinned here (backbar tag + title, and the first section's
 * published heading with the prototype summary's invented "25 MB"
 * claim absent — the §5 Q8 full-text guard). Harness rules, all
 * proven in this repo — do NOT "fix" them:
 * - NO performScrollTo(): it hangs the test worker on this harness
 *   (OnboardingScreenTest KDoc, runs 851/852). The screen is a
 *   plain Column with verticalScroll, so every section composes
 *   and assertExists works without scrolling.
 * - Rows are awaited with waitUntil, NOT waitForIdle() (the
 *   SearchScreenTest pattern).
 * - The NavHost wiring (Settings row tap → this route) is NOT
 *   covered here: the real NavHost cannot be rendered in a unit
 *   test (no Hilt test infra in this repo) — it is verified by
 *   reading + CI compile, same as the Search entry (2d) and the
 *   widget tap (3d). The route-resolution assertion below is the
 *   part that IS testable: the route must be in NudgyRoute.all
 *   or fromRoute falls back to Today.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PrivacyPolicyScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun setContent(
        onBackClick: () -> Unit = {},
        onWebClick: () -> Unit = {},
    ) {
        composeRule.setContent {
            NudgyTheme {
                PrivacyPolicyScreen(
                    onBackClick = onBackClick,
                    onWebClick = onWebClick,
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("privacy_section_1")
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `all eleven sections render with their headings`() {
        setContent()
        (1..PRIVACY_POLICY_SECTIONS.size).forEach { index ->
            composeRule.onNodeWithTag("privacy_section_$index").assertExists()
        }
        assertEquals(11, PRIVACY_POLICY_SECTIONS.size)
    }

    /**
     * Design fix 27 (P-1/P-2) — the cards carry their own tags:
     * intro card, each section card, and the web-link card. The
     * dp values (18dp inner padding, 14dp gaps) have no semantics
     * property, so they are verified by diff review (OB-4 precedent);
     * these tests lock in the card structure the tags mark.
     * Cards sit below the fold in the scrollable Column, so
     * assertExists (not assertIsDisplayed) — no performScrollTo,
     * it hangs this harness.
     */
    @Test
    fun `intro section and web-link cards render with their card tags`() {
        setContent()
        composeRule.onNodeWithTag("privacy_intro_card").assertExists()
        composeRule.onNodeWithTag("privacy_section_card_1").assertExists()
        composeRule.onNodeWithTag("privacy_section_card_11").assertExists()
        composeRule.onNodeWithTag("privacy_web_link_card").assertExists()
    }

    @Test
    fun `all eleven section cards render`() {
        setContent()
        (1..PRIVACY_POLICY_SECTIONS.size).forEach { index ->
            composeRule.onNodeWithTag("privacy_section_card_$index").assertExists()
        }
    }

    /**
     * Sprint 7 — the backbar (prototype scr-privacy): back + the
     * "Privacy Policy" title, no TopAppBar.
     */
    @Test
    fun `backbar shows the prototype title`() {
        setContent()
        composeRule.onNodeWithTag("privacy_backbar").assertExists()
        composeRule.onNodeWithText("Privacy Policy").assertExists()
    }

    /**
     * Sprint 7 — the screen shows the FULL published policy, not
     * the prototype's short summary: the first section carries its
     * published heading, and the summary's invented "25 MB"
     * attachments claim appears nowhere (§5 Q8, banked decision).
     */
    @Test
    fun `first section shows the full published heading not the prototype summary`() {
        setContent()
        composeRule.onNodeWithText("1. Data stored on your device").assertExists()
        composeRule.onNodeWithText("25 MB", substring = true).assertDoesNotExist()
    }

    @Test
    fun `last updated line and header render`() {
        setContent()
        composeRule.onNodeWithTag("privacy_updated").assertExists()
        composeRule.onNodeWithTag("privacy_header").assertExists()
    }

    /**
     * 2026-12-24 privacy rollout — the in-app copy tracks the
     * published policy: new date, and §5 states the Cloudflare
     * chat service, what is sent, and that messages are not
     * stored. Content pins, not layout.
     */
    @Test
    fun `policy date and chat-service disclosure are current`() {
        assertEquals("December 24, 2026", PRIVACY_POLICY_LAST_UPDATED)
        val section5 = PRIVACY_POLICY_SECTIONS[4].paragraphs.joinToString("\n")
        assertTrue(section5.contains("exactly this is sent"))
        assertTrue(section5.contains("Cloudflare"))
        assertTrue(section5.contains("Your messages are not stored"))
        assertTrue(section5.contains("90 days"))
        assertTrue(section5.contains("7 days"))
        val section1 = PRIVACY_POLICY_SECTIONS[0].paragraphs.joinToString("\n")
        assertTrue(section1.contains("Cloudflare"))
        assertTrue(section1.contains("guests' chat is handled entirely on the device"))
    }

    @Test
    fun `web link row fires its callback`() {
        // The footer row sits below the fold in the scrollable
        // Column, so a coordinate-based performClick cannot reach
        // it (the click lands outside the viewport); performScrollTo
        // hangs the test worker on this harness (OnboardingScreenTest
        // KDoc, runs 851/852). The semantics OnClick action invokes
        // the row's clickable directly, no coordinates involved.
        // (PR run 45622471005 failed exactly this test with
        // performClick; the row itself was fine.)
        var webClicked = false
        setContent(onWebClick = { webClicked = true })
        composeRule.onNodeWithTag("privacy_web_link")
            .performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(webClicked)
    }

    @Test
    fun `back button fires onBackClick`() {
        var backClicked = false
        setContent(onBackClick = { backClicked = true })
        composeRule.onNodeWithTag("privacy_back_button").performClick()
        assertTrue(backClicked)
    }

    @Test
    fun `privacy route resolves in NudgyRoute all`() {
        assertTrue(NudgyRoute.all.contains(NudgyRoute.PrivacyPolicy))
        assertEquals(NudgyRoute.PrivacyPolicy, NudgyRoute.fromRoute("privacy_policy"))
    }
}
