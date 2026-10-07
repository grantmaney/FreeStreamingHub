package com.grant.freestreaminghub.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.Decade
import com.grant.freestreaminghub.data.Genre
import com.grant.freestreaminghub.data.MediaFilter
import com.grant.freestreaminghub.data.SortOption
import com.grant.freestreaminghub.data.TmdbItem
import com.grant.freestreaminghub.ui.components.FocusMemory
import com.grant.freestreaminghub.ui.components.OptionDialog
import com.grant.freestreaminghub.ui.components.PosterCard
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import com.grant.freestreaminghub.ui.theme.Hub

/** Which picker dialog is open, if any. */
private enum class Picker { Media, Genre, Decade, Rating, Sort }

private val RatingOptions = listOf<Int?>(null, 6, 7, 8)

@Composable
fun BrowseScreen(onItemClick: (TmdbItem) -> Unit, viewModel: BrowseViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var picker by rememberSaveable { mutableStateOf<Picker?>(null) }
    // Focus starts on the first filter chip, and returns to the poster you opened after Back.
    val focusMemory = rememberFocusMemory(initialKey = "chip-media")
    val f = state.filters

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Hub.Ink),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp), // Columns stretch to fill the screen width.
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Browse", color = Color.White, fontSize = 32.sp)
                    FilterBar(
                        state = state,
                        focusMemory = focusMemory,
                        onOpen = { picker = it },
                        onToggleMine = { viewModel.setMyServicesOnly(!state.myServicesOnly) },
                        onToggleFree = { viewModel.setFilters(f.copy(freeOnly = !f.freeOnly)) },
                    )
                    StatusLine(state)
                }
            }
            itemsIndexed(state.items, key = { _, it -> "${it.mediaType}-${it.id}" }) { index, item ->
                // Ask for the next page when the viewer gets within ~2 rows of the end.
                if (index >= state.items.size - 12) LaunchedEffect(state.items.size) { viewModel.loadMore() }
                PosterCard(
                    item = item,
                    onClick = { onItemClick(item) },
                    modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).rememberFocus("${item.mediaType}-${item.id}", focusMemory),
                )
            }
        }
    }

    when (picker) {
        Picker.Media -> OptionDialog("Show", MediaFilter.entries, f.media, { it.label },
            onPick = { viewModel.setFilters(f.copy(media = it)); picker = null }, onDismiss = { picker = null })
        Picker.Genre -> OptionDialog("Genre", listOf<Genre?>(null) + Genre.entries, f.genre, { it?.label ?: "Any genre" },
            onPick = { viewModel.setFilters(f.copy(genre = it)); picker = null }, onDismiss = { picker = null })
        Picker.Decade -> OptionDialog("Decade", listOf<Decade?>(null) + Decade.entries, f.decade, { it?.label ?: "Any year" },
            onPick = { viewModel.setFilters(f.copy(decade = it)); picker = null }, onDismiss = { picker = null })
        Picker.Rating -> OptionDialog("Rating", RatingOptions, f.minRating, { if (it == null) "Any rating" else "★ $it+" },
            onPick = { viewModel.setFilters(f.copy(minRating = it)); picker = null }, onDismiss = { picker = null })
        Picker.Sort -> OptionDialog("Sort by", SortOption.entries, f.sort, { it.label },
            onPick = { viewModel.setFilters(f.copy(sort = it)); picker = null }, onDismiss = { picker = null })
        null -> Unit
    }
}

@OptIn(ExperimentalTvMaterial3Api::class) // tv-material's FilterChip is still marked experimental.
@Composable
private fun FilterBar(
    state: BrowseUiState,
    focusMemory: FocusMemory,
    onOpen: (Picker) -> Unit,
    onToggleMine: () -> Unit,
    onToggleFree: () -> Unit,
) {
    val f = state.filters
    val colors = FilterChipDefaults.colors(
        selectedContainerColor = Color.White.copy(alpha = 0.85f),
        selectedContentColor = Color.Black,
        // Focus is white, like every other button in the app.
        focusedContainerColor = Color.White,
        focusedContentColor = Color.Black,
        focusedSelectedContainerColor = Color.White,
        focusedSelectedContentColor = Color.Black,
    )

    @Composable
    fun Chip(key: String, label: String, active: Boolean, onClick: () -> Unit) {
        FilterChip(
            selected = active,
            onClick = onClick,
            colors = colors,
            modifier = Modifier.rememberFocus(key, focusMemory),
        ) { Text(label) }
    }

    // A little side padding so the first chip's focus zoom isn't clipped at the edge.
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
        item { Chip("chip-media", f.media.label, f.media != MediaFilter.All) { onOpen(Picker.Media) } }
        item { Chip("chip-genre", f.genre?.label ?: "Genre", f.genre != null) { onOpen(Picker.Genre) } }
        item { Chip("chip-decade", f.decade?.label ?: "Decade", f.decade != null) { onOpen(Picker.Decade) } }
        item { Chip("chip-rating", f.minRating?.let { "★ $it+" } ?: "Rating", f.minRating != null) { onOpen(Picker.Rating) } }
        item { Chip("chip-sort", "Sort: ${f.sort.label}", f.sort != SortOption.Popular) { onOpen(Picker.Sort) } }
        if (state.hasServices) {
            item { Chip("chip-mine", "My services", state.myServicesOnly, onToggleMine) }
        }
        item { Chip("chip-free", "Free only", f.freeOnly, onToggleFree) }
    }
}

@Composable
private fun StatusLine(state: BrowseUiState) {
    val text = when {
        state.error != null -> "Couldn't load: ${state.error}"
        state.loading && state.items.isEmpty() -> "Loading…"
        state.items.isEmpty() -> "Nothing matches these filters. Try loosening one."
        else -> if (state.myServicesOnly) "On your services" else "Everything (all services)"
    }
    Text(text, color = Hub.TextDim, fontSize = 15.sp, modifier = Modifier.padding(top = 2.dp))
}
