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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import com.grant.freestreaminghub.ui.components.SoundFx
import java.time.LocalTime
import java.time.format.DateTimeFormatter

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
            n == null -> Spinner(Modifier.align(Alignment.Center))
            // Keyed on the film so a fresh ExoPlayer is built for each one in the queue.
            else -> key(n.detail.item.id) {
                Player(n, prefs, nextTitle, onNext = viewModel::playNext, onToggleCaptions = { viewModel.setCaptions(!prefs.captionsOn) }, onExit = onExit)
            }
        }
    }
}

private val Speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
private val ClockFmt = DateTimeFormatter.ofPattern("h:mm a")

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
        ExoPlayer.Builder(context).build().apply {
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

    // ---- State the overlay reads ----
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(true) }
    var ended by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var controlsVisible by remember { mutableStateOf(true) }
    var panelOpen by remember { mutableStateOf(false) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Scrubbing: arrows move a target time; the player jumps there once you stop pressing.
    var scrubTarget by remember { mutableStateOf<Long?>(null) }
    var scrubPresses by remember { mutableIntStateOf(0) }
    var lastScrubAt by remember { mutableLongStateOf(0L) }
    // Brief "-10 / +10" feedback when skipping with the controls hidden.
    var skipFlash by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    val timelineFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    val rootFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    fun save() {
        // Read the player on the main thread (ExoPlayer requires it); only the numbers go to the background save.
        val pos = player.currentPosition
        val dur = player.duration.coerceAtLeast(0)
        if (pos > 0) HubApp.appScope.launch { HubApp.library.saveProgress(item.id, item.title, pos, dur, item.year) }
    }

    fun poke() {
        lastInteraction = System.currentTimeMillis()
        controlsVisible = true
    }

    /**
     * Holding or tapping an arrow builds up a jump: 10 s steps at first, then 30 s, then 60 s.
     * The target shows above the timeline; the player seeks 700 ms after the last press.
     */
    fun scrub(direction: Int) {
        val nowMs = System.currentTimeMillis()
        scrubPresses = if (nowMs - lastScrubAt < 900) scrubPresses + 1 else 1
        lastScrubAt = nowMs
        val step = when {
            scrubPresses <= 4 -> 10_000L
            scrubPresses <= 10 -> 30_000L
            else -> 60_000L
        }
        val base = scrubTarget ?: player.currentPosition
        val max = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        scrubTarget = (base + direction * step).coerceIn(0, max)
        SoundFx.tick()
        scope.launch {
            val mine = lastScrubAt
            delay(700)
            if (lastScrubAt == mine) {
                scrubTarget?.let { player.seekTo(it) }
                scrubTarget = null
            }
        }
    }

    fun playPause() {
        when {
            ended -> { player.seekTo(0); player.play() }
            player.isPlaying -> player.pause()
            else -> player.play()
        }
        SoundFx.select()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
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

    // Clock: update times, save progress every 10 s, hide controls after 5 s idle (not while the panel is open).
    LaunchedEffect(player) {
        var ticks = 0
        while (true) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            if (++ticks % 20 == 0 && player.isPlaying) save()
            if (controlsVisible && !panelOpen && player.isPlaying && scrubTarget == null &&
                System.currentTimeMillis() - lastInteraction > 5_000
            ) {
                controlsVisible = false
            }
            delay(500)
        }
    }

    val hasNext = now.queue.isNotEmpty()
    // Up next appears during the end credits (last 30 s) and after the film ends.
    val upNextVisible = hasNext && (ended || (duration > 0 && duration - position < 30_000))
    LaunchedEffect(ended) { if (ended && !hasNext) controlsVisible = true }

    LaunchedEffect(controlsVisible, panelOpen) {
        when {
            !controlsVisible -> { panelOpen = false; runCatching { rootFocus.requestFocus() } }
            panelOpen -> runCatching { panelFocus.requestFocus() }
            else -> runCatching { timelineFocus.requestFocus() }
        }
    }

    // Back: close the panel, then hide the controls, then leave.
    BackHandler(enabled = panelOpen) { panelOpen = false }
    BackHandler(enabled = controlsVisible && !panelOpen) { controlsVisible = false }
    BackHandler(enabled = !controlsVisible) { onExit() }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(rootFocus)
            .focusable()
            // With the controls hidden: OK pauses (or plays Up next), Left/Right skip, any other key shows the controls.
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val wasHidden = !controlsVisible
                val ok = e.key == Key.DirectionCenter || e.key == Key.Enter
                when {
                    e.key == Key.Back -> false
                    e.key == Key.MediaPlayPause -> { playPause(); poke(); true }
                    e.key == Key.MediaFastForward -> { scrub(1); poke(); true }
                    e.key == Key.MediaRewind -> { scrub(-1); poke(); true }
                    wasHidden && ok && upNextVisible -> { onNext(); true }
                    wasHidden && ok -> { playPause(); poke(); true }
                    wasHidden && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight) -> {
                        val dir = if (e.key == Key.DirectionLeft) -1 else 1
                        player.seekTo((player.currentPosition + dir * 10_000).coerceAtLeast(0))
                        skipFlash = dir to System.currentTimeMillis()
                        SoundFx.tick()
                        true
                    }
                    wasHidden -> { poke(); true }
                    else -> { lastInteraction = System.currentTimeMillis(); false }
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
            update = { view -> view.subtitleView?.let { styleCaptions(it, prefs, context, raised = controlsVisible, hidden = panelOpen) } },
        )

        if (buffering && !ended) Spinner(Modifier.align(Alignment.Center))

        skipFlash?.let { (dir, at) ->
            key(at) { SkipBubble(dir, Modifier.align(if (dir < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 140.dp)) }
        }

        AnimatedVisibility(visible = controlsVisible, enter = fadeIn(tween(220)), exit = fadeOut(tween(320))) {
            Box(Modifier.fillMaxSize()) {
                // Top: the time of day, like a TV guide.
                Text(
                    LocalTime.now().format(ClockFmt),
                    style = MaterialTheme.typography.titleMedium.copy(shadow = Shadow(Color.Black.copy(alpha = 0.8f), blurRadius = 12f)),
                    color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 40.dp, end = 64.dp),
                )
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f)))
                        .padding(start = 64.dp, end = 64.dp, top = 160.dp, bottom = 30.dp),
                ) {
                    // (Shadowed text below stays readable over bright film frames.)
                    Text(listOfNotNull("CLASSIC", item.year).joinToString("  ·  "), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
                    Text(
                        item.title,
                        style = MaterialTheme.typography.headlineLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp, bottom = 18.dp),
                    )
                    Timeline(
                        position = position,
                        duration = duration,
                        scrubTarget = scrubTarget,
                        playing = playing && !ended,
                        speed = speed,
                        focus = timelineFocus,
                        onPlayPause = { playPause(); poke() },
                        onScrub = { scrub(it); poke() },
                        onDown = { panelOpen = true; poke(); SoundFx.move() },
                        onInteract = ::poke,
                    )
                    AnimatedVisibility(
                        visible = panelOpen,
                        enter = expandVertically(tween(260)) + fadeIn(tween(260)),
                        exit = shrinkVertically(tween(200)) + fadeOut(tween(200)),
                    ) {
                        InfoPanel(
                            description = now.detail.description,
                            hasCaptions = now.captions != null,
                            captionsOn = prefs.captionsOn,
                            speed = speed,
                            firstFocus = panelFocus,
                            onToggleCaptions = { onToggleCaptions(); SoundFx.select() },
                            onSpeed = { s -> speed = s; player.setPlaybackSpeed(s); SoundFx.select() },
                            onUp = { panelOpen = false; SoundFx.move() },
                            onInteract = ::poke,
                        )
                    }
                    if (!panelOpen) {
                        Text(
                            "▾  Info, subtitles & speed",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.45f),
                            modifier = Modifier.padding(top = 14.dp),
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = upNextVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 64.dp, bottom = if (controlsVisible) 260.dp else 48.dp),
        ) {
            UpNext(nextTitle, ended, prefs.autoplayNext, onNext)
        }
    }
}

