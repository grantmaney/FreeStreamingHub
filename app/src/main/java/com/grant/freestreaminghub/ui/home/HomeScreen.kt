package com.grant.freestreaminghub.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.tv.material3.Surface
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Canvas
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.data.ClassicItem
import com.grant.freestreaminghub.data.TmdbImages
import com.grant.freestreaminghub.data.queueAfter
import com.grant.freestreaminghub.data.TmdbItem
import com.grant.freestreaminghub.data.WebDavServer
import com.grant.freestreaminghub.ui.classics.ClassicCard
import com.grant.freestreaminghub.ui.components.ErrorMessage
import com.grant.freestreaminghub.ui.components.FocusMemory
import com.grant.freestreaminghub.ui.components.HubBackground
import com.grant.freestreaminghub.ui.components.NavItem
import com.grant.freestreaminghub.ui.components.PositionFocusedItem
import com.grant.freestreaminghub.ui.components.PosterCard
import com.grant.freestreaminghub.ui.components.SectionTitle
import com.grant.freestreaminghub.ui.components.Wordmark
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import com.grant.freestreaminghub.ui.theme.Hub
import kotlinx.coroutines.delay
import java.util.Locale
import com.grant.freestreaminghub.ui.detail.GetAppDialog
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.sp
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.components.Shimmer
import androidx.compose.animation.core.Animatable

/** What the hero area shows: the focused title's art and text. */
private data class Featured(val title: String, val meta: String, val overview: String, val imageUrl: String?)

private fun TmdbItem.toFeatured() = Featured(
    title = displayTitle,
    meta = listOfNotNull(
        (releaseDate ?: firstAirDate)?.take(4)?.takeIf { it.isNotBlank() },
        if (mediaType == "tv") "Series" else "Movie",
        voteAverage.takeIf { it > 0 }?.let { "★ " + String.format(Locale.US, "%.1f", it) },
    ).joinToString("  ·  "),
    overview = overview,
    imageUrl = TmdbImages.backdrop(backdropPath) ?: TmdbImages.poster(posterPath),
)

private fun ClassicItem.toFeatured() =
    Featured(title, listOfNotNull(year, "Classic film", "Plays right here").joinToString("  ·  "), "", imageUrl)

@Composable
fun HomeScreen(
    onItemClick: (TmdbItem) -> Unit,
    onSearchClick: () -> Unit,
    onBrowseClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onClassicsClick: () -> Unit,
    onSportsClick: () -> Unit,
    onDriveClick: () -> Unit,
    onClassicClick: (ClassicItem, String) -> Unit,
    viewModel: HomeViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val liveCount by viewModel.liveCount.collectAsStateWithLifecycle()
    // Set by a long-press on a Continue watching card: (title, classic id, streaming key).
    var removing by remember { mutableStateOf<Triple<String, String?, String?>?>(null) }
    HubBackground {
        when (val s = state) {
            HomeUiState.Loading -> HomeLoading()
            is HomeUiState.Error -> ErrorMessage(
                message = "Couldn't load the catalog. Check the TV's internet connection.",
                details = s.message,
                onRetry = viewModel::load,
            )
            is HomeUiState.Success -> HomeContent(
                rows = s.rows,
                hasServices = s.hasServices,
                onItemClick = onItemClick,
                onClassicClick = onClassicClick,
                onLongPress = { removing = it },
                nav = NavActions(onSearchClick, onBrowseClick, onClassicsClick, onSportsClick, onSettingsClick, onDriveClick, onSurprise = { viewModel.surprise()?.let(onItemClick) }),
                liveCount = liveCount,
            )
        }
    }
    removing?.let { (title, classicId, key) ->
        GetAppDialog(
            title = "Remove from Continue watching?",
            message = "\"$title\" will be taken off your Continue watching row. You can still find it with Search.",
            confirmLabel = "Remove",
            onConfirm = {
                viewModel.removeFromContinue(classicId, key)
                removing = null
            },
            onDismiss = { removing = null },
        )
    }
}

/** What the top-bar items do. */
data class NavActions(
    val onSearch: () -> Unit,
    val onBrowse: () -> Unit,
    val onClassics: () -> Unit,
    val onSports: () -> Unit,
    val onSettings: () -> Unit,
    val onDrive: () -> Unit,
    val onSurprise: () -> Unit = {},
)

