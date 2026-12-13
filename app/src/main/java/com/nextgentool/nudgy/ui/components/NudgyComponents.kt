package com.nextgentool.nudgy.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.ui.theme.NudgyButter
import com.nextgentool.nudgy.ui.theme.NudgyButterBorder
import com.nextgentool.nudgy.ui.theme.NudgyButterText
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyChipBackground
import com.nextgentool.nudgy.ui.theme.NudgyCoral
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyGreen
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgySwitchOff
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.theme.NudgyTokens

/**
 * Brand logo mark — the approved logo, drawn in Compose (no cream
 * circle): one tilted coral bar + two upright teal bars. Geometry is
 * the launcher foreground vector (ic_launcher_foreground.xml): bars
 * 52x96 with 14 radius, tilted 56° / 26° / 0° about their bottom
 * pivots, tops leaning right. Brand colors are the logo hexes (coral
 * #F97360, teal #0F766E) — NOT the darkened theme primary (#CC3F27),
 * so the mark matches the approved logo exactly.
 *
 * The default 55x24 stays for the splash-adjacent callers; Design
 * Batch 8a (D1) passes proto-exact drawn sizes at the top bar
 * (20x9), onboarding hero (44x19) and sign-in hero (49x21). The splash passes
 * 220x96 for the big centred mark. The size lives on the Canvas
 * itself, so an outer size modifier would NOT resize it: pass
 * [width]/[height] instead.
 *
 * Design fix (top-bar logo, 2026-11-30): the drawing used to nest
 * translate -> scale -> rotate scopes, and the rendered mark landed
 * ~14dp right and ~4dp down of its 55x24 box — measured on the
 * TopBar Paparazzi golden AND on Tanvir's phone (ci-1151): the
 * upright bar overran the box and covered the "N" of the "Nudgy"
 * wordmark. The mapping below is plain arithmetic instead: vector
 * coordinates are converted to canvas pixels directly, so the only
 * remaining scope is one rotate per tilted bar about an explicit
 * pixel pivot. Vector-space bounding box of the three rotated bars:
 * x [-249.2, 0], y [106.9, 216] (W 249.2, H 109.1). Pixel-verified
 * via the TopBarSnapshotTest golden (bars inside the box, 0 overlap
 * with the wordmark, centres aligned).
 */
@Composable
fun NudgyLogoMark(
    modifier: Modifier = Modifier,
    width: Dp = 55.dp,
    height: Dp = 24.dp
) {
    val logoDescription = stringResource(R.string.nudgy_logo_cd)
    Canvas(
        modifier = modifier
            .size(width = width, height = height)
            .semantics { contentDescription = logoDescription }
    ) {
        // Uniform scale from the width, so the design is undistorted
        // (the box is 0.3% wider than the bbox — the drawing ends up
        // 0.08dp over the bottom edge, below one physical pixel).
        val s = size.width / 249.2f
        // Vector -> canvas pixels (bbox left/top map to the box origin).
        fun px(x: Float) = (x + 249.2f) * s
        fun py(y: Float) = (y - 106.9f) * s

        // Coral bar, tilted 56° about its bottom pivot.
        rotate(degrees = 56f, pivot = Offset(px(-220.13f), py(216f))) {
            drawRoundRect(
                color = NudgyCoral,
                topLeft = Offset(px(-272.13f), py(120f)),
                size = Size(52f * s, 96f * s),
                cornerRadius = CornerRadius(14f * s, 14f * s)
            )
        }
        // First teal bar, tilted 26° about its bottom pivot.
        rotate(degrees = 26f, pivot = Offset(px(-101.08f), py(216f))) {
            drawRoundRect(
                color = NudgyPrimary,
                topLeft = Offset(px(-153.08f), py(120f)),
                size = Size(52f * s, 96f * s),
                cornerRadius = CornerRadius(14f * s, 14f * s)
            )
        }
        // Second teal bar, upright.
        drawRoundRect(
            color = NudgyPrimary,
            topLeft = Offset(px(-52f), py(120f)),
            size = Size(52f * s, 96f * s),
            cornerRadius = CornerRadius(14f * s, 14f * s)
        )
    }
}

