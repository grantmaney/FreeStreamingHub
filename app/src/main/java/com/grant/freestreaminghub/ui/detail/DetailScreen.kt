package com.grant.freestreaminghub.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.MyService
import com.grant.freestreaminghub.data.TmdbDetail
import com.grant.freestreaminghub.data.WatchGroup
import com.grant.freestreaminghub.data.covers
import com.grant.freestreaminghub.data.TmdbImages
import com.grant.freestreaminghub.data.WatchOption
import com.grant.freestreaminghub.data.WatchProvider
import com.grant.freestreaminghub.ui.components.ErrorMessage
import com.grant.freestreaminghub.ui.components.ScrollOnlyWhenNeeded
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun DetailScreen(viewModel: DetailViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Set when a service can't be opened, which shows the "get the app" dialog.
    var problem by remember { mutableStateOf<LaunchResult?>(null) }
    val onProviderClick: (WatchProvider, WatchOption) -> Unit = { provider, _ ->
        val result = AppLauncher.open(context, provider)
        if (result != LaunchResult.Opened) problem = result
    }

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
            is DetailUiState.Success -> DetailContent(s, viewModel, onProviderClick)
        }
    }

    when (val p = problem) {
        is LaunchResult.NotInstalled -> GetAppDialog(
            title = "Get the ${p.app.appName} app",
            message = if (p.app.appName.equals(p.provider.name, ignoreCase = true)) {
                "${p.app.appName} isn't installed on this TV. Install it from Google Play, then come back and try again."
            } else {
                "${p.provider.name} plays in the ${p.app.appName} app, which isn't installed on this TV. " +
                    "Install it from Google Play, then come back and try again."
            },
            confirmLabel = "Get it on Google Play",
            onConfirm = { problem = null; AppLauncher.openStorePage(context, p.app.packageName) },
            onDismiss = { problem = null },
        )
        is LaunchResult.UnknownApp -> GetAppDialog(
            title = "Find ${p.provider.name}",
            message = "We don't know which TV app plays ${p.provider.name} yet. Search Google Play for it?",
            confirmLabel = "Search Google Play",
            onConfirm = { problem = null; AppLauncher.searchStore(context, p.provider.name) },
            onDismiss = { problem = null },
        )
        else -> Unit
    }
}

@Composable
private fun DetailContent(
    state: DetailUiState.Success,
    viewModel: DetailViewModel,
    onProviderClick: (WatchProvider, WatchOption) -> Unit,
) {
    val detail = state.detail
    val selectedSeason by viewModel.selectedSeason.collectAsStateWithLifecycle()
    val episodes by viewModel.episodes.collectAsStateWithLifecycle()
    val myServices by HubApp.settings.myServices.collectAsStateWithLifecycle(initialValue = emptyList())
    // Where episodes open: free first, then a service you have, then whatever is listed first.
    val best = remember(state.watchGroups, myServices) { pickBest(state.watchGroups, myServices) }
    val bestGroup = best?.first
    val bestProvider = best?.second
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Box(modifier = Modifier.fillMaxSize()) {
        // Background layers stay put while the content scrolls over them.
        AsyncImage(
            model = TmdbImages.backdrop(detail.backdropPath),
            contentDescription = null, // Decorative; the title is read out below.
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Scrims (dark gradients) so the text stays readable over any image.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to Color.Black,
                        0.5f to Color.Black.copy(alpha = 0.8f),
                        1f to Color.Black.copy(alpha = 0.2f),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.35f to Color.Transparent,
                        1f to Color.Black,
                    ),
                ),
        )
        // Scrolls only when the D-pad moves focus off screen (more sections arrive later).
        ScrollOnlyWhenNeeded {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(vertical = 36.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                item(key = "hero") { Hero(detail, state.mediaType) }
                item(key = "where") {
                    WhereToWatch(
                        groups = state.watchGroups,
                        myServices = myServices,
                        onProviderClick = onProviderClick,
                        onTopRowFocused = { scope.launch { listState.animateScrollToItem(0) } },
                    )
                }
                if (state.mediaType == "tv" && detail.seasons.isNotEmpty()) {
                    item(key = "episodes") {
                        Episodes(
                            seasons = detail.seasons,
                            selectedSeason = selectedSeason,
                            episodes = episodes,
                            playHint = if (bestProvider != null) {
                                "OK opens ${bestProvider.name} · exact-episode links are coming"
                            } else {
                                "Not available to stream right now"
                            },
                            onSeasonClick = viewModel::selectSeason,
                            onEpisodeClick = {
                                if (bestProvider != null && bestGroup != null) onProviderClick(bestProvider, bestGroup.option)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Hero(detail: TmdbDetail, mediaType: String) {
    Row(
        modifier = Modifier.padding(horizontal = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = TmdbImages.poster(detail.posterPath),
            contentDescription = detail.displayTitle,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = 150.dp, height = 225.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF222222)),
        )
        Column(
            modifier = Modifier.fillMaxWidth(0.75f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = detail.displayTitle,
                color = Color.White,
                fontSize = 34.sp,
                lineHeight = 42.sp, // The default line height is too small for large text, so lines overlap.
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = infoLine(detail, mediaType),
                color = Color(0xFFDDDDDD),
                fontSize = 17.sp,
                lineHeight = 24.sp,
            )
            detail.tagline?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color(0xFFBBBBBB), fontSize = 17.sp, fontStyle = FontStyle.Italic)
            }
            Text(
                text = detail.overview.ifBlank { "No description available." },
                color = Color.White,
                fontSize = 17.sp,
                lineHeight = 24.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The best way to watch: a free option, else one of the viewer's services, else the first listed. */
private fun pickBest(groups: List<WatchGroup>?, mine: List<MyService>): Pair<WatchGroup, WatchProvider>? {
    if (groups.isNullOrEmpty()) return null
    val free = groups.firstOrNull { it.option == WatchOption.Free || it.option == WatchOption.FreeWithAds }
    free?.providers?.firstOrNull()?.let { return free to it }
    for (g in groups) g.providers.firstOrNull { mine.covers(it) }?.let { return g to it }
    return groups.first() to groups.first().providers.first()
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
