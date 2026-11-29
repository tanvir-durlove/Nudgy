package com.nextgentool.nudgy.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Design fix 1 — the prototype's persistent app bar (index.html:371-378):
 * logo mark + "Nudgy" brand name + sync pill + search icon.
 *
 * The sync pill is network online/offline (prototype JS
 * index.html:2219-2224): online shows "Synced" + teal dot, offline
 * shows "Offline" + coral dot. The pill state is a plain parameter
 * here ([isOnline]) — the NetworkCallback observation lives in
 * NudgyApp, so this test drives both states directly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NudgyTopBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun setTopBarContent(isOnline: Boolean, onSearchClick: () -> Unit = {}) {
        composeRule.setContent {
            NudgyTheme {
                NudgyTopBar(isOnline = isOnline, onSearchClick = onSearchClick)
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `online top bar shows logo, brand name, Synced pill and search button`() {
        setTopBarContent(isOnline = true)

        composeRule.onNodeWithContentDescription("Nudgy logo").assertIsDisplayed()
        composeRule.onNodeWithText("Nudgy").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_pill").assertIsDisplayed()
        composeRule.onNodeWithText("Synced").assertIsDisplayed()
        composeRule.onNodeWithTag("search_button").assertIsDisplayed()
    }

    @Test
    fun `offline top bar shows Offline pill and no Synced text`() {
        setTopBarContent(isOnline = false)

        composeRule.onNodeWithTag("sync_pill").assertIsDisplayed()
        composeRule.onNodeWithText("Offline").assertIsDisplayed()
        composeRule.onNodeWithText("Synced").assertDoesNotExist()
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
