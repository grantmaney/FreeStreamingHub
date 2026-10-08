package com.grant.freestreaminghub.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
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
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.BuildConfig
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.TmdbImages
import com.grant.freestreaminghub.data.WatchProvider
import com.grant.freestreaminghub.ui.components.ErrorMessage
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.theme.Hub

private val LogoShape = RoundedCornerShape(14.dp)
private val SelectedGreen = Hub.Mint

private enum class Section(val title: String) { Services("My services"), Teams("Sports teams"), Playback("Display & playback"), About("About") }

@Composable
fun SettingsScreen(viewModel: SettingsViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf(Section.Services) }
    val selectedCount = (state as? SettingsUiState.Ready)?.services?.count { it.selected }
    val teamCount by HubApp.settings.favoriteTeams.collectAsStateWithLifecycle(emptySet())

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(Hub.Ink),
    ) {
        SectionRail(section, selectedCount, teamCount.size, onSection = { section = it })
        // The right side shows whichever section is focused on the left.
        AnimatedContent(
            targetState = section,
            transitionSpec = { (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 24 }) togetherWith fadeOut(tween(120)) },
            label = "section",
            modifier = Modifier.weight(1f).fillMaxHeight(),
        ) { sec ->
            when (sec) {
                Section.Services -> when (val s = state) {
                    SettingsUiState.Loading -> Text("Loading services…", color = Hub.TextDim, fontSize = 22.sp, modifier = Modifier.padding(top = 48.dp, start = 24.dp))
                    is SettingsUiState.Error -> ErrorMessage(
                        message = "Couldn't load the list of streaming services.",
                        details = s.message,
                        onRetry = viewModel::loadCatalog,
                    )
                    is SettingsUiState.Ready -> ServicesGrid(s.services, viewModel::toggle, viewModel::detectInstalled)
                }
                Section.Teams -> TeamsSettings(Modifier.padding(start = 24.dp))
                Section.Playback -> PlaybackSettings(playback, viewModel::updatePlayback, Modifier.padding(start = 24.dp))
                Section.About -> About()
            }
        }
    }
}

/**
 * Left-hand menu. Moving focus onto an item switches the right side to it, and coming back
 * left from the right side always lands on the current section.
 */
@Composable
private fun SectionRail(current: Section, selectedCount: Int?, teamCount: Int, onSection: (Section) -> Unit) {
    val items = remember { Section.entries.associateWith { FocusRequester() } }
    // Focus the menu once when Settings opens.
    var didFocus by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!didFocus) {
            runCatching { items.getValue(Section.Services).requestFocus() }
            didFocus = true
        }
    }
    Column(
        Modifier
            .width(300.dp)
            .fillMaxHeight()
            .background(Brush.horizontalGradient(listOf(Hub.Surface, Hub.Ink)))
            .padding(start = 48.dp, end = 28.dp, top = 40.dp)
            // Coming in from the right lands on the open section, not whichever item is level with you.
            .focusProperties { onEnter = { if (items.getValue(current).requestFocus()) cancelFocusChange() } }
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(bottom = 22.dp))
        Section.entries.forEach { s ->
            val sub = when (s) {
                Section.Services -> selectedCount?.let { if (it == 0) "None picked yet" else "$it selected" }
                Section.Teams -> if (teamCount == 0) "Follow your teams" else "$teamCount followed"
                Section.Playback -> "Display size, sounds, captions"
                Section.About -> "Credits and version"
            }
            RailItem(
                title = s.title,
                subtitle = sub,
                selected = s == current,
                onFocused = { onSection(s) },
                modifier = Modifier.focusRequester(items.getValue(s)),
            )
        }
    }
}

@Composable
private fun RailItem(title: String, subtitle: String?, selected: Boolean, onFocused: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = {},
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) {
                    SoundFx.move()
                    onFocused()
                }
            },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Hub.SurfaceHigh else Color.Transparent,
            contentColor = if (selected) Hub.Text else Hub.TextDim,
            focusedContainerColor = Hub.Text,
            focusedContentColor = Hub.Ink,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
            // A mint tick on the left marks the open section.
            Box(
                Modifier
                    .padding(start = 8.dp, end = 12.dp)
                    .size(width = 4.dp, height = 30.dp)
                    .background(if (selected && !focused) Hub.Mint else Color.Transparent, RoundedCornerShape(2.dp)),
            )
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (focused) Hub.Ink.copy(alpha = 0.6f) else Hub.TextFaint) }
            }
        }
    }
}

@Composable
private fun ServicesGrid(
    services: List<ServiceChoice>,
    onToggle: (WatchProvider, Boolean) -> Unit,
    onDetect: () -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(118.dp),
        contentPadding = PaddingValues(start = 24.dp, end = 48.dp, top = 40.dp, bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                Text("My streaming services", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Pick the services you pay for. Home shows what you can watch: your services plus free. Search still covers everything.",
                    color = Hub.TextDim,
                    fontSize = 15.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                    SecondaryButton("Detect from this TV", onDetect)
                    Spacer(Modifier.width(16.dp))
                    Text(
                        "Selects services whose apps are installed. Untick any you don't subscribe to.",
                        color = Hub.TextFaint,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        items(services, key = { it.provider.id }) { choice ->
            ServiceToggle(
                choice = choice,
                onClick = { onToggle(choice.provider, !choice.selected) },
            )
        }
    }
}

/** Credits for every data source the app uses (TMDB's terms require its notice). */
@Composable
private fun About() {
    Column(
        Modifier.padding(start = 24.dp, top = 40.dp, end = 48.dp).widthIn(max = 680.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("About", style = MaterialTheme.typography.headlineSmall)
        Text("Free Streaming Hub · version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall, color = Hub.TextDim)
        Spacer(Modifier.height(6.dp))
        listOf(
            "Movie and TV data from TMDB (themoviedb.org). This product uses the TMDB API but is not endorsed or certified by TMDB.",
            "Where-to-watch data from JustWatch, via TMDB.",
            "Exact play links from the Streaming Availability API by Movie of the Night.",
            "Classic films and captions from the Internet Archive (archive.org). Public domain.",
            "Scores, schedules and game data from ESPN (espn.com). Team logos © their teams.",
            "Font: Manrope (SIL Open Font License).",
            "Streaming titles play in their own apps. This app doesn't host or stream paid content.",
        ).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = Hub.TextFaint) }
    }
}

/** A service logo you can switch on/off. Selected = green ring and a check badge. */
@Composable
private fun ServiceToggle(choice: ServiceChoice, onClick: () -> Unit, modifier: Modifier = Modifier) {
    // Fills its grid cell; the logo stays a fixed size in the middle.
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Card(
            onClick = {
                SoundFx.select()
                onClick()
            },
            modifier = modifier.size(80.dp).onFocusChanged { if (it.isFocused) SoundFx.move() },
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
                        "✓",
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