/**
 * Design fix 1 — the prototype's persistent app bar (index.html:371-378):
 * cascade logo mark + "Nudgy" brand name + sync pill + search icon.
 * Replaces the dead mascot top bar (bell + avatar, never called):
 * the prototype has no bell/avatar — the logo mark, the brand name,
 * the sync pill and the search entry are the whole bar.
 *
 * Layout (prototype `.appbar` — flex, gap 10px, padding 10px 18px 8px):
 * logo drawn 20x9 (Batch 8a D1 proto-exact: the prototype's 30px
 * logo box draws the mark at ~20.4x8.9, P:372 — the old 55x24 was
 * ~2.7x; the mark reads small beside the 21sp wordmark, as drawn),
 * brand name 21sp/ExtraBold,
 * grow spacer, sync pill (white card bg, 1px line border, radius 999,
 * 12sp/Medium sub text, 8dp dot), search IconButton 40dp.
 *
 * Sync pill (prototype `.syncpill`, JS index.html:2219-2224): the
 * pill is network online/offline — online shows "Synced" + teal dot,
 * offline shows "Offline" + coral dot. The state comes from the
 * caller's NetworkCallback observation ([isOnline]); this composable
 * only renders it.
 *
 * Placement: NudgyApp's Scaffold topBar slot — visible on every
 * screen inside NudgyApp. Onboarding and Sign-in live in MainActivity
 * (outside NudgyApp), so the prototype's hide rule
 * (chromeScreens = {onboarding, signin}) holds structurally.
 */
@Composable
fun NudgyTopBar(
    isOnline: Boolean,
    onSearchClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(NudgyCanvas)
            .statusBarsPadding()
            .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        NudgyLogoMark(width = 20.dp, height = 9.dp)
        Text(
            text = "Nudgy",
            fontSize = 21.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-0.01).em,
            color = NudgyCharcoal
        )
        Spacer(modifier = Modifier.weight(1f))
        // Sync pill — prototype `.syncpill`: white pill, 1px line
        // border, radius 999, min-height 28, 12sp/Medium, 8dp dot
        // (teal when online, coral when offline; Batch 8a D9 —
        // offline copy unchanged, approved deviation).
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 28.dp)
                .clip(CircleShape)
                .background(NudgyCard)
                .border(1.dp, NudgyCardBorder, CircleShape)
                .padding(horizontal = 10.dp, vertical = 5.dp)
                .testTag("sync_pill"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        color = if (isOnline) {
                            colorResource(R.color.nudgy_teal)
                        } else {
                            colorResource(R.color.nudgy_coral)
                        }
                    )
            )
            Text(
                text = stringResource(
                    if (isOnline) {
                        R.string.topbar_synced
                    } else {
                        R.string.topbar_offline
                    }
                ),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = NudgyMuted
            )
        }
        IconButton(
            onClick = onSearchClick,
            modifier = Modifier
                .size(40.dp)
                .testTag("search_button")
        ) {
            Icon(
                modifier = Modifier.size(22.dp),
                imageVector = NudgyIcons.Search,
                contentDescription = stringResource(R.string.search_title),
                tint = NudgyCharcoal
            )
        }
    }
}

/**
 * The one checkbox system (Design Batch 7, D2/D3): prototype
 * `.ckbox` — a 22dp visual box (radius 7, 1.5dp border
 * [NudgySwitchOff] -> teal, white 14dp check) centred in a 34dp
 * hit box (prototype padding 6 / margin -6). Every live checkbox
 * in the app renders through here: Today/Tasks task rows, Groups
 * task + shared-item rows, subtask rows, the label selector,
 * habit check-in, the Plan pick row and the onboarding sample
 * offer. (HomeScreen is dead code.)
 *
 * Semantics are the M3 Checkbox contract: [toggleable] with
 * [Role.Checkbox], so TalkBack announces the checked state, and
 * `enabled = false` announces disabled instead of silently
 * swallowing the tap. [contentDescription] is caller-supplied
 * (prototype `aria-label="Mark <title> done"` — callers pass the
 * row title); when null it defaults to the existing
 * `common_mark_as_done` / `common_mark_not_done` action labels.
 *
 * Layout footprint is 34dp wide x 22dp high: the hit box extends
 * 6dp above and below the reported height (prototype margin -6),
 * so centre-aligned callers (shared item, subtask, label
 * selector) never grow, and in top-aligned task rows the visual
 * box top aligns with the title top. Task rows put a 6dp gap
 * after it (34 + 6 = prototype footprint 28 + gap 12, title x
 * unchanged). Centre-aligned callers offset it -6dp
 * horizontally and drop the following gap so the visual box and
 * body keep their positions.
 */
