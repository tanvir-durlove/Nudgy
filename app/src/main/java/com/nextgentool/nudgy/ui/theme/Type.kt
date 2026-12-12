package com.nextgentool.nudgy.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// All 15 M3 type roles, mapped to the design prototype's scale (Design Fix
// Batch 2): titles 15.5/14.5 Medium, body 14.5/13.5/12.5 Normal, meta 12.5,
// display Black 900, back-bar ExtraBold 800, headings Bold 700. Prototype
// CSS px map 1:1 to dp at 412dp width; sp = dp x fontScale. No bundled font
// (locked 2025-11-15): FontFamily.Default, weights synthesise/clamp per OEM.
// Colors are literal hexes on purpose: Typography objects are static vals,
// so they cannot read the theme-aware token getters in Color.kt (those only
// work inside @Composable functions). The hexes below mirror the light/dark
// palettes — keep them in sync with Color.kt.
// Light text 0xFF111827, light muted 0xFF475569 (7.0:1 on canvas).
// Dark text 0xFFF5F1EA, dark muted 0xFFB8B2A8 (7.89:1 on background).
private fun nudgyTypeRoles(text: Color, muted: Color) =
    Typography(
        // Sign-in / statbox 26/900.
        displayLarge = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Black,
            fontSize = 26.sp,
            lineHeight = 32.sp,
            letterSpacing = (-0.26).sp,
            color = text
        ),
        // Hero 24/900.
        displayMedium = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Black,
            fontSize = 24.sp,
            lineHeight = 30.sp,
            letterSpacing = (-0.24).sp,
            color = text
        ),
        // Donut % 22/900.
        displaySmall = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Black,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            letterSpacing = (-0.22).sp,
            color = text
        ),
        // Back-bar 21/800 (brand name overrides weight to Black).
        headlineLarge = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 21.sp,
            lineHeight = 26.sp,
            letterSpacing = (-0.21).sp,
            color = text
        ),
        // Sheet h3 19/700.
        headlineMedium = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Bold,
            fontSize = 19.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.sp,
            color = text
        ),
        // Section title 17/700.
        headlineSmall = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            letterSpacing = 0.sp,
            color = text
        ),
        // Modal h3 18/700.
        titleLarge = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            lineHeight = 23.sp,
            letterSpacing = 0.sp,
            color = text
        ),
        // Task / settings-row title 15.5/500, line-height 1.35.
        titleMedium = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Medium,
            fontSize = 15.5.sp,
            lineHeight = 21.sp,
            letterSpacing = 0.sp,
            color = text
        ),
        // Bubble / board / timeline title 14.5/500.
        titleSmall = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Medium,
            fontSize = 14.5.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
            color = text
        ),
        // Bubble body 14.5/400, line-height 1.45.
        bodyLarge = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Normal,
            fontSize = 14.5.sp,
            lineHeight = 21.sp,
            letterSpacing = 0.sp,
            color = text
        ),
        // Slot / small 13.5/400 (chips override weight to Medium).
        bodyMedium = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Normal,
            fontSize = 13.5.sp,
            lineHeight = 19.sp,
            letterSpacing = 0.sp,
            color = muted
        ),
        // Meta / sub 12.5/400.
        bodySmall = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Normal,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            letterSpacing = 0.sp,
            color = muted
        ),
        // Button 15/500.
        labelLarge = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Medium,
            fontSize = 15.sp,
            lineHeight = 19.sp,
            letterSpacing = 0.sp,
            color = text
        ),
        // Nav label 12/500.
        labelMedium = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.sp,
            color = text
        ),
        // Overline 13/700 ls .05em scaled to label use; who/now 11/700
        // sites override size.
        labelSmall = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.6.sp,
            color = muted
        )
    )

val Typography = nudgyTypeRoles(
    text = Color(0xFF111827),
    muted = Color(0xFF475569)
)

val TypographyDark = nudgyTypeRoles(
    text = Color(0xFFF5F1EA),
    muted = Color(0xFFB8B2A8)
)
