package com.grant.freestreaminghub.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.TmdbItem
import com.grant.freestreaminghub.ui.components.PosterCard
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import com.grant.freestreaminghub.ui.theme.Hub

@Composable
fun SearchScreen(
    onItemClick: (TmdbItem) -> Unit,
    viewModel: SearchViewModel = viewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()

    // Lets the keyboard's Search key jump straight to the first result.
    val firstResultFocus = remember { FocusRequester() }
    // Brings focus back to the poster you opened when you press Back from its detail page.
    val focusMemory = rememberFocusMemory()
    val hasResults = (state as? SearchUiState.Results)?.items?.isNotEmpty() == true

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Hub.Ink)
            .padding(horizontal = 48.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        SearchField(
            query = query,
            onQueryChange = viewModel::onQueryChange,
            onSubmit = { if (hasResults) firstResultFocus.requestFocus() },
        )

        when (val s = state) {
            SearchUiState.Idle -> Hint("Type a movie or TV show title.")
            SearchUiState.Loading -> Hint("Searching…")
            is SearchUiState.Error -> Hint("Couldn't search: ${s.message}")
            is SearchUiState.Results ->
                if (s.items.isEmpty()) {
                    Hint("No movies or shows found for \"${s.query}\".")
                } else {
                    LazyVerticalGrid(
                                                columns = GridCells.Adaptive(150.dp), // Columns stretch to fill the screen width.
                        contentPadding = PaddingValues(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        itemsIndexed(s.items, key = { _, it -> "${it.mediaType}-${it.id}" }) { index, item ->
                            PosterCard(
                                item = item,
                                onClick = { onItemClick(item) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(2f / 3f)
                                    .rememberFocus("${item.mediaType}-${item.id}", focusMemory)
                                    .then(if (index == 0) Modifier.focusRequester(firstResultFocus) else Modifier),
                            )
                        }
                    }
                }
        }
    }
}

/**
 * tv-material has no text field, so this styles Compose's BasicTextField.
 * With D-pad focus on it, pressing OK opens the TV's on-screen keyboard.
 */
@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, onSubmit: () -> Unit) {
    val focusRequester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current

    // Put focus in the field the first time the screen opens, so OK goes straight to the keyboard.
    // rememberSaveable survives a trip to the detail screen and back, so returning doesn't re-open the keyboard.
    var autoFocused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!autoFocused) {
            focusRequester.requestFocus()
            autoFocused = true
        }
    }

    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = TextStyle(color = Color.White, fontSize = 24.sp),
        cursorBrush = SolidColor(Color.White),
        // imeAction only picks the key's icon; keyboardActions decides what pressing it does.
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(
            onSearch = {
                keyboard?.hide()
                onSubmit()
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused },
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Hub.Surface, RoundedCornerShape(8.dp))
                    .border(
                        width = 2.dp,
                        color = if (focused) Color.White else Hub.Line,
                        shape = RoundedCornerShape(8.dp),
                    )
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                if (query.isEmpty()) {
                    Text("Search movies and TV", color = Hub.TextFaint, fontSize = 24.sp)
                }
                innerTextField()
            }
        },
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Hub.TextDim, fontSize = 20.sp)
}
