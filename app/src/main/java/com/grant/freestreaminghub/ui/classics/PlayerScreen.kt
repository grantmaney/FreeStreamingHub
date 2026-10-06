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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.Canvas
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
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

    /** Title of the film queued after this one (for the Up next card), once looked up. */
    private val _nextTitle = MutableStateFlow<String?>(null)
    val nextTitle: StateFlow<String?> = _nextTitle.asStateFlow()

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
                _nextTitle.value = null
                queue.firstOrNull()?.let { next ->
                    launch { _nextTitle.value = runCatching { Classics.detail(next).item.title }.getOrNull() }
                }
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
    val nextTitle by viewModel.nextTitle.collectAsStateWithLifecycle()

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
                Player(n, prefs, nextTitle, onNext = viewModel::playNext, onToggleCaptions = { viewModel.setCaptions(!prefs.captionsOn) }, onExit = onExit)
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Player(
    now: NowPlaying,
    prefs: PlaybackPrefs,
    nextTitle: String?,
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

    val hasNext = now.queue.isNotEmpty()
    // Up next appears during the end credits (last 30 s) and after the film ends.
    val upNextVisible = hasNext && (ended || (duration > 0 && duration - position < 30_000))
    // With nothing queued, the end of the film just brings the controls back (OK replays).
    LaunchedEffect(ended) { if (ended && !hasNext) controlsVisible = true }

    LaunchedEffect(controlsVisible) {
        if (controlsVisible) runCatching { scrubberFocus.requestFocus() } else runCatching { rootFocus.requestFocus() }
    }

    fun playPause() {
        when {
            ended -> { player.seekTo(0); player.play() }
            player.isPlaying -> player.pause()
            else -> player.play()
        }
    }

    // Back hides the controls first; with them hidden, Back leaves the player.
    BackHandler(enabled = controlsVisible) { controlsVisible = false }
    BackHandler(enabled = !controlsVisible) { onExit() }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(rootFocus)
            .focusable()
            // Any key wakes the controls. With them hidden, arrows seek and OK pauses right away.
            // With the controls hidden: OK pauses (or plays Up next), Left/Right skip, any key shows the controls.
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val wasHidden = !controlsVisible
                val ok = e.key == Key.DirectionCenter || e.key == Key.Enter
                when {
                    e.key == Key.Back -> false
                    e.key == Key.MediaPlayPause -> { playPause(); poke(); true }
                    wasHidden && ok && upNextVisible -> { onNext(); true }
                    wasHidden && ok -> { playPause(); poke(); true }
                    wasHidden && e.key == Key.DirectionLeft -> { player.seekBack(); poke(); true }
                    wasHidden && e.key == Key.DirectionRight -> { player.seekForward(); poke(); true }
                    wasHidden -> { poke(); true }
                    else -> { poke(); false }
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

        AnimatedVisibility(visible = controlsVisible, enter = fadeIn(), exit = fadeOut()) {
            Controls(
                eyebrow = listOfNotNull("Classic", item.year).joinToString("  \u00B7  "),
                title = item.title,
                position = position,
                duration = duration,
                playing = playing && !ended,
                captionsOn = prefs.captionsOn,
                hasCaptions = now.captions != null,
                timelineFocus = scrubberFocus,
                onPlayPause = ::playPause,
                onSeek = { delta -> if (delta < 0) player.seekBack() else player.seekForward(); poke() },
                onToggleCaptions = onToggleCaptions,
                onInteract = ::poke,
            )
        }

        AnimatedVisibility(
            visible = upNextVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 64.dp, bottom = if (controlsVisible) 200.dp else 48.dp),
        ) {
            UpNext(nextTitle, ended, prefs.autoplayNext, onNext)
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

/**
 * The on-screen controls, in the spirit of the Apple TV player: no buttons or bubbles, just a
 * small title and a thin timeline over a soft shade at the bottom. The timeline has focus:
 * OK plays/pauses, Left/Right skip 10 s. Down reaches the one text option, Subtitles.
 */
@Composable
private fun Controls(
    eyebrow: String,
    title: String,
    position: Long,
    duration: Long,
    playing: Boolean,
    captionsOn: Boolean,
    hasCaptions: Boolean,
    timelineFocus: FocusRequester,
    onPlayPause: () -> Unit,
    onSeek: (Int) -> Unit,
    onToggleCaptions: () -> Unit,
    onInteract: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f)))
                .padding(start = 64.dp, end = 64.dp, top = 120.dp, bottom = 34.dp),
        ) {
            Text(eyebrow.uppercase(), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp, bottom = 14.dp),
            )
            Timeline(position, duration, playing, timelineFocus, onPlayPause, onSeek, onInteract)
            if (hasCaptions) {
                Row(Modifier.padding(top = 14.dp)) {
                    TextOption("Subtitles", if (captionsOn) "On" else "Off", onToggleCaptions, onInteract)
                }
            }
        }
    }
}