/**
 * The timeline: a thin line that thickens when focused, with a playhead dot. While scrubbing,
 * a bubble shows the target time above the line and a ghost bar shows where you'll land.
 * Under it: elapsed time with a play/pause mark, and "−1:02:10 · Ends 10:42 PM".
 */
@Composable
private fun Timeline(
    position: Long,
    duration: Long,
    scrubTarget: Long?,
    playing: Boolean,
    speed: Float,
    focus: FocusRequester,
    onPlayPause: () -> Unit,
    onScrub: (Int) -> Unit,
    onDown: () -> Unit,
    onInteract: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    fun frac(t: Long) = if (duration > 0) (t.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val shown = scrubTarget ?: position
    val track by animateDpAsState(if (focused) 7.dp else 4.dp, label = "track")
    val dot by animateDpAsState(if (focused) 16.dp else 0.dp, label = "dot")
    val head by animateFloatAsState(frac(shown), tween(if (scrubTarget != null) 120 else 450), label = "head")
    Column {
        BoxWithConstraints(Modifier.fillMaxWidth().height(if (scrubTarget != null) 52.dp else 18.dp), contentAlignment = Alignment.BottomStart) {
            val w = maxWidth
            if (scrubTarget != null) {
                // Time bubble above the playhead.
                val bubbleW = 110.dp
                Box(
                    Modifier
                        .offset(x = (w * head - bubbleW / 2).coerceIn(0.dp, w - bubbleW), y = (-26).dp)
                        .width(bubbleW)
                        .background(Color.White, RoundedCornerShape(10.dp))
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(formatTime(scrubTarget), style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"), color = Hub.Ink)
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .focusRequester(focus)
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused) onInteract()
                    }
                    .onKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (e.key) {
                            Key.DirectionLeft -> { onScrub(-1); true }
                            Key.DirectionRight -> { onScrub(1); true }
                            Key.DirectionCenter, Key.Enter -> { onPlayPause(); true }
                            Key.DirectionDown -> { onDown(); true }
                            Key.DirectionUp -> true
                            else -> false
                        }
                    }
                    .focusable(),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(Modifier.fillMaxWidth().height(track).clip(CircleShape).background(Color.White.copy(alpha = 0.25f)))
                // Played part (where the film actually is).
                Box(Modifier.width(w * frac(position)).height(track).clip(CircleShape).background(Color.White.copy(alpha = if (scrubTarget != null) 0.45f else 1f)))
                if (scrubTarget != null) {
                    Box(Modifier.width(w * head).height(track).clip(CircleShape).background(Hub.Accent))
                }
                if (dot > 0.dp) {
                    Box(
                        Modifier
                            .offset(x = (w * head - dot / 2).coerceAtLeast(0.dp))
                            .size(dot)
                            .shadow(8.dp, CircleShape)
                            .background(Color.White, CircleShape),
                    )
                }
            }
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            PlayStateIcon(playing, Modifier.padding(end = 10.dp))
            Text(formatTime(shown), style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), color = Color.White.copy(alpha = 0.9f))
            Spacer(Modifier.weight(1f))
            if (duration > 0) {
                val remaining = ((duration - shown).coerceAtLeast(0) / speed).toLong()
                val ends = LocalTime.now().plusSeconds(remaining / 1000).format(ClockFmt)
                Text(
                    "−" + formatTime(remaining) + "   ·   Ends $ends",
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = Color.White.copy(alpha = 0.6f),
                )
            }
        }
    }
}

