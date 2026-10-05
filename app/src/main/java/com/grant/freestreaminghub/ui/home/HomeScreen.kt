package com.grant.freestreaminghub.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text

@Composable
fun HomeScreen(viewModel: HomeViewModel = viewModel()) {
    // Re-composes this function whenever the ViewModel publishes a new state.
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 48.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Trending this week", color = Color.White, fontSize = 32.sp)
        when (val s = state) {
            HomeUiState.Loading -> Text("Loading…", color = Color.Gray, fontSize = 22.sp)
            is HomeUiState.Error -> Text("Couldn't load: ${s.message}", color = Color(0xFFFF8A80), fontSize = 22.sp)
            is HomeUiState.Success -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(s.trending, key = { it.id }) { item ->
                    Text(
                        text = "${item.displayTitle}  (${item.mediaType ?: "?"})",
                        color = Color.White,
                        fontSize = 20.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
