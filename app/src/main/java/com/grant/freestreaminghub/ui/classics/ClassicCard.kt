package com.grant.freestreaminghub.ui.classics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.data.ClassicItem
import com.grant.freestreaminghub.data.ClassicPosters
import com.grant.freestreaminghub.ui.components.Badge
import com.grant.freestreaminghub.ui.components.CardShape
import com.grant.freestreaminghub.ui.components.ProgressBar
import com.grant.freestreaminghub.ui.components.hubCardBorder
import com.grant.freestreaminghub.ui.components.hubCardGlow
import com.grant.freestreaminghub.ui.theme.Hub
import androidx.compose.ui.focus.onFocusChanged
import com.grant.freestreaminghub.ui.components.SoundFx

/**
 * A classic film card. Internet Archive thumbnails are often movie stills rather than posters,
 * so the title and year are printed on the card. [progress] (0..1) draws a resume bar.
 */
@Composable
fun ClassicCard(
    item: ClassicItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    onLongClick: (() -> Unit)? = null,
    /** "PLAY HERE" tag; off on the Classics page, where every film plays here. */
    showBadge: Boolean = true,
) {
    Card(
        onClick = { SoundFx.select(); onClick() },
        onLongClick = onLongClick,
        modifier = modifier.size(width = 136.dp, height = 204.dp).onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = CardDefaults.shape(CardShape),
        scale = CardDefaults.scale(focusedScale = 1.1f),
        border = hubCardBorder(),
        glow = hubCardGlow(),
    ) {
        // Start with the Internet Archive thumbnail, switch to the TMDB poster if one is found.
        var image by remember(item.id) { mutableStateOf(item.imageUrl) }
        LaunchedEffect(item.id) { ClassicPosters.posterFor(item)?.let { image = it } }
        Box(modifier = Modifier.fillMaxSize().background(Hub.Surface)) {
            AsyncImage(
                model = image,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color.Black.copy(alpha = 0.75f), 1f to Color.Black.copy(alpha = 0.95f)))
                    .padding(start = 8.dp, end = 8.dp, top = 40.dp, bottom = 8.dp),
            ) {
                Text(item.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
                item.year?.let { Text(it, color = Hub.TextDim, fontSize = 11.sp) }
                if (progress != null && progress > 0f) {
                    ProgressBar(progress, Modifier.fillMaxWidth().padding(top = 6.dp))
                }
            }
            if (showBadge) Badge("PLAY HERE", Modifier.align(Alignment.TopStart).padding(7.dp), color = Hub.Cyan)
        }
    }
}