/** Slides up under the timeline: the film's description, subtitles on/off, and playback speed. */
@Composable
private fun InfoPanel(
    description: String,
    hasCaptions: Boolean,
    captionsOn: Boolean,
    speed: Float,
    firstFocus: FocusRequester,
    onToggleCaptions: () -> Unit,
    onSpeed: (Float) -> Unit,
    onUp: () -> Unit,
    onInteract: () -> Unit,
) {
    Row(
        Modifier
            .padding(top = 22.dp)
            .fillMaxWidth()
            .background(Color(0xD9101118), RoundedCornerShape(18.dp))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(horizontal = 26.dp, vertical = 20.dp)
            // Up from any option goes back to the timeline.
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp) { onUp(); true } else false
            },
        horizontalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("ABOUT", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.5f))
            Text(
                description.ifBlank { "No description available." },
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (hasCaptions) {
                Text("SUBTITLES", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.5f))
                Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    PanelOption("Off", selected = !captionsOn, modifier = Modifier.focusRequester(firstFocus), onClick = { if (captionsOn) onToggleCaptions() }, onInteract = onInteract)
                    PanelOption("English", selected = captionsOn, onClick = { if (!captionsOn) onToggleCaptions() }, onInteract = onInteract)
                }
            }
            Text("SPEED", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.5f))
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                Speeds.forEachIndexed { i, s ->
                    PanelOption(
                        (if (s == 1f) "Normal" else "${s}×").replace(".0×", "×"),
                        selected = speed == s,
                        modifier = if (!hasCaptions && i == 1) Modifier.focusRequester(firstFocus) else Modifier,
                        onClick = { onSpeed(s) },
                        onInteract = onInteract,
                    )
                }
            }
        }
    }
}

