package com.nextgentool.nudgy.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.ui.components.TagColorPalette
import com.nextgentool.nudgy.ui.components.colorFromHex
import com.nextgentool.nudgy.ui.components.priorityDotColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun `light scheme slots are prototype palette with no coral`() {
        val scheme = nudgyColorScheme(darkTheme = false)
        assertEquals(Color(0xFF0F766E), scheme.primary)
        assertEquals(Color.White, scheme.onPrimary)
        assertEquals(Color(0xFFE6F4F1), scheme.primaryContainer)
        assertEquals(Color(0xFF0B5E57), scheme.onPrimaryContainer)
        assertEquals(Color(0xFF5EEAD4), scheme.inversePrimary)
        assertEquals(Color(0xFF475569), scheme.secondary)
        assertEquals(Color(0xFFFFF1E8), scheme.tertiary)
        assertEquals(Color(0xFFF4F6F5), scheme.background)
        assertEquals(Color(0xFF111827), scheme.onBackground)
        assertEquals(Color.White, scheme.surface)
        assertEquals(Color.White, scheme.surfaceTint)
        assertEquals(Color(0xFF111827), scheme.inverseSurface)
        assertEquals(Color.White, scheme.inverseOnSurface)
        assertEquals(Color(0xFFB3261E), scheme.error)
        assertEquals(Color(0xFFFDECEA), scheme.errorContainer)
        assertEquals(Color(0xFFE5EAE8), scheme.outline)
        assertEquals(Color(0xFF111827), scheme.scrim)
        // Dialog/picker/sheet containers are white, never M3 lavender-grey.
        assertEquals(Color.White, scheme.surfaceContainerLow)
        assertEquals(Color.White, scheme.surfaceContainer)
        assertEquals(Color.White, scheme.surfaceContainerHigh)
        assertEquals(Color(0xFFE7ECEA), scheme.surfaceContainerHighest)
        assertEquals(Color(0xFFE7ECEA), scheme.surfaceDim)
        val slots = listOf(
            scheme.primary, scheme.primaryContainer, scheme.secondary,
            scheme.secondaryContainer, scheme.tertiary, scheme.tertiaryContainer,
            scheme.background, scheme.surface, scheme.surfaceVariant,
            scheme.inverseSurface, scheme.error, scheme.errorContainer,
            scheme.surfaceContainerLow, scheme.surfaceContainerHigh
        )
        assertFalse(slots.contains(Color(0xFFF97360)))
    }

    @Test
    fun `shape slots are prototype radii`() {
        assertEquals(RoundedCornerShape(16.dp), NudgyShapes.extraSmall)
        assertEquals(RoundedCornerShape(14.dp), NudgyShapes.small)
        assertEquals(RoundedCornerShape(14.dp), NudgyShapes.medium)
        assertEquals(RoundedCornerShape(22.dp), NudgyShapes.large)
        assertEquals(RoundedCornerShape(28.dp), NudgyShapes.extraLarge)
        assertEquals(RoundedCornerShape(18.dp), NudgyTokens.rowRadius)
        assertEquals(RoundedCornerShape(24.dp), NudgyTokens.modalRadius)
    }

    @Test
    fun `field border and chip background are prototype greys`() {
        assertEquals(Color(0xFFC9D4D0), NudgyFieldBorder)
        assertEquals(Color(0xFFE7ECEA), nudgyPaletteFor(false).chipBackground)
        assertEquals(Color(0xFF0F766E), nudgyPaletteFor(false).green)
    }

    @Test
    fun `priority dot colours are coral teal dim`() {
        assertEquals(Color(0xFFF97360), priorityDotColor(Priority.HIGH))
        assertEquals(Color(0xFF0F766E), priorityDotColor(Priority.MEDIUM))
        assertEquals(Color(0xFF94A3B8), priorityDotColor(Priority.LOW))
    }

    @Test
    fun `tag palette restricted and legacy hex renders teal`() {
        assertEquals(
            listOf("#0F766E", "#0B5E57", "#475569", "#94A3B8"),
            TagColorPalette
        )
        assertEquals(Color(0xFF0B5E57), colorFromHex("#0B5E57"))
        // Legacy rainbow/coral stored values are not rewritten in data,
        // but render as teal.
        assertEquals(Color(0xFF0F766E), colorFromHex("#F97360"))
        assertEquals(Color(0xFF0F766E), colorFromHex("#7C3AED"))
        assertEquals(Color(0xFF0F766E), colorFromHex("not-a-colour"))
    }

    @Test
    fun `type scale is prototype sizes and weights`() {
        // Design Batch 2: titles 15.5/14.5 Medium, body 13.5/12.5,
        // display Black, back-bar ExtraBold, headings Bold.
        assertEquals(26.sp, Typography.displayLarge.fontSize)
        assertEquals(FontWeight.Black, Typography.displayLarge.fontWeight)
        assertEquals(24.sp, Typography.displayMedium.fontSize)
        assertEquals(FontWeight.Black, Typography.displayMedium.fontWeight)
        assertEquals(22.sp, Typography.displaySmall.fontSize)
        assertEquals(FontWeight.Black, Typography.displaySmall.fontWeight)
        assertEquals(21.sp, Typography.headlineLarge.fontSize)
        assertEquals(FontWeight.ExtraBold, Typography.headlineLarge.fontWeight)
        assertEquals(19.sp, Typography.headlineMedium.fontSize)
        assertEquals(FontWeight.Bold, Typography.headlineMedium.fontWeight)
        assertEquals(17.sp, Typography.headlineSmall.fontSize)
        assertEquals(18.sp, Typography.titleLarge.fontSize)
        assertEquals(FontWeight.Bold, Typography.titleLarge.fontWeight)
        assertEquals(15.5.sp, Typography.titleMedium.fontSize)
        assertEquals(FontWeight.Medium, Typography.titleMedium.fontWeight)
        assertEquals(14.5.sp, Typography.titleSmall.fontSize)
        assertEquals(FontWeight.Medium, Typography.titleSmall.fontWeight)
        assertEquals(14.5.sp, Typography.bodyLarge.fontSize)
        assertEquals(FontWeight.Normal, Typography.bodyLarge.fontWeight)
        assertEquals(13.5.sp, Typography.bodyMedium.fontSize)
        assertEquals(12.5.sp, Typography.bodySmall.fontSize)
        assertEquals(15.sp, Typography.labelLarge.fontSize)
        assertEquals(FontWeight.Medium, Typography.labelLarge.fontWeight)
        assertEquals(12.sp, Typography.labelMedium.fontSize)
        assertEquals(FontWeight.Medium, Typography.labelMedium.fontWeight)
        assertEquals(12.sp, Typography.labelSmall.fontSize)
        assertEquals(FontWeight.Bold, Typography.labelSmall.fontWeight)
    }

    @Test
    fun `no SemiBold or tracking in type roles`() {
        val roles = listOf(
            Typography.displayLarge, Typography.displayMedium,
            Typography.displaySmall, Typography.headlineLarge,
            Typography.headlineMedium, Typography.headlineSmall,
            Typography.titleLarge, Typography.titleMedium,
            Typography.titleSmall, Typography.bodyLarge,
            Typography.bodyMedium, Typography.bodySmall,
            Typography.labelLarge, Typography.labelMedium,
            Typography.labelSmall
        )
        roles.forEach { role ->
            assertFalse(
                "SemiBold is not a prototype weight",
                role.fontWeight == FontWeight.SemiBold
            )
        }
        // Body/label tracking removed (was 0.2/0.3/0.5sp); only display
        // negative tracking and the overline 0.6sp remain.
        assertEquals(0.sp, Typography.bodyMedium.letterSpacing)
        assertEquals(0.sp, Typography.bodySmall.letterSpacing)
        assertEquals(0.sp, Typography.labelLarge.letterSpacing)
        assertEquals(0.sp, Typography.labelMedium.letterSpacing)
        assertEquals(0.6.sp, Typography.labelSmall.letterSpacing)
    }

    @Test
    fun `sheet and dialog chrome tokens are prototype values`() {
        // Design Batch 4: sheet top radius 28, grab 44x5, scrim ink
        // 42% sheet / 45% modal, dialog radius 24 pad 22, chip 36,
        // pill button 44.
        assertEquals(28.dp, com.nextgentool.nudgy.ui.components.NudgySheetTopRadius)
        assertEquals(44.dp, com.nextgentool.nudgy.ui.components.NudgySheetHandleWidth)
        assertEquals(5.dp, com.nextgentool.nudgy.ui.components.NudgySheetHandleHeight)
        assertEquals(0.42f, com.nextgentool.nudgy.ui.components.NudgySheetScrimAlpha)
        assertEquals(0.45f, com.nextgentool.nudgy.ui.components.NudgyDialogScrimAlpha)
        assertEquals(24.dp, com.nextgentool.nudgy.ui.components.NudgyDialogRadius)
        assertEquals(22.dp, com.nextgentool.nudgy.ui.components.NudgyDialogPadding)
        assertEquals(36.dp, com.nextgentool.nudgy.ui.components.NudgyChipMinHeight)
        assertEquals(44.dp, com.nextgentool.nudgy.ui.components.NudgyPillButtonMinHeight)
        assertEquals(Color(0xFFD8DEDB), NudgyGrab)
    }
}
