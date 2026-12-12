package com.nextgentool.nudgy.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Design Batch 2 (D1): prototype line-icon set sanity. Pure value
 * assertions on the vectors — no composition. The specimen golden in
 * DesignBatch2SnapshotTest is the visual/tint proof.
 */
class NudgyIconsTest {

    @Test
    fun `every glyph is 24 viewport with unspecified tint`() {
        // 47 (Batch 2) + chat bubble + list-checks (Batch 3 Groups).
        assertEquals(49, NudgyIcons.all.size)
        NudgyIcons.all.forEach { icon ->
            assertEquals(24f, icon.viewportWidth, 0f)
            assertEquals(24f, icon.viewportHeight, 0f)
            assertEquals(24.dp, icon.defaultWidth)
            assertEquals(24.dp, icon.defaultHeight)
            // Unspecified tint lets Icon(tint = ...) recolour the
            // black stroke; a baked tint would break call-site tints.
            assertEquals(Color.Unspecified, icon.tintColor)
        }
    }

    @Test
    fun `glyph names are unique`() {
        val names = NudgyIcons.all.map { it.name }
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun `only directional glyphs auto-mirror`() {
        assertTrue(NudgyIcons.ChevronLeft.autoMirror)
        assertTrue(NudgyIcons.ChevronRight.autoMirror)
        assertTrue(NudgyIcons.List.autoMirror)
        assertFalse(NudgyIcons.Search.autoMirror)
        assertFalse(NudgyIcons.Bell.autoMirror)
        assertFalse(NudgyIcons.Add.autoMirror)
    }
}
