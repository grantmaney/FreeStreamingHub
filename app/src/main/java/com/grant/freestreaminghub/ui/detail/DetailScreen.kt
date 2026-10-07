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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.OutlinedButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import com.grant.freestreaminghub.data.SaOption
import com.grant.freestreaminghub.data.StreamingApps
import com.grant.freestreaminghub.data.TitleLinks
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.grant.freestreaminghub.ui.components.PrimaryButton
import com.grant.freestreaminghub.data.IndexedVideo
import com.grant.freestreaminghub.data.formatFileSize
import androidx.compose.runtime.withFrameNanos
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.data.MatchScores
import androidx.tv.material3.MaterialTheme
import java.util.Locale
import com.grant.freestreaminghub.ui.theme.Hub
import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.width
import com.grant.freestreaminghub.data.TmdbCast
import com.grant.freestreaminghub.data.TmdbItem
import com.grant.freestreaminghub.ui.components.PosterCard
import com.grant.freestreaminghub.ui.components.SectionTitle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween

@Composable
fun DetailScreen(
    onItemClick: (TmdbItem) -> Unit = {},
    /** Plays a file from the WebDAV drive in the app's player: (file, title to show). */
    onPlayFromDrive: (IndexedVideo, String) -> Unit = { _, _ -> },
    viewModel: DetailViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Set when a service can't be opened, which shows the "get the app" dialog.
    var problem by remember { mutableStateOf<LaunchResult?>(null) }
    val links by viewModel.links.collectAsStateWithLifecycle()
    // Opens the exact movie/episode when we have its link, otherwise the service's app.
    // [episode] = (season, episode) when a specific episode was chosen; it's remembered for Continue watching.
    val play: (WatchProvider, SaOption?, Pair<Int, Int>?) -> Unit = { provider, option, episode ->
        val title = (state as? DetailUiState.Success)?.detail?.displayTitle
        val result = when {
            option != null -> AppLauncher.openLink(context, provider, option.playLink)
            // No exact link: try the app's own search for the title, else just open the app.
            else -> title?.let { AppLauncher.openSearch(context, provider, it) } ?: AppLauncher.open(context, provider)
        }
        if (result == LaunchResult.Opened) {
            viewModel.recordStarted(provider.name, episode?.first, episode?.second)
            viewModel.playedAt = System.currentTimeMillis()
        } else {
            problem = result
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Hub.Ink),
    ) {
        when (val s = state) {
            DetailUiState.Loading -> Message("Loading…")
            is DetailUiState.Error -> ErrorMessage(
                message = "Couldn't load this title. Check the TV's internet connection.",
                details = s.message,
                onRetry = viewModel::load,
            )
            is DetailUiState.Success -> DetailContent(s, viewModel, links, play, onItemClick, onPlayFromDrive)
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
    links: TitleLinks?,
    play: (WatchProvider, SaOption?, Pair<Int, Int>?) -> Unit,
    onItemClick: (TmdbItem) -> Unit,
    onPlayFromDrive: (IndexedVideo, String) -> Unit,
) {
    val detail = state.detail
    val context = LocalContext.current
    val selectedSeason by viewModel.selectedSeason.collectAsStateWithLifecycle()
    val episodes by viewModel.episodes.collectAsStateWithLifecycle()
    val myServices by HubApp.settings.myServices.collectAsStateWithLifecycle(initialValue = emptyList())
    val onWatchlist by viewModel.onWatchlist.collectAsStateWithLifecycle()
    // Where episodes open: free first, then a service you have, then whatever is listed first.
    val best = remember(state.watchGroups, myServices) { pickBest(state.watchGroups, myServices) }
    val bestGroup = best?.first
    val bestProvider = best?.second
    fun pkg(p: WatchProvider) = StreamingApps.appFor(p.name)?.packageName
    val bestLink = bestProvider?.let { p -> pkg(p)?.let { links?.forApp(it) } }
    // If this title was started before, Play becomes "Continue" with the same service and episode.
    val started by viewModel.started.collectAsStateWithLifecycle()
    val resume = remember(started, state.watchGroups) {
        started?.let { s ->
            state.watchGroups?.firstNotNullOfOrNull { g -> g.providers.firstOrNull { it.name == s.provider }?.let { g to it } }?.let { s to it }
        }
    }
    // Focus goes to Play once, when the page opens (not every time the button changes).
    val playFocus = remember { FocusRequester() }
    var playNotes by remember { mutableStateOf(emptyList<String>()) }
    var didFocusPlay by rememberSaveable { mutableStateOf(false) }
    // The movie's file on the drive. Its button goes first and takes focus, but only if the match
    // arrives right as the page opens; a late match appears without pulling focus from where you are.
    val driveMatch by viewModel.driveMatch.collectAsStateWithLifecycle()
    val driveEpisodes by viewModel.driveEpisodes.collectAsStateWithLifecycle()
    val driveFocus = remember { FocusRequester() }
    val openedAt = rememberSaveable { System.currentTimeMillis() }
    var didFocusDrive by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // The backdrop fades back once you scroll past the top, so lower sections read cleanly.
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120 } }
    val backdropAlpha by animateFloatAsState(if (scrolled) 0.4f else 1f, tween(450), label = "backdrop")
    Box(modifier = Modifier.fillMaxSize()) {
        // Background layers stay put while the content scrolls over them.
        AsyncImage(
            model = TmdbImages.backdrop(detail.backdropPath),
            contentDescription = null, // Decorative; the title is read out below.
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = backdropAlpha },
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
                item(key = "hero") {
                    val hasPlay = resume != null || bestProvider != null
                    LaunchedEffect(hasPlay) {
                        if (hasPlay && !didFocusPlay && driveMatch == null) {
                            runCatching { playFocus.requestFocus() }
                            didFocusPlay = true
                        }
                    }
                    Hero(
                        detail,
                        state.mediaType,
                        below = {
                            driveMatch?.let { v ->
                                Text(
                                    listOfNotNull("On your drive", v.name, v.size?.let(::formatFileSize)).joinToString("  ·  "),
                                    color = Hub.Mint,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            if (playNotes.isNotEmpty()) {
                                Text(playNotes.joinToString("  \u00B7  "), color = Hub.Gold, fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                            if (started != null) {
                                SecondaryButton("\u2715  Remove from Continue watching", {
                                    viewModel.removeStarted()
                                    // The Play button changes back to "Play on ..."; keep focus on it.
                                    scope.launch {
                                        kotlinx.coroutines.delay(150)
                                        runCatching { playFocus.requestFocus() }
                                    }
                                })
                            }
                        },
                    ) {
                        driveMatch?.let { v ->
                            LaunchedEffect(v.url) {
                                if (!didFocusDrive && System.currentTimeMillis() - openedAt < 2_500) {
                                    withFrameNanos { } // Wait one frame so the button is laid out.
                                    runCatching { driveFocus.requestFocus() }
                                }
                                didFocusDrive = true
                            }
                            PrimaryButton("▶  Play in hub", { onPlayFromDrive(v, detail.displayTitle) }, Modifier.focusRequester(driveFocus))
                        }
                        if (resume != null) {
                            val (s, gp) = resume
                            val ep = if (s.season != null && s.episode != null) s.season to s.episode else null
                            val link = pkg(gp.second)?.let { p -> if (ep != null) links?.forEpisode(p, ep.first, ep.second) else links?.forApp(p) }
                            PlayButton(gp.second, gp.first.option, link, exactLinks = links != null, playFocus, lastPlayAt = viewModel.playedAt, onNotes = { playNotes = it }, verbOverride = "Continue" + (s.episodeLabel?.let { " $it" } ?: "")) {
                                play(gp.second, link, ep)
                            }
                        } else if (bestProvider != null && bestGroup != null) {
                            PlayButton(bestProvider, bestGroup.option, bestLink, exactLinks = links != null, playFocus, lastPlayAt = viewModel.playedAt, onNotes = { playNotes = it }) {
                                play(bestProvider, bestLink, null)
                            }
                        }
                        // Takes focus itself only when there's no Play button.
                        WatchlistButton(onWatchlist, focusFirst = bestProvider == null && resume == null, onClick = viewModel::toggleWatchlist)
                        detail.trailerKey?.let { key -> SecondaryButton("\u25B6  Trailer", { openTrailer(context, key) }) }
                    }
                }
                item(key = "where") {
                    WhereToWatch(
                        groups = state.watchGroups,
                        myServices = myServices,
                        autoFocusFirst = false,
                        onProviderClick = { p, _ -> play(p, pkg(p)?.let { links?.forApp(it) }, null) },
                        onTopRowFocused = { scope.launch { listState.animateScrollToItem(0) } },
                    )
                }
                if (state.mediaType == "tv" && detail.seasons.isNotEmpty()) {
                    item(key = "episodes") {
                        Episodes(
                            seasons = detail.seasons,
                            selectedSeason = selectedSeason,
                            episodes = episodes,
                            onDrive = driveEpisodes.keys,
                            playHint = when {
                                driveEpisodes.keys.any { it.first == selectedSeason } ->
                                    "PLAY IN HUB episodes play right here" + (bestProvider?.let { "; others open ${it.name}" } ?: "")
                                bestProvider == null -> "Not available to stream right now"
                                links != null -> "OK plays the episode on ${bestProvider.name}"
                                else -> "OK opens ${bestProvider.name}"
                            },
                            onSeasonClick = viewModel::selectSeason,
                            onEpisodeClick = { ep ->
                                // An episode on the drive plays here; the rest open the streaming app as before.
                                val file = driveEpisodes[ep.seasonNumber to ep.episodeNumber]
                                if (file != null) {
                                    val label = listOfNotNull("S${ep.seasonNumber} E${ep.episodeNumber}", ep.name.ifBlank { null })
                                    onPlayFromDrive(file, (listOf(detail.displayTitle) + label).joinToString("  ·  "))
                                } else if (bestProvider != null) {
                                    val link = pkg(bestProvider)?.let { links?.forEpisode(it, ep.seasonNumber, ep.episodeNumber) }
                                    play(bestProvider, link, ep.seasonNumber to ep.episodeNumber)
                                }
                            },
                        )
                    }
                }
                if (detail.cast.isNotEmpty()) {
                    item(key = "cast") { CastRow(detail.cast) }
                }
                val more = detail.recommendations.results.filter { it.posterPath != null }.map { it.copy(mediaType = it.mediaType ?: state.mediaType) }
                if (more.isNotEmpty()) {
                    item(key = "more") { MoreLikeThis(more, onItemClick) }
                }
            }
        }
    }
}

/** Opens the official trailer in the YouTube app (or anything that handles YouTube links). */
private fun openTrailer(context: android.content.Context, key: String) {
    val uri = "https://www.youtube.com/watch?v=$key".toUri()
    val tv = Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.youtube.tv").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val any = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(tv) }.recoverCatching { context.startActivity(any) }
}

/** Round headshots with name and role. Not clickable (yet), so it's read-only. */
@Composable
private fun CastRow(cast: List<TmdbCast>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("Cast", Modifier.padding(start = 48.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            items(cast, key = { it.id }) { p ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(112.dp)) {
                    Box(Modifier.size(96.dp).clip(CircleShape).background(Hub.SurfaceHigh), contentAlignment = Alignment.Center) {
                        Text(p.name.split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""), style = MaterialTheme.typography.titleLarge, color = Hub.TextFaint)
                        AsyncImage(model = TmdbImages.profile(p.profilePath), contentDescription = p.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                    p.role?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Hub.TextFaint, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
                }
            }
        }
    }
}

@Composable
private fun MoreLikeThis(items: List<TmdbItem>, onItemClick: (TmdbItem) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 24.dp)) {
        SectionTitle("More like this", Modifier.padding(start = 48.dp))
        LazyRow(modifier = Modifier.focusRestorer(), contentPadding = PaddingValues(horizontal = 48.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            items(items, key = { "${it.mediaType}-${it.id}" }) { item -> PosterCard(item = item, onClick = { onItemClick(item) }) }
        }
    }
}

@Composable
private fun Hero(detail: TmdbDetail, mediaType: String, below: @Composable () -> Unit = {}, actions: @Composable () -> Unit) {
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
                .background(Hub.Surface),
        )
        Column(
            modifier = Modifier.weight(1f).padding(end = 48.dp),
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
            MatchScores.byKey["$mediaType-${detail.id}"]?.let { match ->
                Text("$match% match for you", style = MaterialTheme.typography.titleSmall, color = Hub.Mint)
            }
            Text(
                text = infoLine(detail, mediaType),
                color = Hub.TextDim,
                fontSize = 17.sp,
                lineHeight = 24.sp,
            )
            detail.tagline?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Hub.TextDim, fontSize = 17.sp, fontStyle = FontStyle.Italic)
            }
            Text(
                text = detail.overview.ifBlank { "No description available." },
                color = Color.White,
                fontSize = 17.sp,
                lineHeight = 24.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { actions() }
            below()
        }
    }
}

