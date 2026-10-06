package com.grant.freestreaminghub.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.ClassicItem
import com.grant.freestreaminghub.data.TmdbItem
import com.grant.freestreaminghub.ui.classics.ClassicCard
import com.grant.freestreaminghub.ui.components.ErrorMessage
import com.grant.freestreaminghub.ui.components.FocusMemory
import com.grant.freestreaminghub.ui.components.PositionFocusedItem
import com.grant.freestreaminghub.ui.components.PosterCard
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory


@Composable
fun HomeScreen(
    onItemClick: (TmdbItem) -> Unit,
    onSearchClick: () -> Unit,
    onBrowseClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onClassicsClick: () -> Unit,
    onClassicClick: (ClassicItem) -> Unit,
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
            is HomeUiState.Success -> HomeContent(
                rows = s.rows,
                hasServices = s.hasServices,
                onItemClick = onItemClick,
                onClassicClick = onClassicClick,
                topBar = TopBarActions(onSearchClick, onBrowseClick, onClassicsClick, onSettingsClick),
            )
        }
    }
}

@Composable
private fun HomeContent(
    rows: List<HomeRow>,
    hasServices: Boolean,
    onItemClick: (TmdbItem) -> Unit,
    onClassicClick: (ClassicItem) -> Unit,
    topBar: TopBarActions,
) {
    // At launch, focus the first poster of the first row so the first D-pad press moves right away.
    val firstKey = rows.firstOrNull()?.let { r ->
        r.items.firstOrNull()?.let { itemKey(r, it) } ?: r.classics.firstOrNull()?.let { "${r.title}/${it.id}" }
    }
    val focusMemory = rememberFocusMemory(initialKey = firstKey)

    // Keep the focused poster's top edge 150dp from the top: just below where the first row sits
    // naturally, so nothing scrolls at launch or when moving up to Search, and every row
    // below glides into the same spot with its title visible above it.
    PositionFocusedItem(parentFraction = 0f, offset = 150.dp) {
        LazyColumn(
            contentPadding = PaddingValues(vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            item(key = "topbar") { TopBar(topBar, hasServices, focusMemory) }
            items(rows, key = { it.title }) { row ->
                MediaRow(row, onItemClick, onClassicClick, focusMemory)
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
private fun MediaRow(row: HomeRow, onItemClick: (TmdbItem) -> Unit, onClassicClick: (ClassicItem) -> Unit, focusMemory: FocusMemory) {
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
                items(row.classics, key = { "c-${it.id}" }) { item ->
                    ClassicCard(
                        item = item,
                        onClick = { onClassicClick(item) },
                        progress = row.progress[item.id],
                        modifier = Modifier.rememberFocus("${row.title}/${item.id}", focusMemory),
                    )
                }
                items(row.items, key = { "${it.mediaType}-${it.id}" }) { item ->
                    PosterCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        modifier = Modifier.rememberFocus(itemKey(row, item), focusMemory),
                        badge = row.badges["${item.mediaType}-${item.id}"] ?: row.badge,
                    )
                }
            }
        }
    }
}

/** The same title can appear in two rows (e.g. Trending and Popular), so the row is part of the key. */
private fun itemKey(row: HomeRow, item: TmdbItem) = "${row.title}/${item.mediaType}-${item.id}"

/** What the buttons at the top of Home do. */
data class TopBarActions(val onSearch: () -> Unit, val onBrowse: () -> Unit, val onClassics: () -> Unit, val onSettings: () -> Unit)

/**
 * Search, Browse, and Settings buttons. Until the viewer picks their services, a hint next to
 * the buttons points them to Settings.
 */
@Composable
private fun TopBar(actions: TopBarActions, hasServices: Boolean, focusMemory: FocusMemory) {
    Row(
        modifier = Modifier.padding(start = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TopBarButton("Search", "top-search", actions.onSearch, focusMemory)
        TopBarButton("Browse", "top-browse", actions.onBrowse, focusMemory)
        TopBarButton("Classics", "top-classics", actions.onClassics, focusMemory)
        TopBarButton("Settings", "top-settings", actions.onSettings, focusMemory)
        if (!hasServices) {
            Text(
                "Tip: pick your streaming services in Settings to personalize Home",
                color = Color(0xFFBBBBBB),
                fontSize = 15.sp,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
private fun TopBarButton(label: String, key: String, onClick: () -> Unit, focusMemory: FocusMemory) {
    Button(
        onClick = onClick,
        // White when selected, dark when not, so it's obvious where the remote is.
        colors = ButtonDefaults.colors(
            containerColor = Color(0xFF2A2A2A),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        modifier = Modifier.rememberFocus(key, focusMemory),
    ) {
        Text(label, fontSize = 18.sp)
    }
}
