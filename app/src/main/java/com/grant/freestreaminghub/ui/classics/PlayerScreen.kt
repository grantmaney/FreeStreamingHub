package com.grant.freestreaminghub.ui.classics

import android.graphics.Typeface
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.navigation.toRoute
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.R
import com.grant.freestreaminghub.data.CaptionBackground
import com.grant.freestreaminghub.data.Captions
import com.grant.freestreaminghub.data.ClassicDetail
import com.grant.freestreaminghub.data.Classics
import com.grant.freestreaminghub.data.PlaybackPrefs
import com.grant.freestreaminghub.ui.PlayerRoute
import com.grant.freestreaminghub.ui.components.PrimaryButton
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.ui.theme.Hub
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What's loaded in the player: the film, its local caption file, and what's queued after it. */
data class NowPlaying(val detail: ClassicDetail, val captions: Uri?, val startMs: Long, val queue: List<String>)

class PlayerViewModel(savedStateHandle: SavedStateHandle) : ViewModel() {
    private val route = savedStateHandle.toRoute<PlayerRoute>()

    private val _now = MutableStateFlow<NowPlaying?>(null)
    val now: StateFlow<NowPlaying?> = _now.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    val prefs: StateFlow<PlaybackPrefs> = HubApp.settings.playback
        .stateIn(viewModelScope, SharingStarted.Eagerly, PlaybackPrefs())

    init {
        load(route.id, route.startMs, route.queue.split("|").filter { it.isNotBlank() })
    }

    private fun load(id: String, startMs: Long, queue: List<String>) {
        viewModelScope.launch {
            try {
                val d = Classics.detail(id)
                if (d.videoUrl == null) {
                    // Skip films without a playable file instead of stopping the queue.
                    if (queue.isNotEmpty()) load(queue.first(), 0, queue.drop(1)) else _error.value = "This film has no playable video."
                    return@launch
                }
                val cc = d.captionsUrl?.let { Captions.localFile(HubApp.appContext, id, it) }?.let(Uri::fromFile)
                _now.value = NowPlaying(d, cc, startMs, queue)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _error.value = "${e::class.simpleName}: ${e.message}"
            }
        }
    }

    /** Moves to the next film in the queue (used by Up next and the Next button). */
    fun playNext() {
        val q = _now.value?.queue ?: return
        if (q.isEmpty()) return
        _now.value = null
        load(q.first(), 0, q.drop(1))
    }

    fun setCaptions(on: Boolean) {
        viewModelScope.launch { HubApp.settings.updatePlayback { it.copy(captionsOn = on) } }
    }
}

