package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyError
import com.nextgentool.nudgy.ui.theme.NudgyGrab
import com.nextgentool.nudgy.ui.theme.NudgyInk
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTealDark
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.theme.NudgyTrack

/**
 * Design Fix Batch 4 — the shared sheet/dialog chrome system.
 *
 * Before this file every sheet/dialog site hand-rolled its chrome and
 * drifted: three sheet shapes, no custom drag handle, no scrim alpha,
 * no max-height, AlertDialog radius 28 / padding 24 / right-aligned
 * natural-width buttons. The prototype values (sheet: top radius 28,
 * grab 44x5 #D8DEDB margin 4/14, scrim ink 42%, content pad
 * 10/20/22+safe, max-height 88%; modal: radius 24, pad 22, overlay
 * pad 28, scrim ink 45%, title 18/700, body 13/sub lh1.5, two equal
 * flex pills ghost+teal gap 10 min-height 44) now live here once.
 * Sites migrate to [NudgySheet] / [NudgyDialog] and delete their
 * local shape/padding/handle assumptions.
 *
 * Behaviour is untouched: dismiss/back/scrim handling per site is
 * identical to the AlertDialog/ModalBottomSheet it replaces.
 */

// Chrome tokens (pure values, pinned by ThemeTokensTest).
val NudgySheetTopRadius = 28.dp
val NudgySheetHandleWidth = 44.dp
val NudgySheetHandleHeight = 5.dp
val NudgySheetScrimAlpha = 0.42f
val NudgyDialogScrimAlpha = 0.45f
val NudgyDialogRadius = 24.dp
val NudgyDialogPadding = 22.dp
val NudgyChipMinHeight = 36.dp

/** Chat UX PR-2 (U1): the chat action pill is shorter than a filter chip. */
val NudgyActionChipMinHeight = 32.dp
val NudgyPillButtonMinHeight = 44.dp
val NudgyPillButtonSmallMinHeight = 38.dp

/**
 * Shared bottom-sheet chrome. Owns shape (top-only 28), container,
 * grab handle, scrim and the 88% max-height cap. Content padding is
 * the prototype 10 top / 20 horizontal / 22+nav-bar bottom (Batch 9
 * X-1: the top 10 sits above the handle's 4/14 margins, title at
 * 33dp like the prototype). Set [applyContentPadding] = false only
 * where the content manages its own insets (the TaskDetail
 * LazyColumn, which carries the same top 10 in its contentPadding)
 * — chrome (handle/scrim/shape/cap) still applies.
 *
 * Scroll/IME: the cap is a max-height on the content column; sheets
 * keep their own verticalScroll + imePadding inside it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NudgySheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    // Boolean, not SheetState: the experimental type in the public
    // signature would force @OptIn onto every call site.
    skipPartiallyExpanded: Boolean = true,
    applyContentPadding: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = skipPartiallyExpanded
    )
    // Batch 9 X-5: the prototype 88% max-height is the whole sheet,
    // handle included — cap the content column at 88% minus the
    // handle block (4 top + 5 pill + 14 bottom = 23dp).
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.88f).dp - 23.dp
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = NudgySheetTopRadius,
            topEnd = NudgySheetTopRadius
        ),
        containerColor = NudgyCard,
        tonalElevation = 0.dp,
        scrimColor = NudgyInk.copy(alpha = NudgySheetScrimAlpha),
        dragHandle = { NudgySheetHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .then(
                    if (applyContentPadding) {
                        Modifier
                            .navigationBarsPadding()
                            .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 22.dp)
                    } else {
                        Modifier
                    }
                ),
            content = content
        )
    }
}

/** Prototype grab handle: 44x5 pill #D8DEDB, margin 4 top / 14 bottom. */
@Composable
fun NudgySheetHandle() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = NudgySheetHandleWidth, height = NudgySheetHandleHeight)
                .clip(CircleShape)
                .background(NudgyGrab)
        )
    }
}

/**
 * Sheet title row: h3 19/700 + 40dp close touch target with the
 * 22dp line close glyph in ink. [closeContentDescription] keeps the
 * caller's existing string so tests/TalkBack are unchanged.
 */
