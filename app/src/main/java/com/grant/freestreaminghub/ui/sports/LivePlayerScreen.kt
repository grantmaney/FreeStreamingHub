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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.data.LiveSportsFeedRepository
import com.grant.freestreaminghub.data.MediaDataSources
import com.grant.freestreaminghub.data.StreamPlayer
import com.grant.freestreaminghub.ui.components.Keys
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
            e?.webPage == true -> WebPagePlayer(e.streamUrl, e.title, onExit)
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

@Composable
private fun LivePlayer(event: LiveEvent, onFailed: (String) -> Unit, onPlaying: () -> Unit, onExit: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    // Full screen starts at the stream's best quality; after 3 stalls it lets the player pick by
    // speed instead (smoother on a slow link). Each new link starts at best again.
    val player = remember { MediaDataSources.buildPlayer(event.streamUrl, event.title, event.headers).also { it.setQuality(maxHeight = null, best = true) } }
    // The matching game's names ("Eagles vs Jaguars") read better than the feed's title.
    val game = rememberGameFor(event)
    val heading = game?.let { "${it.away.shortName} vs ${it.home.shortName}" } ?: event.title

    val buffering = player.buffering
    val playing = player.playing
    var stalls by remember { mutableIntStateOf(0) }
    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val rootFocus = remember { FocusRequester() }

    // Started playing: the stream works (failures reset). Buffering again after that is a stall.
    var startedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(player) {
        snapshotFlow { player.playing }.collect { if (it) { onPlaying(); startedOnce = true } }
    }
    LaunchedEffect(player) {
        snapshotFlow { player.buffering }.collect { isBuffering ->
            if (isBuffering && startedOnce) {
                stalls++
                if (stalls == 3) player.setQuality(maxHeight = null, best = false)
            }
        }
    }

    DisposableEffect(player) {
        player.onError = onFailed
        // Leaving the app (Home button) pauses; a live stream picks up at the live edge on return.
        val observer = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_PAUSE -> player.pause()
                Lifecycle.Event.ON_RESUME -> player.goLive()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.onError = null
            player.release()
        }
    }

    // Commercial breaks: the player listens (and looks) every second; during a break the sound
    // fades out, and back in when the game returns. Down gives you sound for the rest of this break.
    val prefs by HubApp.settings.prefs.collectAsStateWithLifecycle(null)
    val muteBreaks = prefs?.muteCommercials ?: false
    LaunchedEffect(player, muteBreaks) { player.detectBreaks = muteBreaks }
    // Intermission / halftime (ESPN): highlights in the studio show don't bring the sound back.
    val betweenPeriods = game?.betweenPeriods == true
    LaunchedEffect(player, betweenPeriods) { player.holdBreak = betweenPeriods }
    val onBreak = muteBreaks && player.onBreak
    var soundThisBreak by remember { mutableStateOf(false) }
    LaunchedEffect(onBreak) { if (!onBreak) soundThisBreak = false }
    val muted = onBreak && !soundThisBreak
    LaunchedEffect(player, muted) { fadeVolume(player, if (muted) 0f else 1f) }

    // Pause, or rejoin live (resuming a live broadcast goes back to live, not to where it was paused).
    val togglePause = {
        if (player.playing) player.pause() else player.goLive()
        SoundFx.select()
    }

    // Hide the title bar 4 s after the last key press (or mouse move) while playing.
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
                // Back (Esc on a keyboard) is for the BackHandlers below.
                if (e.type != KeyEventType.KeyDown || e.key == Key.Back || e.key == Key.Escape) return@onPreviewKeyEvent false
                // Down during a break: sound back on (or off again) until the game returns.
                if (e.key == Key.DirectionDown && onBreak) {
                    soundThisBreak = !soundThisBreak
                    SoundFx.select()
                    return@onPreviewKeyEvent true
                }
                lastInteraction = System.currentTimeMillis()
                controlsVisible = true
                val toggle = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.MediaPlayPause || e.key == Key.Spacebar
                if (toggle) togglePause()
                true
            }
            // Mouse (desktop app): moving it shows the title bar, a click pauses or rejoins live.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent()
                        lastInteraction = System.currentTimeMillis()
                        controlsVisible = true
                    }
                }
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { togglePause() },
    ) {
        MediaDataSources.VideoSurface(player, Modifier.fillMaxSize())

        if (buffering) Spinner(Modifier.align(Alignment.Center))

        // Stays up for the whole break (the title bar hides), so it's clear the quiet is on purpose.
        AnimatedVisibility(
            visible = onBreak && playing,
            enter = fadeIn(tween(300)),
            exit = fadeOut(tween(500)),
            modifier = Modifier.align(Alignment.TopStart).padding(top = 36.dp, start = 48.dp),
        ) {
            BreakPill(muted)
        }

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
                        LivePill(if (playing) "Live" else "Paused")
                        Spacer(Modifier.width(14.dp))
                        Text(event.category, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                    }
                    Text(heading, style = MaterialTheme.typography.headlineLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (playing) "${Keys.OK} to pause  ·  ${Keys.BACK} to leave" else "${Keys.OK} to rejoin live  ·  ${Keys.BACK} to leave",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.5f),
                    )
                }
                StreamHealth(player, stalls, Modifier.align(Alignment.TopEnd).padding(top = 40.dp, end = 64.dp))
            }
        }
    }
}

