package com.nextgentool.nudgy.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Fixed brand colors — identical in light and dark themes.
// Contrast (verified programmatically, WCAG ratios):
//   White on teal #0F766E 5.47:1, teal on Canvas 5.04:1
//   Teal-dark #0B5E57 on teal-soft #E6F4F1 6.75:1
//   Light teal #5EEAD4 on dark canvas 11.24:1, on dark card 9.90:1
//   NudgyMuted (light) on Canvas 7.0:1, on white 7.5:1 (S7-2a:
//   darkened from #6F6A72 to the prototype's #475569).
// 2026-11-28 (Tanvir, prototype-verified): primary is TEAL, never
// coral — the prototype's UI has no coral. Coral lives only in the
// logo mark, the high-priority dot, the offline sync dot and the
// calendar event dot. NudgyPrimary was coral #CC3F27 by mistake.
val NudgyPrimary = Color(0xFF0F766E)      // Prototype teal primary
val NudgyPrimaryLight = Color(0xFF5EEAD4) // Light teal highlight (dark-theme accent)
val NudgyTealBright = Color(0xFF5EEAD4)   // Light teal for dark-theme accents (11.24:1 on dark canvas)
val NudgyTealContainerDark = Color(0xFF0B3B36) // Dark teal container (primaryContainer in dark)
val NudgyDim = Color(0xFF94A3B8)          // Prototype --muted: placeholders and dim text ONLY
val NudgyCardBorder = Color(0xFFE5EAE8)   // Prototype --line (card/divider border)
val NudgyBorder = Color(0xFFE5EAE8)       // Prototype --line (divider and outline color)
val NudgyPeachBorder = Color(0xFFF8D8D4)
val NudgyLavenderBorder = Color(0xFFDCDAF8)
val NudgySageBorder = Color(0xFFD0EDDD)
val NudgyFieldBorder = Color(0xFFAEA79C)  // Visible unfocused field border (2.38:1 on white, was near-invisible CardBorder)

// Mascot Specific Colors (illustration — theme-independent)
val MascotCoral = Color(0xFFCC3F27)
val MascotCheek = Color(0xFFFF9F92)
val MascotSnout = Color(0xFFFF8875)
val MascotDark = Color(0xFF1C1B1F)

// Theme-switching palette. Screens keep referring to the token names below;
// NudgyTheme swaps the palette when the system is in dark mode, so every
// composable call site follows the theme with no per-screen changes.
// Dark palette: dark blue-grey surfaces (NOT pure black), retained elevation
// feel via the card/background step, accent sparing.
internal data class NudgyPalette(
    val isDark: Boolean,
    val canvas: Color,
    val card: Color,
    val charcoal: Color,
    val muted: Color,
    val peach: Color,
    val lavender: Color,
    val sage: Color,
    val green: Color,
    val primaryDark: Color,
    val memberPillText: Color,
    val butter: Color,
    val butterBorder: Color,
    val butterText: Color,
    val avatarGold: Color,
    val chipBackground: Color,
    val accent: Color
)

private val NudgyLightPalette = NudgyPalette(
    isDark = false,
    canvas = Color(0xFFF4F6F5),       // Prototype background #F4F6F5 (S7-2a; was warm linen #FBF9F4)
    card = Color(0xFFFFFFFF),         // Crisp pure white cards
    charcoal = Color(0xFF111827),     // Prototype ink #111827 (S7-2a; was #1C1B1F)
    muted = Color(0xFF475569),        // Prototype sub #475569 (S7-2a; was #6F6A72)
    peach = Color(0xFFFDF1F0),        // Meeting cards & tags
    lavender = Color(0xFFF1F0FD),     // Deep work / focus time cards
    sage = Color(0xFFEBF7F0),         // Daily progress card & complete badges
    green = Color(0xFF2E7D32),        // Completed check icon & progress arc
    primaryDark = Color(0xFF0B5E57),  // Pressed teal (prototype teal-dark)
    memberPillText = Color(0xFF5D4FD6), // MEMBER pill text (darkened from 0xFF6C5CE7: 5.24:1 on lavender)
    butter = Color(0xFFFEF9E7),       // "Nudgy remembers" & AI suggestion cards
    butterBorder = Color(0xFFF5E8B9),
    butterText = Color(0xFF8D6200),   // Rich gold/amber for insight headlines
    avatarGold = Color(0xFFF6DE95),   // Avatar circle background
    chipBackground = Color(0xFFF3EFE6), // Unselected chip fill
    accent = Color(0xFF0F766E)        // Small-text accent links (prototype teal)
)

