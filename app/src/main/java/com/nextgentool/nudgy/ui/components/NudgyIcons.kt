package com.nextgentool.nudgy.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp

/**
 * Prototype line-icon set (Design Fix Batch 2, D1): 24 viewBox, stroke 2,
 * round cap/join, no fill — transcribed 1:1 from the design prototype
 * (~/workspace/ts-spaces/nudgy-full-app-design-prototype/index.html,
 * `svg.ic` 22px / `.sm` 18px / `.lg` 26px), plus in-style drawings for
 * glyphs the prototype does not draw (marked "in-style" below, D3).
 *
 * Stroke is black; `Icon` tint recolours it (SrcIn), exactly like the
 * Material icons these replace. Sizes are set at call sites: 22dp default,
 * 18dp small (rows/meta/chips), 26dp large (FAB), 14dp inline chip.
 * Prototype glyphs with no live site yet (alarm-clock, matrix-quad,
 * share-nodes) are added when a screen batch needs them; list-checks
 * and the chat bubble landed in Design Batch 3 (Groups).
 */
object NudgyIcons {

    /** Prototype G01. */
    val Search: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Search",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(4.0f, 11.0f),
                PathNode.ArcTo(7.0f, 7.0f, 0.0f, true, true, 18.0f, 11.0f),
                PathNode.ArcTo(7.0f, 7.0f, 0.0f, true, true, 4.0f, 11.0f),
                PathNode.Close,
                PathNode.MoveTo(20.0f, 20.0f),
                PathNode.LineTo(16.2f, 16.2f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G02. */
    val Calendar: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Calendar",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(6.0f, 5.0f),
                PathNode.LineTo(18.0f, 5.0f),
                PathNode.ArcTo(3.0f, 3.0f, 0.0f, false, true, 21.0f, 8.0f),
                PathNode.LineTo(21.0f, 18.0f),
                PathNode.ArcTo(3.0f, 3.0f, 0.0f, false, true, 18.0f, 21.0f),
                PathNode.LineTo(6.0f, 21.0f),
                PathNode.ArcTo(3.0f, 3.0f, 0.0f, false, true, 3.0f, 18.0f),
                PathNode.LineTo(3.0f, 8.0f),
                PathNode.ArcTo(3.0f, 3.0f, 0.0f, false, true, 6.0f, 5.0f),
                PathNode.Close,
                PathNode.MoveTo(3.0f, 10.0f),
                PathNode.LineTo(21.0f, 10.0f),
                PathNode.MoveTo(8.0f, 3.0f),
                PathNode.LineTo(8.0f, 7.0f),
                PathNode.MoveTo(16.0f, 3.0f),
                PathNode.LineTo(16.0f, 7.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G03. */
    val Person: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Person",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(8.0f, 8.0f),
                PathNode.ArcTo(4.0f, 4.0f, 0.0f, true, true, 16.0f, 8.0f),
                PathNode.ArcTo(4.0f, 4.0f, 0.0f, true, true, 8.0f, 8.0f),
                PathNode.Close,
                PathNode.MoveTo(4.0f, 21.0f),
                PathNode.CurveTo(5.5f, 17.4f, 8.5f, 15.6f, 12.0f, 15.6f),
                PathNode.CurveTo(15.5f, 15.6f, 18.5f, 17.4f, 20.0f, 21.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G04. */
    val List: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.List",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f, autoMirror = true
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(8.0f, 6.0f),
                PathNode.LineTo(21.0f, 6.0f),
                PathNode.MoveTo(8.0f, 12.0f),
                PathNode.LineTo(21.0f, 12.0f),
                PathNode.MoveTo(8.0f, 18.0f),
                PathNode.LineTo(21.0f, 18.0f),
                PathNode.MoveTo(3.5f, 6.0f),
                PathNode.LineTo(3.51f, 6.0f),
                PathNode.MoveTo(3.5f, 12.0f),
                PathNode.LineTo(3.51f, 12.0f),
                PathNode.MoveTo(3.5f, 18.0f),
                PathNode.LineTo(3.51f, 18.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G05. */
    val Grid: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Grid",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(5.0f, 3.0f),
                PathNode.LineTo(9.0f, 3.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 11.0f, 5.0f),
                PathNode.LineTo(11.0f, 9.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 9.0f, 11.0f),
                PathNode.LineTo(5.0f, 11.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 3.0f, 9.0f),
                PathNode.LineTo(3.0f, 5.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 5.0f, 3.0f),
                PathNode.Close,
                PathNode.MoveTo(15.0f, 3.0f),
                PathNode.LineTo(19.0f, 3.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 21.0f, 5.0f),
                PathNode.LineTo(21.0f, 9.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 19.0f, 11.0f),
                PathNode.LineTo(15.0f, 11.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 13.0f, 9.0f),
                PathNode.LineTo(13.0f, 5.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 15.0f, 3.0f),
                PathNode.Close,
                PathNode.MoveTo(5.0f, 13.0f),
                PathNode.LineTo(9.0f, 13.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 11.0f, 15.0f),
                PathNode.LineTo(11.0f, 19.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 9.0f, 21.0f),
                PathNode.LineTo(5.0f, 21.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 3.0f, 19.0f),
                PathNode.LineTo(3.0f, 15.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 5.0f, 13.0f),
                PathNode.Close,
                PathNode.MoveTo(15.0f, 13.0f),
                PathNode.LineTo(19.0f, 13.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 21.0f, 15.0f),
                PathNode.LineTo(21.0f, 19.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 19.0f, 21.0f),
                PathNode.LineTo(15.0f, 21.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 13.0f, 19.0f),
                PathNode.LineTo(13.0f, 15.0f),
                PathNode.ArcTo(2.0f, 2.0f, 0.0f, false, true, 15.0f, 13.0f),
                PathNode.Close
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G06. */
    val Refresh: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Refresh",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(3.0f, 12.0f),
                PathNode.ArcTo(9.0f, 9.0f, 0.0f, true, false, 6.0f, 5.3f),
                PathNode.MoveTo(3.0f, 4.0f),
                PathNode.LineTo(3.0f, 9.0f),
                PathNode.LineTo(8.0f, 9.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G07. */
    val Rocket: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Rocket",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(9.5f, 18.5f),
                PathNode.LineTo(3.0f, 21.0f),
                PathNode.LineTo(5.5f, 14.5f),
                PathNode.MoveTo(14.0f, 4.5f),
                PathNode.CurveTo(17.0f, 5.3f, 19.5f, 7.8f, 20.3f, 10.8f),
                PathNode.LineTo(14.0f, 17.0f),
                PathNode.LineTo(10.5f, 13.5f),
                PathNode.LineTo(14.0f, 4.5f),
                PathNode.Close,
                PathNode.MoveTo(11.4f, 10.0f),
                PathNode.ArcTo(1.6f, 1.6f, 0.0f, true, true, 14.6f, 10.0f),
                PathNode.ArcTo(1.6f, 1.6f, 0.0f, true, true, 11.4f, 10.0f),
                PathNode.Close
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G09. */
    val Flame: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Flame",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(12.0f, 3.0f),
                PathNode.CurveTo(13.0f, 6.0f, 10.0f, 7.5f, 10.0f, 10.0f),
                PathNode.ArcTo(4.5f, 4.5f, 0.0f, false, false, 19.0f, 10.0f),
                PathNode.CurveTo(19.0f, 8.5f, 18.5f, 7.5f, 17.8f, 6.2f),
                PathNode.CurveTo(16.8f, 8.0f, 16.0f, 9.4f, 15.4f, 10.0f),
                PathNode.CurveTo(15.5f, 7.4f, 14.2f, 4.9f, 12.0f, 3.0f),
                PathNode.Close,
                PathNode.MoveTo(9.0f, 21.0f),
                PathNode.LineTo(18.0f, 21.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G11. */
    val Widget: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Widget",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(7.0f, 4.0f),
                PathNode.LineTo(17.0f, 4.0f),
                PathNode.ArcTo(4.0f, 4.0f, 0.0f, false, true, 21.0f, 8.0f),
                PathNode.LineTo(21.0f, 16.0f),
                PathNode.ArcTo(4.0f, 4.0f, 0.0f, false, true, 17.0f, 20.0f),
                PathNode.LineTo(7.0f, 20.0f),
                PathNode.ArcTo(4.0f, 4.0f, 0.0f, false, true, 3.0f, 16.0f),
                PathNode.LineTo(3.0f, 8.0f),
                PathNode.ArcTo(4.0f, 4.0f, 0.0f, false, true, 7.0f, 4.0f),
                PathNode.Close,
                PathNode.MoveTo(3.0f, 9.0f),
                PathNode.LineTo(21.0f, 9.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G13. */
    val ChevronLeft: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.ChevronLeft",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f, autoMirror = true
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(14.5f, 5.5f),
                PathNode.LineTo(8.5f, 12.0f),
                PathNode.LineTo(14.5f, 18.5f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G14. */
    val Play: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Play",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(6.0f, 4.5f),
                PathNode.LineTo(6.0f, 19.5f),
                PathNode.LineTo(19.0f, 12.0f),
                PathNode.LineTo(6.0f, 4.5f),
                PathNode.Close
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G15. */
    val Add: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Add",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(12.0f, 5.0f),
                PathNode.LineTo(12.0f, 19.0f),
                PathNode.MoveTo(5.0f, 12.0f),
                PathNode.LineTo(19.0f, 12.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G16. */
    val Mic: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Mic",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(12.0f, 3.0f),
                PathNode.LineTo(12.0f, 3.0f),
                PathNode.ArcTo(3.0f, 3.0f, 0.0f, false, true, 15.0f, 6.0f),
                PathNode.LineTo(15.0f, 11.0f),
                PathNode.ArcTo(3.0f, 3.0f, 0.0f, false, true, 12.0f, 14.0f),
                PathNode.LineTo(12.0f, 14.0f),
                PathNode.ArcTo(3.0f, 3.0f, 0.0f, false, true, 9.0f, 11.0f),
                PathNode.LineTo(9.0f, 6.0f),
                PathNode.ArcTo(3.0f, 3.0f, 0.0f, false, true, 12.0f, 3.0f),
                PathNode.Close,
                PathNode.MoveTo(5.5f, 11.0f),
                PathNode.ArcTo(6.5f, 6.5f, 0.0f, false, false, 18.5f, 11.0f),
                PathNode.MoveTo(12.0f, 17.5f),
                PathNode.LineTo(12.0f, 21.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G17. */
    val ArrowUp: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.ArrowUp",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(12.0f, 19.0f),
                PathNode.LineTo(12.0f, 5.0f),
                PathNode.MoveTo(6.0f, 11.0f),
                PathNode.LineTo(12.0f, 5.0f),
                PathNode.LineTo(18.0f, 11.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G18. */
    val ChevronRight: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.ChevronRight",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f, autoMirror = true
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(9.5f, 5.5f),
                PathNode.LineTo(15.5f, 12.0f),
                PathNode.LineTo(9.5f, 18.5f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G19. */
    val Megaphone: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Megaphone",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(3.0f, 11.0f),
                PathNode.LineTo(21.0f, 6.0f),
                PathNode.LineTo(21.0f, 18.0f),
                PathNode.LineTo(3.0f, 14.0f),
                PathNode.LineTo(3.0f, 11.0f),
                PathNode.Close,
                PathNode.MoveTo(11.6f, 16.8f),
                PathNode.ArcTo(3.0f, 3.0f, 0.0f, true, true, 5.8f, 15.2f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G20. */
    val Check: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Check",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(4.5f, 12.5f),
                PathNode.LineTo(9.5f, 17.5f),
                PathNode.LineTo(19.5f, 6.5f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G22. */
    val BarChart: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.BarChart",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(3.0f, 20.0f),
                PathNode.LineTo(3.0f, 10.0f),
                PathNode.MoveTo(9.0f, 20.0f),
                PathNode.LineTo(9.0f, 4.0f),
                PathNode.MoveTo(15.0f, 20.0f),
                PathNode.LineTo(15.0f, 12.0f),
                PathNode.MoveTo(21.0f, 20.0f),
                PathNode.LineTo(1.0f, 20.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G23. */
    val Heart: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Heart",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(12.0f, 21.0f),
                PathNode.CurveTo(7.0f, 17.4f, 3.0f, 14.0f, 3.0f, 9.6f),
                PathNode.ArcTo(4.6f, 4.6f, 0.0f, false, true, 12.0f, 7.0f),
                PathNode.ArcTo(4.6f, 4.6f, 0.0f, false, true, 21.0f, 9.6f),
                PathNode.CurveTo(21.0f, 14.0f, 17.0f, 17.4f, 12.0f, 21.0f),
                PathNode.Close
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G24. */
    val Bell: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Bell",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(6.0f, 9.0f),
                PathNode.ArcTo(6.0f, 6.0f, 0.0f, false, true, 18.0f, 9.0f),
                PathNode.CurveTo(18.0f, 14.0f, 20.0f, 15.5f, 20.0f, 15.5f),
                PathNode.LineTo(4.0f, 15.5f),
                PathNode.CurveTo(4.0f, 15.5f, 6.0f, 14.0f, 6.0f, 9.0f),
                PathNode.Close,
                PathNode.MoveTo(10.0f, 20.0f),
                PathNode.ArcTo(2.2f, 2.2f, 0.0f, false, false, 14.0f, 20.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G25. */
    val Clock: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Clock",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(3.5f, 12.0f),
                PathNode.ArcTo(8.5f, 8.5f, 0.0f, true, true, 20.5f, 12.0f),
                PathNode.ArcTo(8.5f, 8.5f, 0.0f, true, true, 3.5f, 12.0f),
                PathNode.Close,
                PathNode.MoveTo(12.0f, 7.5f),
                PathNode.LineTo(12.0f, 12.0f),
                PathNode.LineTo(15.0f, 14.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G26. */
    val Sun: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Sun",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(12.0f, 3.0f),
                PathNode.LineTo(12.0f, 6.0f),
                PathNode.MoveTo(18.4f, 5.6f),
                PathNode.LineTo(16.3f, 7.7f),
                PathNode.MoveTo(21.0f, 12.0f),
                PathNode.LineTo(18.0f, 12.0f),
                PathNode.MoveTo(5.6f, 5.6f),
                PathNode.LineTo(7.7f, 7.7f),
                PathNode.MoveTo(3.0f, 12.0f),
                PathNode.LineTo(6.0f, 12.0f),
                PathNode.MoveTo(7.5f, 14.0f),
                PathNode.ArcTo(4.5f, 4.5f, 0.0f, true, true, 16.5f, 14.0f),
                PathNode.ArcTo(4.5f, 4.5f, 0.0f, true, true, 7.5f, 14.0f),
                PathNode.Close
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G27. */
    val Globe: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Globe",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(3.0f, 12.0f),
                PathNode.ArcTo(9.0f, 9.0f, 0.0f, true, true, 21.0f, 12.0f),
                PathNode.ArcTo(9.0f, 9.0f, 0.0f, true, true, 3.0f, 12.0f),
                PathNode.Close,
                PathNode.MoveTo(3.0f, 12.0f),
                PathNode.LineTo(21.0f, 12.0f),
                PathNode.MoveTo(12.0f, 3.0f),
                PathNode.CurveTo(14.7f, 5.6f, 16.0f, 8.7f, 16.0f, 12.0f),
                PathNode.CurveTo(16.0f, 15.3f, 14.7f, 18.4f, 12.0f, 21.0f),
                PathNode.CurveTo(9.3f, 18.4f, 8.0f, 15.3f, 8.0f, 12.0f),
                PathNode.CurveTo(8.0f, 8.7f, 9.3f, 5.6f, 12.0f, 3.0f),
                PathNode.Close
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G28. */
    val Lock: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Lock",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(7.5f, 11.0f),
                PathNode.LineTo(16.5f, 11.0f),
                PathNode.ArcTo(2.5f, 2.5f, 0.0f, false, true, 19.0f, 13.5f),
                PathNode.LineTo(19.0f, 17.5f),
                PathNode.ArcTo(2.5f, 2.5f, 0.0f, false, true, 16.5f, 20.0f),
                PathNode.LineTo(7.5f, 20.0f),
                PathNode.ArcTo(2.5f, 2.5f, 0.0f, false, true, 5.0f, 17.5f),
                PathNode.LineTo(5.0f, 13.5f),
                PathNode.ArcTo(2.5f, 2.5f, 0.0f, false, true, 7.5f, 11.0f),
                PathNode.Close,
                PathNode.MoveTo(8.0f, 11.0f),
                PathNode.LineTo(8.0f, 8.0f),
                PathNode.ArcTo(4.0f, 4.0f, 0.0f, false, true, 16.0f, 8.0f),
                PathNode.LineTo(16.0f, 11.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G29. */
    val Download: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Download",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(12.0f, 3.0f),
                PathNode.LineTo(12.0f, 14.0f),
                PathNode.MoveTo(7.5f, 9.5f),
                PathNode.LineTo(12.0f, 14.0f),
                PathNode.LineTo(16.5f, 9.5f),
                PathNode.MoveTo(4.0f, 17.0f),
                PathNode.LineTo(4.0f, 19.5f),
                PathNode.ArcTo(1.5f, 1.5f, 0.0f, false, false, 5.5f, 21.0f),
                PathNode.LineTo(18.5f, 21.0f),
                PathNode.ArcTo(1.5f, 1.5f, 0.0f, false, false, 20.0f, 19.5f),
                PathNode.LineTo(20.0f, 17.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G30. */
    val ShieldCheck: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.ShieldCheck",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(12.0f, 3.0f),
                PathNode.LineTo(5.0f, 5.8f),
                PathNode.LineTo(5.0f, 11.2f),
                PathNode.CurveTo(5.0f, 15.8f, 8.0f, 18.9f, 12.0f, 20.5f),
                PathNode.CurveTo(16.0f, 18.9f, 19.0f, 15.8f, 19.0f, 11.2f),
                PathNode.LineTo(19.0f, 5.8f),
                PathNode.LineTo(12.0f, 3.0f),
                PathNode.Close,
                PathNode.MoveTo(9.3f, 11.8f),
                PathNode.LineTo(11.3f, 13.8f),
                PathNode.LineTo(14.9f, 10.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G31. */
    val Help: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Help",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(3.0f, 12.0f),
                PathNode.ArcTo(9.0f, 9.0f, 0.0f, true, true, 21.0f, 12.0f),
                PathNode.ArcTo(9.0f, 9.0f, 0.0f, true, true, 3.0f, 12.0f),
                PathNode.Close,
                PathNode.MoveTo(9.5f, 9.3f),
                PathNode.ArcTo(2.6f, 2.6f, 0.0f, false, true, 12.0f, 7.8f),
                PathNode.CurveTo(13.4f, 7.8f, 14.5f, 8.8f, 14.5f, 10.0f),
                PathNode.CurveTo(14.5f, 11.7f, 12.1f, 12.0f, 12.1f, 13.5f),
                PathNode.MoveTo(12.0f, 17.0f),
                PathNode.LineTo(12.01f, 17.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G32. */
    val Book: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Book",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(4.0f, 5.5f),
                PathNode.ArcTo(1.5f, 1.5f, 0.0f, false, true, 5.5f, 4.0f),
                PathNode.LineTo(11.0f, 4.0f),
                PathNode.LineTo(11.0f, 20.0f),
                PathNode.LineTo(5.5f, 20.0f),
                PathNode.ArcTo(1.5f, 1.5f, 0.0f, false, true, 4.0f, 18.5f),
                PathNode.LineTo(4.0f, 5.5f),
                PathNode.Close,
                PathNode.MoveTo(20.0f, 5.5f),
                PathNode.ArcTo(1.5f, 1.5f, 0.0f, false, false, 18.5f, 4.0f),
                PathNode.LineTo(13.0f, 4.0f),
                PathNode.LineTo(13.0f, 20.0f),
                PathNode.LineTo(18.5f, 20.0f),
                PathNode.ArcTo(1.5f, 1.5f, 0.0f, false, false, 20.0f, 18.5f),
                PathNode.LineTo(20.0f, 5.5f),
                PathNode.Close
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G33. */
    val File: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.File",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(6.0f, 3.0f),
                PathNode.LineTo(15.0f, 3.0f),
                PathNode.LineTo(19.0f, 7.0f),
                PathNode.LineTo(19.0f, 21.0f),
                PathNode.LineTo(6.0f, 21.0f),
                PathNode.Close,
                PathNode.MoveTo(14.5f, 3.5f),
                PathNode.LineTo(14.5f, 8.0f),
                PathNode.LineTo(19.0f, 8.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G34. */
    val Home: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Home",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(3.5f, 10.5f),
                PathNode.LineTo(12.0f, 3.5f),
                PathNode.LineTo(20.5f, 10.5f),
                PathNode.MoveTo(5.5f, 9.5f),
                PathNode.LineTo(5.5f, 20.0f),
                PathNode.ArcTo(1.0f, 1.0f, 0.0f, false, false, 6.5f, 21.0f),
                PathNode.LineTo(17.5f, 21.0f),
                PathNode.ArcTo(1.0f, 1.0f, 0.0f, false, false, 18.5f, 20.0f),
                PathNode.LineTo(18.5f, 9.5f),
                PathNode.MoveTo(9.5f, 21.0f),
                PathNode.LineTo(9.5f, 15.0f),
                PathNode.LineTo(14.5f, 15.0f),
                PathNode.LineTo(14.5f, 21.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G35. */
    val Groups: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Groups",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(5.5f, 8.5f),
                PathNode.ArcTo(3.5f, 3.5f, 0.0f, true, true, 12.5f, 8.5f),
                PathNode.ArcTo(3.5f, 3.5f, 0.0f, true, true, 5.5f, 8.5f),
                PathNode.Close,
                PathNode.MoveTo(3.0f, 20.0f),
                PathNode.CurveTo(3.8f, 16.8f, 6.0f, 15.0f, 9.0f, 15.0f),
                PathNode.CurveTo(12.0f, 15.0f, 14.2f, 16.8f, 15.0f, 20.0f),
                PathNode.MoveTo(15.5f, 5.6f),
                PathNode.ArcTo(3.5f, 3.5f, 0.0f, false, true, 15.5f, 11.4f),
                PathNode.MoveTo(17.8f, 15.4f),
                PathNode.CurveTo(19.5f, 16.1f, 20.6f, 17.6f, 21.1f, 20.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G36. */
    val Sliders: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Sliders",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(3.0f, 6.0f),
                PathNode.LineTo(13.0f, 6.0f),
                PathNode.MoveTo(19.0f, 6.0f),
                PathNode.LineTo(21.0f, 6.0f),
                PathNode.MoveTo(3.0f, 12.0f),
                PathNode.LineTo(5.0f, 12.0f),
                PathNode.MoveTo(11.0f, 12.0f),
                PathNode.LineTo(21.0f, 12.0f),
                PathNode.MoveTo(3.0f, 18.0f),
                PathNode.LineTo(13.5f, 18.0f),
                PathNode.MoveTo(19.5f, 18.0f),
                PathNode.LineTo(21.0f, 18.0f),
                PathNode.MoveTo(13.7f, 6.0f),
                PathNode.ArcTo(2.3f, 2.3f, 0.0f, true, true, 18.3f, 6.0f),
                PathNode.ArcTo(2.3f, 2.3f, 0.0f, true, true, 13.7f, 6.0f),
                PathNode.Close,
                PathNode.MoveTo(5.7f, 12.0f),
                PathNode.ArcTo(2.3f, 2.3f, 0.0f, true, true, 10.3f, 12.0f),
                PathNode.ArcTo(2.3f, 2.3f, 0.0f, true, true, 5.7f, 12.0f),
                PathNode.Close,
                PathNode.MoveTo(14.2f, 18.0f),
                PathNode.ArcTo(2.3f, 2.3f, 0.0f, true, true, 18.8f, 18.0f),
                PathNode.ArcTo(2.3f, 2.3f, 0.0f, true, true, 14.2f, 18.0f),
                PathNode.Close
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G37. */
    val Close: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Close",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(6.0f, 6.0f),
                PathNode.LineTo(18.0f, 18.0f),
                PathNode.MoveTo(18.0f, 6.0f),
                PathNode.LineTo(6.0f, 18.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype G38. */
    val Paperclip: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Paperclip",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(20.0f, 12.5f),
                PathNode.LineTo(11.5f, 21.0f),
                PathNode.ArcTo(5.3f, 5.3f, 0.0f, false, true, 4.0f, 13.5f),
                PathNode.LineTo(12.5f, 5.0f),
                PathNode.ArcTo(3.5f, 3.5f, 0.0f, false, true, 17.5f, 10.0f),
                PathNode.LineTo(9.2f, 18.3f),
                PathNode.ArcTo(1.8f, 1.8f, 0.0f, false, true, 6.7f, 15.8f),
                PathNode.LineTo(14.5f, 8.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** In-style drawing (no prototype glyph, D3). */
    val Trash: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Trash",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(4.0f, 7.0f),
                PathNode.LineTo(20.0f, 7.0f),
                PathNode.MoveTo(9.5f, 7.0f),
                PathNode.LineTo(9.5f, 5.0f),
                PathNode.ArcTo(1.5f, 1.5f, 0.0f, false, true, 11.0f, 3.5f),
                PathNode.LineTo(13.0f, 3.5f),
                PathNode.ArcTo(1.5f, 1.5f, 0.0f, false, true, 14.5f, 5.0f),
                PathNode.LineTo(14.5f, 7.0f),
                PathNode.MoveTo(6.5f, 7.0f),
                PathNode.LineTo(7.5f, 20.5f),
                PathNode.LineTo(16.5f, 20.5f),
                PathNode.LineTo(17.5f, 7.0f),
                PathNode.MoveTo(10.0f, 11.0f),
                PathNode.LineTo(10.0f, 16.5f),
                PathNode.MoveTo(14.0f, 11.0f),
                PathNode.LineTo(14.0f, 16.5f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** In-style drawing (no prototype glyph, D3). */
    val Pencil: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Pencil",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(14.5f, 5.5f),
                PathNode.LineTo(18.5f, 9.5f),
                PathNode.LineTo(8.0f, 20.0f),
                PathNode.LineTo(4.0f, 20.0f),
                PathNode.LineTo(4.0f, 16.0f),
                PathNode.LineTo(14.5f, 5.5f),
                PathNode.Close,
                PathNode.MoveTo(12.5f, 7.5f),
                PathNode.LineTo(16.5f, 11.5f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** In-style drawing (no prototype glyph, D3). */
    val Sparkle: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Sparkle",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(11.0f, 3.0f),
                PathNode.LineTo(12.7f, 8.3f),
                PathNode.LineTo(18.0f, 10.0f),
                PathNode.LineTo(12.7f, 11.7f),
                PathNode.LineTo(11.0f, 17.0f),
                PathNode.LineTo(9.3f, 11.7f),
                PathNode.LineTo(4.0f, 10.0f),
                PathNode.LineTo(9.3f, 8.3f),
                PathNode.LineTo(11.0f, 3.0f),
                PathNode.Close,
                PathNode.MoveTo(18.5f, 15.0f),
                PathNode.LineTo(19.4f, 17.6f),
                PathNode.LineTo(22.0f, 18.5f),
                PathNode.LineTo(19.4f, 19.4f),
                PathNode.LineTo(18.5f, 22.0f),
                PathNode.LineTo(17.6f, 19.4f),
                PathNode.LineTo(15.0f, 18.5f),
                PathNode.LineTo(17.6f, 17.6f),
                PathNode.LineTo(18.5f, 15.0f),
                PathNode.Close
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** In-style drawing (no prototype glyph, D3). */
    val Info: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Info",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(3.0f, 12.0f),
                PathNode.ArcTo(9.0f, 9.0f, 0.0f, true, true, 21.0f, 12.0f),
                PathNode.ArcTo(9.0f, 9.0f, 0.0f, true, true, 3.0f, 12.0f),
                PathNode.Close,
                PathNode.MoveTo(12.0f, 11.0f),
                PathNode.LineTo(12.0f, 16.0f),
                PathNode.MoveTo(12.0f, 7.8f),
                PathNode.LineTo(12.01f, 7.8f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** In-style drawing (no prototype glyph, D3). */
    val PersonAdd: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.PersonAdd",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(6.5f, 8.0f),
                PathNode.ArcTo(3.5f, 3.5f, 0.0f, true, true, 13.5f, 8.0f),
                PathNode.ArcTo(3.5f, 3.5f, 0.0f, true, true, 6.5f, 8.0f),
                PathNode.Close,
                PathNode.MoveTo(3.5f, 20.0f),
                PathNode.CurveTo(4.7f, 16.8f, 7.1f, 15.2f, 10.0f, 15.2f),
                PathNode.CurveTo(11.6f, 15.2f, 13.0f, 15.7f, 14.2f, 16.6f),
                PathNode.MoveTo(18.5f, 15.0f),
                PathNode.LineTo(18.5f, 21.0f),
                PathNode.MoveTo(15.5f, 18.0f),
                PathNode.LineTo(21.5f, 18.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** In-style drawing (no prototype glyph, D3). */
    val Stop: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Stop",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(8.5f, 6.0f),
                PathNode.LineTo(15.5f, 6.0f),
                PathNode.ArcTo(2.5f, 2.5f, 0.0f, false, true, 18.0f, 8.5f),
                PathNode.LineTo(18.0f, 15.5f),
                PathNode.ArcTo(2.5f, 2.5f, 0.0f, false, true, 15.5f, 18.0f),
                PathNode.LineTo(8.5f, 18.0f),
                PathNode.ArcTo(2.5f, 2.5f, 0.0f, false, true, 6.0f, 15.5f),
                PathNode.LineTo(6.0f, 8.5f),
                PathNode.ArcTo(2.5f, 2.5f, 0.0f, false, true, 8.5f, 6.0f),
                PathNode.Close
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** In-style drawing (no prototype glyph, D3). */
    val CheckCircle: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.CheckCircle",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(3.0f, 12.0f),
                PathNode.ArcTo(9.0f, 9.0f, 0.0f, true, true, 21.0f, 12.0f),
                PathNode.ArcTo(9.0f, 9.0f, 0.0f, true, true, 3.0f, 12.0f),
                PathNode.Close,
                PathNode.MoveTo(8.5f, 12.5f),
                PathNode.LineTo(11.0f, 15.0f),
                PathNode.LineTo(16.0f, 9.5f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** In-style drawing (no prototype glyph, D3). */
    val Circle: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Circle",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(3.0f, 12.0f),
                PathNode.ArcTo(9.0f, 9.0f, 0.0f, true, true, 21.0f, 12.0f),
                PathNode.ArcTo(9.0f, 9.0f, 0.0f, true, true, 3.0f, 12.0f),
                PathNode.Close
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** In-style drawing (no prototype glyph, D3). */
    val ChevronUp: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.ChevronUp",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(5.5f, 14.5f),
                PathNode.LineTo(12.0f, 8.5f),
                PathNode.LineTo(18.5f, 14.5f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** In-style drawing (no prototype glyph, D3). */
    val ChevronDown: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.ChevronDown",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(5.5f, 9.5f),
                PathNode.LineTo(12.0f, 15.5f),
                PathNode.LineTo(18.5f, 9.5f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** In-style drawing (no prototype glyph, D3). */
    val OpenInNew: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.OpenInNew",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(14.0f, 4.0f),
                PathNode.LineTo(20.0f, 4.0f),
                PathNode.LineTo(20.0f, 10.0f),
                PathNode.MoveTo(20.0f, 4.0f),
                PathNode.LineTo(11.0f, 13.0f),
                PathNode.MoveTo(19.0f, 13.5f),
                PathNode.LineTo(19.0f, 19.0f),
                PathNode.ArcTo(1.5f, 1.5f, 0.0f, false, true, 17.5f, 20.5f),
                PathNode.LineTo(5.5f, 20.5f),
                PathNode.ArcTo(1.5f, 1.5f, 0.0f, false, true, 4.0f, 19.0f),
                PathNode.LineTo(4.0f, 7.0f),
                PathNode.ArcTo(1.5f, 1.5f, 0.0f, false, true, 5.5f, 5.5f),
                PathNode.LineTo(11.0f, 5.5f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** In-style drawing (no prototype glyph, D3). */
    val Expand: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Expand",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(9.0f, 4.0f),
                PathNode.LineTo(4.0f, 4.0f),
                PathNode.LineTo(4.0f, 9.0f),
                PathNode.MoveTo(15.0f, 4.0f),
                PathNode.LineTo(20.0f, 4.0f),
                PathNode.LineTo(20.0f, 9.0f),
                PathNode.MoveTo(9.0f, 20.0f),
                PathNode.LineTo(4.0f, 20.0f),
                PathNode.LineTo(4.0f, 15.0f),
                PathNode.MoveTo(15.0f, 20.0f),
                PathNode.LineTo(20.0f, 20.0f),
                PathNode.LineTo(20.0f, 15.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** In-style drawing (no prototype glyph, D3). */
    val Volume: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.Volume",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(4.0f, 9.5f),
                PathNode.LineTo(4.0f, 14.5f),
                PathNode.LineTo(7.5f, 14.5f),
                PathNode.LineTo(12.0f, 19.0f),
                PathNode.LineTo(12.0f, 5.0f),
                PathNode.LineTo(7.5f, 9.5f),
                PathNode.LineTo(4.0f, 9.5f),
                PathNode.Close,
                PathNode.MoveTo(15.5f, 9.5f),
                PathNode.ArcTo(4.0f, 4.0f, 0.0f, false, true, 15.5f, 14.5f),
                PathNode.MoveTo(18.0f, 7.0f),
                PathNode.ArcTo(7.5f, 7.5f, 0.0f, false, true, 18.0f, 17.0f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }


    /** Prototype chat bubble (Design Batch 3, shared-item comments chip, P:2032). */
    val ChatBubble: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.ChatBubble",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(21.0f, 12.0f),
                PathNode.ArcTo(8.0f, 8.0f, 0.0f, false, true, 13.0f, 20.0f),
                PathNode.LineTo(4.0f, 20.0f),
                PathNode.LineTo(6.3f, 17.1f),
                PathNode.ArcTo(8.0f, 8.0f, 0.0f, false, true, 21.0f, 12.0f),
                PathNode.Close
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Prototype list-checks (Design Batch 3, shared-list row avatar, P:871). */
    val ListChecks: ImageVector by lazy {
        ImageVector.Builder(
            name = "NudgyIcons.ListChecks",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f, autoMirror = true
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(8.0f, 6.0f),
                PathNode.LineTo(21.0f, 6.0f),
                PathNode.MoveTo(8.0f, 12.0f),
                PathNode.LineTo(21.0f, 12.0f),
                PathNode.MoveTo(8.0f, 18.0f),
                PathNode.LineTo(21.0f, 18.0f),
                PathNode.MoveTo(3.5f, 6.0f),
                PathNode.LineTo(4.5f, 7.0f),
                PathNode.LineTo(6.5f, 4.8f),
                PathNode.MoveTo(3.5f, 12.0f),
                PathNode.LineTo(4.5f, 13.0f),
                PathNode.LineTo(6.5f, 10.8f),
                PathNode.MoveTo(3.5f, 18.0f),
                PathNode.LineTo(4.5f, 19.0f),
                PathNode.LineTo(6.5f, 16.8f)
            ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
    }

    /** Every glyph, for the specimen snapshot + sanity tests. */
    val all: List<ImageVector>
        get() = listOf(

            Search, Calendar, Person, List, Grid, Refresh,
            Rocket, Flame, Widget, ChevronLeft, Play, Add,
            Mic, ArrowUp, ChevronRight, Megaphone, Check, BarChart,
            Heart, Bell, Clock, Sun, Globe, Lock,
            Download, ShieldCheck, Help, Book, File, Home,
            Groups, Sliders, Close, Paperclip, Trash, Pencil,
            Sparkle, Info, PersonAdd, Stop, CheckCircle, Circle,
            ChevronUp, ChevronDown, OpenInNew, Expand, Volume,
            ChatBubble, ListChecks
        )
}
