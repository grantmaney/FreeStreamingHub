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

private val Shape = RoundedCornerShape(8.dp)

/**
 * A classic film card. Internet Archive thumbnails are often movie stills rather than posters,
 * so the title and year are printed on the card. [progress] (0..1) draws a resume bar.
 */
@Composable
fun ClassicCard(item: ClassicItem, onClick: () -> Unit, modifier: Modifier = Modifier, progress: Float? = null) {
    Card(
        onClick = onClick,
        modifier = modifier.size(width = 140.dp, height = 210.dp),
        shape = CardDefaults.shape(Shape),
        scale = CardDefaults.scale(focusedScale = 1.08f),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = Shape)),
        glow = CardDefaults.glow(focusedGlow = Glow(elevationColor = Color.White.copy(alpha = 0.35f), elevation = 16.dp)),
    ) {
        // Start with the Internet Archive thumbnail, switch to the TMDB poster if one is found.
        var image by remember(item.id) { mutableStateOf(item.imageUrl) }
        LaunchedEffect(item.id) { ClassicPosters.posterFor(item)?.let { image = it } }
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF222222))) {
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
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
                    .padding(start = 8.dp, end = 8.dp, top = 24.dp, bottom = 8.dp),
            ) {
                Text(item.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
                item.year?.let { Text(it, color = Color(0xFFBBBBBB), fontSize = 11.sp) }
            }
            Text(
                "PLAY HERE",
                color = Color.Black,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(Color(0xFF64D2FF), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            if (progress != null && progress > 0f) {
                // At least a small sliver, so "just started" is still visible.
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(6.dp).background(Color.White.copy(alpha = 0.35f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress.coerceAtLeast(0.06f)).height(6.dp).background(Color(0xFFE50914)))
            }
        }
    }
}
