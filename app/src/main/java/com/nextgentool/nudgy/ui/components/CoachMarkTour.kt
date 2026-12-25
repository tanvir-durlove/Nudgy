package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R

/**
 * Coach-mark tour (2026-12-24, hints-tour spec §2, T1–T6 approved):
 * five steps over the real Today screen — Quick Add, the centre
 * Chat button, the Plan button, Groups, Settings. The onboarding slides stay (T4);
 * this runs once, on the first Today after sign-in/guest, for new
 * installs only (the eligibility rule lives in SettingsPreferences).
 *
 * Anchors are measured from the real layout (onGloballyPositioned /
 * boundsInRoot at the anchor sites), never hard-coded positions, so
 * small screens and large fontScale move the ring with the element.
 * Whether the ring lands exactly on the element can only be proven
 * on a device — CI pins the step flow, copy and tap-blocking only.
 */
enum class CoachTourStep(val textRes: Int) {
    QUICK_ADD(R.string.coach_tour_step_quick_add),
    CHAT(R.string.coach_tour_step_chat),
    PLAN(R.string.coach_tour_step_plan),
    GROUPS(R.string.coach_tour_step_groups),
    SETTINGS(R.string.coach_tour_step_settings);

    /** Next step, or null when this is the last (Next then finishes). */
    fun next(): CoachTourStep? = entries.getOrNull(ordinal + 1)
}

/** Where the explanation card sits relative to the highlighted anchor. */
internal enum class CoachCardPlacement { BELOW_ANCHOR, ABOVE_ANCHOR, CENTERED }

/**
 * Pure placement rule: anchor in the top half → card below it,
 * anchor in the bottom half → card above it, no (or off-screen)
 * anchor → centred card with no ring. An anchor scrolled out of
 * the viewport (Settings replay with Today left scrolled down)
 * counts as no anchor rather than ringing empty space.
 */
internal fun coachCardPlacement(
    anchor: Rect?,
    viewport: Size
): CoachCardPlacement {
    if (anchor == null || viewport.width <= 0f || viewport.height <= 0f) {
        return CoachCardPlacement.CENTERED
    }
    val visible = anchor.overlaps(Rect(Offset.Zero, viewport))
    if (!visible) return CoachCardPlacement.CENTERED
    return if (anchor.center.y < viewport.height / 2f) {
        CoachCardPlacement.BELOW_ANCHOR
    } else {
        CoachCardPlacement.ABOVE_ANCHOR
    }
}

/**
 * The full-screen tour overlay. It consumes every tap outside the
 * card's Next/Skip buttons (the dim layer is clickable with no
 * indication), so no tab or field behind it can be reached while
 * the tour runs. TalkBack reads the step text (live region, so a
 * step change is announced) and the two real buttons.
 *
 * [anchorInRoot] is the highlighted element's boundsInRoot, as
 * reported by its onGloballyPositioned; this overlay measures its
 * own root bounds and converts, so the ring tracks the element
 * wherever the Scaffold put it.
 */