/**
 * A thin white line on a translucent track. No knob until the timeline is focused; then a small
 * dot marks the playhead and the track thickens slightly. Times sit in small type underneath.
 */
@Composable
private fun Timeline(
    position: Long,
    duration: Long,
    playing: Boolean,
    focus: FocusRequester,
    onPlayPause: () -> Unit,
    onSeek: (Int) -> Unit,
    onInteract: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val track by animateDpAsState(if (focused) 6.dp else 4.dp, label = "track")
    val dot by animateDpAsState(if (focused) 14.dp else 0.dp, label = "dot")
    Column {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(16.dp)
                .focusRequester(focus)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) onInteract()
                }
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionLeft -> { onSeek(-1); true }
                        Key.DirectionRight -> { onSeek(1); true }
                        Key.DirectionCenter, Key.Enter -> { onPlayPause(); onInteract(); true }
                        else -> false
                    }
                }
                .focusable(),
            contentAlignment = Alignment.CenterStart,
        ) {
            val head = maxWidth * fraction
            Box(Modifier.fillMaxWidth().height(track).clip(CircleShape).background(Color.White.copy(alpha = 0.28f)))
            Box(Modifier.width(head).height(track).clip(CircleShape).background(Color.White))
            if (dot > 0.dp) {
                Box(
                    Modifier
                        .offset(x = (head - dot / 2).coerceAtLeast(0.dp))
                        .size(dot)
                        .shadow(6.dp, CircleShape)
                        .background(Color.White, CircleShape),
                )
            }
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            PlayStateIcon(playing, Modifier.padding(end = 10.dp))
            Text(formatTime(position), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.85f))
            Spacer(Modifier.weight(1f))
            if (duration > 0) {
                Text(
                    "−" + formatTime((duration - position).coerceAtLeast(0)),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.6f),
                )
            }
        }
    }
}

/** A text-only option ("Subtitles  On"). Focus brightens the text and draws a thin underline. */
@Composable
private fun TextOption(label: String, value: String, onClick: () -> Unit, onInteract: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (focused) 1f else 0.55f, label = "opt")
    val underline by animateDpAsState(if (focused) 28.dp else 0.dp, label = "underline")
    Column(
        Modifier
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onInteract()
            }
            .onKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionCenter || e.key == Key.Enter)) {
                    onClick()
                    onInteract()
                    true
                } else {
                    false
                }
            }
            .focusable(),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = alpha))
            Spacer(Modifier.width(8.dp))
            Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = Color.White.copy(alpha = alpha))
        }
        Box(Modifier.padding(top = 4.dp).height(2.dp).width(underline).background(Color.White, CircleShape))
    }
}

/**
 * "Up next", shown only during the end credits (the last 30 s) and after the film ends.
 * A small dark card in the corner, text only. When the film ends with auto-play on, it counts
 * down 5 s and starts the next film; OK plays it right away.
 */
@Composable
private fun UpNext(nextTitle: String?, ended: Boolean, autoplay: Boolean, onNext: () -> Unit, modifier: Modifier = Modifier) {
    var seconds by remember { mutableIntStateOf(5) }
    LaunchedEffect(ended, autoplay) {
        if (!ended || !autoplay) return@LaunchedEffect
        while (seconds > 0) {
            delay(1_000)
            seconds--
        }
        onNext()
    }
    Column(
        modifier
            .width(340.dp)
            .background(Color(0xE60B0C12), RoundedCornerShape(14.dp))
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text("UP NEXT", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
        Text(
            nextTitle ?: "Next classic",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
        Text(
            if (ended && autoplay) "Starts in $seconds · OK to play now" else "Press OK to play now",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.6f),
            modifier = Modifier.padding(top = 6.dp),
        )
        if (ended && autoplay) {
            val progress by animateFloatAsState(seconds / 5f, label = "count")
            Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = 0.2f), CircleShape)) {
                Box(Modifier.fillMaxWidth(progress).height(2.dp).background(Color.White, CircleShape))
            }
        }
    }
}

/** A small drawn play/pause mark next to the time: two rounded bars, or a soft triangle. */
@Composable
private fun PlayStateIcon(playing: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.size(12.dp)) {
        val c = Color.White.copy(alpha = 0.9f)
        if (playing) {
            val w = size.width * 0.3f
            val r = CornerRadius(w / 2, w / 2)
            drawRoundRect(c, topLeft = Offset(size.width * 0.08f, 0f), size = Size(w, size.height), cornerRadius = r)
            drawRoundRect(c, topLeft = Offset(size.width * 0.62f, 0f), size = Size(w, size.height), cornerRadius = r)
        } else {
            val path = Path().apply {
                moveTo(size.width * 0.12f, 0f)
                lineTo(size.width, size.height / 2)
                lineTo(size.width * 0.12f, size.height)
                close()
            }
            drawPath(path, c)
        }
    }
}