@Composable
fun NudgySheetHeader(
    title: String,
    onClose: () -> Unit,
    closeContentDescription: String?,
    modifier: Modifier = Modifier,
    closeTestTag: String? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = NudgyCharcoal,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() }
        )
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .size(40.dp)
                .then(if (closeTestTag != null) Modifier.testTag(closeTestTag) else Modifier)
        ) {
            Icon(
                imageVector = NudgyIcons.Close,
                contentDescription = closeContentDescription,
                tint = NudgyCharcoal,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

enum class NudgyPillButtonVariant { Teal, Ghost, Destructive, Soft }

enum class NudgyPillButtonSize { Regular, Small }

/**
 * Prototype .btn: pill, min-height 44, padding 10x20, 15/500.
 * Teal = primary fill/white text; Ghost = white + 1px line border +
 * ink text; Destructive = approved red fill/white text (Batch 1 D1
 * token set — the prototype has no red; delete confirms keep it).
 * Disabled keeps the M3-style grey (D7: behaviour clarity beats the
 * prototype's never-disabled buttons).
 *
 * Design Fix Batch 6 extension: Soft variant (teal-soft fill /
 * teal-dark text) + Small size = prototype .btn-sm (min-height 38,
 * padding 7x14, 14/500) for the chat confirm/receipt card buttons
 * and the Quick Chat expand pill — neither the regular pill nor the
 * selectable chip fit those sites. Regular/Teal/Ghost/Destructive
 * rendering is unchanged (dialog/sheet goldens must not diff).
 */
@Composable
fun NudgyPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    variant: NudgyPillButtonVariant = NudgyPillButtonVariant.Teal,
    size: NudgyPillButtonSize = NudgyPillButtonSize.Regular,
    testTag: String? = null,
    contentColor: Color? = null
) {
    val background = when {
        !enabled -> NudgyTrack
        variant == NudgyPillButtonVariant.Teal -> NudgyPrimary
        variant == NudgyPillButtonVariant.Destructive -> NudgyError
        variant == NudgyPillButtonVariant.Soft -> NudgyTealSoft
        else -> NudgyCard
    }
    val foreground = when {
        !enabled -> NudgyDim
        contentColor != null -> contentColor
        variant == NudgyPillButtonVariant.Ghost -> NudgyCharcoal
        variant == NudgyPillButtonVariant.Soft -> NudgyTealDark
        variant == NudgyPillButtonVariant.Destructive ->
            MaterialTheme.colorScheme.onError
        else -> MaterialTheme.colorScheme.onPrimary
    }
    val small = size == NudgyPillButtonSize.Small
    Box(
        modifier = modifier
            .heightIn(
                min = if (small) NudgyPillButtonSmallMinHeight else NudgyPillButtonMinHeight
            )
            .clip(CircleShape)
            .background(background)
            .then(
                if (variant == NudgyPillButtonVariant.Ghost && enabled) {
                    Modifier.border(1.dp, NudgyCardBorder, CircleShape)
                } else {
                    Modifier
                }
            )
            .then(
                if (testTag != null) Modifier.testTag(testTag) else Modifier
            )
            .semantics(mergeDescendants = true) {}
            .clickable(enabled = enabled, role = Role.Button) { onClick() }
            .padding(
                horizontal = if (small) 14.dp else 20.dp,
                vertical = if (small) 7.dp else 10.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = if (small) {
                MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp)
            } else {
                MaterialTheme.typography.labelLarge
            },
            color = foreground,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Shared dialog shell. AlertDialog cannot do pad22 / equal flex
 * button pair (fixed internal layout), so this is Dialog + Surface:
 * white, radius 24, padding 22, width = screen - 56 (overlay pad
 * 28), scrim ink 45%, title 18/700 margin-b 8, body 13/sub lh1.5
 * margin-b 18, button row gap 10 with dismiss ghost left / confirm
 * right, each flex:1 (D3). A lone confirm (Done-only dialogs) is
 * full-width. Dismiss/back/scrim-tap behaviour matches the
 * AlertDialog it replaces: [properties] carries the same
 * dismissOnBackPress/dismissOnClickOutside the site had.
 *
 * Content dialogs pass [content] instead of (or after) [text]; the
 * shell caps height at 88% of screen and does not scroll — long
 * content keeps its own scroll (weight(1f, fill = false) inside).
 */
@Composable
fun NudgyDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    text: String? = null,
    dismissButton: (@Composable () -> Unit)? = null,
    confirmButton: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
    content: (@Composable ColumnScope.() -> Unit)? = null
) {
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.88f).dp
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = properties.dismissOnBackPress,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        val scrimInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(NudgyInk.copy(alpha = NudgyDialogScrimAlpha))
                .clickable(
                    interactionSource = scrimInteraction,
                    indication = null
                ) {
                    if (properties.dismissOnClickOutside) onDismissRequest()
                }
                // Batch 9: prototype modal overlay padding is 28 on
                // ALL sides (P:223-228), not horizontal-only — tall
                // dialogs keep a 28dp vertical edge distance too.
                .padding(28.dp),
            contentAlignment = Alignment.Center
        ) {
            val surfaceInteraction = remember { MutableInteractionSource() }
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .clickable(
                        interactionSource = surfaceInteraction,
                        indication = null
                    ) { /* swallow: taps on the dialog never dismiss */ },
                shape = RoundedCornerShape(NudgyDialogRadius),
                color = NudgyCard,
                // Batch 9: prototype box shadow is --shadow
                // (0 8px 24px ink 6% + 0 1px 2px ink 4%); 6dp is the
                // M3 elevation approximating that blur/offset (the
                // M3 shadow alpha itself is stronger than 6%).
                shadowElevation = 6.dp,
                tonalElevation = 0.dp
            ) {
                Column(modifier = Modifier.padding(NudgyDialogPadding)) {
                    if (title != null) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = NudgyCharcoal,
                            modifier = Modifier
                                .padding(bottom = 8.dp)
                                .semantics { heading() }
                        )
                    }
                    if (text != null) {
                        // Long body text (e.g. a delete confirmation
                        // quoting an unbounded task title) scrolls
                        // inside the capped dialog instead of pushing
                        // the buttons out of reach (CodeRabbit PR
                        // #267). weight(fill = false) keeps short
                        // text at its natural height.
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.sp,
                                lineHeight = 19.5.sp
                            ),
                            color = NudgyMuted,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState())
                                .padding(
                                    bottom = if (content != null || confirmButton != null || dismissButton != null) 18.dp else 0.dp
                                )
                        )
                    }
                    if (content != null) {
                        content()
                    }
                    if (confirmButton != null || dismissButton != null) {
                        if (content != null) Spacer(Modifier.height(18.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (dismissButton != null) {
                                Box(Modifier.weight(1f)) { dismissButton() }
                            }
                            if (confirmButton != null) {
                                Box(Modifier.weight(1f)) { confirmButton() }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Prototype .chip, one spec everywhere (D4): min-height 36, padding
 * 7x13, pill, 13.5/500; unselected white + 1px line border + ink,
 * selected teal + white (500, never bold). Replaces the Create/Edit
 * 48dp Box-chips and the M3 FilterChips in sheets. Selected state
 * is announced via selectable semantics ([role] RadioButton for
 * single-choice sets, Checkbox for multi-choice). Equal-weight
 * day/category rows pass Modifier.weight(1f) — content centres.
 *
 * Design Fix Batch 6 extension: [action] chips (chat suggestion /
 * hero prompts — tapping sends a message, nothing is selected) get
 * Role.Button clickable semantics instead of selectable, and a
 * disabled alpha of 0.45 while a reply is pending. Selectable
 * rendering is unchanged (chipSpecimen golden must not diff).
 *
 * Chat UX PR-2 (U1): an [action] pill is for tapping, a bubble is
 * for reading — they must not share a face. The action variant
 * alone takes the teal-soft tint background with teal-dark text,
 * no border, and a 32dp min-height; selectable/filter chips keep
 * the white 36dp prototype spec exactly.
 */
@Composable
fun NudgyChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    role: Role = Role.RadioButton,
    testTag: String? = null,
    action: Boolean = false
) {
    Box(
        modifier = modifier
            .heightIn(
                min = if (action) {
                    NudgyActionChipMinHeight
                } else {
                    NudgyChipMinHeight
                }
            )
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .then(if (action && !enabled) Modifier.alpha(0.45f) else Modifier)
            .clip(CircleShape)
            .background(
                when {
                    selected -> NudgyPrimary
                    action -> NudgyTealSoft
                    else -> NudgyCard
                }
            )
            .then(
                if (selected || action) {
                    Modifier
                } else {
                    Modifier.border(1.dp, NudgyCardBorder, CircleShape)
                }
            )
            .semantics(mergeDescendants = true) {}
            .then(
                if (action) {
                    Modifier.clickable(enabled = enabled, role = Role.Button) { onClick() }
                } else {
                    Modifier.selectable(selected = selected, enabled = enabled, role = role) { onClick() }
                }
            )
            .padding(
                horizontal = 13.dp,
                vertical = if (action) 5.dp else 7.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = when {
                    selected -> MaterialTheme.colorScheme.onPrimary
                    // Teal text on the teal tint (the documented
                    // soft pair, 6.75:1) — never coral.
                    action -> NudgyTealDark
                    else -> NudgyCharcoal
                },
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Design Batch 8a — the shared back-bar (prototype .backbar,
 * P:334-335): 40dp back IconButton (ChevronLeft 22) at x=10
 * against the 18dp screen padding, gap 6, title headlineLarge
 * (21/800, lh26) ink at x=56, margin top 2 / bottom 12. All 13
 * back-bar sites render through here; each keeps its own testTag,
 * back content description, trailing content and callback.
 *
 * Geometry note: the prototype's margin-left -8 EXPANDS the bar
 * (CSS), so the trailing edge stays flush with the 18dp inset.
 * A bare Compose offset(-8) only shifts the drawing — trailing
 * would sit 8dp inside the inset (the old exact sites' silent
 * residual). The layout modifier below widens the row by 16dp
 * and the end padding is 8dp, so with the -8 offset the button
 * lands at x=10 AND trailing stays flush at the inset.
 *
 * [titleWeight] gives the title weight(1f) + ellipsis (group /
 * shared-list names); without it the title takes its natural
 * width and [trailing] sits after it (callers add their own
 * weighted spacer when they want trailing pushed right).
 */
@Composable
fun NudgyBackBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backContentDescription: String? = null,
    testTag: String? = null,
    backTestTag: String? = null,
    titleWeight: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val widen = 16.dp.roundToPx()
                val placeable = measurable.measure(
                    constraints.copy(
                        minWidth = constraints.minWidth + widen,
                        maxWidth = if (constraints.hasBoundedWidth) {
                            constraints.maxWidth + widen
                        } else {
                            constraints.maxWidth
                        }
                    )
                )
                layout(constraints.maxWidth, placeable.height) {
                    placeable.placeRelative(0, 0)
                }
            }
            .offset(x = (-8).dp)
            .padding(top = 2.dp, bottom = 12.dp, end = 8.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .size(40.dp)
                .then(
                    if (backTestTag != null) {
                        Modifier.testTag(backTestTag)
                    } else {
                        Modifier
                    }
                )
        ) {
            Icon(
                modifier = Modifier.size(22.dp),
                imageVector = NudgyIcons.ChevronLeft,
                contentDescription = backContentDescription
                    ?: stringResource(R.string.common_back),
                tint = NudgyCharcoal
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineLarge,
            color = NudgyCharcoal,
            modifier = if (titleWeight) Modifier.weight(1f) else Modifier,
            maxLines = if (titleWeight) 1 else Int.MAX_VALUE,
            overflow = if (titleWeight) {
                TextOverflow.Ellipsis
            } else {
                TextOverflow.Clip
            }
        )
        trailing()
    }
}
