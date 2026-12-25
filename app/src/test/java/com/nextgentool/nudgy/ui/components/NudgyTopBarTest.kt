package com.nextgentool.nudgy.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Design fix 1 — the prototype's persistent app bar (index.html:371-378):
 * logo mark + "Nudgy" brand name + status pill + search icon.
 *
 * The pill claims only what it can prove: it used to read "Synced"
 * whenever the network was up — false for a guest (nothing leaves
 * the device) and false after a failed sync. Now: guest → "On this
 * device" (online or not), signed-in online → "Online", signed-in
 * offline → "Offline". The inputs are plain parameters here
 * ([isOnline], [isGuest]) — the NetworkCallback observation and the
 * auth state live in NudgyApp/MainActivity, so this test drives
 * every state directly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NudgyTopBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun setTopBarContent(
        isOnline: Boolean,
        isGuest: Boolean = false,
        onSearchClick: () -> Unit = {}
    ) {
        composeRule.setContent {
            NudgyTheme {
                NudgyTopBar(
                    isOnline = isOnline,
                    isGuest = isGuest,
                    onSearchClick = onSearchClick
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `pill state - guest wins over network, signed-in follows network`() {
        assertEquals(
            TopBarPillState.ON_THIS_DEVICE,
            topBarPillState(isOnline = true, isGuest = true)
        )
        assertEquals(
            TopBarPillState.ON_THIS_DEVICE,
            topBarPillState(isOnline = false, isGuest = true)
        )
        assertEquals(
            TopBarPillState.ONLINE,
            topBarPillState(isOnline = true, isGuest = false)
        )
        assertEquals(
            TopBarPillState.OFFLINE,
            topBarPillState(isOnline = false, isGuest = false)
        )
    }

    @Test
    fun `online top bar shows logo, brand name, Online pill and search button`() {
        setTopBarContent(isOnline = true)

        composeRule.onNodeWithContentDescription("Nudgy logo").assertIsDisplayed()
        composeRule.onNodeWithText("Nudgy").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_pill").assertIsDisplayed()
        composeRule.onNodeWithText("Online").assertIsDisplayed()
        // The old false claim is gone in every state.
        composeRule.onNodeWithText("Synced").assertDoesNotExist()
        composeRule.onNodeWithTag("search_button").assertIsDisplayed()
    }

    @Test
    fun `offline top bar shows Offline pill and no Online or Synced text`() {
        setTopBarContent(isOnline = false)

        composeRule.onNodeWithTag("sync_pill").assertIsDisplayed()
        composeRule.onNodeWithText("Offline").assertIsDisplayed()
        composeRule.onNodeWithText("Online").assertDoesNotExist()
        composeRule.onNodeWithText("Synced").assertDoesNotExist()
    }

    @Test
    fun `guest top bar shows On this device even when online`() {
        setTopBarContent(isOnline = true, isGuest = true)

        composeRule.onNodeWithTag("sync_pill").assertIsDisplayed()
        composeRule.onNodeWithText("On this device").assertIsDisplayed()
        composeRule.onNodeWithText("Online").assertDoesNotExist()
        composeRule.onNodeWithText("Synced").assertDoesNotExist()
    }

    @Test
    fun `guest top bar shows On this device even when offline`() {
        setTopBarContent(isOnline = false, isGuest = true)

        composeRule.onNodeWithTag("sync_pill").assertIsDisplayed()
        composeRule.onNodeWithText("On this device").assertIsDisplayed()
        composeRule.onNodeWithText("Offline").assertDoesNotExist()
    }

    @Test
    fun `tapping the search icon fires onSearchClick`() {
        var searchClicked = false
        setTopBarContent(isOnline = true, onSearchClick = { searchClicked = true })

        composeRule.onNodeWithTag("search_button").performClick()
        assertTrue("tapping the search icon should fire onSearchClick", searchClicked)
    }

    @Test
    fun `search icon carries the Search content description`() {
        setTopBarContent(isOnline = true)

        composeRule.onNodeWithContentDescription("Search").assertIsDisplayed()
    }
}