@Composable
fun PlayerScreen(onExit: () -> Unit, viewModel: PlayerViewModel = viewModel()) {
    val now by viewModel.now.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val n = now
        val err = error
        when {
            err != null -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Couldn't play this film.", style = MaterialTheme.typography.headlineSmall)
                Text(err, style = MaterialTheme.typography.bodySmall, color = Hub.TextFaint)
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Back", onExit)
            }
            n == null -> Text("Loading…", style = MaterialTheme.typography.titleLarge, color = Hub.TextDim, modifier = Modifier.align(Alignment.Center))
            // Keyed on the film so a fresh ExoPlayer is built for each one in the queue.
            else -> key(n.detail.item.id) {
                Player(n, prefs, onNext = viewModel::playNext, onToggleCaptions = { viewModel.setCaptions(!prefs.captionsOn) }, onExit = onExit)
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Player(
    now: NowPlaying,
    prefs: PlaybackPrefs,
    onNext: () -> Unit,
    onToggleCaptions: () -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val item = now.detail.item
    val player = remember {
        ExoPlayer.Builder(context).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build().apply {
            val media = MediaItem.Builder()
                .setUri(now.detail.videoUrl)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(item.title).build())
                .apply {
                    now.captions?.let {
                        setSubtitleConfigurations(
                            listOf(
                                MediaItem.SubtitleConfiguration.Builder(it)
                                    .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                                    .setLanguage("en")
                                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                                    .build(),
                            ),
                        )
                    }
                }
                .build()
            setMediaItem(media)
            if (now.startMs > 0) seekTo(now.startMs)
            prepare()
            playWhenReady = true
        }
    }

    // UI state the overlay reads.
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(true) }
    var ended by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val scrubberFocus = remember { FocusRequester() }
    val rootFocus = remember { FocusRequester() }

    fun save() {
        // Read the player here, on the main thread (ExoPlayer requires it); only the numbers go to the background save.
        val pos = player.currentPosition
        val dur = player.duration.coerceAtLeast(0)
        if (pos > 0) HubApp.appScope.launch { HubApp.library.saveProgress(item.id, item.title, pos, dur, item.year) }
    }

    fun poke() {
        lastInteraction = System.currentTimeMillis()
        controlsVisible = true
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlaybackStateChanged(state: Int) {
                ended = state == Player.STATE_ENDED
                if (ended) save()
            }
        }
        player.addListener(listener)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                player.pause()
                save()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.removeListener(listener)
            save()
            player.release()
        }
    }

    // Clock: update the time display, save progress every 10 s, hide controls after 4 s idle.
    LaunchedEffect(player) {
        var ticks = 0
        while (true) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            if (++ticks % 20 == 0 && player.isPlaying) save()
            if (controlsVisible && player.isPlaying && System.currentTimeMillis() - lastInteraction > 4_000) {
                controlsVisible = false
            }
            delay(500)
        }
    }

    LaunchedEffect(controlsVisible, ended) {
        if (ended) return@LaunchedEffect
        if (controlsVisible) runCatching { scrubberFocus.requestFocus() } else runCatching { rootFocus.requestFocus() }
    }

    // Back hides the controls first; with them hidden (or the film over), Back leaves the player.
    BackHandler(enabled = controlsVisible && !ended) { controlsVisible = false }
    BackHandler(enabled = !controlsVisible || ended) { onExit() }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(rootFocus)
            .focusable()
            // Any key wakes the controls. With them hidden, arrows seek and OK pauses right away.
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || ended) return@onPreviewKeyEvent false
                val wasHidden = !controlsVisible
                if (e.key != Key.Back) poke()
                when {
                    e.key == Key.MediaPlayPause -> { if (player.isPlaying) player.pause() else player.play(); true }
                    wasHidden && (e.key == Key.DirectionCenter || e.key == Key.Enter) -> { if (player.isPlaying) player.pause() else player.play(); true }
                    wasHidden && e.key == Key.DirectionLeft -> { player.seekBack(); true }
                    wasHidden && e.key == Key.DirectionRight -> { player.seekForward(); true }
                    wasHidden && (e.key == Key.DirectionUp || e.key == Key.DirectionDown) -> true
                    else -> false
                }
            },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false // Our own Compose controls below.
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                    isFocusable = false
                }
            },
            update = { view -> view.subtitleView?.let { styleCaptions(it, prefs, context, raised = controlsVisible && !ended) } },
        )

        AnimatedVisibility(visible = controlsVisible && !ended, enter = fadeIn(), exit = fadeOut()) {
            Controls(
                title = item.title,
                subtitle = listOfNotNull(item.year, "Classic film", if (now.captions != null) "CC" else null).joinToString("  ·  "),
                position = position,
                duration = duration,
                playing = playing,
                captionsOn = prefs.captionsOn,
                hasCaptions = now.captions != null,
                hasNext = now.queue.isNotEmpty(),
                scrubberFocus = scrubberFocus,
                onPlayPause = { if (player.isPlaying) player.pause() else player.play() },
                onSeek = { delta -> if (delta < 0) player.seekBack() else player.seekForward(); poke() },
                onToggleCaptions = onToggleCaptions,
                onNext = onNext,
                onInteract = ::poke,
            )
        }

        if (ended) {
            EndCard(
                hasNext = now.queue.isNotEmpty(),
                autoplay = prefs.autoplayNext,
                onNext = onNext,
                onReplay = { player.seekTo(0); player.play() },
                onExit = onExit,
            )
        }
    }
}

/** Applies the viewer's caption settings: on/off, size, color, background, and the app font. */
@OptIn(UnstableApi::class)
/** [raised]: lift captions above the on-screen controls while they are showing. */
private fun styleCaptions(view: SubtitleView, prefs: PlaybackPrefs, context: android.content.Context, raised: Boolean) {
    view.visibility = if (prefs.captionsOn) android.view.View.VISIBLE else android.view.View.GONE
    // Manrope is a variable font, so ask for weight 700 explicitly (Typeface.BOLD alone stays thin).
    val typeface = ResourcesCompat.getFont(context, R.font.manrope)?.let { Typeface.create(it, 700, false) } ?: Typeface.DEFAULT_BOLD
    val noBox = prefs.captionBackground == CaptionBackground.None
    view.setStyle(
        CaptionStyleCompat(
            prefs.captionColor.argb.toInt(),
            prefs.captionBackground.argb.toInt(),
            android.graphics.Color.TRANSPARENT,
            if (noBox) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE,
            android.graphics.Color.BLACK,
            typeface,
        ),
    )
    view.setApplyEmbeddedStyles(false)
    view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * prefs.captionSize.scale)
    view.setBottomPaddingFraction(if (raised) 0.32f else 0.09f)
}