@Composable
fun CoachMarkTourOverlay(
    step: CoachTourStep,
    anchorInRoot: Rect?,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    // Step 1 teaches the timed-sentence example only while the
    // chat engine actually parses it; flag off, Quick Add saves
    // the whole line as today's title, so the copy stays plain.
    quickAddEngineV2: Boolean = true
) {
    val teal = colorResource(R.color.nudgy_teal)
    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { overlayOrigin = it.boundsInRoot().topLeft }
            .testTag("coach_tour_overlay")
    ) {
        val density = LocalDensity.current
        val viewportPx = with(density) {
            Size(maxWidth.toPx(), maxHeight.toPx())
        }
        val anchor = anchorInRoot?.translate(-overlayOrigin)
        val placement = coachCardPlacement(anchor, viewportPx)
        val ringAnchor = if (placement == CoachCardPlacement.CENTERED) {
            null
        } else {
            anchor
        }

        // Dim layer with a clear hole + teal ring around the anchor.
        // The offscreen layer lets BlendMode.Clear punch the hole;
        // the clickable on the same box swallows every other tap.
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { /* modal: taps outside Next/Skip do nothing */ }
        ) {
            drawRect(color = Color.Black.copy(alpha = 0.45f))
            if (ringAnchor != null) {
                val pad = 6.dp.toPx()
                val hole = Rect(
                    left = ringAnchor.left - pad,
                    top = ringAnchor.top - pad,
                    right = ringAnchor.right + pad,
                    bottom = ringAnchor.bottom + pad
                )
                val radius = CornerRadius(16.dp.toPx(), 16.dp.toPx())
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = hole.topLeft,
                    size = hole.size,
                    cornerRadius = radius,
                    blendMode = BlendMode.Clear
                )
                drawRoundRect(
                    color = teal,
                    topLeft = hole.topLeft,
                    size = hole.size,
                    cornerRadius = radius,
                    style = Stroke(width = 3.dp.toPx())
                )
            }
        }

        // Explanation card. Placement is anchor-relative; the card
        // itself is width-capped and height-capped + scrollable, so
        // small screens and fontScale 1.3 keep Next/Skip reachable.
        // The card's height cap is the space actually left on its
        // side of the anchor, so on a small screen (or fontScale
        // 1.3) it scrolls internally instead of running off the
        // edge with Next/Skip unreachable.
        var cardMaxHeight = maxHeight - 32.dp
        val cardModifier = when (placement) {
            CoachCardPlacement.BELOW_ANCHOR -> {
                val topDp = with(density) {
                    ((anchor?.bottom ?: 0f) + 18.dp.toPx()).toDp()
                }.coerceIn(16.dp, (maxHeight - 220.dp).coerceAtLeast(16.dp))
                cardMaxHeight = maxHeight - topDp - 16.dp
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topDp)
            }
            CoachCardPlacement.ABOVE_ANCHOR -> {
                val bottomDp = with(density) {
                    (viewportPx.height - (anchor?.top ?: viewportPx.height) +
                        18.dp.toPx()).toDp()
                }.coerceIn(16.dp, (maxHeight - 220.dp).coerceAtLeast(16.dp))
                cardMaxHeight = maxHeight - bottomDp - 16.dp
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomDp)
            }
            CoachCardPlacement.CENTERED -> Modifier.align(Alignment.Center)
        }
        Surface(
            modifier = cardModifier
                .padding(horizontal = 16.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .heightIn(max = cardMaxHeight)
                .testTag("coach_tour_card"),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 8.dp
        ) {
            // Counter, text and the Next/Skip row are all fixed;
            // the text is line-capped so a small display at
            // fontScale 1.3 cannot push the buttons off the card
            // (CI caught exactly that with a scrolling card).
            Column(
                modifier = Modifier.padding(20.dp)
            ) {
                Text(
                    text = stringResource(
                        R.string.coach_tour_step_counter,
                        step.ordinal + 1,
                        CoachTourStep.entries.size
                    ),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = teal,
                    modifier = Modifier.testTag("coach_tour_counter")
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        if (step == CoachTourStep.QUICK_ADD &&
                            !quickAddEngineV2
                        ) {
                            R.string.coach_tour_step_quick_add_plain
                        } else {
                            step.textRes
                        }
                    ),
                    fontSize = 16.sp,
                    lineHeight = 23.sp,
                    maxLines = 6,
                    overflow = androidx.compose.ui.text.style
                        .TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .testTag("coach_tour_text")
                        .semantics {
                            liveRegion = LiveRegionMode.Polite
                        }
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onSkip,
                        modifier = Modifier.testTag("coach_tour_skip")
                    ) {
                        Text(
                            text = stringResource(R.string.coach_tour_skip),
                            color = teal,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Button(
                        onClick = onNext,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = teal,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("coach_tour_next")
                    ) {
                        Text(
                            text = stringResource(R.string.coach_tour_next),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
