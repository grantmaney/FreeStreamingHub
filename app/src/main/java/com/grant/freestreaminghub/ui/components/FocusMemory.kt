package com.grant.freestreaminghub.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

/**
 * Remembers which item on a screen had D-pad focus, so it can be focused again
 * when you come back to the screen (e.g. pressing Back from a detail page).
 *
 * Why this is needed: when you navigate away, Compose disposes the screen's UI,
 * including focus. `lastKey` is kept with rememberSaveable, which survives the back stack.
 * `shouldRestore` uses plain remember, so it resets to true each time the screen is shown.
 */
@Stable
class FocusMemory internal constructor(savedKey: MutableState<String?>) {
    /** Key of the most recently focused item, or null if nothing has been focused yet. */
    var lastKey by savedKey
    internal var shouldRestore by mutableStateOf(true)
}

/** [initialKey] is focused the first time the screen opens (null = don't focus anything). */
@Composable
fun rememberFocusMemory(initialKey: String? = null): FocusMemory {
    val savedKey = rememberSaveable { mutableStateOf(initialKey) }
    return remember { FocusMemory(savedKey) }
}

/**
 * Tracks focus for one item under [key], and focuses it when the screen is shown
 * if it was the last focused item. Keys must be unique on the screen.
 */
@Composable
fun Modifier.rememberFocus(key: String, memory: FocusMemory): Modifier {
    val requester = remember { FocusRequester() }
    if (memory.shouldRestore && key == memory.lastKey) {
        // Runs after this item is on screen, so its FocusRequester is attached.
        LaunchedEffect(Unit) {
            requester.requestFocus()
            memory.shouldRestore = false
        }
    }
    return this
        .focusRequester(requester)
        .onFocusChanged { if (it.isFocused) memory.lastKey = key }
}
