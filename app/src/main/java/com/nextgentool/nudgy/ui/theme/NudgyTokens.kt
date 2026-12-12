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

    /** Task/habit/bubble row radius (prototype: 18px). */
    val rowRadius = RoundedCornerShape(18.dp)

    /** Board card / result row radius (prototype: 16px). */
    val boardRadius = RoundedCornerShape(16.dp)

    /** Modal radius (prototype: 24px; dialog geometry lands later). */
    val modalRadius = RoundedCornerShape(24.dp)

    /** Sheet top radius (prototype: 28px top corners only). */
    val sheetTopRadius = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    /** Timeline block / slot radius (prototype: 14px). */
    val smallRadius = RoundedCornerShape(14.dp)

    /** Calendar day cell radius (prototype: 12px). */
    val calendarDayRadius = RoundedCornerShape(12.dp)

    /** Attachment tile radius (prototype: 11px). */
    val tileRadius = RoundedCornerShape(11.dp)

    /** Generous screen padding (prototype: 18px). */
    val screenPadding = 18.dp

    /**
     * Flat cards — no elevation shadow. Prototype --shadow is only
     * 4%/6% alpha (0 1px 2px rgba(17,24,39,.04), 0 8px 24px
     * rgba(17,24,39,.06)), so on the prototype the 1px #E5EAE8 border
     * does the separation and the shadow is nearly invisible. M3's
     * elevation shadow cannot be that faint — on a device even 2dp
     * reads as a grey halo, and the 2→4dp raise in PR #167 ("4dp is
     * the closest single-elevation approximation") proved wrong on
     * Tanvir's phone: every card looked thick and ugly. So 0dp:
     * flat white + border, prototype-exact.
     */
    val cardElevation = 0.dp
}