@Composable
fun NudgyCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    // Optional test tag (null = none) — the shared-list item,
    // habit check-in and onboarding rows tag their checkbox so
    // the toggle is tappable in tests.
    testTag: String? = null,
    // Batch 4: read-only rows (group subtasks) announce disabled
    // instead of silently swallowing the tap.
    enabled: Boolean = true,
    // Caller-supplied label (row title); null = the generic
    // mark-as-done / mark-not-done action label for the state.
    contentDescription: String? = null
) {
    val description = contentDescription ?: stringResource(
        if (checked) {
            R.string.common_mark_not_done
        } else {
            R.string.common_mark_as_done
        }
    )
    val bgColor by animateColorAsState(
        targetValue = if (checked) {
            NudgyPrimary
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0f)
        },
        animationSpec = tween(200),
        label = "checkboxBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) NudgyPrimary else NudgySwitchOff,
        animationSpec = tween(200),
        label = "checkboxBorder"
    )

    // 34dp hit box; the 22dp visual box is centred inside it.
    // The outer layout reports 34x22 and places the hit box 6dp
    // above the reported top, so the visual box sits exactly on
    // the reported bounds and no caller row grows vertically.
    // toggleable (not clickable) so the checked state is in the
    // semantics tree, and the nested toggle wins the tap over a
    // clickable parent row.
    Box(
        modifier = modifier.layout { measurable, _ ->
            val hitPx = 34.dp.roundToPx()
            val placeable = measurable.measure(
                Constraints.fixed(hitPx, hitPx)
            )
            layout(hitPx, 22.dp.roundToPx()) {
                placeable.placeRelative(0, (-6).dp.roundToPx())
            }
        }
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
                .semantics { this.contentDescription = description }
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    role = Role.Checkbox
                ) { onCheckedChange(it) },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(bgColor)
                    .border(1.5.dp, borderColor, RoundedCornerShape(7.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (checked) {
                    Icon(
                        imageVector = NudgyIcons.Check,
                        // State is announced by toggleable + the
                        // content description above; the glyph
                        // itself is decorative.
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

/**
 * Design Batch 3 (D1) — the shared switch, prototype geometry exact:
 * 50x30 track (off #CBD5D1 [NudgySwitchOff], on teal), 24dp white
 * thumb at offset 3 (off) / 23 (on), thumb shadow. Replaces the
 * stock M3 Switch (52x32) in Settings; Batch 4 inherits it for the
 * Create/Edit sheets. Semantics are the M3 Switch contract:
 * toggleable + Role.Switch, so TalkBack announces on/off and the
 * caller's testTag (passed via [modifier]) is unchanged.
 */
@Composable
fun NudgySwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) NudgyPrimary else NudgySwitchOff,
        animationSpec = tween(150),
        label = "nudgySwitchTrack"
    )
    val thumbFraction by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(150),
        label = "nudgySwitchThumb"
    )
    Box(
        modifier = modifier
            .size(width = 50.dp, height = 30.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(trackColor)
            .toggleable(value = checked, role = Role.Switch) { onCheckedChange(it) }
    ) {
        Box(
            modifier = Modifier
                .offset(x = (3f + 20f * thumbFraction).dp, y = 3.dp)
                .size(24.dp)
                .shadow(elevation = 1.dp, shape = CircleShape)
                .background(Color.White, CircleShape)
        )
    }
}

/**
 * Circular Arc Progress Ring for "Daily Progress" card (Figma screen 5)
 */
@Composable
fun NudgyProgressRing(
    percentage: Float, // 0f to 1f
    modifier: Modifier = Modifier,
    size: Dp = 100.dp,
    strokeWidth: Dp = 10.dp,
    ringColor: Color = NudgyGreen,
    trackColor: Color = NudgyTealSoft
) {
    val animatedProgress by animateFloatAsState(
        targetValue = percentage.coerceIn(0f, 1f),
        animationSpec = tween(600),
        label = "progressRing"
    )

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
            // Background track
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = stroke
            )
            // Progress arc
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * animatedProgress,
                useCenter = false,
                style = stroke
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "${(animatedProgress * 100).toInt()}%",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black
                ),
                color = NudgyCharcoal
            )
            Text(
                text = stringResource(R.string.nudgy_progress_complete),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.5.sp),
                color = NudgyMuted
            )
        }
    }
}