@Composable
private fun HomeContent(
    rows: List<HomeRow>,
    hasServices: Boolean,
    onItemClick: (TmdbItem) -> Unit,
    onClassicClick: (ClassicItem, String) -> Unit,
    onLongPress: (Triple<String, String?, String?>) -> Unit,
    nav: NavActions,
    liveCount: Int = 0,
) {
    val firstKey = rows.firstOrNull()?.let { r ->
        // Classics are drawn first in a row, so they come first here too.
        r.classics.firstOrNull()?.let { "${r.title}/${it.id}" } ?: r.items.firstOrNull()?.let { itemKey(r, it) }
    }
    val focusMemory = rememberFocusMemory(initialKey = firstKey)

    // The hero follows focus, but waits a moment so fast scrolling doesn't flicker images.
    val initial = rows.firstOrNull()?.let { r -> r.classics.firstOrNull()?.toFeatured() ?: r.items.firstOrNull()?.toFeatured() }
    var focused by remember { mutableStateOf(initial) }
    var featured by remember { mutableStateOf(initial) }
    LaunchedEffect(focused) {
        delay(220)
        featured = focused
    }

    Box(Modifier.fillMaxSize()) {
        HeroArt(featured?.imageUrl)
        Column(Modifier.fillMaxSize()) {
            TopBar(nav, focusMemory, liveCount)
            HeroText(featured, hasServices)
            // Rows live in the lower part of the screen; the focused row glides to the top of it.
            PositionFocusedItem(parentFraction = 0f, offset = 46.dp) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 48.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(rows, key = { it.title }) { row ->
                        MediaRow(row, onItemClick, onClassicClick, onLongPress, onFocused = { focused = it }, focusMemory = focusMemory)
                    }
                    item(key = "attribution") {
                        Text(
                            "Movie and TV data from TMDB. This product uses the TMDB API but is not endorsed or " +
                                "certified by TMDB. Streaming availability from JustWatch. Classics from the Internet Archive.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Hub.TextFaint,
                            modifier = Modifier.padding(horizontal = 56.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Backdrop on the right. The image itself fades out to the left and bottom (a "mask"), so it
 * melts into the background with no visible edge. Cross-fades when the focused title changes.
 */
@Composable
private fun HeroArt(url: String?) {
    Box(Modifier.fillMaxWidth().fillMaxHeight(0.62f)) {
        AnimatedContent(
            targetState = url,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "hero",
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.68f)
                .fillMaxHeight()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.45f to Color.Black), blendMode = BlendMode.DstIn)
                    drawRect(Brush.verticalGradient(0.5f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                },
        ) { u ->
            AsyncImage(model = u, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        // Light shade at the top keeps the nav readable over bright images.
        Box(Modifier.fillMaxWidth().height(170.dp).background(Brush.verticalGradient(listOf(Hub.Ink.copy(alpha = 0.88f), Color.Transparent))))
    }
}

@Composable
private fun TopBar(nav: NavActions, focusMemory: FocusMemory, liveCount: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 56.dp, end = 56.dp, top = 26.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Wordmark()
        Spacer(Modifier.width(20.dp))
        NavItem("Home", onClick = {}, selected = true, modifier = Modifier.rememberFocus("nav-home", focusMemory))
        NavItem("Browse", nav.onBrowse, Modifier.rememberFocus("nav-browse", focusMemory))
        NavItem("Sports", nav.onSports, Modifier.rememberFocus("nav-sports", focusMemory))
        NavItem("Classics", nav.onClassics, Modifier.rememberFocus("nav-classics", focusMemory))
        if (WebDavServer.isConfigured) NavItem("Drive", nav.onDrive, Modifier.rememberFocus("nav-drive", focusMemory))
        NavItem("Settings", nav.onSettings, Modifier.rememberFocus("nav-settings", focusMemory))
        Spacer(Modifier.weight(1f))
        if (liveCount > 0) {
            LiveChip(liveCount, nav.onSports, Modifier.rememberFocus("nav-live", focusMemory))
            Spacer(Modifier.width(18.dp))
        }
        Clock()
        Spacer(Modifier.width(18.dp))
        RoundIconButton("\uD83C\uDFB2", nav.onSurprise, Modifier.rememberFocus("nav-surprise", focusMemory))
        Spacer(Modifier.width(14.dp))
        SearchButton(nav.onSearch, Modifier.rememberFocus("nav-search", focusMemory))
    }
}

/** "● 3 LIVE": games on now. Opens Sports. The dot pulses. */
@Composable
private fun LiveChip(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val pulse = rememberInfiniteTransition(label = "live")
    val a by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    Surface(
        onClick = { SoundFx.select(); onClick() },
        modifier = modifier.onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Hub.Red.copy(alpha = 0.18f), focusedContainerColor = Hub.Red),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).background(Hub.Red.copy(alpha = a), CircleShape))
            Spacer(Modifier.width(8.dp))
            Text("$count LIVE", style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
    }
}

/** Time of day, updated each minute. */
@Composable
private fun Clock() {
    var now by remember { mutableStateOf(java.time.LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(15_000)
            now = java.time.LocalTime.now()
        }
    }
    Text(now.format(java.time.format.DateTimeFormatter.ofPattern("h:mm")), style = MaterialTheme.typography.titleMedium, color = Hub.TextFaint)
}

/** A round button with a single glyph (e.g. the dice for Surprise me). */
@Composable
private fun RoundIconButton(glyph: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = { SoundFx.select(); onClick() },
        modifier = modifier.size(52.dp).onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Hub.Text.copy(alpha = 0.1f), focusedContainerColor = Hub.Text),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(glyph, fontSize = 24.sp) }
    }
}

