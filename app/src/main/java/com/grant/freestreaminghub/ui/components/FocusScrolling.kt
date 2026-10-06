package com.grant.freestreaminghub.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Makes lazy lists inside [content] scroll so the focused item always lands in the same spot,
 * like the Google TV home screen. Pressing the D-pad then slides the content under a fixed
 * focus position, instead of focus walking to the screen edge and the list jumping.
 *
 * The spot is [parentFraction] of the way along the list (0 = start, 0.5 = middle) plus [offset].
 *
 * How it works: when an item gains focus, Compose asks the nearest scrollable list how far to
 * scroll to bring it into view. LocalBringIntoViewSpec lets us answer that question ourselves.
 * Lists can't scroll past their ends, so the first and last items still sit naturally.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PositionFocusedItem(
    parentFraction: Float,
    offset: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val offsetPx = with(LocalDensity.current) { offset.toPx() }
    val spec = remember(parentFraction, offsetPx) {
        object : BringIntoViewSpec {
            // offset: where the item's leading edge is now, relative to the list's start.
            // Returning (current position - target position) scrolls it to the target.
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                offset - (parentFraction * containerSize + offsetPx)
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * Makes lazy lists inside [content] scroll only as far as needed to show the focused item,
 * and not at all if it's already fully visible. Compose on Android TV defaults to "pivot"
 * scrolling everywhere, which suits poster rows but makes pages like the detail screen
 * jump when focus moves between items that are already on screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScrollOnlyWhenNeeded(edgeMargin: Dp = 56.dp, content: @Composable () -> Unit) {
    // Items count as "visible" only if they're at least edgeMargin away from the top/bottom
    // edge, which leaves room for the focus zoom and for what comes next (e.g. a caption).
    val marginPx = with(LocalDensity.current) { edgeMargin.toPx() }
    val spec = remember(marginPx) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val start = offset - marginPx
                val end = offset + size + marginPx
                return when {
                    start >= 0f && end <= containerSize -> 0f // Already comfortably visible.
                    start < 0f || end - start > containerSize -> start // Too high (or too big): align its top.
                    else -> end - containerSize // Too low: scroll just enough.
                }
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}
