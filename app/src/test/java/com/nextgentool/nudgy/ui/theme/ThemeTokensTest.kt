package com.nextgentool.nudgy.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Theme teal fix 2026-11-28 (Tanvir, prototype-verified): the app's
 * primary color is TEAL #0F766E, never coral. The prototype's UI has
 * no coral at all — coral lives only in the logo mark, the
 * high-priority dot, the offline sync dot and the calendar event dot.
 *
 * This is deliberately a PLAIN JUnit class — no Robolectric runner,
 * no compose rule. These tests are pure value assertions on the
 * theme tokens; they pin the approved values so a future edit cannot
 * silently re-introduce the coral primary (the bug this fix removes
 * survived because only DarkPaletteTest pinned one palette value).
 */
class ThemeTokensTest {

    @Test
    fun `primary is teal not coral`() {
        assertEquals(Color(0xFF0F766E), NudgyPrimary)
        // The old coral primary, darkened coral and light coral must
        // not come back as the primary.
        assertEquals(Color(0xFF5EEAD4), NudgyPrimaryLight)
    }

    @Test
    fun `border tokens are the prototype line color`() {
        assertEquals(Color(0xFFE5EAE8), NudgyBorder)
        assertEquals(Color(0xFFE5EAE8), NudgyCardBorder)
    }

    @Test
    fun `dim token is the prototype muted color`() {
        // Placeholders and dim text only — never body text (2.56:1
        // on white).
        assertEquals(Color(0xFF94A3B8), NudgyDim)
    }

    @Test
    fun `dark theme teal tokens are the light teal values`() {
        // Dark primary must be light teal: teal #0F766E on the dark
        // background is only 3.04:1, while #5EEAD4 is 11.24:1.
        assertEquals(Color(0xFF5EEAD4), NudgyTealBright)
        assertEquals(Color(0xFF0B3B36), NudgyTealContainerDark)
    }

    @Test
    fun `light palette accent and pressed colors are teal`() {
        val light = nudgyPaletteFor(false)
        assertEquals(Color(0xFF0F766E), light.accent)
        assertEquals(Color(0xFF0B5E57), light.primaryDark)
    }

    @Test
    fun `dark palette accent and pressed colors are light teal`() {
        val dark = nudgyPaletteFor(true)
        assertEquals(Color(0xFF5EEAD4), dark.accent)
        assertEquals(Color(0xFF5EEAD4), dark.primaryDark)
    }

    @Test
    fun `spacing tokens are the prototype values`() {
        assertEquals(18.dp, NudgyTokens.screenPadding)
        // Design fix card-shadow: flat cards (0dp). The prototype's
        // --shadow is only 4%/6% alpha, and M3 elevation renders a
        // thick grey halo on a device — the 4dp value (PR #167) was
        // wrong; the 1px border does the separation instead.
        assertEquals(0.dp, NudgyTokens.cardElevation)
        assertEquals(RoundedCornerShape(22.dp), NudgyTokens.cardRadius)
        assertEquals(RoundedCornerShape(16.dp), NudgyTokens.fieldRadius)
    }
}