/** A round magnifying-glass button for Search, top right. White when focused. */
@Composable
private fun SearchButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = { SoundFx.select(); onClick() },
        modifier = modifier.size(52.dp).onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) SoundFx.move()
        },
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Hub.Text.copy(alpha = 0.1f),
            focusedContainerColor = Hub.Text,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val color = if (focused) Hub.Ink else Hub.Text
            Canvas(Modifier.size(22.dp)) {
                val stroke = size.width * 0.12f
                val r = size.width * 0.32f
                val c = Offset(size.width * 0.42f, size.height * 0.42f)
                drawCircle(color, radius = r, center = c, style = Stroke(stroke))
                val d = r * 0.7071f
                drawLine(color, Offset(c.x + d, c.y + d), Offset(size.width * 0.92f, size.height * 0.92f), stroke, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun HeroText(featured: Featured?, hasServices: Boolean) {
    Column(
        modifier = Modifier.padding(start = 56.dp, top = 18.dp).width(620.dp).height(176.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (featured == null) return@Column
        Text(featured.title, style = MaterialTheme.typography.displaySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(featured.meta, style = MaterialTheme.typography.titleSmall, color = Hub.Cyan)
        Text(
            featured.overview,
            style = MaterialTheme.typography.bodyMedium,
            color = Hub.TextDim,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MediaRow(
    row: HomeRow,
    onItemClick: (TmdbItem) -> Unit,
    onClassicClick: (ClassicItem, String) -> Unit,
    onLongPress: (Triple<String, String?, String?>) -> Unit,
    onFocused: (Featured) -> Unit,
    focusMemory: FocusMemory,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle(row.title, Modifier.padding(start = 56.dp))
        // Pin the focused poster at the left margin; pressing right slides the row under it.
        PositionFocusedItem(parentFraction = 0f, offset = 56.dp) {
            LazyRow(
                // Left/Right stop at the ends of a row instead of jumping to another part of the screen.
                modifier = Modifier.focusProperties {
                    onExit = {
                        if (requestedFocusDirection == FocusDirection.Left || requestedFocusDirection == FocusDirection.Right) cancelFocusChange()
                    }
                },
                contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                items(row.classics, key = { "c-${it.id}" }) { item ->
                    ClassicCard(
                        item = item,
                        onClick = { onClassicClick(item, queueAfter(item, row.classics)) },
                        progress = row.progress[item.id],
                        // Long-press OK on a Continue watching card offers to remove it.
                        onLongClick = if (row.title == CONTINUE) ({ onLongPress(Triple(item.title, item.id, null)) }) else null,
                        modifier = Modifier
                            .rememberFocus("${row.title}/${item.id}", focusMemory)
                            .onFocusChanged { if (it.isFocused) onFocused(item.toFeatured()) },
                    )
                }
                items(row.items, key = { "${it.mediaType}-${it.id}" }) { item ->
                    PosterCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        modifier = Modifier
                            .rememberFocus(itemKey(row, item), focusMemory)
                            .onFocusChanged { if (it.isFocused) onFocused(item.toFeatured()) },
                        badge = row.badges["${item.mediaType}-${item.id}"] ?: row.badge,
                        progress = row.progress["${item.mediaType}-${item.id}"],
                        onLongClick = if (row.title == CONTINUE) ({ onLongPress(Triple(item.displayTitle, null, "${item.mediaType}-${item.id}")) }) else null,
                    )
                }
            }
        }
    }
}

/** The same title can appear in two rows (e.g. Trending and Popular), so the row is part of the key. */
private fun itemKey(row: HomeRow, item: TmdbItem) = "${row.title}/${item.mediaType}-${item.id}"

private const val CONTINUE = "Continue watching"

/** First launch: the wordmark breathes in, with shimmering placeholder rows below. */
@Composable
private fun HomeLoading() {
    val intro = remember { Animatable(0f) }
    LaunchedEffect(Unit) { intro.animateTo(1f, tween(700)) }
    Column(Modifier.fillMaxSize().padding(start = 56.dp, top = 26.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
        Box(Modifier.graphicsLayer { alpha = intro.value; scaleX = 0.9f + 0.1f * intro.value; scaleY = scaleX }) { Wordmark() }
        Spacer(Modifier.height(170.dp))
        repeat(2) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Shimmer(Modifier.width(260.dp).height(26.dp), RoundedCornerShape(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    repeat(7) { Shimmer(Modifier.size(width = 136.dp, height = 204.dp), RoundedCornerShape(12.dp)) }
                }
            }
        }
    }
}
