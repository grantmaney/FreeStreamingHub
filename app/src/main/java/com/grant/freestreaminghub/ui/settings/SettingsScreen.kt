package com.grant.freestreaminghub.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.data.TmdbImages
import com.grant.freestreaminghub.BuildConfig
import com.grant.freestreaminghub.ui.components.SecondaryButton
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import com.grant.freestreaminghub.data.PlaybackPrefs
import com.grant.freestreaminghub.data.WatchProvider
import androidx.tv.material3.MaterialTheme
import com.grant.freestreaminghub.ui.components.ErrorMessage
import com.grant.freestreaminghub.ui.theme.Hub

private val LogoShape = RoundedCornerShape(14.dp)
private val SelectedGreen = Hub.Mint

@Composable
fun SettingsScreen(viewModel: SettingsViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Hub.Ink),
    ) {
        when (val s = state) {
            SettingsUiState.Loading -> Text("Loading services…", color = Hub.TextDim, fontSize = 22.sp, modifier = Modifier.padding(48.dp))
            is SettingsUiState.Error -> ErrorMessage(
                message = "Couldn't load the list of streaming services.",
                details = s.message,
                onRetry = viewModel::loadCatalog,
            )
            is SettingsUiState.Ready -> ServicesGrid(s.services, viewModel::toggle, viewModel::detectInstalled, playback, viewModel::updatePlayback)
        }
    }
}

@Composable
private fun ServicesGrid(
    services: List<ServiceChoice>,
    onToggle: (WatchProvider, Boolean) -> Unit,
    onDetect: () -> Unit,
    playback: PlaybackPrefs,
    onPlayback: ((PlaybackPrefs) -> PlaybackPrefs) -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    // Focus the first logo once when the screen opens (not again when it scrolls back into view).
    var didAutoFocus by rememberSaveable { mutableStateOf(false) }
    val count = services.count { it.selected }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(130.dp),
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                Text("Settings", style = MaterialTheme.typography.displaySmall)
                Text("My streaming services", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))
                Text(
                    "Pick the services you pay for. Home will only show what you can watch: your services plus free. " +
                        "Search still covers everything." + if (count > 0) "  ·  $count selected" else "",
                    color = Hub.TextDim,
                    fontSize = 15.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    SecondaryButton("Detect from this TV", onDetect)
                    Spacer(Modifier.width(16.dp))
                    Text(
                        "Selects services whose apps are installed. Untick any you don't subscribe to.",
                        color = Hub.TextFaint,
                        fontSize = 14.sp,
                    )
                }
            }
        }
        itemsIndexed(services, key = { _, s -> s.provider.id }) { index, choice ->
            if (index == 0 && !didAutoFocus) {
                LaunchedEffect(Unit) {
                    firstFocus.requestFocus()
                    didAutoFocus = true
                }
            }
            ServiceToggle(
                choice = choice,
                onClick = { onToggle(choice.provider, !choice.selected) },
                modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
            )
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.padding(top = 28.dp)) { PlaybackSettings(playback, onPlayback) }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { About() }
    }
}

/** Credits for every data source the app uses (TMDB's terms require its notice). */
@Composable
private fun About() {
    Column(Modifier.padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("About", style = MaterialTheme.typography.headlineSmall)
        Text("Free Streaming Hub · version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall, color = Hub.TextDim)
        listOf(
            "Movie and TV data from TMDB (themoviedb.org). This product uses the TMDB API but is not endorsed or certified by TMDB.",
            "Where-to-watch data from JustWatch, via TMDB.",
            "Exact play links from the Streaming Availability API by Movie of the Night (when a key is set).",
            "Classic films and captions from the Internet Archive (archive.org). Public domain.",
            "Scores and schedules from TheSportsDB.com.",
            "Font: Manrope (SIL Open Font License).",
            "Streaming titles play in their own apps. This app doesn't host or stream paid content.",
        ).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = Hub.TextFaint) }
    }
}

/** A service logo you can switch on/off. Selected = green ring and a check badge. */
@Composable
private fun ServiceToggle(choice: ServiceChoice, onClick: () -> Unit, modifier: Modifier = Modifier) {
    // Fills its grid cell; the logo stays a fixed size in the middle.
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Card(
            onClick = onClick,
            modifier = modifier.size(84.dp),
            shape = CardDefaults.shape(LogoShape),
            scale = CardDefaults.scale(focusedScale = 1.12f),
            // Selected = green ring, focused = white ring (green when it's also selected).
            border = CardDefaults.border(
                border = if (choice.selected) Border(BorderStroke(4.dp, SelectedGreen), shape = LogoShape) else Border.None,
                focusedBorder = Border(BorderStroke(4.dp, if (choice.selected) SelectedGreen else Color.White), shape = LogoShape),
            ),
            glow = CardDefaults.glow(
                focusedGlow = Glow(elevationColor = Color.White.copy(alpha = 0.35f), elevation = 12.dp),
            ),
        ) {
            Box(Modifier.fillMaxSize()) {
                AsyncImage(
                    model = TmdbImages.logo(choice.provider.logoPath),
                    contentDescription = choice.provider.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().background(Hub.SurfaceHigh),
                )
                if (choice.selected) {
                    Text(
                        "\u2713",
                        color = Color.White,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                            .size(22.dp)
                            .background(SelectedGreen, CircleShape)
                            .padding(top = 1.dp),
                    )
                }
            }
        }
        if (choice.installed) {
            Text("INSTALLED", color = Hub.Cyan, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
        }
        Text(
            text = choice.provider.name,
            color = if (choice.selected) Color.White else Hub.TextDim,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
