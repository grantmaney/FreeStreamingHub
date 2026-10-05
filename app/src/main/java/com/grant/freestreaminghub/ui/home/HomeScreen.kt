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
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.TmdbItem
import com.grant.freestreaminghub.ui.components.PosterCard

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
            HomeUiState.Loading -> Message("Loading…")
            is HomeUiState.Error -> Message("Couldn't load: ${s.message}")
            is HomeUiState.Success -> LazyColumn(
                contentPadding = PaddingValues(vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                item(key = "search") {
                    Button(
                        onClick = onSearchClick,
                        modifier = Modifier.padding(start = 48.dp),
                    ) {
                        Text("Search", fontSize = 18.sp)
                    }
                }
                items(s.rows, key = { it.title }) { row ->
                    MediaRow(row, onItemClick)
                }
            }
        }
    }
}

@Composable
private fun MediaRow(row: HomeRow, onItemClick: (TmdbItem) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = row.title,
            color = Color.White,
            fontSize = 24.sp,
            modifier = Modifier.padding(start = 48.dp),
        )
        LazyRow(
            // Side padding leaves room for the focused card to grow without being clipped.
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(row.items, key = { "${it.mediaType}-${it.id}" }) { item ->
                PosterCard(item = item, onClick = { onItemClick(item) })
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(text, color = Color.LightGray, fontSize = 22.sp, modifier = Modifier.padding(48.dp))
}
