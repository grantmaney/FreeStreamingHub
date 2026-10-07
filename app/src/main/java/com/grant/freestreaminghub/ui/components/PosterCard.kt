package com.grant.freestreaminghub.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.data.TmdbImages
import com.grant.freestreaminghub.data.TmdbItem
import com.grant.freestreaminghub.ui.theme.Hub
import androidx.compose.ui.focus.onFocusChanged

val CardShape = RoundedCornerShape(12.dp)

/** How every focusable card in the app looks when the remote lands on it. */
@Composable
fun hubCardBorder() = CardDefaults.border(focusedBorder = Border(BorderStroke(2.5.dp, Hub.Text), shape = CardShape))

@Composable
fun hubCardGlow() = CardDefaults.glow(focusedGlow = Glow(elevationColor = Hub.Violet.copy(alpha = 0.55f), elevation = 20.dp))

/**
 * A focusable poster. When focused it zooms, gets a crisp white edge, and glows violet.
 * [badge] adds a label (e.g. "FREE"); [progress] (0..1) adds a progress bar along the bottom.
 */
@Composable
fun PosterCard(
    item: TmdbItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    progress: Float? = null,
    onLongClick: (() -> Unit)? = null,
) {
    Card(
        onClick = { SoundFx.select(); onClick() },
        onLongClick = onLongClick,
        modifier = modifier.size(width = 136.dp, height = 204.dp).onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = CardDefaults.shape(shape = CardShape),
        scale = CardDefaults.scale(focusedScale = 1.1f),
        border = hubCardBorder(),
        glow = hubCardGlow(),
    ) {
        Box(Modifier.fillMaxSize().background(Hub.Surface), contentAlignment = Alignment.Center) {
            // Under the image, so it shows while loading or when there's no poster.
            Text(
                item.displayTitle,
                style = MaterialTheme.typography.titleSmall,
                color = Hub.TextDim,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(10.dp),
            )
            AsyncImage(
                model = TmdbImages.poster(item.posterPath),
                contentDescription = item.displayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (badge != null) Badge(badge, Modifier.align(Alignment.TopStart).padding(7.dp))
            if (progress != null) {
                ProgressBar(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp))
            }
        }
    }
}