private val NudgyDarkPalette = NudgyPalette(
    isDark = true,
    canvas = Color(0xFF1C1E26),       // Dark blue-grey background
    card = Color(0xFF262833),         // Dark blue-grey surface (step above background = elevation)
    charcoal = Color(0xFFF5F1EA),     // Primary text (14.77:1 on background, 13.01:1 on card)
    muted = Color(0xFFB8B2A8),        // Secondary text (7.89:1 on background, 6.96:1 on card)
    peach = Color(0xFF3A2B2E),        // Dark meeting tint
    lavender = Color(0xFF2C2C40),     // Dark focus tint
    sage = Color(0xFF22332A),         // Dark progress tint
    green = Color(0xFF81C784),        // Completed accents (7.28:1 on card)
    primaryDark = Color(0xFF5EEAD4),  // Light teal text on dark tints (9.90:1 on dark card)
    memberPillText = Color(0xFFB7B0F5), // MEMBER pill text (6.84:1 on dark lavender)
    butter = Color(0xFF38311F),       // Dark warm insight card
    butterBorder = Color(0xFF57492A),
    butterText = Color(0xFFE8C87A),   // Gold headlines (7.97:1 on dark butter)
    avatarGold = Color(0xFF6B5A1E),   // Dark gold avatar (light text 6.00:1)
    chipBackground = Color(0xFF2E3038), // Unselected chip fill
    accent = Color(0xFF5EEAD4)        // Small-text accent links (11.24:1 on dark canvas)
)

internal val LocalNudgyPalette = staticCompositionLocalOf { NudgyLightPalette }
internal fun nudgyPaletteFor(darkTheme: Boolean): NudgyPalette =
    if (darkTheme) NudgyDarkPalette else NudgyLightPalette

// Theme-aware token accessors. Every use below must be inside a @Composable
// function (all current uses are); the two exceptions keep plain values:
//  - NudgyAvatarPalettes stays a static light list because groupAvatarPalette()
//    in GroupsScreen is a plain helper, not a composable (pastel avatar chips
//    read fine on dark backgrounds too).
//  - Typography in Type.kt uses literal hexes for the same reason (static vals).
val NudgyCanvas: Color @Composable get() = LocalNudgyPalette.current.canvas
val NudgyCard: Color @Composable get() = LocalNudgyPalette.current.card
val NudgyCharcoal: Color @Composable get() = LocalNudgyPalette.current.charcoal
val NudgyIsDarkTheme: Boolean @Composable get() = LocalNudgyPalette.current.isDark
val NudgyMuted: Color @Composable get() = LocalNudgyPalette.current.muted
val NudgyPeach: Color @Composable get() = LocalNudgyPalette.current.peach
val NudgyLavender: Color @Composable get() = LocalNudgyPalette.current.lavender
val NudgySage: Color @Composable get() = LocalNudgyPalette.current.sage
val NudgyGreen: Color @Composable get() = LocalNudgyPalette.current.green
val NudgyPrimaryDark: Color @Composable get() = LocalNudgyPalette.current.primaryDark
val NudgyMemberPillText: Color @Composable get() = LocalNudgyPalette.current.memberPillText
val NudgyButter: Color @Composable get() = LocalNudgyPalette.current.butter
val NudgyButterBorder: Color @Composable get() = LocalNudgyPalette.current.butterBorder
val NudgyButterText: Color @Composable get() = LocalNudgyPalette.current.butterText
val NudgyAvatarGold: Color @Composable get() = LocalNudgyPalette.current.avatarGold
val NudgyChipBackground: Color @Composable get() = LocalNudgyPalette.current.chipBackground

// Small-text accent (links like Change/Pick/Tap to pick). Light = teal
// primary; dark = light teal so small accent text still passes contrast
// on dark surfaces. 2026-11-28: the prototype has no coral text — the
// old light-mode coral small-text rule is cancelled; NudgyAccent is
// teal in light, light teal in dark.
// NOTE: primary-colored small text now uses NudgyAccent everywhere it was found
// (UX/UI pass: Calendar/Chat/Groups/Home/Tasks screens, create/edit sheets,
// group detail, profile sheet, reminder bubble). NudgyPrimary (~5.5:1 white
// on teal in light) remains only for icon tints, borders, and selected-chip/button backgrounds.
val NudgyAccent: Color @Composable get() = LocalNudgyPalette.current.accent

// Groups UI tokens (Figma redesign; Groups screens only for now).
// Static light pairs on purpose: see the NudgyAvatarPalettes note above.
val NudgyAvatarPalettes: List<Pair<Color, Color>> = listOf(
    Color(0xFFE6F4F1) to Color(0xFF0B5E57),
    Color(0xFFF1F0FD) to Color(0xFF5D4FD6),
    NudgySageBorder to Color(0xFF2E7D32),
    Color(0xFFF5E8B9) to Color(0xFF8D6200)
)

// M3 shape tokens for this app (defined in Theme.kt as NudgyShapes):
//   small 8dp, medium 14dp, large 16dp, extraLarge 28dp.
// Sheet tops use extraLarge, cards use large, pills use CircleShape.
