package com.grant.freestreaminghub.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.data.TmdbDetail
import com.grant.freestreaminghub.data.TmdbImages
import com.grant.freestreaminghub.ui.components.ErrorMessage
import java.util.Locale

@Composable
fun DetailScreen(viewModel: DetailViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when (val s = state) {
            DetailUiState.Loading -> Message("Loading…")
            is DetailUiState.Error -> ErrorMessage(
                message = "Couldn't load this title. Check the TV's internet connection.",
                details = s.message,
                onRetry = viewModel::load,
            )
            is DetailUiState.Success -> DetailContent(s.detail, s.mediaType)
        }
    }
}

@Composable
private fun DetailContent(detail: TmdbDetail, mediaType: String) {
    Box(modifier = Modifier.fillMaxSize()) {
        // Layer 1: the backdrop image fills the screen.
        AsyncImage(
            model = TmdbImages.backdrop(detail.backdropPath),
            contentDescription = null, // Decorative; the title is read out below.
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Layer 2: scrims (dark gradients) so the text stays readable over any image.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to Color.Black,
                        0.45f to Color.Black.copy(alpha = 0.75f),
                        1f to Color.Transparent,
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.6f to Color.Transparent,
                        1f to Color.Black,
                    ),
                ),
        )
        // Layer 3: poster and text.
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 48.dp, vertical = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = TmdbImages.poster(detail.posterPath),
                contentDescription = detail.displayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 200.dp, height = 300.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF222222)),
            )
            Column(
                modifier = Modifier.fillMaxWidth(0.6f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = detail.displayTitle,
                    color = Color.White,
                    fontSize = 40.sp,
                    lineHeight = 48.sp, // The default line height is too small for 40sp, so lines overlap.
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = infoLine(detail, mediaType),
                    color = Color(0xFFDDDDDD),
                    fontSize = 18.sp,
                    lineHeight = 26.sp,
                )
                detail.tagline?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = Color(0xFFBBBBBB), fontSize = 18.sp, fontStyle = FontStyle.Italic)
                }
                Text(
                    text = detail.overview.ifBlank { "No description available." },
                    color = Color.White,
                    fontSize = 18.sp,
                    lineHeight = 26.sp,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** e.g. "2025  ·  ★ 7.8  ·  2h 5m  ·  Action, Comedy". Missing parts are skipped. */
private fun infoLine(detail: TmdbDetail, mediaType: String): String {
    val parts = mutableListOf<String>()
    detail.year?.let { parts += it }
    if (detail.voteAverage > 0) parts += "★ " + String.format(Locale.US, "%.1f", detail.voteAverage)
    if (mediaType == "tv") {
        detail.numberOfSeasons?.let { parts += if (it == 1) "1 season" else "$it seasons" }
    } else {
        detail.runtime?.takeIf { it > 0 }?.let { parts += formatRuntime(it) }
    }
    if (detail.genres.isNotEmpty()) parts += detail.genres.take(3).joinToString(", ") { it.name }
    return parts.joinToString("  ·  ")
}

/** 125 -> "2h 5m", 45 -> "45m". */
private fun formatRuntime(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

@Composable
private fun Message(text: String) {
    Text(text, color = Color.LightGray, fontSize = 22.sp, modifier = Modifier.padding(48.dp))
}
