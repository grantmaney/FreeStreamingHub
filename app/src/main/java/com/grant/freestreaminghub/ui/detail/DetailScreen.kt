package com.grant.freestreaminghub.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.data.TmdbDetail
import com.grant.freestreaminghub.data.TmdbImages

@Composable
fun DetailScreen(viewModel: DetailViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(48.dp),
    ) {
        when (val s = state) {
            DetailUiState.Loading -> Text("Loading…", color = Color.LightGray, fontSize = 22.sp)
            is DetailUiState.Error -> Text("Couldn't load: ${s.message}", color = Color.LightGray, fontSize = 22.sp)
            is DetailUiState.Success -> DetailContent(s.detail)
        }
    }
}

@Composable
private fun DetailContent(detail: TmdbDetail) {
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        AsyncImage(
            model = TmdbImages.poster(detail.posterPath),
            contentDescription = detail.displayTitle,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = 240.dp, height = 360.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF222222)),
        )
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(detail.displayTitle, color = Color.White, fontSize = 36.sp)
            detail.year?.let { Text(it, color = Color.LightGray, fontSize = 20.sp) }
            Text(detail.overview, color = Color.White, fontSize = 18.sp)
        }
    }
}