@Composable
private fun Controls(
    title: String,
    subtitle: String,
    position: Long,
    duration: Long,
    playing: Boolean,
    captionsOn: Boolean,
    hasCaptions: Boolean,
    hasNext: Boolean,
    scrubberFocus: FocusRequester,
    onPlayPause: () -> Unit,
    onSeek: (Int) -> Unit,
    onToggleCaptions: () -> Unit,
    onNext: () -> Unit,
    onInteract: () -> Unit,
) {
    val pauseFocus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize()) {
        // Top: title on a soft shade.
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
                .padding(start = 56.dp, end = 56.dp, top = 36.dp, bottom = 60.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.titleSmall, color = Hub.Cyan)
        }
        // Bottom: timeline and buttons.
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                .padding(start = 56.dp, end = 56.dp, top = 80.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Scrubber(position, duration, scrubberFocus, onSeek, downTo = pauseFocus)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                ControlButton("− 10", onClick = { onSeek(-1) }, onFocus = onInteract)
                ControlButton(if (playing) "❚❚  Pause" else "▶  Play", onClick = onPlayPause, onFocus = onInteract, wide = true, modifier = Modifier.focusRequester(pauseFocus))
                ControlButton("+ 10", onClick = { onSeek(1) }, onFocus = onInteract)
                Spacer(Modifier.width(24.dp))
                if (hasCaptions) ControlButton(if (captionsOn) "CC  On" else "CC  Off", onClick = onToggleCaptions, onFocus = onInteract, active = captionsOn)
                if (hasNext) ControlButton("Next film  ▸", onClick = onNext, onFocus = onInteract)
            }
        }
    }
}

/**
 * The timeline. While it has focus, Left/Right skip 10 s (hold to keep skipping); Down goes to
 * the buttons. The knob grows and gets a violet ring when selected.
 */
@Composable
private fun Scrubber(position: Long, duration: Long, focus: FocusRequester, onSeek: (Int) -> Unit, downTo: FocusRequester) {
    var focused by remember { mutableStateOf(false) }
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val track = if (focused) 7.dp else 5.dp
    val knob = if (focused) 20.dp else 14.dp
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(22.dp)
                .focusRequester(focus)
                .focusProperties { down = downTo }
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionLeft -> { onSeek(-1); true }
                        Key.DirectionRight -> { onSeek(1); true }
                        else -> false
                    }
                }
                .focusable(),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(track).background(Color.White.copy(alpha = 0.25f), CircleShape))
            Box(Modifier.fillMaxWidth(fraction).height(track).background(Hub.Accent, CircleShape))
            Box(Modifier.fillMaxWidth(fraction).height(22.dp), contentAlignment = Alignment.CenterEnd) {
                Box(
                    Modifier.size(knob)
                        .background(Color.White, CircleShape)
                        .then(if (focused) Modifier.border(3.dp, Hub.Violet, CircleShape) else Modifier),
                )
            }
        }
        Row {
            Text(formatTime(position), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            Text(
                if (duration > 0) "−" + formatTime((duration - position).coerceAtLeast(0)) else "",
                style = MaterialTheme.typography.titleSmall,
                color = Hub.TextDim,
            )
        }
    }
}

@Composable
private fun ControlButton(label: String, onClick: () -> Unit, onFocus: () -> Unit, wide: Boolean = false, active: Boolean = false, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.onFocusChanged { if (it.isFocused) onFocus() },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (active) Hub.Violet.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.14f),
            contentColor = Hub.Text,
            focusedContainerColor = Hub.Text,
            focusedContentColor = Hub.Ink,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = if (wide) 28.dp else 20.dp, vertical = 11.dp))
    }
}

/**
 * Shown when a film ends. With auto-play on and something queued, it counts down from 5 and
 * plays the next film; Cancel stops that.
 */
@Composable
private fun EndCard(hasNext: Boolean, autoplay: Boolean, onNext: () -> Unit, onReplay: () -> Unit, onExit: () -> Unit) {
    var seconds by remember { mutableIntStateOf(5) }
    var cancelled by remember { mutableStateOf(!autoplay || !hasNext) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(cancelled) { runCatching { focus.requestFocus() } }
    LaunchedEffect(cancelled) {
        while (!cancelled && seconds > 0) {
            delay(1_000)
            seconds--
        }
        if (!cancelled && seconds == 0) onNext()
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))) {
        Column(
            Modifier.align(Alignment.BottomEnd).padding(56.dp).width(460.dp)
                .background(Hub.Surface.copy(alpha = 0.95f), RoundedCornerShape(24.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (hasNext && !cancelled) {
                Text("UP NEXT", style = MaterialTheme.typography.labelMedium, color = Hub.Cyan)
                Text("Next film starts in $seconds", style = MaterialTheme.typography.headlineSmall)
                Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.2f), CircleShape)) {
                    Box(Modifier.fillMaxWidth(seconds / 5f).height(4.dp).background(Hub.Accent, CircleShape))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PrimaryButton("Play now", onNext, Modifier.focusRequester(focus))
                    SecondaryButton("Cancel", { cancelled = true })
                }
            } else {
                Text("Finished", style = MaterialTheme.typography.headlineSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (hasNext) {
                        PrimaryButton("Next film", onNext, Modifier.focusRequester(focus))
                    } else {
                        PrimaryButton("Watch again", onReplay, Modifier.focusRequester(focus))
                    }
                    SecondaryButton("Back to browsing", onExit)
                }
            }
        }
    }
}
