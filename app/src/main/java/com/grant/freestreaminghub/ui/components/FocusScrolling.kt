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
