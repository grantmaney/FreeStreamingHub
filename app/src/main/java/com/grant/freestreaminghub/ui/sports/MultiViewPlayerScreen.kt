package com.grant.freestreaminghub.ui.sports

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.data.LiveSportsFeedRepository
import com.grant.freestreaminghub.data.MediaDataSources
import com.grant.freestreaminghub.ui.components.Spinner
import com.grant.freestreaminghub.ui.components.PrimaryButton
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.theme.Hub
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/**
 * Multi-View: 2 to 4 live streams on screen at once (side by side, one big + two small, or a
 * 2×2 grid). Move between boxes with the D-pad; the box you're on is the one you hear (the
 * others play muted). OK makes the box full screen; OK or Back goes back to the grid.
 *
 * [eventIds] are the feed's event ids, comma-separated, in box order.
 */
@Composable
fun MultiViewPlayerScreen(eventIds: String, onExit: () -> Unit) {
    val ids = remember(eventIds) { eventIds.split(',').filter { it.isNotBlank() }.take(MediaDataSources.MAX_MULTI_VIEW) }
    // Look the events up from the feed's last fetch, or fetch again if the app was restarted.
    val events by produceState<List<LiveEvent>?>(null, ids) {
        if (ids.any { LiveSportsFeedRepository.find(it) == null }) LiveSportsFeedRepository.events()
        value = ids.mapNotNull { LiveSportsFeedRepository.find(it) }.filter { it.isBroadcast }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val list = events
        when {
            list == null -> Spinner(Modifier.align(Alignment.Center))
            list.isEmpty() -> NoStreams(onExit)
            else -> MultiView(list, onExit)
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun MultiView(events: List<LiveEvent>, onExit: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // Stream k's current link and player; both can be replaced if its link dies mid-game.
    val streams = remember(events) { mutableStateListOf(*events.toTypedArray()) }
    val players = remember(events) { mutableStateListOf(*MediaDataSources.buildMultiViewPlayers(context, events).toTypedArray()) }
    val failures = remember(events) { mutableStateListOf(*Array(players.size) { 0 }) }
    val scope = rememberCoroutineScope()
    val buffering = remember(events) { mutableStateListOf(*Array(players.size) { true }) }
    val failed = remember(events) { mutableStateListOf(*Array(players.size) { false }) }
    val focus = remember(events) { List(players.size) { FocusRequester() } }

    // Which stream each box shows: box (slot) s plays stream order[s]. Rearranged by moving.
    val order = remember(events) { mutableStateListOf(*Array(players.size) { it }) }
    // The box you're on (and hear). Starts on the first one.
    var active by remember { mutableIntStateOf(0) }
    // Move mode (hold OK): the box holding the stream you picked up, or -1. It travels with
    // focus; [orderBefore] is the layout to go back to if you press Back.
    var moving by remember { mutableIntStateOf(-1) }
    var orderBefore by remember { mutableStateOf<List<Int>>(emptyList()) }
    // The box shown full screen, or -1 for the grid.
    var expanded by remember { mutableIntStateOf(-1) }
    var hintVisible by remember { mutableStateOf(true) }

    // Recovery for one box: look up the newest link for its game and swap in a new player
    // (the other boxes keep playing); with no newer link, retry the same one. After 3 failures
    // in a row the box shows "This stream stopped".
    lateinit var recover: (Int) -> Unit
    fun listen(i: Int, player: ExoPlayer) = player.addListener(object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) { if (players.getOrNull(i) === player) buffering[i] = state == Player.STATE_BUFFERING }
        override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying && players.getOrNull(i) === player) failures[i] = 0 }
        override fun onPlayerError(e: PlaybackException) {
            if (players.getOrNull(i) !== player) return
            if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                // Fell behind the broadcast: jump back to live.
                player.seekToDefaultPosition()
                player.prepare()
            } else {
                failures[i] = failures[i] + 1
                if (failures[i] >= 3) failed[i] = true else recover(i)
            }
        }
    })
    recover = { i ->
        val old = streams[i]
        buffering[i] = true
        scope.launch {
            val fresh = runCatching { LiveSportsFeedRepository.freshFor(old) }.getOrNull()
            if (fresh != null && fresh.streamUrl != old.streamUrl) {
                val next = MediaDataSources.buildMultiViewPlayers(context, listOf(fresh)).first()
                val dead = players[i]
                streams[i] = fresh
                listen(i, next)
                players[i] = next
                dead.release()
                MediaDataSources.setMultiViewFocus(players, order.getOrElse(active) { 0 })
            } else {
                delay(3_000)
                players[i].seekToDefaultPosition()
                players[i].prepare()
                players[i].play()
            }
        }
    }

    DisposableEffect(events) {
        players.forEachIndexed { i, player -> listen(i, player) }
        // Leaving the app pauses everything; coming back rejoins each stream at the live edge.
        val observer = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_PAUSE -> players.forEach { it.pause() }
                Lifecycle.Event.ON_RESUME -> players.forEach { it.seekToDefaultPosition(); it.play() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            players.forEach { it.release() }
        }
    }

    // Sound follows focus: unmute the stream in the box you're on, mute the rest.
    val activeStream = order.getOrElse(active) { 0 }
    LaunchedEffect(activeStream, players) { MediaDataSources.setMultiViewFocus(players, activeStream) }
    // Put focus back on the right box whenever the layout changes (start, full screen, back to grid).
    LaunchedEffect(expanded) { runCatching { focus[active].requestFocus() } }
    LaunchedEffect(Unit) {
        delay(6_000)
        hintVisible = false
    }

    // Back: cancel a move (layout goes back), then leave full screen, then leave Multi-View.
    BackHandler(enabled = moving >= 0) {
        orderBefore.forEachIndexed { s, k -> order[s] = k }
        moving = -1
        SoundFx.back()
    }
    BackHandler(enabled = moving < 0 && expanded >= 0) { expanded = -1 }
    BackHandler(enabled = moving < 0 && expanded < 0) { onExit() }

    // "Try again" on a box that gave up: start over, using the newest link.
    val retry = { i: Int ->
        failed[i] = false
        failures[i] = 0
        recover(i)
    }
    // i = the box (slot); k = the stream in it.
    val tile = @Composable { i: Int, modifier: Modifier ->
        val k = order[i]
        Tile(
            event = streams[k],
            player = players[k],
            focused = active == i,
            showFocus = expanded < 0 && players.size > 1,
            moving = moving == i,
            buffering = buffering[k],
            failed = failed[k],
            modifier = modifier.focusRequester(focus[i]),
            onFocused = {
                if (active != i) {
                    // Carrying a stream: it swaps into the box you move to.
                    if (moving >= 0 && moving != i) {
                        val carried = order[moving]
                        order[moving] = order[i]
                        order[i] = carried
                        moving = i
                    }
                    active = i
                    SoundFx.move()
                }
            },
            onOk = {
                SoundFx.select()
                when {
                    moving >= 0 -> moving = -1 // drop it here
                    failed[k] -> retry(k)
                    expanded >= 0 -> expanded = -1
                    else -> expanded = i
                }
            },
            onLongPress = {
                // Pick up this box's stream (grid only).
                if (expanded < 0 && players.size > 1 && moving < 0) {
                    orderBefore = order.toList()
                    moving = i
                    SoundFx.select()
                }
            },
        )
    }

    Box(Modifier.fillMaxSize()) {
        if (expanded >= 0) {
            // Only the full-screen box is drawn; the others keep playing (muted) and reappear on Back.
            tile(expanded, Modifier.fillMaxSize())
        } else {
            MultiViewGrid(players.size, tile)
        }

        AnimatedVisibility(
            visible = moving >= 0,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(250)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Text(
                "Moving  ·  arrows to choose a spot  ·  OK to drop it  ·  Back to cancel",
                style = MaterialTheme.typography.labelMedium,
                color = Hub.Ink,
                modifier = Modifier
                    .padding(bottom = 20.dp)
                    .background(Hub.Gold, RoundedCornerShape(50))
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        AnimatedVisibility(
            visible = hintVisible && moving < 0,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(400)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Text(
                "Multi-View  ·  move to a box to hear it  ·  OK for full screen  ·  hold OK to move a stream  ·  Back to leave",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier = Modifier
                    .padding(top = 20.dp)
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(50))
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * The grid for 2, 3 or 4 boxes on a 16:9 screen:
 *  - Double: two 16:9 boxes side by side, centered.
 *  - Triple: one big box (2/3 of the width) and two small ones stacked on the right.
 *  - Quad: 2×2.
 */
@Composable
private fun MultiViewGrid(count: Int, tile: @Composable (Int, Modifier) -> Unit) {
    // A thin seam between boxes.
    val gap = 1.dp
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (count) {
            1 -> tile(0, Modifier.fillMaxSize())
            2 -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                tile(0, Modifier.weight(1f).aspectRatio(16f / 9f))
                tile(1, Modifier.weight(1f).aspectRatio(16f / 9f))
            }
            3 -> Row(Modifier.fillMaxWidth().aspectRatio(8f / 3f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                tile(0, Modifier.weight(2f).fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    tile(1, Modifier.weight(1f).fillMaxWidth())
                    tile(2, Modifier.weight(1f).fillMaxWidth())
                }
            }
            else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    tile(0, Modifier.weight(1f).fillMaxHeight())
                    tile(1, Modifier.weight(1f).fillMaxHeight())
                }
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    tile(2, Modifier.weight(1f).fillMaxHeight())
                    tile(3, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

/** One box: the video, a white frame and title strip when it's the one you're on, and its own spinner/error. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun Tile(
    event: LiveEvent,
    player: ExoPlayer,
    focused: Boolean,
    showFocus: Boolean,
    moving: Boolean,
    buffering: Boolean,
    failed: Boolean,
    modifier: Modifier,
    onFocused: () -> Unit,
    onOk: () -> Unit,
    onLongPress: () -> Unit,
) {
    // A held OK repeats key-downs; the first repeat (~half a second) is a long press, and the
    // key-up that ends it shouldn't also count as a click.
    var heldHandled by remember { mutableStateOf(false) }
    Box(
        modifier
            .background(Color.Black)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .onKeyEvent { e ->
                val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (ok) {
                    val repeats = e.nativeKeyEvent.repeatCount
                    when {
                        e.type == KeyEventType.KeyDown && repeats == 1 -> { heldHandled = true; onLongPress() }
                        e.type == KeyEventType.KeyUp && heldHandled -> heldHandled = false
                        e.type == KeyEventType.KeyUp -> onOk()
                    }
                }
                ok
            }
            .focusable(),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                    isFocusable = false
                }
            },
            // Set in update (not factory) so a box re-attached after full screen gets its player back.
            update = { it.player = player },
            onRelease = { it.player = null },
        )

        when {
            failed -> Column(
                Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(12.dp)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("This stream stopped", style = MaterialTheme.typography.titleSmall, color = Color.White)
                Text(if (focused) "OK to try again" else "Move here and press OK to retry", style = MaterialTheme.typography.labelSmall, color = Hub.TextDim)
            }
            buffering -> Spinner(Modifier.align(Alignment.Center))
        }

        // Each box's game score, small, in its top corner.
        rememberGameFor(event)?.let { g -> ScoreBug(g, Modifier.align(Alignment.TopEnd), compact = true) }

        if (moving) {
            // The stream you're carrying: thick gold frame and a label.
            Box(Modifier.fillMaxSize().border(5.dp, Hub.Gold))
            Text(
                "Moving",
                style = MaterialTheme.typography.labelMedium,
                color = Hub.Ink,
                modifier = Modifier.align(Alignment.TopStart).background(Hub.Gold, RoundedCornerShape(bottomEnd = 8.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        } else if (showFocus && focused) {
            Box(Modifier.fillMaxSize().border(1.5.dp, Color.White))
        }
    }
}

@Composable
private fun NoStreams(onExit: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("These streams are no longer live in the feed.", style = MaterialTheme.typography.headlineSmall)
            PrimaryButton("Back", onExit, Modifier.focusRequester(focus))
        }
    }
}