/** Text option in the panel: dim, bright when focused, a dot under the selected one. */
@Composable
private fun PanelOption(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit, onInteract: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (focused) 1f else if (selected) 0.85f else 0.45f, label = "a")
    val scale by animateFloatAsState(if (focused) 1.12f else 1f, label = "s")
    Column(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) { onInteract(); SoundFx.move() }
            }
            .onKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionCenter || e.key == Key.Enter)) { onClick(); onInteract(); true } else false
            }
            .focusable(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold), color = Color.White.copy(alpha = alpha))
        Box(Modifier.padding(top = 5.dp).size(5.dp).background(if (selected) Color.White else Color.Transparent, CircleShape))
    }
}

/** A quick "↺ 10" / "10 ↻" that fades out where you pressed. */
@Composable
private fun SkipBubble(direction: Int, modifier: Modifier = Modifier) {
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(Unit) { delay(350); alpha.animateTo(0f, tween(450)) }
    Box(
        modifier.size(110.dp).graphicsLayer { this.alpha = alpha.value }.background(Color.Black.copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (direction < 0) "↺ 10" else "10 ↻", style = MaterialTheme.typography.titleLarge, color = Color.White)
    }
}

/** A thin spinning ring while video loads. */
@Composable
private fun Spinner(modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "angle")
    Canvas(modifier.size(46.dp)) {
        drawArc(Color.White.copy(alpha = 0.15f), 0f, 360f, false, style = Stroke(4.dp.toPx()))
        drawArc(Color.White, angle, 90f, false, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Applies the viewer's caption settings: on/off, size, color, background, and the app font. */
@OptIn(UnstableApi::class)
/** [raised]: lift captions above the on-screen controls while they are showing. */
private fun styleCaptions(view: SubtitleView, prefs: PlaybackPrefs, context: android.content.Context, raised: Boolean, hidden: Boolean = false) {
    // Hidden while the info panel is open, so they never cover it.
    view.visibility = if (prefs.captionsOn && !hidden) android.view.View.VISIBLE else android.view.View.GONE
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
    view.setBottomPaddingFraction(if (raised) 0.42f else 0.08f)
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
