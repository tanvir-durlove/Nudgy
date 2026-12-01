package com.nextgentool.nudgy.auth

import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Design fix 10 — the sign-in screen is the prototype's single
 * centred column (scr-signin): "Continue with Google" + "Continue
 * as guest", the guest footnote with "connect later", and a Terms
 * line whose "Privacy Policy" is a real link. No bottom sheet, no
 * "or" divider, no "Terms &".
 *
 * Render-only, same harness as SignInScreenLogoTest: the real
 * SignInScreen on a real AuthManager (no sign-in is attempted, no
 * button is clicked except the Privacy link, errorMessage is null).
 * Nodes are asserted with assertExists, never scrolled to (NO
 * performScrollTo — it hangs the test worker on this harness).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SignInScreenLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun setContent() {
        val authManager = AuthManager(ApplicationProvider.getApplicationContext())
        composeRule.setContent {
            NudgyTheme {
                SignInScreen(
                    authManager = authManager,
                    scope = rememberCoroutineScope(),
                    isLoading = false,
                    errorMessage = null,
                    onSignInSuccess = {}
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Continue with Google")
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `sign-in shows the prototype labels and none of the old copy`() {
        setContent()
        // Prototype labels (design fix 10, SI-2/5/6).
        composeRule.onNodeWithText("Continue with Google").assertIsDisplayed()
        composeRule.onNodeWithText("Continue as guest").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Guest data stays on this device. You can connect Google later in Settings."
        ).assertExists()
        composeRule.onNodeWithText("By continuing you agree to the").assertExists()
        composeRule.onNodeWithText("Privacy Policy").assertExists()
        // Old copy is gone: the old button label, the divider, the
        // "Terms &" line and the old footnote.
        composeRule.onNodeWithText("Sign in with Google").assertDoesNotExist()
        composeRule.onNodeWithText("Continue as Guest").assertDoesNotExist()
        // Exact match: the sub-copy contains "or" as a word, so a
        // substring search would match the live text, not the divider.
        composeRule.onNodeWithText("or", substring = false).assertDoesNotExist()
        composeRule.onNodeWithText("Terms & Privacy Policy").assertDoesNotExist()
        composeRule.onNodeWithText(
            "No sign-in needed — your data stays on this device"
        ).assertDoesNotExist()
    }

    @Test
    fun `privacy link opens the in-app privacy screen and back returns to sign-in`() {
        setContent()
        composeRule.onNodeWithTag("signin_privacy_link").performClick()
        composeRule.onNodeWithTag("privacy_screen").assertExists()
        composeRule.onNodeWithTag("privacy_back_button").performClick()
        composeRule.onNodeWithTag("privacy_screen").assertDoesNotExist()
        composeRule.onNodeWithText("Continue with Google").assertExists()
    }
}
