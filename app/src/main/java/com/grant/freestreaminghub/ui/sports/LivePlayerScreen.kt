package com.grant.freestreaminghub.ui.sports

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.data.LiveSportsFeedRepository
import com.grant.freestreaminghub.data.MediaDataSources
import com.grant.freestreaminghub.ui.components.Spinner
import com.grant.freestreaminghub.ui.components.PrimaryButton
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.theme.Hub
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/**
 * Full-screen live broadcast. Looks the event up by id (from the feed's last fetch, or a fresh
 * fetch if the app was restarted), then plays its HLS stream from the live edge.
 */
@Composable
fun LivePlayerScreen(eventId: String, onExit: () -> Unit) {
    val event by produceState(LiveSportsFeedRepository.find(eventId), eventId) {
        if (value == null) {
            LiveSportsFeedRepository.events()
            value = LiveSportsFeedRepository.find(eventId)
            if (value == null) value = MISSING
        }
    }
    // The stream being played; replaced by a newer link for the same game if this one dies.
    var current by remember { mutableStateOf<LiveEvent?>(null) }
    LaunchedEffect(event) { if (current == null && event != null && event !== MISSING) current = event }
    // Each attempt rebuilds the player from scratch.
    var attempt by remember { mutableIntStateOf(0) }
    var failures by remember { mutableIntStateOf(0) }
    var reconnecting by remember { mutableStateOf(false) }
    var lastError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // A stream stopped: look up the newest link for this game and switch to it in place. With
    // no newer link, retry the same one. After 3 failures in a row, show the error.
    val recover: () -> Unit = recover@{
        val old = current ?: return@recover
        reconnecting = true
        scope.launch {
            val fresh = runCatching { LiveSportsFeedRepository.freshFor(old) }.getOrNull()
            if (fresh == null || fresh.streamUrl == old.streamUrl) delay(3_000)
            if (fresh != null) current = fresh
            attempt++
            reconnecting = false
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val e = current
        when {
            event == null -> Spinner(Modifier.align(Alignment.Center))
            event === MISSING -> Problem("This stream is no longer in the feed.", null, onRetry = null, onExit = onExit)
            failures >= 3 -> Problem(
                "This stream isn't playing right now.",
                lastError,
                onRetry = { failures = 0; recover() },
                onExit = onExit,
            )
            reconnecting || e == null -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Spinner()
                Text("Reconnecting\u2026", style = MaterialTheme.typography.titleSmall, color = Hub.TextDim, modifier = Modifier.padding(top = 12.dp))
            }
            else -> key(e.streamUrl, attempt) {
                LivePlayer(
                    e,
                    onFailed = { name ->
                        lastError = name
                        failures++
                        if (failures < 3) recover()
                    },
                    onPlaying = { failures = 0 },
                    onExit = onExit,
                )
            }
        }
    }
}

/** Placeholder for "looked it up, not there". */
private val MISSING = LiveEvent("", "", "", "", null)

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun LivePlayer(event: LiveEvent, onFailed: (String) -> Unit, onPlaying: () -> Unit, onExit: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val player = remember { MediaDataSources.buildPlayer(context, event.streamUrl, event.title, event.headers) }
    // The matching game's names ("Eagles vs Jaguars") read better than the feed's title.
    val game = rememberGameFor(event)
    val heading = game?.let { "${it.away.shortName} vs ${it.home.shortName}" } ?: event.title

    var buffering by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(true) }
    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val rootFocus = remember { FocusRequester() }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (isPlaying) onPlaying()
            }
            override fun onPlaybackStateChanged(state: Int) { buffering = state == Player.STATE_BUFFERING }
            override fun onPlayerError(e: PlaybackException) {
                if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    // Fell too far behind the broadcast (e.g. after a long pause): jump back to live.
                    player.seekToDefaultPosition()
                    player.prepare()
                } else {
                    // The error's name only (e.g. "io bad http status"); its message can contain the stream URL.
                    onFailed(e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' '))
                }
            }
        }
        player.addListener(listener)
        // Leaving the app (Home button) pauses; a live stream picks up at the live edge on return.
        val observer = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_PAUSE -> player.pause()
                Lifecycle.Event.ON_RESUME -> { player.seekToDefaultPosition(); player.play() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.release()
        }
    }

    // Hide the title bar 4 s after the last key press while playing.
    LaunchedEffect(controlsVisible, lastInteraction, playing) {
        if (controlsVisible && playing) {
            delay(4_000)
            controlsVisible = false
        }
    }
    LaunchedEffect(Unit) { runCatching { rootFocus.requestFocus() } }

    // Back hides the title bar first, but only while playing (when paused it stays up, so Back leaves).
    val backHides = controlsVisible && playing
    BackHandler(enabled = backHides) { controlsVisible = false }
    BackHandler(enabled = !backHides) { onExit() }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || e.key == Key.Back) return@onPreviewKeyEvent false
                lastInteraction = System.currentTimeMillis()
                controlsVisible = true
                val toggle = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.MediaPlayPause
                if (toggle) {
                    if (player.isPlaying) {
                        player.pause()
                    } else {
                        // Resuming a live broadcast goes back to live, not to where it was paused.
                        player.seekToDefaultPosition()
                        player.play()
                    }
                    SoundFx.select()
                }
                true
            },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                    isFocusable = false
                }
            },
        )

        if (buffering) Spinner(Modifier.align(Alignment.Center))

        AnimatedVisibility(visible = controlsVisible || !playing, enter = fadeIn(tween(220)), exit = fadeOut(tween(320))) {
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f)))
                        .padding(start = 64.dp, end = 64.dp, top = 120.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LivePill(if (playing) "LIVE" else "PAUSED")
                        Spacer(Modifier.width(14.dp))
                        Text(event.category.uppercase(), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                    }
                    Text(heading, style = MaterialTheme.typography.headlineLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (playing) "OK to pause  ·  Back to leave" else "OK to rejoin live  ·  Back to leave",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.5f),
                    )
                }
            }
        }
    }
}

@Composable
private fun Problem(title: String, detail: String?, onRetry: (() -> Unit)?, onExit: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Hub.TextFaint) }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onRetry != null) {
                    PrimaryButton("Try again", onRetry, Modifier.focusRequester(focus))
                    SecondaryButton("Back", onExit)
                } else {
                    PrimaryButton("Back", onExit, Modifier.focusRequester(focus))
                }
            }
        }
    }
}
