package com.grant.freestreaminghub.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.data.MyService
import com.grant.freestreaminghub.data.TmdbImages
import com.grant.freestreaminghub.data.covers
import com.grant.freestreaminghub.data.WatchGroup
import com.grant.freestreaminghub.data.WatchOption
import com.grant.freestreaminghub.data.WatchProvider
import com.grant.freestreaminghub.ui.theme.Hub

private val LogoShape = RoundedCornerShape(14.dp)

/**
 * "Where to watch": one row per way of watching (Free, Free with ads, Stream, Rent or buy),
 * each with the services' app logos. The first logo takes focus when it appears, so OK on the
 * remote immediately picks the cheapest option (groups are ordered Free first).
 */
@Composable
fun WhereToWatch(
    groups: List<WatchGroup>?,
    myServices: List<MyService>,
    /** Focus the first logo when the page opens (used when there's no Play button). */
    autoFocusFirst: Boolean,
    onProviderClick: (WatchProvider, WatchOption) -> Unit,
    onTopRowFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Where to watch", color = Color.White, fontSize = 24.sp, modifier = Modifier.padding(start = 48.dp))
        when {
            groups == null -> Note("Couldn't load streaming options right now.")
            groups.isEmpty() -> Note("Not available to stream, rent, or buy in the US right now.")
            else -> groups.forEachIndexed { groupIndex, group ->
                Row(
                    verticalAlignment = Alignment.Top,
                    // Coming back up to the first row: let the screen scroll back to the title.
                    modifier = if (groupIndex == 0) {
                        Modifier.onFocusChanged { if (it.hasFocus) onTopRowFocused() }
                    } else {
                        Modifier
                    },
                ) {
                    Text(
                        text = group.option.label,
                        color = Hub.TextDim,
                        fontSize = 16.sp,
                        modifier = Modifier
                            .padding(start = 48.dp, top = 30.dp)
                            .width(120.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        // The viewer's own services go first in each group.
                        val ordered = group.providers.sortedByDescending { myServices.covers(it) }
                        itemsIndexed(ordered, key = { _, p -> p.id }) { index, provider ->
                            val isFirst = groupIndex == 0 && index == 0
                            val firstFocus = remember { FocusRequester() }
                            if (isFirst && autoFocusFirst) {
                                // Runs once this card is on screen, so its FocusRequester is attached.
                                LaunchedEffect(Unit) { firstFocus.requestFocus() }
                            }
                            ProviderCard(
                                provider = provider,
                                isMine = myServices.covers(provider),
                                onClick = { onProviderClick(provider, group.option) },
                                modifier = if (isFirst) Modifier.focusRequester(firstFocus) else Modifier,
                            )
                        }
                    }
                }
            }
        }
        // TMDB's provider data comes from JustWatch, and their terms ask for this credit.
        Text(
            "Streaming availability data from JustWatch",
            color = Hub.TextFaint,
            fontSize = 12.sp,
            modifier = Modifier.padding(start = 48.dp),
        )
    }
}

/** A focusable app logo with the service's name underneath. */
@Composable
private fun ProviderCard(provider: WatchProvider, isMine: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(88.dp)) {
        Card(
            onClick = onClick,
            modifier = modifier
                .size(72.dp)
                // Green ring = a service you have (picked in Settings).
                .then(if (isMine) Modifier.border(BorderStroke(3.dp, Hub.Mint), LogoShape) else Modifier),
            shape = CardDefaults.shape(LogoShape),
            scale = CardDefaults.scale(focusedScale = 1.12f),
            border = CardDefaults.border(
                focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = LogoShape),
            ),
            glow = CardDefaults.glow(
                focusedGlow = Glow(elevationColor = Color.White.copy(alpha = 0.35f), elevation = 12.dp),
            ),
        ) {
            AsyncImage(
                model = TmdbImages.logo(provider.logoPath),
                contentDescription = provider.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Hub.SurfaceHigh),
            )
        }
        Text(
            text = if (isMine) "✓ ${provider.name}" else provider.name,
            color = if (isMine) Hub.Mint else Hub.TextDim,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = Hub.TextDim, fontSize = 16.sp, modifier = Modifier.padding(start = 48.dp))
}