/**
 * Horizontal Progress Bar for Tasks Tab (Figma screen 3)
 */
@Composable
fun NudgyProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    trackColor: Color = Color.White.copy(alpha = 0.35f),
    progressColor: Color = Color.White,
    height: Dp = 6.dp
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(500),
        label = "progressBar"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(trackColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(animatedProgress)
                .height(height)
                .clip(CircleShape)
                .background(progressColor)
        )
    }
}

/**
 * Segmented Pill Tab Bar for filtering ("Today", "Upcoming", "Completed")
 */
@Composable
fun NudgyPillTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CircleShape,
        color = NudgyChipBackground
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            tabs.forEachIndexed { index, title ->
                val isSelected = index == selectedIndex
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) NudgyCard else Color.Transparent,
                    animationSpec = tween(200),
                    label = "tabBg"
                )
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) NudgyCharcoal else NudgyMuted,
                    animationSpec = tween(200),
                    label = "tabText"
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(bgColor)
                        .clickable(role = Role.Tab) { onTabSelected(index) }
                        .height(48.dp)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                            color = textColor
                        ),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

/**
 * Butter-yellow insight & memory card with sparkle icon
 */
@Composable
fun NudgyInsightCard(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    trailingContent: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable { onClick() } else Modifier
            ),
        shape = MaterialTheme.shapes.large,
        color = NudgyButter,
        border = androidx.compose.foundation.BorderStroke(1.dp, NudgyButterBorder)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(NudgyButterBorder),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = NudgyIcons.Sparkle,
                    contentDescription = null,
                    tint = NudgyButterText,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = NudgyCharcoal
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                    color = NudgyCharcoal.copy(alpha = 0.75f)
                )
            }
            trailingContent?.invoke()
        }
    }
}

/**
 * Shared flat card surface: white, 0dp elevation, 1dp prototype line
 * border. The approved flat system has no shadow to separate white
 * cards from the near-white canvas, so the border does that work
 * everywhere (Batch 1 border migration).
 */
@Composable
fun NudgyCardSurface(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = NudgyTokens.cardRadius,
    color: Color = NudgyCard,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = color,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        border = BorderStroke(1.dp, NudgyCardBorder),
        content = content
    )
}

/** Priority dot colour — coral is lawful only as this dot (high). */
fun priorityDotColor(priority: Priority): Color = when (priority) {
    Priority.HIGH -> NudgyCoral
    Priority.MEDIUM -> NudgyPrimary
    Priority.LOW -> NudgyDim
}

/**
 * Shared priority selector (Create/Edit sheets): selected is teal for
 * every priority — coral/amber/green full-fills were a coral-law
 * violation. The priority dot inside keeps the lawful dot colours.
 * Batch 9 (C-8/E-4): chip geometry — min-height 36, padding 7x13,
 * 13.5/500 in both states, equal weight(1f) thirds.
 */
@Composable
fun PrioritySelector(
    selected: Priority,
    onSelect: (Priority) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Priority.values().forEach { p ->
            val isSelected = p == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) {
                            NudgyPrimary
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                    )
                    .border(
                        1.dp,
                        if (isSelected) NudgyPrimary else NudgyCardBorder,
                        CircleShape
                    )
                    .clickable { onSelect(p) }
                    .heightIn(min = NudgyChipMinHeight)
                    .padding(horizontal = 13.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(priorityDotColor(p))
                    )
                    Text(
                        text = priorityLabel(p),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            NudgyCharcoal
                        },
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.5.sp
                    )
                }
            }
        }
    }
}
