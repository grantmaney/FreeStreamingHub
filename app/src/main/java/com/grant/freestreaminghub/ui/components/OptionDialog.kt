package com.grant.freestreaminghub.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ListItem
import androidx.tv.material3.Text
import com.grant.freestreaminghub.ui.theme.Hub

/**
 * A pop-up list for picking one option with the remote (e.g. a genre). Focus starts on the
 * current choice; OK picks, Back cancels.
 */
@Composable
fun <T> OptionDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val selectedFocus = remember { FocusRequester() }
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(380.dp)
                .background(Hub.Surface, RoundedCornerShape(16.dp))
                .padding(vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, color = Color.White, fontSize = 22.sp, modifier = Modifier.padding(horizontal = 24.dp))
            LazyColumn(
                modifier = Modifier.heightIn(max = 400.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                // Start scrolled to the current choice so its row exists and can take focus.
                state = rememberLazyListState(selectedIndex),
            ) {
                itemsIndexed(options) { index, option ->
                    val isSelected = index == selectedIndex
                    if (isSelected) LaunchedEffect(Unit) { selectedFocus.requestFocus() }
                    ListItem(
                        selected = isSelected,
                        onClick = { onPick(option) },
                        headlineContent = { Text(label(option) + if (isSelected) "  ✓" else "") },
                        modifier = if (isSelected) Modifier.focusRequester(selectedFocus) else Modifier,
                    )
                }
            }
        }
    }
}
