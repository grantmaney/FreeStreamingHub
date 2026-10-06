package com.grant.freestreaminghub.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.TmdbItem
import com.grant.freestreaminghub.ui.components.ErrorMessage
import com.grant.freestreaminghub.ui.components.FocusMemory
import com.grant.freestreaminghub.ui.components.PositionFocusedItem
import com.grant.freestreaminghub.ui.components.PosterCard
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory

private const val SEARCH_BUTTON_KEY = "search-button"

@Composable
fun HomeScreen(
    onItemClick: (TmdbItem) -> Unit,
    onSearchClick: () -> Unit,
    viewModel: HomeViewModel = viewModel(),
) {
    // Re-composes this function whenever the ViewModel publishes a new state.
    val state by viewModel.state.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when (val s = state) {
            HomeUiState.Loading -> Text(
                "Loading…",
                color = Color.LightGray,
                fontSize = 22.sp,
                modifier = Modifier.padding(48.dp),
            )
            is HomeUiState.Error -> ErrorMessage(
                message = "Couldn't load the catalog. Check the TV's internet connection.",
                details = s.message,
                onRetry = viewModel::load,
            )
            is HomeUiState.Success -> HomeContent(s.rows, onItemClick, onSearchClick)
        }
    }
}

@Composable
private fun HomeContent(
    rows: List<HomeRow>,
    onItemClick: (TmdbItem) -> Unit,
    onSearchClick: () -> Unit,
) {
    // At launch, focus the first Trending poster so the first D-pad press moves right away.
    val firstKey = rows.firstOrNull()?.items?.firstOrNull()?.let { itemKey(rows.first(), it) }
    val focusMemory = rememberFocusMemory(initialKey = firstKey)

    // Keep the focused poster's top edge 150dp from the top: just below where the first row sits
    // naturally, so nothing scrolls at launch or when moving up to Search, and every row
    // below glides into the same spot with its title visible above it.
    PositionFocusedItem(parentFraction = 0f, offset = 150.dp) {
        LazyColumn(
            contentPadding = PaddingValues(vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            item(key = "search") {
                Button(
                    onClick = onSearchClick,
                    // White when selected, dark when not, so it's obvious where the remote is.
                    colors = ButtonDefaults.colors(
                        containerColor = Color(0xFF2A2A2A),
                        contentColor = Color.White,
                        focusedContainerColor = Color.White,
                        focusedContentColor = Color.Black,
                    ),
                    modifier = Modifier
                        .padding(start = 48.dp)
                        .rememberFocus(SEARCH_BUTTON_KEY, focusMemory),
                ) {
                    Text("Search", fontSize = 18.sp)
                }
            }
            items(rows, key = { it.title }) { row ->
                MediaRow(row, onItemClick, focusMemory)
            }
            item(key = "attribution") {
                // Required by TMDB's API terms. A full About screen with logos comes later.
                Text(
                    "Movie and TV data from TMDB. This product uses the TMDB API but is not " +
                        "endorsed or certified by TMDB. Streaming availability from JustWatch.",
                    color = Color.Gray,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 48.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun MediaRow(row: HomeRow, onItemClick: (TmdbItem) -> Unit, focusMemory: FocusMemory) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = row.title,
            color = Color.White,
            fontSize = 24.sp,
            modifier = Modifier.padding(start = 48.dp),
        )
        // Pin the focused poster at the left margin; pressing right slides the row under it.
        PositionFocusedItem(parentFraction = 0f, offset = 48.dp) {
            LazyRow(
                // Side padding leaves room for the focused card to grow without being clipped.
                contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(row.items, key = { "${it.mediaType}-${it.id}" }) { item ->
                    PosterCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        modifier = Modifier.rememberFocus(itemKey(row, item), focusMemory),
                    )
                }
            }
        }
    }
}

/** The same title can appear in two rows (e.g. Trending and Popular), so the row is part of the key. */
private fun itemKey(row: HomeRow, item: TmdbItem) = "${row.title}/${item.mediaType}-${item.id}"