/**
 * The main "Play" button. It takes focus when the page opens, so OK plays right away.
 * Next to it: price for rentals, and a warning when the title is leaving the service soon.
 */
@Composable
private fun PlayButton(
    provider: WatchProvider,
    option: WatchOption,
    link: SaOption?,
    exactLinks: Boolean,
    focus: FocusRequester,
    verbOverride: String? = null,
    lastPlayAt: Long = 0L,
    onNotes: (List<String>) -> Unit = {},
    onClick: () -> Unit,
) {
    val appName = StreamingApps.appFor(provider.name)?.appName ?: provider.name
    val verb = verbOverride ?: if (option == WatchOption.RentOrBuy) "Rent or buy" else "Play"
    PrimaryButton("\u25B6  $verb on $appName", onClick, Modifier.focusRequester(focus))
    val notes = buildList {
        link?.price?.formatted?.let { add("from $it") }
        if (link?.expiresSoon == true) {
            val date = link.expiresOn?.let {
                Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).toLocalDate()
                    .format(DateTimeFormatter.ofPattern("MMM d"))
            }
            add(if (date != null) "Leaving $appName $date" else "Leaving $appName soon")
        }
        if (exactLinks && link == null) add("Opens the app")
        // Apple TV and others show "who's watching" first and can drop the link. Coming back
        // soon after pressing Play usually means that happened.
        if (link != null && System.currentTimeMillis() - lastPlayAt < 3 * 60_000) {
            add("Didn't land on it? Press Play again — the app may have asked who's watching first.")
        }
    }
    // Shown on their own line under the buttons (see DetailContent), so the button row never squeezes.
    SideEffect { onNotes(notes) }
}

/** "+ Watchlist" / "✓ On watchlist". Saved titles get their own row on Home. */
@Composable
private fun WatchlistButton(on: Boolean, focusFirst: Boolean, onClick: () -> Unit) {
    val focus = remember { FocusRequester() }
    if (focusFirst) LaunchedEffect(Unit) { focus.requestFocus() }
    SecondaryButton(if (on) "\u2713  On watchlist" else "+  Watchlist", onClick, Modifier.focusRequester(focus))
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
    Text(text, color = Hub.TextDim, fontSize = 22.sp, modifier = Modifier.padding(48.dp))
}
