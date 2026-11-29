package com.nextgentool.nudgy.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * Sprint 0 — design tokens for the scratch rebuild (v2).
 *
 * Colours live in res/values/brand_colors.xml (kit HEX, single source
 * of truth) and are read in composables via colorResource(). This file
 * holds only the non-colour tokens so the HEX is never duplicated.
 *
 * Font (locked 2026-11-15 night): Material default — Roboto / system
 * sans-serif. Compose Typography uses the default font family; no
 * custom font files in this rebuild.
 */
object NudgyTokens {
    /** Card corner radius (prototype: 22px). */
    val cardRadius = RoundedCornerShape(22.dp)

    /** Text-field corner radius (prototype .field: 16px). */
    val fieldRadius = RoundedCornerShape(16.dp)

    /** Generous screen padding (prototype: 18px). */
    val screenPadding = 18.dp

    /**
     * One soft shadow only — no heavy gradients, no decoration.
     * Prototype --shadow is a soft two-layer shadow (0 1px 2px +
     * 0 8px 24px); M3 has no two-layer shadow, so 4dp is the closest
     * single-elevation approximation (was 2dp, too flat).
     */
    val cardElevation = 4.dp
}
