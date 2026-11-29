package com.nextgentool.nudgy.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Probe — the top bar's brand mark (approved logo: one tilted coral
 * bar + two upright teal bars, no cream circle).
 *
 * Design fix 1 rewrote the top bar to the prototype's app bar
 * (index.html:371-378): the mark sits next to the "Nudgy" brand name
 * (index.html:373, `.brandname`), so the wordmark IS shown now. The
 * old assertion ("no plain-text wordmark") belonged to the deleted
 * mascot top bar and contradicted the prototype — it was flipped,
 * not dropped: the mark and the wordmark are both asserted here.
 *
 * NOTE: the sign-in screen renders NudgyLogoMark directly (not the
 * top bar) — MainActivity shows SignInScreen with no top bar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NudgyLogoMarkTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `top bar shows the logo mark and the Nudgy wordmark`() {
        composeRule.setContent {
            NudgyTheme {
                NudgyTopBar(isOnline = true, onSearchClick = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Nudgy logo").assertIsDisplayed()
        composeRule.onNodeWithText("Nudgy").assertIsDisplayed()
    }
}