/** "Commercial · sound off  Down for sound" (or "sound on" after Down). */
@Composable
private fun BreakPill(muted: Boolean) {
    Row(
        Modifier.background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (muted) "Commercial · sound off" else "Commercial · sound on", style = MaterialTheme.typography.labelMedium, color = Color.White)
        Spacer(Modifier.width(12.dp))
        Text("${Keys.DOWN} for sound ${if (muted) "on" else "off"}", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.55f))
    }
}

/** Fades the volume to [to] over about half a second (no hard cut on the way in or out). */
internal suspend fun fadeVolume(player: StreamPlayer, to: Float) {
    val from = player.volume
    if (from == to) return
    for (i in 1..10) {
        player.volume = from + (to - from) * i / 10f
        delay(45)
    }
}

/**
 * Why a stream stutters, in plain numbers (shown with the title bar): how fast video is arriving
 * versus how fast the stream needs it, and how many seconds are saved up. If video arrives barely
 * faster than the stream needs, the stream's server (or the connection) is the bottleneck; if it
 * arrives much faster and still stalls, the server is sending chunks late.
 */
@Composable
private fun StreamHealth(player: StreamPlayer, stalls: Int, modifier: Modifier) {
    val stats by produceState(player.stats(), player) {
        while (true) {
            value = player.stats()
            delay(1_000)
        }
    }
    val speed = stats.downloadBps
    val need = stats.needBps
    val bufferedMs = stats.bufferedMs
    // The picture's height ("1080p") and whether best quality is still forced.
    val height = stats.height
    val best = stats.best
    fun mbps(bps: Long) = "%.1f Mbps".format(bps / 1_000_000.0)
    val verdict = when {
        need <= 0 || speed <= 0 -> null
        speed < need * 1.2 -> "Video is arriving barely as fast as it plays. The stream's server or the connection is slow."
        stalls > 0 -> "Your connection is fast enough. The stream's server is sending video late."
        else -> null
    }
    Column(
        modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val style = MaterialTheme.typography.labelMedium
        val dim = Color.White.copy(alpha = 0.75f)
        if (speed > 0) Text("Download speed ${mbps(speed)}", style = style, color = dim)
        if (need > 0) Text("Stream needs ${mbps(need)}", style = style, color = dim)
        if (height > 0) Text("Picture ${height}p" + if (best) ", best quality" else ", auto quality", style = style, color = dim)
        if (bufferedMs >= 0) Text("${bufferedMs / 1000} s saved up", style = style, color = dim)
        Text(if (stalls == 1) "1 stall" else "$stalls stalls", style = style, color = dim)
        if (player.detectBreaks) Text("Commercial check: ${(player.breakChance * 100).toInt()}% break", style = style, color = dim)
        verdict?.let { Text(it, style = style, color = Color.White, modifier = Modifier.padding(top = 4.dp).width(340.dp)) }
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
