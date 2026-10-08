package com.grant.freestreaminghub.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.League
import com.grant.freestreaminghub.data.Sports
import com.grant.freestreaminghub.data.Team
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.theme.Hub
import kotlinx.coroutines.launch

private val TileShape = RoundedCornerShape(16.dp)

/**
 * Sports teams: pick a league, then OK on a team's logo to follow or unfollow it. Followed teams
 * get a star, a "Your teams" row on the Sports page, and a row on Home on game days.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TeamsSettings(modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val favs by HubApp.settings.favoriteTeams.collectAsStateWithLifecycle(emptySet())
    var league by rememberSaveable { mutableStateOf(League.NFL) }
    // null = loading, empty = couldn't load.
    val teams by produceState<List<Team>?>(null, league) {
        value = null
        value = Sports.teams(league).orEmpty()
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(120.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 40.dp, bottom = 40.dp, end = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Sports teams", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Teams you follow get a star, a row at the top of Sports, and a row on Home on game days.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Hub.TextDim,
                )
                Text(
                    if (favs.isEmpty()) "Not following any teams yet." else "Following: " + favs.sorted().joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (favs.isEmpty()) Hub.TextFaint else Hub.Gold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 2.dp)) {
                    items(League.entries) { l ->
                        FilterChip(
                            selected = l == league,
                            onClick = { league = l },
                            colors = FilterChipDefaults.colors(
                                selectedContainerColor = Hub.Text.copy(alpha = 0.85f),
                                selectedContentColor = Hub.Ink,
                                focusedContainerColor = Hub.Text,
                                focusedContentColor = Hub.Ink,
                                focusedSelectedContainerColor = Hub.Text,
                                focusedSelectedContentColor = Hub.Ink,
                            ),
                        ) { Text(l.label) }
                    }
                }
            }
        }
        val list = teams
        when {
            list == null -> item(span = { GridItemSpan(maxLineSpan) }) { Text("Loading teams…", color = Hub.TextDim) }
            list.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) { Text("Couldn't load ${league.label} teams. Check the TV's internet.", color = Hub.TextDim) }
            else -> items(list, key = { league.name + it.id }) { t ->
                val on = t.name in favs
                TeamToggle(t, on) { scope.launch { HubApp.settings.setFavoriteTeam(t.name, !on) } }
            }
        }
    }
}

/** A team logo you can follow/unfollow. Followed = gold ring and a star. */
@Composable
private fun TeamToggle(team: Team, followed: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Card(
            onClick = {
                SoundFx.select()
                onClick()
            },
            modifier = Modifier.size(84.dp).onFocusChanged { if (it.isFocused) SoundFx.move() },
            shape = CardDefaults.shape(TileShape),
            scale = CardDefaults.scale(focusedScale = 1.12f),
            border = CardDefaults.border(
                border = if (followed) Border(BorderStroke(3.dp, Hub.Gold), shape = TileShape) else Border.None,
                focusedBorder = Border(BorderStroke(3.dp, if (followed) Hub.Gold else Color.White), shape = TileShape),
            ),
            colors = CardDefaults.colors(containerColor = Hub.SurfaceHigh),
        ) {
            Box(Modifier.fillMaxSize()) {
                AsyncImage(model = team.logo, contentDescription = team.name, modifier = Modifier.align(Alignment.Center).size(60.dp))
                if (followed) {
                    Text(
                        "★",
                        color = Hub.Ink,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).background(Hub.Gold, CircleShape),
                    )
                }
            }
        }
        Text(
            team.shortName,
            style = MaterialTheme.typography.bodySmall,
            color = if (followed) Hub.Text else Hub.TextDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
