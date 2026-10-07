package com.grant.freestreaminghub.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.data.TmdbEpisode
import com.grant.freestreaminghub.ui.components.Badge
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import com.grant.freestreaminghub.data.TmdbImages
import com.grant.freestreaminghub.data.TmdbSeasonSummary
import kotlinx.coroutines.launch
import com.grant.freestreaminghub.ui.theme.Hub

private val StillShape = RoundedCornerShape(8.dp)

/**
 * Season picker plus a row of episode cards for the selected season.
 * Focusing an episode shows its description underneath; OK calls [onEpisodeClick].
 * [playHint] (e.g. "OK opens Hulu") tells the viewer what OK will do.
 * [onDrive]: (season, episode) pairs that are on the WebDAV drive; their cards get a "PLAY IN HUB" badge.
 */
@OptIn(ExperimentalTvMaterial3Api::class) // tv-material's FilterChip is still marked experimental.
@Composable
fun Episodes(
    seasons: List<TmdbSeasonSummary>,
    selectedSeason: Int?,
    episodes: EpisodesUiState,
    playHint: String,
    onSeasonClick: (Int) -> Unit,
    onEpisodeClick: (TmdbEpisode) -> Unit,
    onDrive: Set<Pair<Int, Int>> = emptySet(),
) {
    // Keyed on the season so switching seasons clears the previous season's description.
    var focusedEpisode by remember(selectedSeason) { mutableStateOf<TmdbEpisode?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.padding(start = 48.dp)) {
            Text("Episodes", color = Color.White, fontSize = 24.sp)
            Text(playHint, color = Hub.TextFaint, fontSize = 13.sp)
        }

        if (seasons.size > 1) {
            // Coming back up into the chips lands on the last chip used (the selected season),
            // not whichever chip happens to sit above the focused episode.
            val selectedChip = remember { FocusRequester() }
            LazyRow(
                modifier = Modifier.focusRestorer(selectedChip),
                contentPadding = PaddingValues(horizontal = 48.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(seasons, key = { it.id }) { season ->
                    FilterChip(
                        modifier = if (season.seasonNumber == selectedSeason) Modifier.focusRequester(selectedChip) else Modifier,
                        selected = season.seasonNumber == selectedSeason,
                        onClick = { onSeasonClick(season.seasonNumber) },
                        // Selected season: a bright fill so it stands out from the others.
                        colors = FilterChipDefaults.colors(
                            selectedContainerColor = Color.White.copy(alpha = 0.85f),
                            selectedContentColor = Color.Black,
                            focusedContainerColor = Color.White,
                            focusedContentColor = Color.Black,
                            focusedSelectedContainerColor = Color.White,
                            focusedSelectedContentColor = Color.Black,
                        ),
                    ) {
                        Text(season.name.ifBlank { "Season ${season.seasonNumber}" })
                    }
                }
            }
        }

        // Description of the focused episode, above the row so it stays on screen.
        // Fixed height so the page doesn't jump as descriptions of different lengths appear.
        Text(
            text = focusedEpisode?.let { ep ->
                val about = ep.overview.ifBlank { "No description for this episode." }
                val drive = if ((ep.seasonNumber to ep.episodeNumber) in onDrive) " · On your drive" else ""
                "S${ep.seasonNumber} E${ep.episodeNumber} · ${ep.name}$drive\n$about"
            } ?: "Select an episode to see what it's about.",
            color = Hub.TextDim,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = 48.dp)
                .fillMaxWidth(0.75f)
                .height(66.dp),
        )

        when (episodes) {
            EpisodesUiState.Loading -> RowPlaceholder("Loading episodes…")
            is EpisodesUiState.Error -> RowPlaceholder("Couldn't load episodes: ${episodes.message}")
            is EpisodesUiState.Loaded ->
                if (episodes.episodes.isEmpty()) {
                    RowPlaceholder("No episodes listed for this season yet.")
                } else {
                    LazyRow(
                        modifier = Modifier.focusRestorer(),
                        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        items(episodes.episodes, key = { it.id }) { episode ->
                            EpisodeCard(
                                episode = episode,
                                onDrive = (episode.seasonNumber to episode.episodeNumber) in onDrive,
                                onClick = { onEpisodeClick(episode) },
                                onFocused = { focusedEpisode = episode },
                            )
                        }
                    }
                }
        }

    }
}

@Composable
private fun EpisodeCard(episode: TmdbEpisode, onDrive: Boolean, onClick: () -> Unit, onFocused: () -> Unit) {
    // On focus, scroll the whole column (still + title + runtime) into view, not just the still.
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    Column(
        modifier = Modifier
            .width(240.dp)
            .bringIntoViewRequester(bringIntoView),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Card(
            onClick = onClick,
            modifier = Modifier
                .size(width = 240.dp, height = 135.dp)
                .onFocusChanged {
                    if (it.isFocused) {
                        onFocused()
                        scope.launch { bringIntoView.bringIntoView() }
                    }
                },
            shape = CardDefaults.shape(StillShape),
            scale = CardDefaults.scale(focusedScale = 1.06f),
            border = CardDefaults.border(
                focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = StillShape),
            ),
            glow = CardDefaults.glow(
                focusedGlow = Glow(elevationColor = Color.White.copy(alpha = 0.3f), elevation = 12.dp),
            ),
        ) {
            Box {
                AsyncImage(
                    model = TmdbImages.still(episode.stillPath),
                    contentDescription = episode.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Hub.Surface),
                )
                if (onDrive) Badge("▶  PLAY IN HUB", Modifier.align(Alignment.TopStart).padding(8.dp), color = Hub.Mint)
            }
        }
        Text(
            text = "${episode.episodeNumber}. ${episode.name}",
            color = Color.White,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        episode.runtime?.takeIf { it > 0 }?.let {
            Text("$it min", color = Hub.TextFaint, fontSize = 13.sp)
        }
    }
}

/**
 * Stands in for the episode row while loading (or when empty) at the same height,
 * so the page doesn't shrink and jump when switching seasons.
 */
@Composable
private fun RowPlaceholder(text: String) {
    Text(
        text,
        color = Hub.TextDim,
        fontSize = 16.sp,
        modifier = Modifier
            .padding(start = 48.dp, top = 10.dp)
            .height(EpisodeRowHeight),
    )
}

/** Card (135) + gaps and title/runtime lines + row padding: the height of a loaded episode row. */
private val EpisodeRowHeight = 215.dp
